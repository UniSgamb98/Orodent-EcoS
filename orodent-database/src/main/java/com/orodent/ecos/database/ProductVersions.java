package com.orodent.ecos.database;

import com.google.gson.Gson;

import java.sql.*;

/** Product metadata belongs to the same immutable aggregate as its production references. */
public final class ProductVersions {
    private static final Gson JSON = new Gson();

    private ProductVersions() {}

    public record Metadata(
            String code,
            String description,
            Long lineId,
            String color,
            String notes,
            boolean active) {}

    public record Version(
            long id,
            long productId,
            int number,
            int revision,
            int editVersion,
            String state,
            Metadata metadata) {
        public boolean draft() {
            return "BOZZA".equals(state);
        }
    }

    public static Version load(Connection c, long id) throws SQLException {
        long product;
        int number, revision, edit;
        String state, data;
        Integer nativeRevision;
        try (var q =
                c.prepareStatement(
                        "SELECT"
                            + " prodotto_id,numero_versione,numero_revisione,versione_modifica,stato,anagrafica_json,prodotto_revisione"
                            + " FROM TON.CONFIGURAZIONI_PRODOTTO WHERE configurazione_id=?")) {
            q.setLong(1, id);
            try (var r = q.executeQuery()) {
                if (!r.next())
                    throw new IllegalArgumentException("Versione prodotto non disponibile.");
                product = r.getLong(1);
                number = r.getInt(2);
                revision = r.getInt(3);
                edit = r.getInt(4);
                state = r.getString(5);
                data = r.getString(6);
                nativeRevision = (Integer) r.getObject(7);
            }
        }
        Metadata metadata =
                data == null
                        ? historical(c, product, nativeRevision)
                        : JSON.fromJson(data, Metadata.class);
        if (metadata == null && "BOZZA".equals(state)) metadata = currentMetadata(c, product);
        return new Version(id, product, number, revision, edit, state, metadata);
    }

    public static Version editing(Connection c, long product) throws SQLException {
        Long id = null;
        try (var q =
                c.prepareStatement(
                        "SELECT configurazione_id FROM TON.CONFIGURAZIONI_PRODOTTO WHERE"
                                + " prodotto_id=? AND stato='BOZZA' ORDER BY numero_versione"
                                + " DESC,numero_revisione DESC FETCH FIRST ROW ONLY")) {
            q.setLong(1, product);
            try (var r = q.executeQuery()) {
                if (r.next()) id = r.getLong(1);
            }
        }
        if (id == null)
            try (var q =
                    c.prepareStatement(
                            "SELECT configurazione_predefinita_id FROM TON.PRODOTTI WHERE"
                                    + " prodotto_id=?")) {
                q.setLong(1, product);
                try (var r = q.executeQuery()) {
                    if (r.next()) id = (Long) r.getObject(1);
                }
            }
        return id == null ? null : load(c, id);
    }

    /** The caller holds the technical writer lock and checks the native product token too. */
    public static void verify(Connection c, Version expected) throws SQLException {
        if (expected == null) return;
        Version actual = editing(c, expected.productId());
        if (actual == null
                || actual.id() != expected.id()
                || actual.editVersion() != expected.editVersion())
            throw new IllegalArgumentException(
                    "La versione del prodotto è stata modificata. Ricarica la scheda prima di"
                            + " riprovare.");
    }

    /** Create one working draft. Copying references never changes the approved source. */
    public static Version create(Connection c, long product, Long source, Metadata metadata)
            throws SQLException {
        try (var q =
                c.prepareStatement(
                        "SELECT 1 FROM TON.CONFIGURAZIONI_PRODOTTO WHERE prodotto_id=? AND"
                                + " stato='BOZZA'")) {
            q.setLong(1, product);
            try (var r = q.executeQuery()) {
                if (r.next())
                    throw new IllegalArgumentException(
                            "Esiste già una bozza del prodotto: aprila prima di creare un'altra"
                                    + " versione.");
            }
        }
        int number;
        try (var q =
                c.prepareStatement(
                        "SELECT COALESCE(MAX(numero_versione),0)+1 FROM TON.CONFIGURAZIONI_PRODOTTO"
                                + " WHERE prodotto_id=?")) {
            q.setLong(1, product);
            try (var r = q.executeQuery()) {
                r.next();
                number = r.getInt(1);
            }
        }
        long id;
        if (source == null)
            try (var q =
                    c.prepareStatement(
                            "INSERT INTO"
                                + " TON.CONFIGURAZIONI_PRODOTTO(prodotto_id,numero_versione,anagrafica_json)"
                                + " VALUES (?,?,?)",
                            Statement.RETURN_GENERATED_KEYS)) {
                q.setLong(1, product);
                q.setInt(2, number);
                q.setString(3, JSON.toJson(metadata));
                q.executeUpdate();
                try (var r = q.getGeneratedKeys()) {
                    r.next();
                    id = r.getLong(1);
                }
            }
        else {
            Version previous = load(c, source);
            if (previous.productId() != product || previous.draft())
                throw new IllegalArgumentException(
                        "Scegli una versione approvata o ritirata dello stesso prodotto.");
            Timestamp created = new Timestamp(System.currentTimeMillis());
            id =
                    TechnicalSnapshots.copy(
                            c,
                            TechnicalEntity.PRODUCT,
                            source,
                            (table, column, value) ->
                                    switch (column) {
                                        case "NUMERO_VERSIONE" -> number;
                                        case "NUMERO_REVISIONE", "VERSIONE_MODIFICA" -> 1;
                                        case "STATO" -> "BOZZA";
                                        case "APPROVATO_IL",
                                                        "LINEA_ID",
                                                        "LINEA_REVISIONE",
                                                        "PRODOTTO_REVISIONE" ->
                                                null;
                                        case "CREATO_IL", "AGGIORNATO_IL" -> created;
                                        case "ANAGRAFICA_JSON" -> JSON.toJson(metadata);
                                        default -> value;
                                    });
        }
        new TechnicalHistory(c).captureDraft(TechnicalEntity.PRODUCT, id);
        return load(c, id);
    }

    public static Version saveMetadata(Connection c, Version expected, Metadata metadata)
            throws SQLException {
        if (!expected.draft())
            throw new IllegalArgumentException(
                    "Crea una nuova versione per modificare il prodotto.");
        try (var q =
                c.prepareStatement(
                        "UPDATE TON.CONFIGURAZIONI_PRODOTTO SET"
                            + " anagrafica_json=?,versione_modifica=versione_modifica+1,aggiornato_il=CURRENT_TIMESTAMP"
                            + " WHERE configurazione_id=? AND versione_modifica=? AND"
                            + " stato='BOZZA'")) {
            q.setString(1, JSON.toJson(metadata));
            q.setLong(2, expected.id());
            q.setInt(3, expected.editVersion());
            if (q.executeUpdate() != 1)
                throw new IllegalArgumentException(
                        "La bozza del prodotto è stata modificata. Ricarica la scheda.");
        }
        new TechnicalHistory(c).captureDraft(TechnicalEntity.PRODUCT, expected.id());
        return load(c, expected.id());
    }

    public static boolean hasPublished(Connection c, long product) throws SQLException {
        try (var q =
                c.prepareStatement(
                        "SELECT 1 FROM TON.CONFIGURAZIONI_PRODOTTO WHERE prodotto_id=? AND stato IN"
                                + " ('APPROVATA','RITIRATA') FETCH FIRST ROW ONLY")) {
            q.setLong(1, product);
            try (var r = q.executeQuery()) {
                return r.next();
            }
        }
    }

    public static Metadata currentMetadata(Connection c, long product) throws SQLException {
        try (var q =
                c.prepareStatement(
                        "SELECT codice,descrizione,linea_id,colore_commerciale,note,attivo FROM"
                                + " TON.PRODOTTI WHERE prodotto_id=?")) {
            q.setLong(1, product);
            try (var r = q.executeQuery()) {
                if (!r.next()) throw new SQLException("Prodotto non disponibile.");
                return metadata(r);
            }
        }
    }

    private static Metadata historical(Connection c, long product, Integer revision)
            throws SQLException {
        if (revision == null) return null;
        try (var q =
                c.prepareStatement(
                        "SELECT codice,descrizione,linea_id,colore_commerciale,note,attivo FROM"
                                + " TON.PRODOTTI_REVISIONI WHERE prodotto_id=? AND"
                                + " numero_revisione=?")) {
            q.setLong(1, product);
            q.setInt(2, revision);
            try (var r = q.executeQuery()) {
                return r.next() ? metadata(r) : null;
            }
        }
    }

    private static Metadata metadata(ResultSet r) throws SQLException {
        return new Metadata(
                r.getString(1),
                r.getString(2),
                (Long) r.getObject(3),
                r.getString(4),
                r.getString(5),
                r.getBoolean(6));
    }

    public static void verifySchema(Connection c) throws SQLException {
        try (var r =
                c.getMetaData()
                        .getColumns(null, "TON", "CONFIGURAZIONI_PRODOTTO", "ANAGRAFICA_JSON")) {
            if (!r.next() || r.getInt("DATA_TYPE") != Types.CLOB)
                throw new SQLException(
                        "Anagrafica della versione prodotto mancante.",
                        DatabaseSchema.INCOMPATIBLE_SCHEMA);
        }
    }
}
