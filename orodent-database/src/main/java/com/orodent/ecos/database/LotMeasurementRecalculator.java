package com.orodent.ecos.database;

import com.google.gson.JsonParser;

import java.sql.*;
import java.util.ArrayList;

/** Reprocesses saved readings with their original instrument mapping; never commits. */
final class LotMeasurementRecalculator {
    private LotMeasurementRecalculator() {}

    private record Reading(
            long disc, int revision, String micrometer, String scale, String mapping) {}

    static int recalculate(Connection c, long scope, long specification) throws SQLException {
        var readings = new ArrayList<Reading>();
        try (var q =
                c.prepareStatement(
                        "SELECT m.disco_id,m.numero_revisione,m.micrometro,m.bilancia,e.mappatura"
                            + " FROM TON.DISCO_MISURE_REVISIONI m LEFT JOIN TON.DISCO_ELABORAZIONI"
                            + " e ON e.disco_id=m.disco_id AND"
                            + " e.misura_revisione=m.numero_revisione WHERE m.disco_id IN (SELECT"
                            + " disco_id FROM TON.ARTICOLO_LOTTO_DISCHI WHERE lotto_articolo_id=?)"
                            + " ORDER BY m.disco_id,m.numero_revisione")) {
            q.setLong(1, scope);
            try (var r = q.executeQuery()) {
                while (r.next())
                    readings.add(
                            new Reading(
                                    r.getLong(1),
                                    r.getInt(2),
                                    r.getString(3),
                                    r.getString(4),
                                    r.getString(5)));
            }
        }
        Long rule = LotConfigurationRepository.reference(c, specification, "calcolo_versione_id");
        for (var reading : readings) {
            DiscMeasurements.Mapping mapping;
            if (reading.mapping() == null) {
                if (!reading.micrometer().isBlank() && !reading.scale().isBlank())
                    throw invalid(
                            "Disco "
                                    + reading.disc()
                                    + ": manca la corrispondenza storica delle colonne degli"
                                    + " strumenti. Salva le misure con la mappatura corretta prima"
                                    + " di ricalcolare.");
                mapping = DiscMeasurements.Mapping.standard();
            } else {
                var m = JsonParser.parseString(reading.mapping()).getAsJsonObject();
                mapping =
                        new DiscMeasurements.Mapping(
                                m.get("D").getAsInt(),
                                m.has("Dmax") && !m.get("Dmax").isJsonNull()
                                        ? m.get("Dmax").getAsInt()
                                        : null,
                                m.get("Hmedia").getAsInt());
            }
            try (var q =
                    c.prepareStatement(
                            "DELETE FROM TON.DISCO_ELABORAZIONI WHERE disco_id=? AND"
                                    + " misura_revisione=?")) {
                q.setLong(1, reading.disc());
                q.setInt(2, reading.revision());
                q.executeUpdate();
            }
            try (var q =
                    c.prepareStatement(
                            "UPDATE TON.DISCO_MISURE_REVISIONI SET calcolo_versione_id=? WHERE"
                                    + " disco_id=? AND numero_revisione=?")) {
                q.setObject(1, rule, Types.BIGINT);
                q.setLong(2, reading.disc());
                q.setInt(3, reading.revision());
                q.executeUpdate();
            }
            DiscElaborations.append(
                    c,
                    reading.disc(),
                    reading.revision(),
                    reading.micrometer(),
                    reading.scale(),
                    rule,
                    mapping);
            try (var q =
                    c.prepareStatement(
                            "SELECT stato,errore FROM TON.DISCO_ELABORAZIONI WHERE disco_id=? AND"
                                    + " misura_revisione=?")) {
                q.setLong(1, reading.disc());
                q.setInt(2, reading.revision());
                try (var r = q.executeQuery()) {
                    r.next();
                    if ("ERRORE".equals(r.getString(1)))
                        throw invalid("Disco " + reading.disc() + ": " + r.getString(2));
                }
            }
        }
        return (int) readings.stream().map(Reading::disc).distinct().count();
    }

    private static IllegalArgumentException invalid(String text) {
        return new IllegalArgumentException(text);
    }
}
