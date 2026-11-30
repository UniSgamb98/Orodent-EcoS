package com.orodent.ecos.database;

import java.sql.*;
import java.util.*;

/**
 * Backfills only states actually available. Legacy causes and old mould versions are not inferred.
 */
final class TechnicalHistoryMigration {
    private TechnicalHistoryMigration() {}

    static void apply(Connection c) throws SQLException {
        try (var q = c.createStatement()) {
            q.executeUpdate(
                    "INSERT INTO TON.ARTICOLO_STATI(articolo_id,numero_revisione,creato_il) SELECT"
                        + " h.articolo_id,h.numero_revisione,h.registrato_il FROM"
                        + " TON.ARTICOLI_REVISIONI h WHERE NOT EXISTS (SELECT 1 FROM"
                        + " TON.ARTICOLO_STATI s WHERE s.articolo_id=h.articolo_id AND"
                        + " s.numero_revisione=h.numero_revisione)");
        }
        var history = new TechnicalHistory(c);
        var operation = history.legacy();
        for (var type : TechnicalEntity.values()) {
            var ids = new ArrayList<Long>();
            String order =
                    type == TechnicalEntity.ARTICLE
                            ? "numero_revisione"
                            : "numero_versione"
                                    + (type.revisionColumn == null
                                            ? ""
                                            : "," + type.revisionColumn);
            try (var q = c.createStatement();
                    var r =
                            q.executeQuery(
                                    "SELECT "
                                            + type.key
                                            + " FROM TON."
                                            + type.table
                                            + " ORDER BY "
                                            + order)) {
                while (r.next()) ids.add(r.getLong(1));
            }
            for (long id : ids) {
                var entry = history.find(type, id);
                if (entry == null) entry = history.record(type, id, operation, false);
                // The actual product default may deliberately be an older approved version.
                if (type == TechnicalEntity.PRODUCT) {
                    try (var q =
                            c.prepareStatement(
                                    "SELECT 1 FROM TON.PRODOTTI WHERE prodotto_id=? AND"
                                            + " configurazione_predefinita_id=?")) {
                        q.setString(1, entry.family());
                        q.setLong(2, id);
                        try (var r = q.executeQuery()) {
                            if (r.next()) history.activate(entry);
                        }
                    }
                } else if (Set.of("APPROVATA", "REGISTRATA").contains(entry.state()))
                    history.activate(entry);
            }
        }
    }
}
