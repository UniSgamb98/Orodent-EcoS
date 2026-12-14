package com.orodent.ecos.database;

import com.google.gson.*;

import java.sql.*;
import java.util.*;

/** Frozen lot facts and stable disc identities, shared by production, measuring and lookup. */
public final class DiscTraceability {
    private DiscTraceability() {}

    public record Identity(long scopeId, Integer number) {}

    public record Lookup(
            String article,
            String lot,
            boolean homogeneous,
            String common,
            int count,
            Integer number,
            Long discId,
            List<String> measurements) {
        public Lookup {
            measurements = List.copyOf(measurements);
        }
    }

    public static void registerLoad(Connection c, long cycle) throws SQLException {
        register(c, cycle, false);
    }

    static void migrate(Connection c) throws SQLException {
        var cycles = new ArrayList<Long>();
        try (var q = c.createStatement();
                var r =
                        q.executeQuery(
                                "SELECT DISTINCT ciclo_id FROM TON.CARICO_DISCHI ORDER BY"
                                        + " ciclo_id")) {
            while (r.next()) cycles.add(r.getLong(1));
        }
        for (long cycle : cycles) register(c, cycle, true);
    }

    private static void register(Connection c, long cycle, boolean legacy) throws SQLException {
        if (c.getAutoCommit())
            throw new IllegalStateException("L'assegnazione dei dischi richiede una transazione.");
        var ids = new ArrayList<Long>();
        try (var q =
                c.prepareStatement(
                        "SELECT a.disco_id FROM TON.CARICO_DISCHI a WHERE a.ciclo_id=? AND NOT"
                                + " EXISTS(SELECT 1 FROM TON.ARTICOLO_LOTTO_DISCHI n WHERE"
                                + " n.disco_id=a.disco_id) ORDER BY a.disco_id")) {
            q.setLong(1, cycle);
            try (var r = q.executeQuery()) {
                while (r.next()) ids.add(r.getLong(1));
            }
        }
        for (long disc : ids) {
            JsonObject facts = facts(c, disc);
            String article = facts.get("articolo_codice").getAsString(),
                    lot = facts.get("lotto").getAsString();
            long scope = 0;
            boolean homogeneous = true;
            JsonObject stored = null;
            try (var q =
                    c.prepareStatement(
                            "SELECT lotto_articolo_id,omogeneo,dati_comuni FROM TON.LOTTO_ARTICOLI"
                                    + " WHERE articolo_codice=? AND lotto_codice=?")) {
                q.setString(1, article);
                q.setString(2, lot);
                try (var r = q.executeQuery()) {
                    if (r.next()) {
                        scope = r.getLong(1);
                        homogeneous = r.getBoolean(2);
                        stored = JsonParser.parseString(r.getString(3)).getAsJsonObject();
                    }
                }
            }
            if (scope == 0) {
                JsonObject profile = referenceProfile(facts);
                try (var q =
                        c.prepareStatement(
                                "INSERT INTO"
                                    + " TON.LOTTO_ARTICOLI(articolo_codice,lotto_codice,dati_comuni)"
                                    + " VALUES (?,?,?)",
                                Statement.RETURN_GENERATED_KEYS)) {
                    q.setString(1, article);
                    q.setString(2, lot);
                    q.setString(3, profile.toString());
                    q.executeUpdate();
                    try (var r = q.getGeneratedKeys()) {
                        r.next();
                        scope = r.getLong(1);
                    }
                }
            } else {
                boolean same = stored.has("identita") && stored.get("identita").equals(facts);
                if (!same) {
                    if (!legacy)
                        throw new IllegalArgumentException(
                                "L'articolo "
                                        + article
                                        + " nel lotto "
                                        + lot
                                        + " comprende dati tecnici o date differenti. Separa i"
                                        + " dischi in lotti omogenei.");
                    var variants =
                            stored.has("varianti")
                                    ? stored.getAsJsonArray("varianti")
                                    : new JsonArray();
                    if (!stored.has("varianti")) variants.add(stored);
                    boolean known = false;
                    for (var item : variants)
                        if (item.getAsJsonObject().get("identita").equals(facts)) known = true;
                    if (!known) variants.add(referenceProfile(facts));
                    var combined = new JsonObject();
                    combined.add("varianti", variants);
                    try (var q =
                            c.prepareStatement(
                                    "UPDATE TON.LOTTO_ARTICOLI SET omogeneo=FALSE,dati_comuni=?"
                                            + " WHERE lotto_articolo_id=?")) {
                        q.setString(1, combined.toString());
                        q.setLong(2, scope);
                        q.executeUpdate();
                    }
                } else if (!homogeneous && !legacy)
                    throw new IllegalArgumentException(
                            "Il lotto storico contiene configurazioni differenti.");
            }
            Integer number = null;
            if (!legacy)
                try (var q =
                        c.prepareStatement(
                                "SELECT COALESCE(MAX(numero_disco),0)+1 FROM"
                                        + " TON.ARTICOLO_LOTTO_DISCHI WHERE lotto_articolo_id=?")) {
                    q.setLong(1, scope);
                    try (var r = q.executeQuery()) {
                        r.next();
                        number = r.getInt(1);
                    }
                }
            try (var q =
                    c.prepareStatement(
                            "INSERT INTO"
                                + " TON.ARTICOLO_LOTTO_DISCHI(disco_id,lotto_articolo_id,numero_disco,origine)"
                                + " VALUES (?,?,?,?)")) {
                q.setLong(1, disc);
                q.setLong(2, scope);
                q.setObject(3, number, Types.INTEGER);
                q.setString(4, legacy ? "MIGRAZIONE" : "ASSEGNAZIONE");
                q.executeUpdate();
            }
        }
    }

    /** Assign only previously unmeasured legacy discs. Never invent numbers for older markings. */
    public static void numberUnmeasured(Connection c, long disc) throws SQLException {
        Identity identity = identity(c, disc);
        if (identity == null) {
            long cycle;
            try (var q =
                    c.prepareStatement("SELECT ciclo_id FROM TON.CARICO_DISCHI WHERE disco_id=?")) {
                q.setLong(1, disc);
                try (var r = q.executeQuery()) {
                    if (!r.next()) throw new IllegalArgumentException("Disco non caricato.");
                    cycle = r.getLong(1);
                }
            }
            register(c, cycle, true);
            identity = identity(c, disc);
        }
        if (identity == null || identity.number() != null) return;
        try (var q =
                c.prepareStatement(
                        "SELECT 1 FROM TON.DISCO_MISURE_REVISIONI WHERE disco_id=? FETCH FIRST ROW"
                                + " ONLY")) {
            q.setLong(1, disc);
            try (var r = q.executeQuery()) {
                if (r.next()) return;
            }
        }
        try (var q =
                c.prepareStatement(
                        "SELECT omogeneo FROM TON.LOTTO_ARTICOLI WHERE lotto_articolo_id=?")) {
            q.setLong(1, identity.scopeId());
            try (var r = q.executeQuery()) {
                r.next();
                if (!r.getBoolean(1)) return;
            }
        }
        int number;
        try (var q =
                c.prepareStatement(
                        "SELECT COALESCE(MAX(numero_disco),0)+1 FROM TON.ARTICOLO_LOTTO_DISCHI"
                                + " WHERE lotto_articolo_id=?")) {
            q.setLong(1, identity.scopeId());
            try (var r = q.executeQuery()) {
                r.next();
                number = r.getInt(1);
            }
        }
        try (var q =
                c.prepareStatement(
                        "UPDATE TON.ARTICOLO_LOTTO_DISCHI SET"
                            + " numero_disco=?,origine='ASSEGNAZIONE',assegnato_il=CURRENT_TIMESTAMP"
                            + " WHERE disco_id=? AND numero_disco IS NULL")) {
            q.setInt(1, number);
            q.setLong(2, disc);
            q.executeUpdate();
        }
    }

    public static Identity identity(Connection c, long disc) throws SQLException {
        try (var q =
                c.prepareStatement(
                        "SELECT lotto_articolo_id,numero_disco FROM TON.ARTICOLO_LOTTO_DISCHI WHERE"
                                + " disco_id=?")) {
            q.setLong(1, disc);
            try (var r = q.executeQuery()) {
                return r.next() ? new Identity(r.getLong(1), (Integer) r.getObject(2)) : null;
            }
        }
    }

    public static Optional<Lookup> lookup(Connection c, String article, String lot, Integer number)
            throws SQLException {
        if (number != null && number <= 0)
            throw new IllegalArgumentException("Il numero disco deve essere positivo.");
        return lookup(c, article, lot, number, null);
    }

    /**
     * Select a physical disc, including legacy discs without an assigned number, within its lot.
     */
    public static Optional<Lookup> lookupDisc(Connection c, String article, String lot, long discId)
            throws SQLException {
        return lookup(c, article, lot, null, discId);
    }

    private static Optional<Lookup> lookup(
            Connection c, String article, String lot, Integer number, Long selectedDisc)
            throws SQLException {
        long scope;
        boolean homogeneous;
        String data;
        try (var q =
                c.prepareStatement(
                        "SELECT lotto_articolo_id,omogeneo,dati_comuni FROM TON.LOTTO_ARTICOLI"
                                + " WHERE articolo_codice=? AND lotto_codice=?")) {
            q.setString(1, article.strip());
            q.setString(2, lot.strip());
            try (var r = q.executeQuery()) {
                if (!r.next()) return Optional.empty();
                scope = r.getLong(1);
                homogeneous = r.getBoolean(2);
                data = r.getString(3);
            }
        }
        int count;
        Long disc = null;
        try (var q =
                c.prepareStatement(
                        "SELECT COUNT(*) FROM TON.ARTICOLO_LOTTO_DISCHI WHERE"
                                + " lotto_articolo_id=?")) {
            q.setLong(1, scope);
            try (var r = q.executeQuery()) {
                r.next();
                count = r.getInt(1);
            }
        }
        var measurements = new ArrayList<String>();
        if (number != null || selectedDisc != null) {
            try (var q =
                    c.prepareStatement(
                            "SELECT disco_id,numero_disco FROM TON.ARTICOLO_LOTTO_DISCHI WHERE"
                                    + " lotto_articolo_id=? AND "
                                    + (selectedDisc == null ? "numero_disco=?" : "disco_id=?"))) {
                q.setLong(1, scope);
                if (selectedDisc == null) q.setInt(2, number);
                else q.setLong(2, selectedDisc);
                try (var r = q.executeQuery()) {
                    if (!r.next()) return Optional.empty();
                    disc = r.getLong(1);
                    number = (Integer) r.getObject(2);
                }
            }
            try (var q =
                    c.prepareStatement(
                            "SELECT"
                                + " m.numero_revisione,m.micrometro,m.bilancia,m.registrato_il,m.operatore_id,m.operatore_nome,e.creato_il"
                                + " AS elaborato_il,e.stato,e.mappatura,e.ingressi,e.risultati,e.marcatura,e.errore,e.marcatura_versione_id,e.calcolo_versione_id"
                                + " FROM TON.DISCO_MISURE_REVISIONI m LEFT JOIN"
                                + " TON.DISCO_ELABORAZIONI e ON e.disco_id=m.disco_id AND"
                                + " e.misura_revisione=m.numero_revisione WHERE m.disco_id=? ORDER"
                                + " BY m.numero_revisione DESC")) {
                q.setLong(1, disc);
                try (var r = q.executeQuery()) {
                    while (r.next()) {
                        var entry = new JsonObject();
                        var meta = r.getMetaData();
                        for (int i = 1; i <= meta.getColumnCount(); i++) {
                            String value = r.getString(i);
                            if (value == null) entry.add(meta.getColumnName(i), JsonNull.INSTANCE);
                            else entry.addProperty(meta.getColumnName(i), value);
                        }
                        measurements.add(entry.toString());
                    }
                }
            }
        }
        JsonObject common =
                expandProfile(c, JsonParser.parseString(data).getAsJsonObject(), new HashMap<>());
        var plans = new JsonArray();
        var planIds = new ArrayList<Long>();
        try (var q =
                c.prepareStatement(
                        "SELECT DISTINCT d.piano_id FROM TON.ARTICOLO_LOTTO_DISCHI a JOIN"
                                + " TON.DISCHI_PRODOTTI d ON d.disco_id=a.disco_id WHERE"
                                + " a.lotto_articolo_id=? ORDER BY d.piano_id")) {
            q.setLong(1, scope);
            try (var r = q.executeQuery()) {
                while (r.next()) planIds.add(r.getLong(1));
            }
        }
        for (long plan : planIds)
            try (var q =
                    c.prepareStatement(
                            "SELECT contenuto_piano FROM TON.PIANI_PRODUZIONE WHERE piano_id=?")) {
                q.setLong(1, plan);
                try (var r = q.executeQuery()) {
                    if (r.next()) {
                        var saved = new JsonObject();
                        saved.addProperty(
                                "riferimento", "PR-" + String.format(Locale.ROOT, "%06d", plan));
                        String raw = r.getString(1);
                        try {
                            saved.add(
                                    "piano_conservato",
                                    currentPlanReferences(
                                            c, scope, plan, article, JsonParser.parseString(raw)));
                        } catch (JsonParseException invalid) {
                            saved.addProperty("contenuto_originale", raw);
                        }
                        plans.add(saved);
                    }
                }
            }
        common.add("produzioni", plans);
        var labels = new JsonArray();
        try (var q =
                c.prepareStatement(
                        "SELECT e.etichetta_id,e.modello_documento_id,e.generato_il,e.dati FROM"
                                + " TON.ETICHETTE_EMESSE e WHERE EXISTS (SELECT 1 FROM"
                                + " TON.ETICHETTA_DISCHI l JOIN TON.ARTICOLO_LOTTO_DISCHI n ON"
                                + " n.disco_id=l.disco_id WHERE l.etichetta_id=e.etichetta_id AND"
                                + " n.lotto_articolo_id=?) ORDER BY e.etichetta_id")) {
            q.setLong(1, scope);
            try (var r = q.executeQuery()) {
                while (r.next()) {
                    var label = new JsonObject();
                    label.addProperty("etichetta", r.getLong(1));
                    label.addProperty("modello", r.getLong(2));
                    label.addProperty("emessa_il", r.getString(3));
                    label.add("dati_conservati", JsonParser.parseString(r.getString(4)));
                    labels.add(label);
                }
            }
        }
        common.add("etichette_emesse", labels);
        return Optional.of(
                new Lookup(
                        article,
                        lot,
                        homogeneous,
                        common.toString(),
                        count,
                        number,
                        disc,
                        measurements));
    }

    /**
     * A shared production plan stays archived; its lot view presents this lot's current references.
     */
    private static JsonElement currentPlanReferences(
            Connection c, long scope, long plan, String article, JsonElement value)
            throws SQLException {
        if (!value.isJsonObject()) return value;
        var data = value.getAsJsonObject();
        if (!data.has("formats") || !data.get("formats").isJsonArray()) return value;
        Long specification = null;
        try (var q =
                c.prepareStatement(
                        "SELECT DISTINCT d.specifica_prodotto_id FROM TON.DISCHI_PRODOTTI d JOIN"
                            + " TON.ARTICOLO_LOTTO_DISCHI n ON n.disco_id=d.disco_id WHERE"
                            + " n.lotto_articolo_id=? AND d.piano_id=?")) {
            q.setLong(1, scope);
            q.setLong(2, plan);
            try (var r = q.executeQuery()) {
                if (!r.next()) return value;
                specification = (Long) r.getObject(1);
                if (specification == null || r.next()) return value;
            }
        }
        try (var q =
                c.prepareStatement(
                        "SELECT"
                            + " p.numero_versione,p.composizione_id,comp.numero_versione,p.modello_id,m.numero_versione,m.codice,p.etichetta_modello_id,e.codice,e.numero_versione"
                            + " FROM TON.CONFIGURAZIONI_PRODOTTO p LEFT JOIN TON.COMPOSIZIONI comp"
                            + " ON comp.composizione_id=p.composizione_id LEFT JOIN"
                            + " TON.MODELLI_DISCO m ON m.modello_id=p.modello_id LEFT JOIN"
                            + " TON.MODELLI_DOCUMENTO e ON"
                            + " e.modello_documento_id=p.etichetta_modello_id WHERE"
                            + " p.configurazione_id=?")) {
            q.setLong(1, specification);
            try (var r = q.executeQuery()) {
                if (!r.next()) return value;
                for (var format : data.getAsJsonArray("formats")) {
                    if (!format.isJsonObject()) continue;
                    var row = format.getAsJsonObject();
                    if (!row.has("article") || !row.get("article").isJsonObject()) continue;
                    var identity = row.getAsJsonObject("article");
                    if (!identity.has("code")
                            || !article.equals(identity.get("code").getAsString())) continue;
                    identity.addProperty("specificationId", specification);
                    identity.addProperty("specificationVersion", r.getInt(1));
                    identity.addProperty("compositionId", (Number) r.getObject(2));
                    identity.addProperty("compositionVersion", (Number) r.getObject(3));
                    identity.addProperty("modelId", (Number) r.getObject(4));
                    identity.addProperty("modelVersion", (Number) r.getObject(5));
                    identity.addProperty("modelCode", r.getString(6));
                    identity.addProperty("labelTemplateId", (Number) r.getObject(7));
                    identity.addProperty(
                            "labelTemplateLabel",
                            r.getString(8) == null ? null : r.getString(8) + " · v" + r.getInt(9));
                }
            }
        }
        return data;
    }

    private static JsonObject facts(Connection c, long disc) throws SQLException {
        try (var q =
                c.prepareStatement(
                        "SELECT d.articolo_codice,l.codice AS"
                            + " lotto,d.articolo_id,d.articolo_stato_id,d.specifica_prodotto_id,d.specifica_articolo_id,d.prodotto_codice,d.linea_codice,d.colore,d.diametro_mm,d.altezza_mm,e.data_produzione,c.ciclo_id,c.forno_codice,c.forno_nome,c.forno_revisione,c.programma_id,c.programma_precedente_id,c.temperatura_finale_c"
                            + " FROM TON.DISCHI_PRODOTTI d JOIN TON.CARICO_DISCHI a ON"
                            + " a.disco_id=d.disco_id JOIN TON.LOTTI_COTTURA l ON"
                            + " l.lotto_id=a.lotto_id JOIN TON.CICLI_COTTURA c ON"
                            + " c.ciclo_id=a.ciclo_id JOIN TON.ESECUZIONI_PIANO e ON"
                            + " e.esecuzione_id=d.esecuzione_id WHERE d.disco_id=?")) {
            q.setLong(1, disc);
            try (var r = q.executeQuery()) {
                if (!r.next())
                    throw new IllegalArgumentException("Disco non assegnato a un carico.");
                var result = new JsonObject();
                var m = r.getMetaData();
                for (int i = 1; i <= m.getColumnCount(); i++) {
                    String key = m.getColumnName(i).toLowerCase(Locale.ROOT);
                    Object v = r.getObject(i);
                    if (v == null) result.add(key, JsonNull.INSTANCE);
                    else if (v instanceof Number n) result.addProperty(key, n);
                    else result.addProperty(key, v.toString());
                }
                result.addProperty(
                        "data_scadenza",
                        r.getDate("data_produzione").toLocalDate().plusYears(5).toString());
                return result;
            }
        }
    }

    /**
     * Approved aggregate references are immutable and already retained by the physical discs. Store
     * those references once per lot without copying shared template images into every lot.
     */
    private static JsonObject referenceProfile(JsonObject facts) {
        var result = new JsonObject();
        result.add("identita", facts);
        return result;
    }

    private static JsonObject expandProfile(
            Connection c, JsonObject stored, Map<String, JsonObject> cache) throws SQLException {
        if (stored.has("caratteristiche")) return stored;
        if (stored.has("identita")) return profile(c, stored.getAsJsonObject("identita"), cache);
        var result = new JsonObject();
        var variants = new JsonArray();
        for (var item : stored.getAsJsonArray("varianti"))
            variants.add(expandProfile(c, item.getAsJsonObject(), cache));
        result.add("varianti", variants);
        return result;
    }

    private static JsonObject profile(Connection c, JsonObject facts, Map<String, JsonObject> cache)
            throws SQLException {
        JsonObject known = cache.get(facts.toString());
        if (known != null) return known;
        var result = new JsonObject();
        result.add("identita", facts);
        var technical = new JsonObject();
        result.add("caratteristiche", technical);
        var history = new TechnicalHistory(c);
        Long config = nullableId(facts, "specifica_prodotto_id");
        if (config != null) {
            var cfg = snapshot(history, TechnicalEntity.PRODUCT, config);
            technical.add("prodotto", cfg);
            var root = cfg.getAsJsonObject("record");
            Long composition = nullableId(root, "COMPOSIZIONE_ID"),
                    model = nullableId(root, "MODELLO_ID");
            if (composition != null) {
                var recipe = snapshot(history, TechnicalEntity.COMPOSITION, composition);
                technical.add("composizione", recipe);
                var powders = new JsonObject();
                if (recipe.has("COMPOSIZIONE_INGREDIENTI"))
                    for (var ingredient : recipe.getAsJsonArray("COMPOSIZIONE_INGREDIENTI")) {
                        long id =
                                ingredient
                                        .getAsJsonObject()
                                        .get("POLVERE_REVISIONE_ID")
                                        .getAsLong();
                        if (!powders.has("" + id))
                            powders.add("" + id, snapshot(history, TechnicalEntity.POWDER, id));
                    }
                technical.add("polveri", powders);
            }
            if (model != null) {
                var modelData = snapshot(history, TechnicalEntity.DISK_MODEL, model);
                technical.add("modello_disco", modelData);
                var moulds = new JsonObject();
                for (var field : modelData.entrySet())
                    if (field.getValue().isJsonArray())
                        for (var row : field.getValue().getAsJsonArray()) {
                            Long mould = nullableId(row.getAsJsonObject(), "STAMPO_VERSIONE_ID");
                            if (mould != null && !moulds.has("" + mould))
                                moulds.add(
                                        "" + mould,
                                        snapshot(history, TechnicalEntity.MOULD, mould));
                        }
                technical.add("diametri_stampi", moulds);
            }
            for (var ref :
                    Map.of(
                                    "calcolo",
                                    Map.entry("CALCOLO_VERSIONE_ID", TechnicalEntity.CALCULATION),
                                    "marcatura",
                                    Map.entry("MARCATURA_VERSIONE_ID", TechnicalEntity.MARKING),
                                    "etichetta",
                                    Map.entry("ETICHETTA_MODELLO_ID", TechnicalEntity.DOCUMENT))
                            .entrySet()) {
                Long id = nullableId(root, ref.getValue().getKey());
                if (id != null)
                    technical.add(ref.getKey(), snapshot(history, ref.getValue().getValue(), id));
            }
        }
        Long state = nullableId(facts, "articolo_stato_id"),
                program = nullableId(facts, "programma_id");
        if (state != null)
            technical.add("articolo", snapshot(history, TechnicalEntity.ARTICLE, state));
        if (program != null)
            technical.add(
                    "programma_cottura",
                    snapshot(history, TechnicalEntity.FIRING_PROGRAM, program));
        Long previous = nullableId(facts, "programma_precedente_id");
        if (previous != null)
            technical.add(
                    "programma_precedente",
                    snapshot(history, TechnicalEntity.FIRING_PROGRAM, previous));
        cache.put(facts.toString(), result);
        return result;
    }

    private static JsonObject snapshot(TechnicalHistory h, TechnicalEntity type, long id)
            throws SQLException {
        var entry = h.find(type, id);
        return entry == null
                ? h.snapshotData(type, id)
                : JsonParser.parseString(entry.data()).getAsJsonObject();
    }

    private static Long nullableId(JsonObject row, String key) {
        return row.has(key) && !row.get(key).isJsonNull() ? row.get(key).getAsLong() : null;
    }

    static void verifySchema(Connection c) throws SQLException {
        for (var item :
                Map.of(
                                "LOTTO_ARTICOLI",
                                "DATI_COMUNI",
                                "ARTICOLO_LOTTO_DISCHI",
                                "NUMERO_DISCO",
                                "DISCO_ELABORAZIONI",
                                "MARCATURA")
                        .entrySet())
            try (var r = c.getMetaData().getColumns(null, "TON", item.getKey(), item.getValue())) {
                if (!r.next())
                    throw new SQLException(
                            "Schema della tracciabilità incompleto.",
                            DatabaseSchema.INCOMPATIBLE_SCHEMA);
            }
    }
}
