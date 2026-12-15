package com.orodent.ecos.misurazioni.claricom;

import static com.orodent.ecos.misurazioni.jobs.model.MeasurementJobs.*;

import com.orodent.ecos.core.ConnectionProvider;
import com.orodent.ecos.core.DiagnosticLog;
import com.orodent.ecos.database.TechnicalApprovals;
import com.orodent.ecos.misurazioni.jobs.repository.MeasurementJobsRepository;

import java.io.IOException;
import java.sql.*;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.Supplier;

/** Durable per-disc outbox: file success precedes status confirmation; retries are idempotent. */
public final class ClaricomService {
    public record Entry(
            String code,
            Long disc,
            Integer revision,
            String ciff,
            String marking,
            String state,
            LocalDateTime sent,
            LocalDateTime marked,
            String operator) {
        ClaricomWorkbook.Row row() {
            return new ClaricomWorkbook.Row(code, ciff, marking);
        }
    }

    public record CleanupWork(Key key, String label, List<Entry> entries) {
        public CleanupWork {
            entries = List.copyOf(entries);
        }

        @Override
        public String toString() {
            return label + " · " + entries.size() + " dischi";
        }
    }

    private final ConnectionProvider db;
    private final Executor workers;
    private final Clock clock;
    private final ClaricomSettings settings;

    public ClaricomService(ConnectionProvider db, Executor workers, ClaricomSettings settings) {
        this(db, workers, settings, Clock.systemUTC());
    }

    public ClaricomService(
            ConnectionProvider db, Executor workers, ClaricomSettings settings, Clock clock) {
        this.db = db;
        this.workers = workers;
        this.settings = settings;
        this.clock = clock;
    }

    public int days() {
        return settings.days();
    }

    private LocalDateTime now() {
        return LocalDateTime.ofInstant(clock.instant(), ZoneOffset.UTC);
    }

    private <T> CompletableFuture<T> async(String name, String reference, Supplier<T> action) {
        var operation = CompletableFuture.supplyAsync(action, workers);
        operation.whenComplete((value, error) -> DiagnosticLog.failure(name, reference, error));
        return operation;
    }

    private static String operator(Operator o) {
        return o == null ? null : o.name();
    }

    /** Called in the SAME transaction as saving the immutable measurement/elaboration revisions. */
    public int stage(Connection c, Detail detail, Operator operator) throws SQLException {
        int ready = 0;
        var known = entries(c);
        for (var reading : detail.job().readings()) {
            Entry previous =
                    known.values().stream()
                            .filter(e -> Objects.equals(e.disc(), reading.discId()))
                            .findFirst()
                            .orElse(null);
            String text = ClaricomDisc.savedMarking(c, reading);
            if (text == null || text.isBlank() || reading.discNumber() == null) {
                if (previous != null && !Set.of("MARCATO", "RITIRATO").contains(previous.state()))
                    put(
                            c,
                            new Entry(
                                    previous.code(),
                                    previous.disc(),
                                    previous.revision(),
                                    previous.ciff(),
                                    previous.marking(),
                                    "RITIRA",
                                    previous.sent(),
                                    null,
                                    operator(operator)));
                continue;
            }
            String code = ClaricomDisc.identifier(detail.job(), reading);
            var row = new ClaricomWorkbook.Row(code, settings.ciff(), text);
            var collision = known.get(code);
            if (collision != null
                    && collision.disc() != null
                    && collision.disc() != reading.discId())
                throw new IllegalArgumentException(
                        "Identificativo Claricom già assegnato a un altro disco: " + code);
            put(
                    c,
                    new Entry(
                            row.code(),
                            reading.discId(),
                            reading.revision(),
                            row.ciff(),
                            row.marking(),
                            "INVIA",
                            now(),
                            null,
                            operator(operator)));
            ready++;
        }
        return ready;
    }

    public CompletableFuture<Integer> send(Key key, Operator operator) {
        return async(
                "Claricom reinvia lavoro",
                String.valueOf(key),
                () -> {
                    int count =
                            db.withTransaction(
                                    c -> {
                                        TechnicalApprovals.lock(c);
                                        var detail =
                                                new MeasurementJobsRepository(c)
                                                        .load(key, LocalDate.now(clock));
                                        int n = stage(c, detail, operator);
                                        var discIds = new HashSet<Long>();
                                        detail.job()
                                                .readings()
                                                .forEach(r -> discIds.add(r.discId()));
                                        boolean withdrawal =
                                                entries(c).values().stream()
                                                        .anyMatch(
                                                                e ->
                                                                        discIds.contains(e.disc())
                                                                                && e.state()
                                                                                        .equals(
                                                                                                "RITIRA"));
                                        if (n == 0 && !withdrawal)
                                            throw new IllegalArgumentException(
                                                    "Nessuna marcatura disponibile: completa le"
                                                        + " misure e verifica la marcatura nella"
                                                        + " specifica storica del lavoro.");
                                        return n;
                                    });
                    flushNow();
                    return count;
                });
    }

    public CompletableFuture<Integer> flush() {
        return async("Claricom aggiorna DB_1", null, this::flushNow);
    }

    private int flushNow() {
        return db.withTransaction(
                c -> {
                    TechnicalApprovals.lock(c);
                    try (var file = new ClaricomWorkbook(settings.file())) {
                        var catalog = new LinkedHashMap<>(file.rows());
                        var all = entries(c);
                        adopt(c, catalog, all);
                        int sent = 0;
                        var pending =
                                all.values().stream()
                                        .filter(
                                                e ->
                                                        Set.of("INVIA", "RIMUOVI", "RITIRA")
                                                                .contains(e.state()))
                                        .toList();
                        for (var e : pending) {
                            if (e.state().equals("INVIA")) {
                                catalog.put(e.code(), e.row());
                                sent++;
                            } else {
                                var actual = catalog.get(e.code());
                                if (actual != null && !actual.equals(e.row()))
                                    throw new IOException(
                                            "La marcatura "
                                                    + e.code()
                                                    + " è stata modificata fuori da EcoS. Aggiorna"
                                                    + " il lavoro prima di riprovare.");
                                catalog.remove(e.code());
                            }
                        }
                        file.replace(catalog);
                        for (var e : pending) {
                            boolean sending = e.state().equals("INVIA"),
                                    confirming = e.state().equals("RIMUOVI");
                            put(
                                    c,
                                    new Entry(
                                            e.code(),
                                            e.disc(),
                                            e.revision(),
                                            e.ciff(),
                                            e.marking(),
                                            sending
                                                    ? "PRESENTE"
                                                    : confirming ? "MARCATO" : "RITIRATO",
                                            sending ? now() : e.sent(),
                                            confirming ? now() : null,
                                            e.operator()));
                            event(c, e, sending ? "INVIO" : confirming ? "CONFERMA" : "RITIRO");
                        }
                        return sent;
                    } catch (IOException | java.nio.channels.OverlappingFileLockException e) {
                        throw new IllegalArgumentException(
                                "Invio Claricom non completato ("
                                        + settings.file()
                                        + "): "
                                        + e.getMessage()
                                        + " Le misure restano salvate in EcoS; puoi riprovare"
                                        + " l’invio.",
                                e);
                    }
                });
    }

    private void adopt(
            Connection c, Map<String, ClaricomWorkbook.Row> rows, Map<String, Entry> known)
            throws SQLException {
        for (var row : rows.values())
            if (!known.containsKey(row.code())) {
                var e =
                        new Entry(
                                row.code(),
                                null,
                                null,
                                row.ciff(),
                                row.marking(),
                                "PRESENTE",
                                now(),
                                null,
                                null);
                put(c, e);
                known.put(e.code(), e);
                event(c, e, "ADOZIONE");
            }
    }

    public CompletableFuture<List<CleanupWork>> previewCleanup() {
        return async(
                "Claricom elenco pulizia",
                null,
                () -> {
                    flushNow(); // Includes first-seen timestamps for pre-existing catalogue rows.
                    return db.withTransaction(
                            c -> {
                                TechnicalApprovals.lock(c);
                                return candidates(c);
                            });
                });
    }

    private List<CleanupWork> candidates(Connection c) throws SQLException {
        var all = entries(c);
        var byDisc = new HashMap<Long, Entry>();
        for (var e : all.values()) if (e.disc() != null) byDisc.put(e.disc(), e);
        var cutoff = now().minus(settings.retention());
        var result = new ArrayList<CleanupWork>();
        for (var job : new MeasurementJobsRepository(c).list(LocalDate.now(clock))) {
            if (!job.complete()) continue;
            var rows = new ArrayList<Entry>();
            for (var r : job.readings()) {
                var e = byDisc.get(r.discId());
                if (e != null
                        && e.state().equals("PRESENTE")
                        && Objects.equals(e.revision(), r.revision())
                        && e.sent().isBefore(cutoff)) rows.add(e);
            }
            if (rows.size() == job.readings().size())
                result.add(
                        new CleanupWork(
                                job.key(),
                                job.article() + " · Lotto " + job.lot() + " · " + job.production(),
                                rows));
        }
        var legacy = new LinkedHashMap<String, List<Entry>>();
        for (var e : all.values())
            if (e.disc() == null && e.state().equals("PRESENTE")) {
                int i = e.code().lastIndexOf('_');
                legacy.computeIfAbsent(
                                i < 0 ? e.code() : e.code().substring(0, i), k -> new ArrayList<>())
                        .add(e);
            }
        legacy.forEach(
                (name, rows) -> {
                    if (rows.stream().allMatch(e -> e.sent().isBefore(cutoff)))
                        result.add(new CleanupWork(null, "Preesistente · " + name, rows));
                });
        return List.copyOf(result);
    }

    /** The caller has explicitly confirmed physical marking for exactly this preview snapshot. */
    public CompletableFuture<Integer> clean(List<CleanupWork> selected, Operator operator) {
        var snapshot = List.copyOf(selected);
        return async(
                "Claricom pulisci database",
                "lavori="
                        + snapshot.stream()
                                .map(
                                        w ->
                                                w.key() == null
                                                        ? "righe importate=" + w.entries().size()
                                                        : w.key().toString())
                                .toList(),
                () -> {
                    if (snapshot.isEmpty()) return 0;
                    int count =
                            db.withTransaction(
                                    c -> {
                                        TechnicalApprovals.lock(c);
                                        var eligible = candidates(c);
                                        int n = 0;
                                        var seen = new HashSet<String>();
                                        for (var work : snapshot) {
                                            if (!eligible.contains(work))
                                                throw new IllegalArgumentException(
                                                        "I lavori Claricom sono cambiati. Riapri la"
                                                                + " pulizia e conferma l’elenco"
                                                                + " aggiornato.");
                                            for (var e : work.entries()) {
                                                if (!seen.add(e.code()))
                                                    throw new IllegalArgumentException(
                                                            "Lavoro duplicato nella pulizia.");
                                                put(
                                                        c,
                                                        new Entry(
                                                                e.code(),
                                                                e.disc(),
                                                                e.revision(),
                                                                e.ciff(),
                                                                e.marking(),
                                                                "RIMUOVI",
                                                                e.sent(),
                                                                null,
                                                                operator(operator)));
                                                n++;
                                            }
                                        }
                                        return n;
                                    });
                    flushNow();
                    return count;
                });
    }

    private static LinkedHashMap<String, Entry> entries(Connection c) throws SQLException {
        var result = new LinkedHashMap<String, Entry>();
        try (var q = c.createStatement();
                var r = q.executeQuery("SELECT * FROM TON.CLARICOM_RIGHE ORDER BY codice")) {
            while (r.next()) {
                var marked = r.getTimestamp("marcato_il");
                var e =
                        new Entry(
                                r.getString("codice"),
                                (Long) r.getObject("disco_id"),
                                (Integer) r.getObject("misura_revisione"),
                                r.getString("riferimento_ciff"),
                                r.getString("marcatura"),
                                r.getString("stato"),
                                r.getTimestamp("inviato_il").toLocalDateTime(),
                                marked == null ? null : marked.toLocalDateTime(),
                                r.getString("operatore"));
                result.put(e.code(), e);
            }
        }
        return result;
    }

    private static void put(Connection c, Entry e) throws SQLException {
        try (var q =
                c.prepareStatement(
                        "UPDATE TON.CLARICOM_RIGHE SET"
                            + " disco_id=?,misura_revisione=?,riferimento_ciff=?,marcatura=?,stato=?,inviato_il=?,marcato_il=?,operatore=?"
                            + " WHERE codice=?")) {
            bind(q, e);
            if (q.executeUpdate() != 0) return;
        }
        try (var q =
                c.prepareStatement(
                        "INSERT INTO"
                            + " TON.CLARICOM_RIGHE(disco_id,misura_revisione,riferimento_ciff,marcatura,stato,inviato_il,marcato_il,operatore,codice)"
                            + " VALUES (?,?,?,?,?,?,?,?,?)")) {
            bind(q, e);
            q.executeUpdate();
        }
    }

    private static void bind(PreparedStatement q, Entry e) throws SQLException {
        q.setObject(1, e.disc(), Types.BIGINT);
        q.setObject(2, e.revision(), Types.INTEGER);
        q.setString(3, e.ciff());
        q.setString(4, e.marking());
        q.setString(5, e.state());
        q.setTimestamp(6, Timestamp.valueOf(e.sent()));
        q.setTimestamp(7, e.marked() == null ? null : Timestamp.valueOf(e.marked()));
        q.setString(8, e.operator());
        q.setString(9, e.code());
    }

    private void event(Connection c, Entry e, String action) throws SQLException {
        try (var q =
                c.prepareStatement(
                        "INSERT INTO"
                            + " TON.CLARICOM_EVENTI(codice,disco_id,misura_revisione,azione,marcatura,registrato_il,operatore)"
                            + " VALUES (?,?,?,?,?,?,?)")) {
            q.setString(1, e.code());
            q.setObject(2, e.disc(), Types.BIGINT);
            q.setObject(3, e.revision(), Types.INTEGER);
            q.setString(4, action);
            q.setString(5, e.marking());
            q.setTimestamp(6, Timestamp.valueOf(now()));
            q.setString(7, e.operator());
            q.executeUpdate();
        }
    }
}
