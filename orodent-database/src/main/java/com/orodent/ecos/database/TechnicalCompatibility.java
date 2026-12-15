package com.orodent.ecos.database;

import java.sql.*;

/** Rechecks every derived state inside the approval transaction, before publishing any head. */
final class TechnicalCompatibility {
    private TechnicalCompatibility() {}

    static void validate(Connection c, TechnicalEntity type, long id) throws SQLException {
        switch (type) {
            case COMPOSITION -> TechnicalRules.requireComposition(c, id);
            case DISK_MODEL -> TechnicalRules.requireModel(c, id);
            case MARKING -> {
                try (var q =
                        c.prepareStatement(
                                "SELECT r.stato FROM TON.MARCATURA_VERSIONI m JOIN"
                                        + " TON.REGOLA_CUBATURA_VERSIONI r ON"
                                        + " r.calcolo_versione_id=m.calcolo_versione_id WHERE"
                                        + " m.marcatura_versione_id=?")) {
                    q.setLong(1, id);
                    try (var r = q.executeQuery()) {
                        if (r.next() && !r.getString(1).equals("APPROVATA"))
                            throw invalid(type, id, "la regola di cubatura non è approvata");
                    }
                }
            }
            case PRODUCT -> product(c, id);
            default -> {}
        }
    }

    private static void product(Connection c, long id) throws SQLException {
        long composition, model, product;
        try (var q =
                c.prepareStatement(
                        "SELECT"
                            + " p.prodotto_id,p.composizione_id,p.modello_id,c.prodotto_id,c.stato,m.stato,r.stato,mv.calcolo_versione_id,p.calcolo_versione_id,e.stato,mv.stato"
                            + " FROM TON.CONFIGURAZIONI_PRODOTTO p JOIN TON.COMPOSIZIONI c ON"
                            + " c.composizione_id=p.composizione_id JOIN TON.MODELLI_DISCO m ON"
                            + " m.modello_id=p.modello_id LEFT JOIN TON.REGOLA_CUBATURA_VERSIONI r"
                            + " ON r.calcolo_versione_id=p.calcolo_versione_id LEFT JOIN"
                            + " TON.MARCATURA_VERSIONI mv ON"
                            + " mv.marcatura_versione_id=p.marcatura_versione_id LEFT JOIN"
                            + " TON.MODELLI_DOCUMENTO e ON"
                            + " e.modello_documento_id=p.etichetta_modello_id WHERE"
                            + " p.configurazione_id=?")) {
            q.setLong(1, id);
            try (var r = q.executeQuery()) {
                if (!r.next()) throw invalid(TechnicalEntity.PRODUCT, id, "riferimenti incompleti");
                product = r.getLong(1);
                composition = r.getLong(2);
                model = r.getLong(3);
                if (product != r.getLong(4))
                    throw invalid(
                            TechnicalEntity.PRODUCT,
                            id,
                            "la composizione appartiene a un altro prodotto");
                for (int col : new int[] {5, 6, 7})
                    if (!"APPROVATA".equals(r.getString(col)))
                        throw invalid(
                                TechnicalEntity.PRODUCT,
                                id,
                                "composizione, modello e regola devono essere approvati");
                for (int col : new int[] {10, 11})
                    if (r.getObject(col) != null && !"APPROVATA".equals(r.getString(col)))
                        throw invalid(
                                TechnicalEntity.PRODUCT, id, "etichetta o marcatura non approvata");
                if (r.getObject(8) != null && r.getLong(8) != r.getLong(9))
                    throw invalid(
                            TechnicalEntity.PRODUCT,
                            id,
                            "regola di marcatura diversa dal calcolo del prodotto");
            }
        }
        TechnicalRules.requireCompatibleLayers(c, composition, model);
        try (var q =
                c.prepareStatement(
                        "SELECT a.diametro_mm FROM TON.ARTICOLI a WHERE a.prodotto_id=? AND"
                            + " a.attivo=TRUE AND EXISTS(SELECT 1 FROM TON.MODELLO_DIAMETRI all_d"
                            + " WHERE all_d.modello_id=?) AND NOT EXISTS(SELECT 1 FROM"
                            + " TON.MODELLO_DIAMETRI d WHERE d.modello_id=? AND"
                            + " d.diametro_articolo_mm=a.diametro_mm)")) {
            q.setLong(1, product);
            q.setLong(2, model);
            q.setLong(3, model);
            try (var r = q.executeQuery()) {
                if (r.next())
                    throw invalid(
                            TechnicalEntity.PRODUCT,
                            id,
                            "diametro articolo "
                                    + r.getBigDecimal(1).stripTrailingZeros().toPlainString()
                                    + " mm non configurato nel modello");
            }
        }
    }

    private static IllegalArgumentException invalid(TechnicalEntity type, long id, String reason) {
        return new IllegalArgumentException(
                type.label + " #" + id + ": " + reason + ". Approvazione non applicata.");
    }
}
