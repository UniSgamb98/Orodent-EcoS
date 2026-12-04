package com.orodent.ecos.misurazioni.claricom;

import com.orodent.ecos.misurazioni.jobs.model.MeasurementJobs.*;

import java.sql.*;

/** Shared identity and immutable text used by both DB_1.xls and the marking sheet. */
public final class ClaricomDisc {
    private ClaricomDisc() {}

    public static String identifier(Job job, Reading reading) {
        if (reading.discNumber() == null || reading.discNumber() < 1)
            throw new IllegalArgumentException(
                    "Numero storico del disco non disponibile: impossibile generare"
                        + " l’identificativo Claricom.");
        return job.article() + "_" + job.lot() + "_" + reading.discNumber();
    }

    public static String savedMarking(Connection c, Reading reading) throws SQLException {
        if (!reading.complete()) return null;
        try (var q =
                c.prepareStatement(
                        "SELECT marcatura FROM TON.DISCO_ELABORAZIONI WHERE disco_id=? AND"
                            + " misura_revisione=? AND stato='COMPLETA'")) {
            q.setLong(1, reading.discId());
            q.setInt(2, reading.revision());
            try (var r = q.executeQuery()) {
                return r.next() ? r.getString(1) : null;
            }
        }
    }
}
