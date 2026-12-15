package com.orodent.ecos.database;

import java.math.BigDecimal;
import java.sql.*;

/**
 * Shared recipe and layer invariants, checked on the caller's connection. Catalogue availability
 * and historical-lot selection remain separate policies.
 */
public final class TechnicalRules {
    private TechnicalRules() {}

    /** A complete recipe uses approved, active powders and totals 100% in every layer. */
    public static int requireComposition(Connection c, long id) throws SQLException {
        int count = layers(c, "COMPOSIZIONE_STRATI", "composizione_id", id, null);
        try (var q =
                c.prepareStatement(
                        "SELECT s.numero_strato,COALESCE(SUM(i.percentuale_massa),0) FROM"
                                + " TON.COMPOSIZIONE_STRATI s LEFT JOIN"
                                + " TON.COMPOSIZIONE_INGREDIENTI i ON"
                                + " i.composizione_id=s.composizione_id AND"
                                + " i.numero_strato=s.numero_strato WHERE s.composizione_id=?"
                                + " GROUP BY s.numero_strato")) {
            q.setLong(1, id);
            try (var r = q.executeQuery()) {
                while (r.next())
                    if (r.getBigDecimal(2).compareTo(new BigDecimal("100")) != 0)
                        throw invalid(
                                TechnicalEntity.COMPOSITION,
                                id,
                                "ogni strato deve totalizzare 100%");
            }
        }
        try (var q =
                c.prepareStatement(
                        "SELECT 1 FROM TON.COMPOSIZIONE_INGREDIENTI i JOIN"
                                + " TON.POLVERI_REVISIONI v ON"
                                + " v.polvere_revisione_id=i.polvere_revisione_id JOIN"
                                + " TON.POLVERI p ON p.polvere_id=v.polvere_id WHERE"
                                + " i.composizione_id=? AND (v.stato<>'APPROVATA' OR"
                                + " p.attivo=FALSE) FETCH FIRST ROW ONLY")) {
            q.setLong(1, id);
            try (var r = q.executeQuery()) {
                if (r.next())
                    throw invalid(
                            TechnicalEntity.COMPOSITION,
                            id,
                            "una scheda polvere non è approvata o la polvere è archiviata");
            }
        }
        return count;
    }

    public static int requireModel(Connection c, long id) throws SQLException {
        return layers(c, "MODELLO_STRATI", "modello_id", id, "percentuale_altezza");
    }

    /** Checks the physical structure without imposing today's powder availability. */
    public static void requireCompatibleLayers(Connection c, long composition, long model)
            throws SQLException {
        requireSameLayerCount(
                layers(c, "COMPOSIZIONE_STRATI", "composizione_id", composition, null),
                requireModel(c, model));
    }

    /** Full recipe validation for an explicitly approved production specification. */
    public static void requireProductionRecipe(Connection c, long composition, long model)
            throws SQLException {
        requireSameLayerCount(requireComposition(c, composition), requireModel(c, model));
    }

    private static void requireSameLayerCount(int composition, int model) {
        if (composition != model)
            throw new IllegalArgumentException(
                    "Composizione e modello devono avere lo stesso numero di strati.");
    }

    private static int layers(Connection c, String table, String key, long id, String mass)
            throws SQLException {
        try (var q =
                c.prepareStatement(
                        "SELECT COUNT(*),MIN(numero_strato),MAX(numero_strato)"
                                + (mass == null ? "" : ",SUM(" + mass + ")")
                                + " FROM TON."
                                + table
                                + " WHERE "
                                + key
                                + "=?")) {
            q.setLong(1, id);
            try (var r = q.executeQuery()) {
                r.next();
                int count = r.getInt(1);
                if (count == 0 || r.getInt(2) != 1 || r.getInt(3) != count)
                    throw new IllegalArgumentException(
                            "Strati mancanti o non consecutivi: " + table + " #" + id);
                if (mass != null && r.getBigDecimal(4).compareTo(new BigDecimal("100")) != 0)
                    throw new IllegalArgumentException(
                            "Le altezze degli strati devono totalizzare 100%: modello #" + id);
                return count;
            }
        }
    }

    private static IllegalArgumentException invalid(TechnicalEntity type, long id, String reason) {
        return new IllegalArgumentException(
                type.label + " #" + id + ": " + reason + ". Approvazione non applicata.");
    }
}
