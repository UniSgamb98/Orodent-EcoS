package com.orodent.ecos.database;

import java.sql.*;

/**
 * Queues existing active Claricom rows in the caller's transaction, without writing the XLS file.
 */
final class LotClaricomQueue {
    private LotClaricomQueue() {}

    static int refresh(Connection c, long scope) throws SQLException {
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
            q.setLong(1, scope);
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
            q.setLong(1, scope);
            return withdrawn + q.executeUpdate();
        }
    }
}
