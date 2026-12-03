package com.orodent.ecos.database;

import com.google.gson.*;
import com.orodent.ecos.core.math.FormulaProgram;

import java.sql.*;
import java.util.*;

/** Appends the exact inputs, results and text of one immutable measurement revision. */
public final class DiscElaborations {
    private DiscElaborations() {}

    public static void append(
            Connection c,
            long disc,
            int revision,
            String micrometer,
            String scale,
            Long ruleId,
            DiscMeasurements.Mapping mapping)
            throws SQLException {
        var values = new LinkedHashMap<String, Object>();
        Long marking = null;
        String text = null, inputs = null, outputs = null, error = null, state = "PARZIALE";
        try (var q =
                c.prepareStatement(
                        "SELECT"
                            + " d.articolo_codice,d.prodotto_codice,d.diametro_mm,d.altezza_mm,h.descrizione,l.codice,cp.marcatura_versione_id,d.articolo_stato_id"
                            + " FROM TON.DISCHI_PRODOTTI d JOIN TON.CARICO_DISCHI cd ON"
                            + " cd.disco_id=d.disco_id JOIN TON.LOTTI_COTTURA l ON"
                            + " l.lotto_id=cd.lotto_id LEFT JOIN TON.ARTICOLO_STATI s ON"
                            + " s.articolo_stato_id=d.articolo_stato_id LEFT JOIN"
                            + " TON.ARTICOLI_REVISIONI h ON h.articolo_id=s.articolo_id AND"
                            + " h.numero_revisione=s.numero_revisione LEFT JOIN"
                            + " TON.CONFIGURAZIONI_PRODOTTO cp ON"
                            + " cp.configurazione_id=d.specifica_prodotto_id WHERE d.disco_id=?")) {
            q.setLong(1, disc);
            try (var r = q.executeQuery()) {
                if (!r.next()) throw new IllegalArgumentException("Disco non disponibile.");
                values.put("codice_articolo", r.getString(1));
                values.put("codice_prodotto", r.getString(2));
                values.put("diametro_nominale", r.getBigDecimal(3));
                values.put("altezza_nominale", r.getBigDecimal(4));
                if (r.getObject(8) != null)
                    values.put(
                            "descrizione_articolo", Objects.requireNonNullElse(r.getString(5), ""));
                values.put("lotto", r.getString(6));
                marking = (Long) r.getObject(7);
            }
        }
        var identity = DiscTraceability.identity(c, disc);
        if (identity != null && identity.number() != null)
            values.put("numero_batch", identity.number().toString());
        if (!micrometer.isBlank() && !scale.isBlank()) {
            try {
                values.putAll(mapping.inputs(micrometer, scale));
                inputs = DiscMeasurements.json(values);
                CubatureRuleVersions.Version rule =
                        ruleId == null ? null : CubatureRuleVersions.load(c, ruleId);
                Map<String, java.math.BigDecimal> calculated =
                        rule == null
                                ? Map.of()
                                : FormulaProgram.compile(rule.formulas())
                                        .evaluate(
                                                (java.math.BigDecimal) values.get("D"),
                                                (java.math.BigDecimal) values.get("Dmax"),
                                                (java.math.BigDecimal) values.get("Hmedia"),
                                                (java.math.BigDecimal) values.get("P"));
                outputs = DiscMeasurements.json(calculated);
                values.putAll(calculated);
                if (marking != null) {
                    MarkingText.Template template;
                    try (var q =
                            c.prepareStatement(
                                    "SELECT testo,calcolo_versione_id,decimali,separatore FROM"
                                            + " TON.MARCATURA_VERSIONI WHERE"
                                            + " marcatura_versione_id=?")) {
                        q.setLong(1, marking);
                        try (var r = q.executeQuery()) {
                            if (!r.next())
                                throw new IllegalArgumentException(
                                        "Marcatura storica non disponibile.");
                            template =
                                    new MarkingText.Template(
                                            r.getString(1),
                                            (Long) r.getObject(2),
                                            MarkingText.formats(r.getString(3)),
                                            r.getString(4));
                        }
                    }
                    text =
                            MarkingText.render(
                                    template, template.ruleId() == null ? null : rule, values);
                }
                state = "COMPLETA";
            } catch (IllegalArgumentException failure) {
                if (marking != null)
                    throw new IllegalArgumentException(
                            "Disco "
                                    + Objects.toString(
                                            identity == null ? null : identity.number(),
                                            Long.toString(disc))
                                    + ": impossibile preparare la marcatura. "
                                    + failure.getMessage(),
                            failure);
                state = "ERRORE";
                error = failure.getMessage();
            }
        }
        try (var q =
                c.prepareStatement(
                        "INSERT INTO"
                            + " TON.DISCO_ELABORAZIONI(disco_id,misura_revisione,marcatura_versione_id,calcolo_versione_id,mappatura,ingressi,risultati,marcatura,stato,errore)"
                            + " VALUES (?,?,?,?,?,?,?,?,?,?)")) {
            q.setLong(1, disc);
            q.setInt(2, revision);
            q.setObject(3, marking, Types.BIGINT);
            q.setObject(4, ruleId, Types.BIGINT);
            q.setString(5, mapping.json());
            q.setString(6, inputs);
            q.setString(7, outputs);
            q.setString(8, text);
            q.setString(9, state);
            q.setString(
                    10, error == null ? null : error.substring(0, Math.min(error.length(), 1000)));
            q.executeUpdate();
        }
    }
}
