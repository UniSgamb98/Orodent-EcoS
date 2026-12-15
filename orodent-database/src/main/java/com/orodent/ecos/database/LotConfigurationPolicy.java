package com.orodent.ecos.database;

import java.sql.*;
import java.util.Objects;

/**
 * Compatibility for an existing article/lot, distinct from approval of a new production version.
 * Approved historical references can outlive today's catalogue availability.
 */
final class LotConfigurationPolicy {
    private LotConfigurationPolicy() {}

    static boolean sameMetadata(ProductVersions.Metadata a, ProductVersions.Metadata b) {
        return a != null
                && b != null
                && Objects.equals(a.code(), b.code())
                && Objects.equals(a.description(), b.description())
                && Objects.equals(a.lineId(), b.lineId())
                && Objects.equals(a.color(), b.color())
                && Objects.requireNonNullElse(a.notes(), "")
                        .equals(Objects.requireNonNullElse(b.notes(), ""))
                && a.active() == b.active();
    }

    static boolean compatible(Connection c, long specification, long scope) throws SQLException {
        long model;
        // A stored approved specification may legitimately contain subsequently retired parts.
        // Validate the selected physical scope, without applying today's catalogue availability.
        try (var q =
                c.prepareStatement(
                        "SELECT p.prodotto_id,c.prodotto_id,(SELECT COUNT(*) FROM"
                                + " TON.COMPOSIZIONE_STRATI s WHERE"
                                + " s.composizione_id=p.composizione_id),(SELECT COUNT(*) FROM"
                                + " TON.MODELLO_STRATI s WHERE"
                                + " s.modello_id=p.modello_id),c.stato,m.stato,p.modello_id FROM"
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
                model = r.getLong(7);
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
}
