package com.orodent.ecos.database;

import java.math.BigDecimal;
import java.sql.*;

/** Rechecks every derived state inside the approval transaction, before publishing any head. */
final class TechnicalCompatibility {
    private TechnicalCompatibility() {}

    static void validate(Connection c, TechnicalEntity type, long id) throws SQLException {
        switch (type) {
            case COMPOSITION -> {
                layers(c, "COMPOSIZIONE_STRATI", "composizione_id", id, null);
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
                                throw invalid(type, id, "ogni strato deve totalizzare 100%");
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
                                    type,
                                    id,
                                    "una scheda polvere non è approvata o la polvere è archiviata");
                    }
                }
            }
            case DISK_MODEL -> layers(c, "MODELLO_STRATI", "modello_id", id, "percentuale_altezza");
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
        int first = layers(c, "COMPOSIZIONE_STRATI", "composizione_id", composition, null);
        int second = layers(c, "MODELLO_STRATI", "modello_id", model, "percentuale_altezza");
        if (first != second)
            throw invalid(
                    TechnicalEntity.PRODUCT,
                    id,
                    "strati della composizione e del modello incompatibili");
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
