package com.orodent.ecos.database;

import com.google.gson.*;

import java.sql.*;
import java.util.*;

/** Replaces the current configuration of an article/lot. No correction history is created. */
public final class LotConfiguration {
    private LotConfiguration() {}

    public record Choice(long id, String label, List<String> warnings, String details) {
        public Choice(long id, String label, List<String> warnings) {
            this(id, label, warnings, "");
        }

        public Choice {
            warnings = List.copyOf(warnings);
        }

        @Override
        public String toString() {
            return label;
        }
    }

    public record Selection(
            long scopeId,
            String article,
            String lot,
            String saved,
            List<Long> discs,
            List<Choice> specifications,
            List<Choice> programs) {
        public Selection {
            discs = List.copyOf(discs);
            specifications = List.copyOf(specifications);
            programs = List.copyOf(programs);
        }
    }

    public record Result(int discs, int recalculated, int claricomPending) {}

    public static Selection options(Connection c, long scope) throws SQLException {
        String article, lot, saved;
        try (var q =
                c.prepareStatement(
                        "SELECT articolo_codice,lotto_codice,dati_comuni FROM TON.LOTTO_ARTICOLI"
                                + " WHERE lotto_articolo_id=?")) {
            q.setLong(1, scope);
            try (var r = q.executeQuery()) {
                if (!r.next()) throw invalid("Lotto non disponibile.");
                article = r.getString(1);
                lot = r.getString(2);
                saved = r.getString(3);
            }
        }
        var profiles = profiles(JsonParser.parseString(saved).getAsJsonObject());
        var sources = new ArrayList<Long>();
        Long product = null;
        for (var profile : profiles) {
            var identity = object(profile.get("identita"));
            Long spec = id(identity, "specifica_prodotto_id");
            if (spec == null)
                throw invalid(
                        "La specifica storica non è registrata: impossibile sostituirla mantenendo"
                                + " fissi i dati del prodotto.");
            if (!sources.contains(spec)) sources.add(spec);
        }
        var locked = new ArrayList<ProductVersions.Version>();
        var notes = new ArrayList<String>();
        for (long source : sources) {
            var version = ProductVersions.load(c, source);
            if (product != null && product != version.productId())
                throw invalid("Il lotto comprende prodotti diversi.");
            product = version.productId();
            locked.add(version);
            notes.add(note(c, source));
        }
        if (product == null) throw invalid("Nessuna configurazione registrata.");
        var specifications = new ArrayList<Choice>();
        try (var q =
                c.prepareStatement(
                        "SELECT configurazione_id FROM TON.CONFIGURAZIONI_PRODOTTO WHERE"
                                + " prodotto_id=? AND stato='APPROVATA' ORDER BY numero_versione"
                                + " DESC,numero_revisione DESC")) {
            q.setLong(1, product);
            var candidates = new ArrayList<Long>();
            try (var r = q.executeQuery()) {
                while (r.next()) candidates.add(r.getLong(1));
            }
            for (long candidate : candidates) {
                var version = ProductVersions.load(c, candidate);
                if (version.metadata() == null
                        || locked.stream()
                                .anyMatch(v -> !sameMetadata(v.metadata(), version.metadata())))
                    continue;
                String candidateNote = note(c, candidate);
                if (notes.stream().anyMatch(n -> !n.equals(candidateNote))) continue;
                if (!compatible(c, candidate, scope)) continue;
                var warnings = new ArrayList<String>();
                for (long source : sources) {
                    if (!Objects.equals(
                                    reference(c, source, "composizione_id"),
                                    reference(c, candidate, "composizione_id"))
                            && !origin(
                                    c,
                                    TechnicalEntity.COMPOSITION,
                                    reference(c, candidate, "composizione_id"),
                                    TechnicalEntity.POWDER))
                        add(warnings, "Composizione modificata");
                    if (!Objects.equals(
                                    reference(c, source, "modello_id"),
                                    reference(c, candidate, "modello_id"))
                            && !origin(
                                    c,
                                    TechnicalEntity.DISK_MODEL,
                                    reference(c, candidate, "modello_id"),
                                    TechnicalEntity.MOULD))
                        add(warnings, "Modello disco modificato");
                }
                specifications.add(
                        new Choice(
                                candidate,
                                "v" + version.number() + " · r" + version.revision(),
                                warnings,
                                describe(c, candidate)));
            }
        }
        var currentPrograms = new HashSet<Long>();
        for (var p : profiles) {
            var value = id(object(p.get("identita")), "programma_id");
            if (value != null) currentPrograms.add(value);
        }
        var programs = new ArrayList<Choice>();
        try (var q = c.createStatement();
                var r =
                        q.executeQuery(
                                "SELECT programma_id,codice,nome,numero_versione,numero_revisione"
                                    + " FROM TON.PROGRAMMI_COTTURA WHERE stato='APPROVATA' ORDER BY"
                                    + " codice,numero_versione DESC,numero_revisione DESC")) {
            while (r.next())
                programs.add(
                        new Choice(
                                r.getLong(1),
                                r.getString(2)
                                        + " · "
                                        + r.getString(3)
                                        + " · v"
                                        + r.getInt(4)
                                        + " · r"
                                        + r.getInt(5),
                                currentPrograms.size() == 1
                                                && currentPrograms.contains(r.getLong(1))
                                        ? List.of()
                                        : List.of("Programma di sinterizzazione modificato")));
        }
        return new Selection(
                scope, article, lot, saved, discIds(c, scope), specifications, programs);
    }

    public static Result apply(Connection c, Selection expected, Long specification, Long program)
            throws SQLException {
        TechnicalApprovals.lock(c);
        Selection actual = options(c, expected.scopeId());
        if (!actual.saved().equals(expected.saved()) || !actual.discs().equals(expected.discs()))
            throw invalid("Il lotto è cambiato. Riapri la selezione della configurazione.");
        if (specification == null && program == null)
            throw invalid("Seleziona almeno una modifica.");
        if (specification != null
                && actual.specifications().stream().noneMatch(v -> v.id() == specification))
            throw invalid(
                    "La specifica non è approvata, compatibile o modifica anagrafica e note"
                            + " bloccate.");
        if (program != null && actual.programs().stream().noneMatch(v -> v.id() == program))
            throw invalid("Il programma non è più approvato.");
        var current = JsonParser.parseString(actual.saved()).getAsJsonObject();
        boolean changed = false, recalculate = false;
        for (var profile : profiles(current)) {
            var identity = object(profile.get("identita"));
            Long before = id(identity, "specifica_prodotto_id");
            if (specification != null && !specification.equals(before)) {
                recalculate |=
                        !Objects.equals(
                                        reference(c, before, "calcolo_versione_id"),
                                        reference(c, specification, "calcolo_versione_id"))
                                || !Objects.equals(
                                        reference(c, before, "marcatura_versione_id"),
                                        reference(c, specification, "marcatura_versione_id"));
                identity.addProperty("specifica_prodotto_id", specification);
                changed = true;
            }
            if (program != null && !program.equals(id(identity, "programma_id"))) {
                identity.addProperty("programma_id", program);
                changed = true;
            }
            // Old expanded payloads must not keep the previous technical snapshots.
            profile.remove("caratteristiche");
        }
        if (!changed) throw invalid("La configurazione selezionata è già associata al lotto.");
        if (specification != null)
            try (var q =
                    c.prepareStatement(
                            "UPDATE TON.DISCHI_PRODOTTI SET specifica_prodotto_id=? WHERE disco_id"
                                    + " IN (SELECT disco_id FROM TON.ARTICOLO_LOTTO_DISCHI WHERE"
                                    + " lotto_articolo_id=?)")) {
                q.setLong(1, specification);
                q.setLong(2, actual.scopeId());
                q.executeUpdate();
            }
        var unique = new ArrayList<JsonObject>();
        for (var profile : profiles(current))
            if (unique.stream().noneMatch(p -> p.get("identita").equals(profile.get("identita"))))
                unique.add(profile);
        JsonObject normalized;
        if (unique.size() == 1) normalized = unique.getFirst();
        else {
            normalized = new JsonObject();
            var variants = new JsonArray();
            unique.forEach(variants::add);
            normalized.add("varianti", variants);
        }
        try (var q =
                c.prepareStatement(
                        "UPDATE TON.LOTTO_ARTICOLI SET dati_comuni=?,omogeneo=? WHERE"
                                + " lotto_articolo_id=?")) {
            q.setString(1, normalized.toString());
            q.setBoolean(2, unique.size() == 1);
            q.setLong(3, actual.scopeId());
            q.executeUpdate();
        }
        int recalculated = 0;
        if (recalculate) recalculated = recalculate(c, actual, specification);
        int pending = refreshClaricom(c, actual, recalculate);
        return new Result(actual.discs().size(), recalculated, pending);
    }

    /**
     * Effective program is scoped to the article/lot; other articles in a shared cycle stay fixed.
     */
    public static long program(String saved, long cycle, long fallback) {
        var ids = new HashSet<Long>();
        for (var p : profiles(JsonParser.parseString(saved).getAsJsonObject())) {
            var identity = object(p.get("identita"));
            var recordedCycle = id(identity, "ciclo_id");
            if (recordedCycle != null && recordedCycle != cycle) continue;
            var program = id(identity, "programma_id");
            if (program != null) ids.add(program);
        }
        return ids.size() == 1 ? ids.iterator().next() : fallback;
    }

    private record Reading(
            long disc, int revision, String micrometer, String scale, String mapping) {}

    private static int recalculate(Connection c, Selection scope, long specification)
            throws SQLException {
        var readings = new ArrayList<Reading>();
        try (var q =
                c.prepareStatement(
                        "SELECT m.disco_id,m.numero_revisione,m.micrometro,m.bilancia,e.mappatura"
                            + " FROM TON.DISCO_MISURE_REVISIONI m LEFT JOIN TON.DISCO_ELABORAZIONI"
                            + " e ON e.disco_id=m.disco_id AND"
                            + " e.misura_revisione=m.numero_revisione WHERE m.disco_id IN (SELECT"
                            + " disco_id FROM TON.ARTICOLO_LOTTO_DISCHI WHERE lotto_articolo_id=?)"
                            + " ORDER BY m.disco_id,m.numero_revisione")) {
            q.setLong(1, scope.scopeId());
            try (var r = q.executeQuery()) {
                while (r.next())
                    readings.add(
                            new Reading(
                                    r.getLong(1),
                                    r.getInt(2),
                                    r.getString(3),
                                    r.getString(4),
                                    r.getString(5)));
            }
        }
        Long rule = reference(c, specification, "calcolo_versione_id");
        for (var reading : readings) {
            DiscMeasurements.Mapping mapping;
            if (reading.mapping() == null) {
                if (!reading.micrometer().isBlank() && !reading.scale().isBlank())
                    throw invalid(
                            "Disco "
                                    + reading.disc()
                                    + ": manca la corrispondenza storica delle colonne degli"
                                    + " strumenti. Salva le misure con la mappatura corretta prima"
                                    + " di ricalcolare.");
                mapping = DiscMeasurements.Mapping.standard();
            } else {
                var m = JsonParser.parseString(reading.mapping()).getAsJsonObject();
                mapping =
                        new DiscMeasurements.Mapping(
                                m.get("D").getAsInt(),
                                m.has("Dmax") && !m.get("Dmax").isJsonNull()
                                        ? m.get("Dmax").getAsInt()
                                        : null,
                                m.get("Hmedia").getAsInt());
            }
            try (var q =
                    c.prepareStatement(
                            "DELETE FROM TON.DISCO_ELABORAZIONI WHERE disco_id=? AND"
                                    + " misura_revisione=?")) {
                q.setLong(1, reading.disc());
                q.setInt(2, reading.revision());
                q.executeUpdate();
            }
            try (var q =
                    c.prepareStatement(
                            "UPDATE TON.DISCO_MISURE_REVISIONI SET calcolo_versione_id=? WHERE"
                                    + " disco_id=? AND numero_revisione=?")) {
                q.setObject(1, rule, Types.BIGINT);
                q.setLong(2, reading.disc());
                q.setInt(3, reading.revision());
                q.executeUpdate();
            }
            DiscElaborations.append(
                    c,
                    reading.disc(),
                    reading.revision(),
                    reading.micrometer(),
                    reading.scale(),
                    rule,
                    mapping);
            try (var q =
                    c.prepareStatement(
                            "SELECT stato,errore FROM TON.DISCO_ELABORAZIONI WHERE disco_id=? AND"
                                    + " misura_revisione=?")) {
                q.setLong(1, reading.disc());
                q.setInt(2, reading.revision());
                try (var r = q.executeQuery()) {
                    r.next();
                    if ("ERRORE".equals(r.getString(1)))
                        throw invalid("Disco " + reading.disc() + ": " + r.getString(2));
                }
            }
        }
        return (int) readings.stream().map(Reading::disc).distinct().count();
    }

    private static int refreshClaricom(Connection c, Selection scope, boolean recalculated)
            throws SQLException {
        if (!recalculated) return 0;
        int withdrawn;
        try (var q =
                c.prepareStatement(
                        "UPDATE TON.CLARICOM_RIGHE SET stato='RITIRA' WHERE stato IN"
                            + " ('PRESENTE','INVIA') AND disco_id IN (SELECT disco_id FROM"
                            + " TON.ARTICOLO_LOTTO_DISCHI WHERE lotto_articolo_id=?) AND NOT EXISTS"
                            + " (SELECT 1 FROM TON.DISCO_ELABORAZIONI e WHERE"
                            + " e.disco_id=TON.CLARICOM_RIGHE.disco_id AND"
                            + " e.misura_revisione=TON.CLARICOM_RIGHE.misura_revisione AND"
                            + " e.marcatura IS NOT NULL AND LENGTH(e.marcatura)>0)")) {
            q.setLong(1, scope.scopeId());
            withdrawn = q.executeUpdate();
        }
        // Existing active exports are queued for synchronization; completed/removed work is not
        // revived.
        try (var q =
                c.prepareStatement(
                        "UPDATE TON.CLARICOM_RIGHE SET marcatura=(SELECT e.marcatura FROM"
                            + " TON.DISCO_ELABORAZIONI e WHERE"
                            + " e.disco_id=TON.CLARICOM_RIGHE.disco_id AND"
                            + " e.misura_revisione=TON.CLARICOM_RIGHE.misura_revisione),stato='INVIA'"
                            + " WHERE stato IN ('PRESENTE','INVIA') AND disco_id IN (SELECT"
                            + " disco_id FROM TON.ARTICOLO_LOTTO_DISCHI WHERE lotto_articolo_id=?)"
                            + " AND EXISTS (SELECT 1 FROM TON.DISCO_ELABORAZIONI e WHERE"
                            + " e.disco_id=TON.CLARICOM_RIGHE.disco_id AND"
                            + " e.misura_revisione=TON.CLARICOM_RIGHE.misura_revisione AND"
                            + " e.marcatura IS NOT NULL AND LENGTH(e.marcatura)>0)")) {
            q.setLong(1, scope.scopeId());
            return withdrawn + q.executeUpdate();
        }
    }

    private static List<Long> discIds(Connection c, long scope) throws SQLException {
        var result = new ArrayList<Long>();
        try (var q =
                c.prepareStatement(
                        "SELECT disco_id FROM TON.ARTICOLO_LOTTO_DISCHI WHERE lotto_articolo_id=?"
                                + " ORDER BY disco_id")) {
            q.setLong(1, scope);
            try (var r = q.executeQuery()) {
                while (r.next()) result.add(r.getLong(1));
            }
        }
        return result;
    }

    private static boolean sameMetadata(ProductVersions.Metadata a, ProductVersions.Metadata b) {
        return a != null
                && b != null
                && Objects.equals(a.code(), b.code())
                && Objects.equals(a.description(), b.description())
                && Objects.equals(a.lineId(), b.lineId())
                && Objects.equals(a.color(), b.color())
                && norm(a.notes()).equals(norm(b.notes()))
                && a.active() == b.active();
    }

    private static boolean compatible(Connection c, long specification, long scope)
            throws SQLException {
        // A stored approved specification may legitimately contain subsequently retired parts.
        // Validate the selected physical scope, without applying today's catalogue availability.
        try (var q =
                c.prepareStatement(
                        "SELECT p.prodotto_id,c.prodotto_id,(SELECT COUNT(*) FROM"
                                + " TON.COMPOSIZIONE_STRATI s WHERE"
                                + " s.composizione_id=p.composizione_id),(SELECT COUNT(*) FROM"
                                + " TON.MODELLO_STRATI s WHERE"
                                + " s.modello_id=p.modello_id),c.stato,m.stato FROM"
                                + " TON.CONFIGURAZIONI_PRODOTTO p JOIN TON.COMPOSIZIONI c ON"
                                + " c.composizione_id=p.composizione_id JOIN TON.MODELLI_DISCO m ON"
                                + " m.modello_id=p.modello_id WHERE p.configurazione_id=?")) {
            q.setLong(1, specification);
            try (var r = q.executeQuery()) {
                if (!r.next()
                        || r.getLong(1) != r.getLong(2)
                        || r.getInt(3) == 0
                        || r.getInt(3) != r.getInt(4)
                        || "BOZZA".equals(r.getString(5))
                        || "BOZZA".equals(r.getString(6))) return false;
                long product = r.getLong(1);
                try (var members =
                        c.prepareStatement(
                                "SELECT COUNT(*) FROM TON.DISCHI_PRODOTTI d JOIN"
                                    + " TON.ARTICOLO_LOTTO_DISCHI n ON n.disco_id=d.disco_id WHERE"
                                    + " n.lotto_articolo_id=? AND d.prodotto_id<>?")) {
                    members.setLong(1, scope);
                    members.setLong(2, product);
                    try (var count = members.executeQuery()) {
                        count.next();
                        if (count.getInt(1) > 0) return false;
                    }
                }
            }
        }
        long model = reference(c, specification, "modello_id");
        try (var q =
                c.prepareStatement(
                        "SELECT COUNT(*) FROM TON.MODELLO_DIAMETRI WHERE modello_id=?")) {
            q.setLong(1, model);
            try (var r = q.executeQuery()) {
                r.next();
                if (r.getInt(1) == 0) {
                    try (var same =
                            c.prepareStatement(
                                    "SELECT COUNT(*) FROM TON.DISCHI_PRODOTTI d JOIN"
                                        + " TON.ARTICOLO_LOTTO_DISCHI n ON n.disco_id=d.disco_id"
                                        + " LEFT JOIN TON.CONFIGURAZIONI_PRODOTTO p ON"
                                        + " p.configurazione_id=d.specifica_prodotto_id WHERE"
                                        + " n.lotto_articolo_id=? AND (p.modello_id IS NULL OR"
                                        + " p.modello_id<>?)")) {
                        same.setLong(1, scope);
                        same.setLong(2, model);
                        try (var count = same.executeQuery()) {
                            count.next();
                            return count.getInt(1) == 0;
                        }
                    }
                }
            }
        }
        try (var q =
                c.prepareStatement(
                        "SELECT DISTINCT d.diametro_mm FROM TON.DISCHI_PRODOTTI d JOIN"
                                + " TON.ARTICOLO_LOTTO_DISCHI n ON n.disco_id=d.disco_id WHERE"
                                + " n.lotto_articolo_id=?")) {
            q.setLong(1, scope);
            try (var r = q.executeQuery()) {
                while (r.next()) {
                    try (var check =
                            c.prepareStatement(
                                    "SELECT COUNT(*) FROM TON.MODELLO_DIAMETRI WHERE modello_id=?"
                                            + " AND diametro_articolo_mm=?")) {
                        check.setLong(1, model);
                        check.setBigDecimal(2, r.getBigDecimal(1));
                        try (var matches = check.executeQuery()) {
                            matches.next();
                            if (matches.getInt(1) == 0) return false;
                        }
                    }
                }
            }
        }
        return true;
    }

    private static Long reference(Connection c, Long id, String column) throws SQLException {
        if (id == null) return null;
        if (!Set.of("composizione_id", "modello_id", "calcolo_versione_id", "marcatura_versione_id")
                .contains(column)) throw new IllegalArgumentException();
        try (var q =
                c.prepareStatement(
                        "SELECT "
                                + column
                                + " FROM TON.CONFIGURAZIONI_PRODOTTO WHERE configurazione_id=?")) {
            q.setLong(1, id);
            try (var r = q.executeQuery()) {
                if (!r.next()) throw invalid("Specifica non disponibile.");
                return (Long) r.getObject(1);
            }
        }
    }

    private static String describe(Connection c, long specification) throws SQLException {
        var history = new TechnicalHistory(c);
        var snapshot =
                history.snapshotData(TechnicalEntity.PRODUCT, specification)
                        .getAsJsonObject("record");
        var parts = new ArrayList<String>();
        for (var field :
                List.of(
                        Map.entry("COMPOSIZIONE_ID", TechnicalEntity.COMPOSITION),
                        Map.entry("MODELLO_ID", TechnicalEntity.DISK_MODEL),
                        Map.entry("CALCOLO_VERSIONE_ID", TechnicalEntity.CALCULATION),
                        Map.entry("ETICHETTA_MODELLO_ID", TechnicalEntity.DOCUMENT),
                        Map.entry("MARCATURA_VERSIONE_ID", TechnicalEntity.MARKING))) {
            Long id = id(snapshot, field.getKey());
            if (id == null) {
                parts.add(
                        (field.getKey().equals("ETICHETTA_MODELLO_ID")
                                        ? "Modello etichetta"
                                        : field.getValue().label)
                                + ": non associato");
                continue;
            }
            var row = history.row(field.getValue(), id);
            String version =
                    row.has("NUMERO_VERSIONE")
                            ? "v" + row.get("NUMERO_VERSIONE").getAsString()
                            : "";
            if (row.has("NUMERO_REVISIONE"))
                version += " · r" + row.get("NUMERO_REVISIONE").getAsString();
            String code =
                    row.has("CODICE")
                            ? row.get("CODICE").getAsString()
                            : row.has("NOME") ? row.get("NOME").getAsString() : "";
            parts.add(
                    field.getValue().label + ": " + code + (code.isEmpty() ? "" : " · ") + version);
        }
        return String.join("\n", parts);
    }

    private static String note(Connection c, long id) throws SQLException {
        try (var q =
                c.prepareStatement(
                        "SELECT note FROM TON.CONFIGURAZIONI_PRODOTTO WHERE configurazione_id=?")) {
            q.setLong(1, id);
            try (var r = q.executeQuery()) {
                r.next();
                return norm(r.getString(1));
            }
        }
    }

    private static String norm(String text) {
        return Objects.requireNonNullElse(text, "");
    }

    private static boolean origin(Connection c, TechnicalEntity type, Long id, TechnicalEntity root)
            throws SQLException {
        if (id == null) return false;
        try (var q =
                c.prepareStatement(
                        "SELECT o.origine_tipo FROM TON.STORICO_TECNICO h JOIN"
                            + " TON.OPERAZIONI_TECNICHE o ON o.operazione_id=h.operazione_id WHERE"
                            + " h.tipo=? AND h.entita_id=?")) {
            q.setString(1, type.name());
            q.setLong(2, id);
            try (var r = q.executeQuery()) {
                return r.next() && root.name().equals(r.getString(1));
            }
        }
    }

    private static List<JsonObject> profiles(JsonObject value) {
        if (value.has("identita")) return List.of(value);
        var result = new ArrayList<JsonObject>();
        if (value.has("varianti"))
            for (var v : value.getAsJsonArray("varianti"))
                result.addAll(profiles(v.getAsJsonObject()));
        return result;
    }

    private static JsonObject object(JsonElement value) {
        return value != null && value.isJsonObject() ? value.getAsJsonObject() : new JsonObject();
    }

    private static Long id(JsonObject value, String key) {
        return value.has(key) && !value.get(key).isJsonNull() ? value.get(key).getAsLong() : null;
    }

    private static void add(List<String> warnings, String value) {
        if (!warnings.contains(value)) warnings.add(value);
    }

    private static IllegalArgumentException invalid(String text) {
        return new IllegalArgumentException(text);
    }
}
