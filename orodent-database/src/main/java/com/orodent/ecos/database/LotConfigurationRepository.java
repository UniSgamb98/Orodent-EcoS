package com.orodent.ecos.database;

import static com.orodent.ecos.database.LotConfiguration.*;

import com.google.gson.*;

import java.sql.*;
import java.util.*;

/** Lot configuration queries and persistence, using the caller's transaction. */
final class LotConfigurationRepository {
    private LotConfigurationRepository() {}

    static Selection options(Connection c, long scope) throws SQLException {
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
                                .anyMatch(
                                        v ->
                                                !LotConfigurationPolicy.sameMetadata(
                                                        v.metadata(), version.metadata())))
                    continue;
                String candidateNote = note(c, candidate);
                if (notes.stream().anyMatch(n -> !n.equals(candidateNote))) continue;
                if (!LotConfigurationPolicy.compatible(c, candidate, scope)) continue;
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

    /** Returns whether the new calculation or marking requires reprocessing saved readings. */
    static boolean replace(Connection c, Selection actual, Long specification, Long program)
            throws SQLException {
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
        return recalculate;
    }

    /**
     * Effective program is scoped to the article/lot; other articles in a shared cycle stay fixed.
     */
    static long program(String saved, long cycle, long fallback) {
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

    static Long reference(Connection c, Long id, String column) throws SQLException {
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
