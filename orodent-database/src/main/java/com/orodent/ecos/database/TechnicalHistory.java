package com.orodent.ecos.database;

import com.google.gson.*;

import java.sql.*;
import java.time.LocalDateTime;
import java.util.*;

/** Shared functional history. All mutations participate in the caller's transaction. */
public final class TechnicalHistory {
    public record Operation(
            String id,
            TechnicalEntity rootType,
            Long rootId,
            Integer rootVersion,
            String origin,
            LocalDateTime created) {}

    public record Entry(
            TechnicalEntity type,
            long entityId,
            String family,
            Integer version,
            Integer revision,
            String state,
            String description,
            String operationId,
            String origin,
            LocalDateTime created,
            LocalDateTime approved,
            String data) {}

    private final Connection c;

    public TechnicalHistory(Connection c) {
        this.c = Objects.requireNonNull(c);
    }

    public void deleteDraft(TechnicalEntity type, long id) throws SQLException {
        try (var q =
                c.prepareStatement(
                        "DELETE FROM TON.STORICO_TECNICO WHERE tipo=?"
                                + " AND entita_id=? AND stato='BOZZA'")) {
            q.setString(1, type.name());
            q.setLong(2, id);
            q.executeUpdate();
        }
    }

    /** Withdrawal changes availability, never the approved aggregate or its creation event. */
    public void retire(TechnicalEntity type, long id) throws SQLException {
        Entry entry = find(type, id);
        if (entry == null) return;
        try (var q =
                c.prepareStatement(
                        "UPDATE TON.STORICO_TECNICO SET stato='RITIRATA'"
                                + " WHERE tipo=? AND entita_id=? AND stato='APPROVATA'")) {
            q.setString(1, type.name());
            q.setLong(2, id);
            q.executeUpdate();
        }
        try (var q =
                c.prepareStatement(
                        "DELETE FROM TON.CORRENTI_TECNICHE WHERE tipo=? AND entita_id=?")) {
            q.setString(1, type.name());
            q.setLong(2, id);
            q.executeUpdate();
        }
    }

    public Operation begin(TechnicalEntity root, long id) throws SQLException {
        JsonObject row = row(root, id);
        Integer number =
                root == TechnicalEntity.ARTICLE ? null : row.get("NUMERO_VERSIONE").getAsInt();
        String label = description(root, row);
        return operation(root, id, number, label + (number == null ? "" : " · v" + number));
    }

    public Entry captureDraft(TechnicalEntity type, long id) throws SQLException {
        Entry before = find(type, id);
        if (before == null) return record(type, id, begin(type, id), false);
        try (var q =
                c.prepareStatement("SELECT * FROM TON.OPERAZIONI_TECNICHE WHERE operazione_id=?")) {
            q.setString(1, before.operationId());
            try (var r = q.executeQuery()) {
                r.next();
                String kind = r.getString("origine_tipo");
                var operation =
                        new Operation(
                                before.operationId(),
                                kind == null ? null : TechnicalEntity.valueOf(kind),
                                (Long) r.getObject("origine_id"),
                                (Integer) r.getObject("origine_versione"),
                                r.getString("origine"),
                                r.getTimestamp("creata_il").toLocalDateTime());
                return record(type, id, operation, false);
            }
        }
    }

    Operation legacy() throws SQLException {
        return operation(null, null, null, "Storico precedente · origine non disponibile");
    }

    private Operation operation(TechnicalEntity type, Long id, Integer version, String origin)
            throws SQLException {
        String uuid = UUID.randomUUID().toString();
        try (var q =
                c.prepareStatement(
                        "INSERT INTO"
                            + " TON.OPERAZIONI_TECNICHE(operazione_id,origine_tipo,origine_id,origine_versione,origine)"
                            + " VALUES (?,?,?,?,?)")) {
            q.setString(1, uuid);
            q.setString(2, type == null ? null : type.name());
            q.setObject(3, id, Types.BIGINT);
            q.setObject(4, version, Types.INTEGER);
            q.setString(5, origin);
            q.executeUpdate();
        }
        try (var q =
                c.prepareStatement(
                        "SELECT creata_il FROM TON.OPERAZIONI_TECNICHE WHERE operazione_id=?")) {
            q.setString(1, uuid);
            try (var r = q.executeQuery()) {
                r.next();
                return new Operation(
                        uuid, type, id, version, origin, r.getTimestamp(1).toLocalDateTime());
            }
        }
    }

    /** A draft has one mutable history row; approved content can never be replaced. */
    public Entry record(TechnicalEntity type, long id, Operation operation, boolean inherited)
            throws SQLException {
        Objects.requireNonNull(operation);
        JsonObject root = row(type, id), data = snapshot(type, id, root);
        String family = root.get(type.familyColumn.toUpperCase(Locale.ROOT)).getAsString();
        Integer version =
                type == TechnicalEntity.ARTICLE ? null : root.get("NUMERO_VERSIONE").getAsInt();
        Integer revision =
                type.hasRevisions
                        ? root.get(type.revisionColumn.toUpperCase(Locale.ROOT)).getAsInt()
                        : null;
        String state =
                type == TechnicalEntity.ARTICLE ? "REGISTRATA" : root.get("STATO").getAsString();
        Entry before = find(type, id);
        Timestamp created =
                before == null
                        ? timestamp(root, "CREATO_IL", operation.created())
                        : Timestamp.valueOf(before.created());
        Timestamp approved = timestamp(root, "APPROVATO_IL", null);
        // Edit tokens/timestamps change on approval; only mutable drafts may replace their
        // snapshot.
        if (before != null && !"BOZZA".equals(before.state())) {
            if (!before.data().equals(data.toString()))
                throw new IllegalStateException(
                        "Lo stato tecnico approvato non può essere sovrascritto: "
                                + type.label
                                + " #"
                                + id);
            return before;
        }
        String origin =
                inherited
                        ? operation.origin()
                        : type == TechnicalEntity.ARTICLE ? "Modifica articolo" : "Nuova versione";
        String opId = before == null ? operation.id() : before.operationId();
        if (before == null) {
            try (var q =
                    c.prepareStatement(
                            "INSERT INTO"
                                + " TON.STORICO_TECNICO(tipo,entita_id,famiglia,versione,revisione,stato,descrizione,operazione_id,creato_il,approvato_il,dati)"
                                + " VALUES (?,?,?,?,?,?,?,?,?,?,?)")) {
                q.setString(1, type.name());
                q.setLong(2, id);
                q.setString(3, family);
                q.setObject(4, version, Types.INTEGER);
                q.setObject(5, revision, Types.INTEGER);
                q.setString(6, state);
                q.setString(7, description(type, root));
                q.setString(8, opId);
                q.setTimestamp(9, created);
                q.setTimestamp(10, approved);
                q.setString(11, data.toString());
                q.executeUpdate();
            }
        } else {
            try (var q =
                    c.prepareStatement(
                            "UPDATE TON.STORICO_TECNICO SET"
                                + " stato=?,descrizione=?,approvato_il=?,dati=? WHERE tipo=? AND"
                                + " entita_id=? AND stato='BOZZA'")) {
                q.setString(1, state);
                q.setString(2, description(type, root));
                q.setTimestamp(3, approved);
                q.setString(4, data.toString());
                q.setString(5, type.name());
                q.setLong(6, id);
                if (q.executeUpdate() != 1)
                    throw new IllegalStateException("Storico modificato da un'altra postazione.");
            }
        }
        // Direct/inherited is per row: the operation itself always retains the chain's root.
        try (var q =
                c.prepareStatement(
                        "UPDATE TON.STORICO_TECNICO SET origine_evento=? WHERE tipo=? AND"
                                + " entita_id=?")) {
            q.setString(1, operation.rootType() == null ? operation.origin() : origin);
            q.setString(2, type.name());
            q.setLong(3, id);
            q.executeUpdate();
        }
        return find(type, id);
    }

    public void activate(Entry entry) throws SQLException {
        if (!Set.of("APPROVATA", "REGISTRATA").contains(entry.state()))
            throw new IllegalArgumentException("Solo uno stato approvato può essere attivato.");
        Entry current = current(entry.type(), entry.family());
        if (entry.type() != TechnicalEntity.PRODUCT
                && current != null
                && current.version() != null
                && entry.version() != null
                && current.version() > entry.version()) return;
        try (var q =
                c.prepareStatement(
                        "UPDATE TON.CORRENTI_TECNICHE SET entita_id=? WHERE tipo=? AND"
                                + " famiglia=?")) {
            q.setLong(1, entry.entityId());
            q.setString(2, entry.type().name());
            q.setString(3, entry.family());
            if (q.executeUpdate() == 1) return;
        }
        try (var q =
                c.prepareStatement(
                        "INSERT INTO TON.CORRENTI_TECNICHE(tipo,famiglia,entita_id) VALUES"
                                + " (?,?,?)")) {
            q.setString(1, entry.type().name());
            q.setString(2, entry.family());
            q.setLong(3, entry.entityId());
            q.executeUpdate();
        }
    }

    public Entry current(TechnicalEntity type, String family) throws SQLException {
        try (var q =
                c.prepareStatement(
                        "SELECT entita_id FROM TON.CORRENTI_TECNICHE WHERE tipo=? AND"
                                + " famiglia=?")) {
            q.setString(1, type.name());
            q.setString(2, family);
            try (var r = q.executeQuery()) {
                return r.next() ? find(type, r.getLong(1)) : null;
            }
        }
    }

    public List<Entry> list(TechnicalEntity type, String family) throws SQLException {
        return entries(
                "h.tipo=? AND h.famiglia=? ORDER BY h.creato_il DESC,h.versione DESC,h.revisione"
                        + " DESC,h.entita_id DESC",
                type.name(),
                family);
    }

    public List<Entry> changes(String operationId) throws SQLException {
        return entries("h.operazione_id=? ORDER BY h.tipo,h.famiglia", operationId);
    }

    public Entry find(TechnicalEntity type, long id) throws SQLException {
        var rows = entries("h.tipo=? AND h.entita_id=?", type.name(), id);
        return rows.isEmpty() ? null : rows.getFirst();
    }

    private List<Entry> entries(String where, Object... args) throws SQLException {
        var rows = new ArrayList<Entry>();
        try (var q =
                c.prepareStatement(
                        "SELECT h.*,o.origine AS origine_radice FROM TON.STORICO_TECNICO h JOIN"
                            + " TON.OPERAZIONI_TECNICHE o ON o.operazione_id=h.operazione_id WHERE "
                                + where)) {
            for (int i = 0; i < args.length; i++) q.setObject(i + 1, args[i]);
            try (var r = q.executeQuery()) {
                while (r.next())
                    rows.add(
                            new Entry(
                                    TechnicalEntity.valueOf(r.getString("tipo")),
                                    r.getLong("entita_id"),
                                    r.getString("famiglia"),
                                    (Integer) r.getObject("versione"),
                                    (Integer) r.getObject("revisione"),
                                    r.getString("stato"),
                                    r.getString("descrizione"),
                                    r.getString("operazione_id"),
                                    r.getString("origine_evento"),
                                    r.getTimestamp("creato_il").toLocalDateTime(),
                                    r.getTimestamp("approvato_il") == null
                                            ? null
                                            : r.getTimestamp("approvato_il").toLocalDateTime(),
                                    r.getString("dati")));
            }
        }
        return List.copyOf(rows);
    }

    public JsonObject row(TechnicalEntity type, long id) throws SQLException {
        try (var q =
                c.prepareStatement(
                        "SELECT * FROM TON." + type.table + " WHERE " + type.key + "=?")) {
            q.setLong(1, id);
            try (var r = q.executeQuery()) {
                if (!r.next())
                    throw new IllegalArgumentException(type.label + " non disponibile: #" + id);
                return json(r);
            }
        }
    }

    public JsonObject snapshotData(TechnicalEntity type, long id) throws SQLException {
        return snapshot(type, id, row(type, id));
    }

    private JsonObject snapshot(TechnicalEntity type, long id, JsonObject root)
            throws SQLException {
        JsonObject data = new JsonObject();
        data.add("record", root);
        if (type == TechnicalEntity.ARTICLE) {
            try (var q =
                    c.prepareStatement(
                            "SELECT * FROM TON.ARTICOLI_REVISIONI WHERE articolo_id=? AND"
                                    + " numero_revisione=?")) {
                q.setLong(1, root.get("ARTICOLO_ID").getAsLong());
                q.setInt(2, root.get("NUMERO_REVISIONE").getAsInt());
                try (var r = q.executeQuery()) {
                    if (r.next()) data.add("anagrafica", json(r));
                }
            }
        }
        if (type == TechnicalEntity.PRODUCT
                && root.has("PRODOTTO_REVISIONE")
                && !root.get("PRODOTTO_REVISIONE").isJsonNull()) {
            try (var q =
                    c.prepareStatement(
                            "SELECT * FROM TON.PRODOTTI_REVISIONI"
                                    + " WHERE prodotto_id=? AND numero_revisione=?")) {
                q.setLong(1, root.get("PRODOTTO_ID").getAsLong());
                q.setInt(2, root.get("PRODOTTO_REVISIONE").getAsInt());
                try (var r = q.executeQuery()) {
                    if (r.next()) data.add("anagrafica", json(r));
                }
            }
        }
        if (type == TechnicalEntity.PRODUCT
                && root.has("ANAGRAFICA_JSON")
                && !root.get("ANAGRAFICA_JSON").isJsonNull()) {
            var metadata =
                    JsonParser.parseString(root.get("ANAGRAFICA_JSON").getAsString())
                            .getAsJsonObject();
            var frozen = new JsonObject();
            String[][] fields = {
                {"code", "CODICE"},
                {"description", "DESCRIZIONE"},
                {"lineId", "LINEA_ID"},
                {"color", "COLORE_COMMERCIALE"},
                {"notes", "NOTE"},
                {"active", "ATTIVO"}
            };
            for (var field : fields)
                if (metadata.has(field[0])) frozen.add(field[1], metadata.get(field[0]));
            data.add("anagrafica", frozen);
        }
        for (var child : type.children) {
            var ordered = new ArrayList<JsonObject>();
            try (var q =
                    c.prepareStatement(
                            "SELECT * FROM TON."
                                    + child.table()
                                    + " WHERE "
                                    + child.parentKey()
                                    + "=?")) {
                q.setLong(1, id);
                try (var r = q.executeQuery()) {
                    while (r.next()) ordered.add(json(r));
                }
            }
            ordered.sort(Comparator.comparing(JsonObject::toString));
            var rows = new JsonArray();
            ordered.forEach(rows::add);
            data.add(child.table(), rows);
        }
        return data;
    }

    private static JsonObject json(ResultSet r) throws SQLException {
        var object = new JsonObject();
        var meta = r.getMetaData();
        for (int i = 1; i <= meta.getColumnCount(); i++) {
            String key = meta.getColumnName(i);
            Object value = meta.getColumnType(i) == Types.CLOB ? r.getString(i) : r.getObject(i);
            if (value == null) object.add(key, JsonNull.INSTANCE);
            else if (value instanceof Number number) object.addProperty(key, number);
            else if (value instanceof Boolean flag) object.addProperty(key, flag);
            else object.addProperty(key, value.toString());
        }
        return object;
    }

    private static Timestamp timestamp(JsonObject row, String key, LocalDateTime fallback) {
        return row.has(key) && !row.get(key).isJsonNull()
                ? Timestamp.valueOf(row.get(key).getAsString())
                : fallback == null ? null : Timestamp.valueOf(fallback);
    }

    private String description(TechnicalEntity type, JsonObject row) throws SQLException {
        String code =
                row.has("CODICE")
                        ? row.get("CODICE").getAsString()
                        : row.get(type.familyColumn.toUpperCase(Locale.ROOT)).getAsString();
        if (type == TechnicalEntity.POWDER
                || type == TechnicalEntity.PRODUCT
                || type == TechnicalEntity.COMPOSITION
                || type == TechnicalEntity.MOULD
                || type == TechnicalEntity.ARTICLE
                || type == TechnicalEntity.MARKING) {
            String table =
                    switch (type) {
                        case POWDER -> "POLVERI";
                        case PRODUCT, COMPOSITION -> "PRODOTTI";
                        case MOULD -> "STAMPI";
                        case ARTICLE -> "ARTICOLI";
                        case MARKING -> "MODELLI_MARCATURA";
                        default -> throw new IllegalStateException();
                    };
            String key =
                    switch (type) {
                        case POWDER -> "polvere_id";
                        case PRODUCT, COMPOSITION -> "prodotto_id";
                        case MOULD -> "stampo_id";
                        case ARTICLE -> "articolo_id";
                        case MARKING -> "modello_id";
                        default -> throw new IllegalStateException();
                    };
            try (var q =
                    c.prepareStatement(
                            "SELECT codice FROM TON." + table + " WHERE " + key + "=?")) {
                q.setString(1, row.get(type.familyColumn.toUpperCase(Locale.ROOT)).getAsString());
                try (var r = q.executeQuery()) {
                    if (r.next()) code = r.getString(1);
                }
            }
        }
        return type.label + " " + code;
    }
}
