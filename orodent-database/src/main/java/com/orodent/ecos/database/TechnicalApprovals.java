package com.orodent.ecos.database;

import static com.orodent.ecos.database.TechnicalEntity.*;

import com.google.gson.JsonObject;

import java.sql.*;
import java.util.*;

/** Approval transaction coordinator. Never commits or retries; callers own the transaction. */
public final class TechnicalApprovals {
    @FunctionalInterface
    public interface Validator {
        void validate(Connection connection, TechnicalEntity type, long id) throws SQLException;
    }

    public record Report(TechnicalHistory.Entry source, List<TechnicalHistory.Entry> revisions) {
        public Report {
            revisions =
                    revisions.stream()
                            .sorted(
                                    Comparator.comparing(
                                                    (TechnicalHistory.Entry e) -> e.type().name())
                                            .thenComparing(TechnicalHistory.Entry::family)
                                            .thenComparingLong(TechnicalHistory.Entry::entityId))
                            .toList();
        }
    }

    private final Connection c;
    private final TechnicalHistory history;

    private record Reference(String family, Integer version) {}

    private final Map<TechnicalEntity, Map<Reference, Long>> changes =
            new EnumMap<>(TechnicalEntity.class);
    private final Map<String, Reference> families = new HashMap<>();
    private final List<TechnicalHistory.Entry> generated = new ArrayList<>();
    private TechnicalHistory.Operation operation;

    public TechnicalApprovals(Connection c) {
        this.c = c;
        history = new TechnicalHistory(c);
    }

    public Report approve(TechnicalEntity type, long id) throws SQLException {
        return approve(type, id, TechnicalCompatibility::validate);
    }

    /** Acquire before family locks in every approval service, including concurrent roots. */
    public static void lock(Connection c) throws SQLException {
        if (c.getAutoCommit())
            throw new IllegalStateException("Le modifiche tecniche richiedono una transazione.");
        try (var q = c.createStatement()) {
            if (q.executeUpdate(
                            "UPDATE TON.SERIALIZZAZIONE_TECNICA SET contatore=contatore WHERE id=1")
                    != 1)
                throw new SQLException("Controllo delle modifiche tecniche non disponibile.");
        }
    }

    /** Shared aggregate reads precede family locks, following the writers' lock order. */
    public static void readLock(Connection c) throws SQLException {
        if (c.getAutoCommit()
                || c.getTransactionIsolation() != Connection.TRANSACTION_REPEATABLE_READ)
            throw new IllegalStateException(
                    "La lettura tecnica richiede una transazione coerente.");
        try (var q = c.createStatement();
                var r =
                        q.executeQuery(
                                "SELECT contatore FROM TON.SERIALIZZAZIONE_TECNICA WHERE id=1")) {
            if (!r.next())
                throw new SQLException("Controllo delle modifiche tecniche non disponibile.");
        }
    }

    public Report approve(TechnicalEntity type, long id, Validator validator) throws SQLException {
        lock(c);
        JsonObject source = history.row(type, id);
        if (!"APPROVATA".equals(source.get("STATO").getAsString()))
            throw new IllegalArgumentException("Approva la versione prima di propagarla.");
        var existing = history.find(type, id);
        if (existing != null && "APPROVATA".equals(existing.state())) return report(type, id);
        validator.validate(c, type, id);
        operation = history.begin(type, id);
        var root = history.record(type, id, operation, false);
        history.activate(root);
        try (var q =
                c.prepareStatement(
                        "UPDATE TON.STORICO_TECNICO SET approvazione_operazione_id=? WHERE tipo=?"
                                + " AND entita_id=?")) {
            q.setString(1, operation.id());
            q.setString(2, type.name());
            q.setLong(3, id);
            q.executeUpdate();
        }
        changed(root, true);
        // Static dependency order also coalesces diamonds: rule -> marking + product -> article.
        for (var target : List.of(COMPOSITION, DISK_MODEL, MARKING, PRODUCT)) {
            if (target == type) continue;
            for (long previous : currentIds(target)) {
                var replacement = new LinkedHashMap<String, Object>();
                var row = history.row(target, previous);
                if (!affected(target, previous, row, replacement)) continue;
                requireNoDraft(target, row);
                requireCurrentRevision(target, row);
                baseline(target, previous);
                int revision = row.get("NUMERO_REVISIONE").getAsInt() + 1;
                long next =
                        TechnicalSnapshots.copy(
                                c,
                                target,
                                previous,
                                (table, column, value) -> {
                                    if (table.equals(target.table)) {
                                        if (column.equals("NUMERO_REVISIONE")) return revision;
                                        if (column.equals("VERSIONE_MODIFICA")) return 1;
                                        if (Set.of("CREATO_IL", "AGGIORNATO_IL", "APPROVATO_IL")
                                                .contains(column))
                                            return Timestamp.valueOf(operation.created());
                                        if (replacement.containsKey(column))
                                            return replacement.get(column);
                                    }
                                    if (target == COMPOSITION
                                            && column.equals("POLVERE_REVISIONE_ID"))
                                        return replace(POWDER, value);
                                    if (target == DISK_MODEL
                                            && table.startsWith("MODELLO_")
                                            && value != null) {
                                        Object mould = column.equals("STAMPO_ID") ? value : null;
                                        if (mould != null) return value;
                                    }
                                    return value;
                                });
                if (target == DISK_MODEL) replaceMouldDiameters(next);
                validator.validate(c, target, next);
                var entry = history.record(target, next, operation, true);
                history.activate(entry);
                changed(entry, false);
                generated.add(entry);
                if (target == PRODUCT) activateProduct(Long.parseLong(entry.family()), next);
            }
        }
        // A direct product approval activates the source as well as inherited approvals.
        if (type == PRODUCT) activateProduct(Long.parseLong(root.family()), id);
        for (var item : changes.getOrDefault(PRODUCT, Map.of()).entrySet())
            reviseArticles(Long.parseLong(item.getKey().family()), item.getValue());
        return new Report(root, generated);
    }

    public Report report(TechnicalEntity type, long id) throws SQLException {
        var root = history.find(type, id);
        if (root == null) throw new IllegalArgumentException("Approvazione non disponibile.");
        try (var q =
                c.prepareStatement(
                        "SELECT approvazione_operazione_id FROM TON.STORICO_TECNICO WHERE tipo=?"
                                + " AND entita_id=?")) {
            q.setString(1, type.name());
            q.setLong(2, id);
            try (var r = q.executeQuery()) {
                r.next();
                String op = r.getString(1);
                return new Report(
                        root,
                        op == null
                                ? List.of()
                                : history.changes(op).stream()
                                        .filter(e -> e.type() != type || e.entityId() != id)
                                        .toList());
            }
        }
    }

    private void changed(TechnicalHistory.Entry entry, boolean direct) {
        changes.computeIfAbsent(entry.type(), t -> new LinkedHashMap<>())
                .put(
                        new Reference(entry.family(), direct ? null : entry.version()),
                        entry.entityId());
    }

    private List<Long> currentIds(TechnicalEntity type) throws SQLException {
        String sql;
        if (type == PRODUCT)
            sql =
                    "SELECT c.configurazione_id FROM TON.CONFIGURAZIONI_PRODOTTO c JOIN"
                        + " TON.PRODOTTI p ON p.configurazione_predefinita_id=c.configurazione_id"
                        + " WHERE c.stato='APPROVATA' ORDER BY c.prodotto_id";
        else {
            String reference =
                    switch (type) {
                        case COMPOSITION -> "composizione_id";
                        case DISK_MODEL -> "modello_id";
                        case MARKING -> "marcatura_versione_id";
                        default -> throw new IllegalArgumentException("Dipendenza non prevista.");
                    };
            sql =
                    "SELECT a."
                            + type.key
                            + " FROM TON."
                            + type.table
                            + " a WHERE a.stato='APPROVATA' AND (NOT EXISTS(SELECT 1 FROM TON."
                            + type.table
                            + " b WHERE b."
                            + type.familyColumn
                            + "=a."
                            + type.familyColumn
                            + " AND b.stato='APPROVATA' AND (b.numero_versione>a.numero_versione OR"
                            + " (b.numero_versione=a.numero_versione AND"
                            + " b.numero_revisione>a.numero_revisione))) OR EXISTS(SELECT 1 FROM"
                            + " TON.CONFIGURAZIONI_PRODOTTO cfg JOIN TON.PRODOTTI p ON"
                            + " p.configurazione_predefinita_id=cfg.configurazione_id WHERE"
                            + " cfg.stato='APPROVATA' AND cfg."
                            + reference
                            + "=a."
                            + type.key
                            + ")) ORDER BY a."
                            + type.familyColumn
                            + ",a.numero_versione,a.numero_revisione";
        }
        var ids = new ArrayList<Long>();
        try (var q = c.createStatement();
                var r = q.executeQuery(sql)) {
            while (r.next()) ids.add(r.getLong(1));
        }
        return ids;
    }

    private boolean affected(
            TechnicalEntity type, long id, JsonObject row, Map<String, Object> replacements)
            throws SQLException {
        if (type == COMPOSITION) {
            if (!changes.containsKey(POWDER)) return false;
            try (var q =
                    c.prepareStatement(
                            "SELECT polvere_revisione_id FROM TON.COMPOSIZIONE_INGREDIENTI WHERE"
                                    + " composizione_id=?")) {
                q.setLong(1, id);
                try (var r = q.executeQuery()) {
                    while (r.next()) {
                        Object old = r.getLong(1);
                        if (!Objects.equals(old, replace(POWDER, old))) return true;
                    }
                }
            }
            return false;
        }
        if (type == DISK_MODEL) {
            if (!changes.containsKey(MOULD)) return false;
            for (String table :
                    List.of(
                            "MODELLO_DIAMETRI",
                            "MODELLO_DIAM_STAMPI",
                            "MODELLO_STAMPO_RIF",
                            "MODELLO_STAMPI_AMMESSI"))
                try (var q =
                        c.prepareStatement(
                                "SELECT stampo_id FROM TON." + table + " WHERE modello_id=?")) {
                    q.setLong(1, id);
                    try (var r = q.executeQuery()) {
                        while (r.next())
                            if (changes.get(MOULD)
                                    .containsKey(new Reference(Long.toString(r.getLong(1)), null)))
                                return true;
                    }
                }
            return false;
        }
        if (type == MARKING) putReplacement(row, replacements, "CALCOLO_VERSIONE_ID", CALCULATION);
        if (type == PRODUCT) {
            putReplacement(row, replacements, "COMPOSIZIONE_ID", COMPOSITION);
            putReplacement(row, replacements, "MODELLO_ID", DISK_MODEL);
            putReplacement(row, replacements, "CALCOLO_VERSIONE_ID", CALCULATION);
            putReplacement(row, replacements, "MARCATURA_VERSIONE_ID", MARKING);
            putReplacement(row, replacements, "ETICHETTA_MODELLO_ID", DOCUMENT);
            // A marking's calculation is part of the approved change and must stay coherent.
            if (replacements.containsKey("MARCATURA_VERSIONE_ID")) {
                var marking =
                        history.row(MARKING, (Long) replacements.get("MARCATURA_VERSIONE_ID"));
                if (!marking.get("CALCOLO_VERSIONE_ID").isJsonNull())
                    replacements.put(
                            "CALCOLO_VERSIONE_ID", marking.get("CALCOLO_VERSIONE_ID").getAsLong());
            }
            if (replacements.containsKey("CALCOLO_VERSIONE_ID"))
                replacements.put(
                        "VERSIONE_CALCOLO",
                        history.row(CALCULATION, (Long) replacements.get("CALCOLO_VERSIONE_ID"))
                                .get("CODICE")
                                .getAsString());
        }
        return !replacements.isEmpty();
    }

    private void putReplacement(
            JsonObject row, Map<String, Object> target, String column, TechnicalEntity type)
            throws SQLException {
        if (!row.has(column) || row.get(column).isJsonNull()) return;
        Long old = row.get(column).getAsLong();
        Object next = replace(type, old);
        if (!Objects.equals(old, next)) target.put(column, next);
    }

    private Object replace(TechnicalEntity type, Object old) throws SQLException {
        if (old == null || !changes.containsKey(type)) return old;
        long id = ((Number) old).longValue();
        String key = type.name() + ":" + id;
        Reference reference = families.get(key);
        if (reference == null) {
            var row = history.row(type, id);
            reference =
                    new Reference(
                            row.get(type.familyColumn.toUpperCase(Locale.ROOT)).getAsString(),
                            row.get("NUMERO_VERSIONE").getAsInt());
            families.put(key, reference);
        }
        var versions = changes.get(type);
        Long direct = versions.get(new Reference(reference.family(), null));
        return direct != null ? direct : versions.getOrDefault(reference, id);
    }

    private void requireCurrentRevision(TechnicalEntity type, JsonObject row) throws SQLException {
        try (var q =
                c.prepareStatement(
                        "SELECT MAX(numero_revisione) FROM TON."
                                + type.table
                                + " WHERE "
                                + type.familyColumn
                                + "=? AND numero_versione=? AND stato='APPROVATA'")) {
            q.setString(1, row.get(type.familyColumn.toUpperCase(Locale.ROOT)).getAsString());
            q.setInt(2, row.get("NUMERO_VERSIONE").getAsInt());
            try (var r = q.executeQuery()) {
                r.next();
                if (r.getInt(1) != row.get("NUMERO_REVISIONE").getAsInt())
                    throw new IllegalStateException(
                            "Aggiornamento non applicato: "
                                    + type.label
                                    + " ha un utilizzo corrente che punta ad una revisione"
                                    + " superata. Aggiorna il riferimento prima di approvare.");
            }
        }
    }

    /** A new approval may select an older version, using that version's current revision. */
    public static void requireCurrentReference(Connection c, TechnicalEntity type, long id)
            throws SQLException {
        if (!Set.of(COMPOSITION, DISK_MODEL, MARKING).contains(type))
            throw new IllegalArgumentException("Riferimento senza revisioni ereditate.");
        new TechnicalApprovals(c)
                .requireCurrentRevision(type, new TechnicalHistory(c).row(type, id));
    }

    private void requireNoDraft(TechnicalEntity type, JsonObject row) throws SQLException {
        try (var q =
                c.prepareStatement(
                        "SELECT 1 FROM TON."
                                + type.table
                                + " WHERE "
                                + type.familyColumn
                                + "=? AND stato='BOZZA'"
                                + (type == MARKING
                                        ? " AND NOT EXISTS(SELECT 1 FROM TON.MARCATURA_VERSIONI"
                                              + " newer WHERE"
                                              + " newer.modello_id=TON.MARCATURA_VERSIONI.modello_id"
                                              + " AND (newer.numero_versione>TON.MARCATURA_VERSIONI.numero_versione"
                                              + " OR (newer.numero_versione=TON.MARCATURA_VERSIONI.numero_versione"
                                              + " AND newer.numero_revisione>TON.MARCATURA_VERSIONI.numero_revisione)))"
                                        : "")
                                + " FETCH FIRST ROW ONLY")) {
            q.setString(1, row.get(type.familyColumn.toUpperCase(Locale.ROOT)).getAsString());
            try (var r = q.executeQuery()) {
                if (r.next())
                    throw new IllegalStateException(
                            "Aggiornamento non applicato: "
                                    + type.label
                                    + " "
                                    + row.get(type.familyColumn.toUpperCase(Locale.ROOT))
                                            .getAsString()
                                    + " ha una bozza da completare. Nessuna revisione è stata"
                                    + " applicata.");
            }
        }
    }

    private void baseline(TechnicalEntity type, long id) throws SQLException {
        if (history.find(type, id) == null) history.record(type, id, history.legacy(), false);
    }

    private void replaceMouldDiameters(long model) throws SQLException {
        for (var entry : changes.getOrDefault(MOULD, Map.of()).entrySet()) {
            var state = history.row(MOULD, entry.getValue());
            long mould = Long.parseLong(entry.getKey().family());
            for (String table :
                    List.of(
                            "MODELLO_DIAMETRI",
                            "MODELLO_DIAM_STAMPI",
                            "MODELLO_STAMPO_RIF",
                            "MODELLO_STAMPI_AMMESSI"))
                try (var q =
                        c.prepareStatement(
                                "UPDATE TON."
                                        + table
                                        + " SET diametro_mm=?,stampo_versione_id=?,stampo_revisione=(SELECT"
                                        + " versione_modifica FROM TON.STAMPI WHERE stampo_id=?)"
                                        + " WHERE modello_id=? AND stampo_id=?")) {
                    q.setBigDecimal(1, state.get("DIAMETRO_MM").getAsBigDecimal());
                    q.setLong(2, entry.getValue());
                    q.setLong(3, mould);
                    q.setLong(4, model);
                    q.setLong(5, mould);
                    q.executeUpdate();
                }
        }
        // The legacy header mirrors the first configured reference, as in the typed model writer.
        try (var q =
                c.prepareStatement(
                        "SELECT diametro_mm FROM TON.MODELLO_DIAMETRI WHERE modello_id=? ORDER BY"
                                + " diametro_articolo_mm FETCH FIRST ROW ONLY")) {
            q.setLong(1, model);
            try (var r = q.executeQuery()) {
                if (r.next())
                    try (var update =
                            c.prepareStatement(
                                    "UPDATE TON.MODELLI_DISCO SET diametro_pressatura_mm=? WHERE"
                                            + " modello_id=?")) {
                        update.setBigDecimal(1, r.getBigDecimal(1));
                        update.setLong(2, model);
                        update.executeUpdate();
                    }
            }
        }
    }

    private void activateProduct(long product, long configuration) throws SQLException {
        try (var q =
                c.prepareStatement(
                        "SELECT configurazione_predefinita_id,specifiche_da_verificare FROM"
                                + " TON.PRODOTTI WHERE prodotto_id=?")) {
            q.setLong(1, product);
            try (var r = q.executeQuery()) {
                if (!r.next()) throw new IllegalArgumentException("Prodotto non disponibile.");
                if (Objects.equals(r.getObject(1), configuration) && !r.getBoolean(2)) return;
            }
        }
        try (var q =
                c.prepareStatement(
                        "UPDATE TON.PRODOTTI SET"
                            + " configurazione_predefinita_id=?,specifiche_da_verificare=FALSE,versione_modifica=versione_modifica+1,aggiornato_il=CURRENT_TIMESTAMP"
                            + " WHERE prodotto_id=?")) {
            q.setLong(1, configuration);
            q.setLong(2, product);
            q.executeUpdate();
        }
        try (var q =
                c.prepareStatement(
                        "INSERT INTO"
                            + " TON.PRODOTTI_REVISIONI(prodotto_id,numero_revisione,codice,descrizione,linea_id,linea_codice,colore_commerciale,note,attivo,configurazione_predefinita_id,specifiche_da_verificare,origine)"
                            + " SELECT"
                            + " p.prodotto_id,p.versione_modifica,p.codice,p.descrizione,p.linea_id,l.codice,p.colore_commerciale,p.note,p.attivo,p.configurazione_predefinita_id,p.specifiche_da_verificare,'MODIFICA'"
                            + " FROM TON.PRODOTTI p LEFT JOIN TON.LINEE l ON l.linea_id=p.linea_id"
                            + " WHERE p.prodotto_id=?")) {
            q.setLong(1, product);
            q.executeUpdate();
        }
    }

    private void reviseArticles(long product, long configuration) throws SQLException {
        var articles = new ArrayList<Long>();
        try (var q =
                c.prepareStatement(
                        "SELECT articolo_id FROM TON.ARTICOLI WHERE prodotto_id=? ORDER BY"
                                + " articolo_id")) {
            q.setLong(1, product);
            try (var r = q.executeQuery()) {
                while (r.next()) articles.add(r.getLong(1));
            }
        }
        for (long article : articles) {
            try (var q =
                    c.prepareStatement(
                            "UPDATE TON.ARTICOLI SET"
                                + " versione_modifica=versione_modifica+1,aggiornato_il=CURRENT_TIMESTAMP"
                                + " WHERE articolo_id=?")) {
                q.setLong(1, article);
                q.executeUpdate();
            }
            try (var q =
                    c.prepareStatement(
                            "INSERT INTO"
                                + " TON.ARTICOLI_REVISIONI(articolo_id,numero_revisione,codice,descrizione,prodotto_id,prodotto_codice,linea_id,linea_codice,colore_commerciale,diametro_mm,altezza_mm,configurazione_predefinita_id,note,attivo,gtin,origine)"
                                + " SELECT"
                                + " a.articolo_id,a.versione_modifica,a.codice,a.descrizione,a.prodotto_id,p.codice,p.linea_id,l.codice,p.colore_commerciale,a.diametro_mm,a.altezza_mm,a.configurazione_predefinita_id,a.note,a.attivo,a.gtin,'MODIFICA'"
                                + " FROM TON.ARTICOLI a JOIN TON.PRODOTTI p ON"
                                + " p.prodotto_id=a.prodotto_id LEFT JOIN TON.LINEE l ON"
                                + " l.linea_id=p.linea_id WHERE a.articolo_id=?")) {
                q.setLong(1, article);
                q.executeUpdate();
            }
            long state;
            try (var q =
                    c.prepareStatement(
                            "INSERT INTO"
                                + " TON.ARTICOLO_STATI(articolo_id,numero_revisione,specifica_prodotto_id,creato_il)"
                                + " SELECT articolo_id,versione_modifica,?,? FROM TON.ARTICOLI"
                                + " WHERE articolo_id=?")) {
                q.setLong(1, configuration);
                q.setTimestamp(2, Timestamp.valueOf(operation.created()));
                q.setLong(3, article);
                q.executeUpdate();
            }
            try (var q =
                    c.prepareStatement(
                            "SELECT s.articolo_stato_id FROM TON.ARTICOLO_STATI s JOIN TON.ARTICOLI"
                                    + " a ON a.articolo_id=s.articolo_id AND"
                                    + " a.versione_modifica=s.numero_revisione WHERE"
                                    + " a.articolo_id=?")) {
                q.setLong(1, article);
                try (var r = q.executeQuery()) {
                    if (!r.next()) throw new SQLException("Stato articolo non registrato.");
                    state = r.getLong(1);
                }
            }
            var entry = history.record(ARTICLE, state, operation, true);
            history.activate(entry);
            generated.add(entry);
        }
    }
}
