package com.orodent.ecos.ton.features.traceability;

import static org.junit.jupiter.api.Assertions.*;

import com.google.gson.*;
import com.orodent.ecos.database.*;

import org.junit.jupiter.api.*;

import java.sql.*;
import java.util.*;

class LotConfigurationTest {
    @Test
    void replacesOnlySelectedLotAndRecalculatesEverySavedReadingWithItsOriginalMapping()
            throws Exception {
        try (var f = new LotConfigurationFixture()) {
            f.source.db.withTransaction(
                    c -> {
                        try (var q = c.createStatement()) {
                            q.executeUpdate(
                                    "UPDATE TON.DISCO_ELABORAZIONI SET"
                                            + " mappatura='{\"D\":2,\"Dmax\":1,\"Hmedia\":3}' WHERE"
                                            + " disco_id="
                                            + f.source.first);
                            q.executeUpdate(
                                    "INSERT INTO"
                                        + " TON.CLARICOM_RIGHE(codice,disco_id,misura_revisione,riferimento_ciff,marcatura,stato,inviato_il)"
                                        + " VALUES ('ZR9814MSTA4_Z-OLD_1',"
                                            + f.source.first
                                            + ",2,'CIFF','MARCATURA SALVATA"
                                            + " r2','PRESENTE',CURRENT_TIMESTAMP)");
                        }
                        return null;
                    });
            var before = f.selection();
            var ids = before.discs();
            var raw = rawReadings(f);
            long history = f.count("STORICO_TECNICO"), events = f.count("CLARICOM_EVENTI");
            var result = f.apply(before, f.replacement, f.program);
            assertEquals(16, result.discs());
            assertEquals(1, result.recalculated());
            assertEquals(1, result.claricomPending());
            assertEquals(raw, rawReadings(f));
            assertEquals(history, f.count("STORICO_TECNICO"));
            assertEquals(events, f.count("CLARICOM_EVENTI"));
            assertEquals(ids, f.selection().discs());
            f.source.db.withConnection(
                    c -> {
                        var lookup =
                                DiscTraceability.lookup(c, before.article(), before.lot(), 1)
                                        .orElseThrow();
                        var root = JsonParser.parseString(lookup.common()).getAsJsonObject();
                        assertEquals(
                                f.replacement,
                                root.getAsJsonObject("identita")
                                        .get("specifica_prodotto_id")
                                        .getAsLong());
                        assertEquals(
                                f.program,
                                root.getAsJsonObject("identita").get("programma_id").getAsLong());
                        for (var plan : root.getAsJsonArray("produzioni"))
                            for (var format :
                                    plan.getAsJsonObject()
                                            .getAsJsonObject("piano_conservato")
                                            .getAsJsonArray("formats")) {
                                var article = format.getAsJsonObject().getAsJsonObject("article");
                                if (before.article().equals(article.get("code").getAsString()))
                                    assertEquals(
                                            f.replacement,
                                            article.get("specificationId").getAsLong());
                            }
                        assertEquals(2, lookup.measurements().size());
                        var latest =
                                JsonParser.parseString(lookup.measurements().getFirst())
                                        .getAsJsonObject();
                        assertTrue(latest.get("MARCATURA").getAsString().contains("R 112,61"));
                        try (var q = c.createStatement();
                                var r =
                                        q.executeQuery(
                                                "SELECT COUNT(*) FROM TON.DISCHI_PRODOTTI d WHERE"
                                                        + " d.specifica_prodotto_id="
                                                        + f.replacement
                                                        + " AND d.disco_id NOT IN (SELECT disco_id"
                                                        + " FROM TON.ARTICOLO_LOTTO_DISCHI WHERE"
                                                        + " lotto_articolo_id="
                                                        + f.scope
                                                        + ")")) {
                            r.next();
                            assertEquals(0, r.getInt(1));
                        }
                        try (var q = c.createStatement();
                                var r =
                                        q.executeQuery(
                                                "SELECT stato,marcatura FROM TON.CLARICOM_RIGHE")) {
                            r.next();
                            assertEquals("INVIA", r.getString(1));
                            assertTrue(r.getString(2).contains("R 112,61"));
                        }
                        var other =
                                DiscTraceability.lookup(c, before.article(), "A-NEW", null)
                                        .orElseThrow();
                        var otherFacts =
                                JsonParser.parseString(other.common())
                                        .getAsJsonObject()
                                        .getAsJsonObject("identita");
                        assertEquals(
                                f.original, otherFacts.get("specifica_prodotto_id").getAsLong());
                        assertEquals(1L, otherFacts.get("programma_id").getAsLong());
                        return null;
                    });
        }
    }

    @Test
    void keepsMetadataAndNotesLockedAndRejectsStaleOrUnapprovedSelections() throws Exception {
        try (var f = new LotConfigurationFixture()) {
            long changedNote = f.specification(f.rule, f.marking, "Nuove note", false);
            long changedName = f.specification(f.rule, f.marking, "", true);
            var selection = f.selection();
            assertTrue(selection.specifications().stream().anyMatch(v -> v.id() == f.replacement));
            assertFalse(
                    selection.specifications().stream()
                            .anyMatch(v -> v.id() == changedNote || v.id() == changedName));
            assertThrows(
                    IllegalArgumentException.class, () -> f.apply(selection, changedNote, null));
            assertThrows(
                    IllegalArgumentException.class, () -> f.apply(selection, changedName, null));
            assertThrows(IllegalArgumentException.class, () -> f.apply(selection, null, null));
            f.apply(selection, null, f.program);
            assertThrows(
                    IllegalArgumentException.class, () -> f.apply(selection, f.replacement, null));
            var next = f.selection();
            f.source.db.withTransaction(
                    c -> {
                        try (var q = c.createStatement()) {
                            q.executeUpdate(
                                    "UPDATE TON.CONFIGURAZIONI_PRODOTTO SET stato='RITIRATA' WHERE"
                                            + " configurazione_id="
                                            + f.replacement);
                        }
                        return null;
                    });
            assertThrows(IllegalArgumentException.class, () -> f.apply(next, f.replacement, null));
        }
    }

    @Test
    void formulaFailureRollsBackAllChangesAndDoesNotInventMissingHistoricalMappings()
            throws Exception {
        try (var f = new LotConfigurationFixture()) {
            long badRule =
                    f.source.db.withTransaction(
                            c ->
                                    CubatureRuleVersions.save(
                                                    c,
                                                    null,
                                                    null,
                                                    new CubatureRuleCatalogue.Draft(
                                                            "BAD", "Errore", "", true),
                                                    "D / (Hmedia - Hmedia) = risultato",
                                                    true)
                                            .selected()
                                            .id());
            long bad = f.specification(badRule, null, "", false);
            var before = f.selection();
            String original = before.saved();
            var raw = rawReadings(f);
            assertThrows(IllegalArgumentException.class, () -> f.apply(before, bad, f.program));
            assertEquals(original, f.selection().saved());
            assertEquals(raw, rawReadings(f));
            f.source.db.withTransaction(
                    c -> {
                        try (var q = c.createStatement()) {
                            q.executeUpdate(
                                    "DELETE FROM TON.DISCO_ELABORAZIONI WHERE disco_id="
                                            + f.source.first);
                        }
                        return null;
                    });
            assertThrows(
                    IllegalArgumentException.class,
                    () -> f.apply(f.selection(), f.replacement, null));
            assertEquals(original, f.selection().saved());
        }
    }

    @Test
    void programChangeDoesNotRecalculateOrTouchOtherArticlesSharingTheCycle() throws Exception {
        try (var f = new LotConfigurationFixture()) {
            var before = f.selection();
            var raw = rawReadings(f);
            assertTrue(
                    before.programs().stream()
                            .filter(p -> p.id() == f.program)
                            .findFirst()
                            .orElseThrow()
                            .warnings()
                            .contains("Programma di sinterizzazione modificato"));
            assertTrue(
                    before.specifications().stream()
                            .filter(p -> p.id() == f.replacement)
                            .findFirst()
                            .orElseThrow()
                            .warnings()
                            .isEmpty());
            assertEquals(0, f.apply(before, null, f.program).recalculated());
            assertEquals(raw, rawReadings(f));
            f.source.db.withConnection(
                    c -> {
                        var chosen =
                                DiscTraceability.lookup(c, before.article(), before.lot(), null)
                                        .orElseThrow();
                        var other =
                                DiscTraceability.lookup(c, "ZR9818MSTA4", before.lot(), null)
                                        .orElseThrow();
                        assertEquals(f.program, LotConfiguration.program(chosen.common(), 1, 1));
                        assertEquals(1, LotConfiguration.program(other.common(), 1, 1));
                        return null;
                    });
        }
    }

    @Test
    void historicalLotReplacementAllowsRetiredPartsWithoutReapplyingCatalogueAvailability()
            throws Exception {
        try (var f = new LotConfigurationFixture()) {
            f.source.db.withTransaction(
                    c -> {
                        try (var q = c.createStatement()) {
                            q.executeUpdate("UPDATE TON.COMPOSIZIONI SET stato='RITIRATA'");
                            q.executeUpdate("UPDATE TON.MODELLI_DISCO SET stato='RITIRATA'");
                            q.executeUpdate("UPDATE TON.POLVERI SET attivo=FALSE");
                        }
                        return null;
                    });
            // A new approval must reject the archived powder; a historical lot keeps its
            // references.
            assertThrows(
                    IllegalArgumentException.class,
                    () ->
                            f.source.db.withConnection(
                                    c -> {
                                        TechnicalRules.requireProductionRecipe(c, 1, 1);
                                        return null;
                                    }));
            var before = f.selection();
            assertTrue(before.specifications().stream().anyMatch(v -> v.id() == f.replacement));
            assertEquals(1, f.apply(before, f.replacement, null).recalculated());
        }
    }

    @Test
    void aLateClaricomFailureRollsBackConfigurationAndRecalculatedReadingsTogether()
            throws Exception {
        try (var f = new LotConfigurationFixture()) {
            f.source.db.withTransaction(
                    c -> {
                        try (var q = c.createStatement()) {
                            q.executeUpdate(
                                    "INSERT INTO TON.CLARICOM_RIGHE"
                                        + "(codice,disco_id,misura_revisione,riferimento_ciff,marcatura,stato,inviato_il)"
                                        + " VALUES ('ROLLBACK',"
                                            + f.source.first
                                            + ",2,'CIFF','MARCATURA SALVATA"
                                            + " r2','PRESENTE',CURRENT_TIMESTAMP)");
                            q.executeUpdate(
                                    "ALTER TABLE TON.CLARICOM_RIGHE ADD CONSTRAINT"
                                            + " ck_test_queue_reject CHECK (stato<>'INVIA')");
                        }
                        return null;
                    });
            var before = f.selection();
            var raw = rawReadings(f);
            var elaborations =
                    rows(
                            f,
                            "SELECT * FROM TON.DISCO_ELABORAZIONI ORDER BY"
                                    + " disco_id,misura_revisione");
            var discReferences =
                    rows(
                            f,
                            "SELECT disco_id,specifica_prodotto_id FROM TON.DISCHI_PRODOTTI ORDER"
                                    + " BY disco_id");
            var queue = rows(f, "SELECT * FROM TON.CLARICOM_RIGHE ORDER BY codice");

            var failure =
                    assertThrows(
                            RuntimeException.class,
                            () -> f.apply(before, f.replacement, f.program));
            assertInstanceOf(SQLException.class, failure.getCause());
            assertEquals("23513", ((SQLException) failure.getCause()).getSQLState());
            assertEquals(before, f.selection());
            assertEquals(raw, rawReadings(f));
            assertEquals(
                    elaborations,
                    rows(
                            f,
                            "SELECT * FROM TON.DISCO_ELABORAZIONI ORDER BY"
                                    + " disco_id,misura_revisione"));
            assertEquals(
                    discReferences,
                    rows(
                            f,
                            "SELECT disco_id,specifica_prodotto_id FROM TON.DISCHI_PRODOTTI ORDER"
                                    + " BY disco_id"));
            assertEquals(queue, rows(f, "SELECT * FROM TON.CLARICOM_RIGHE ORDER BY codice"));
        }
    }

    @Test
    void explicitCompositionAndModelReplacementsShowBothWarnings() throws Exception {
        try (var f = new LotConfigurationFixture()) {
            f.source.db.withTransaction(
                    c -> {
                        try (var q = c.createStatement()) {
                            q.executeUpdate(
                                    "INSERT INTO"
                                        + " TON.COMPOSIZIONI(prodotto_id,numero_versione,stato,approvato_il)"
                                        + " VALUES (1,99,'APPROVATA',CURRENT_TIMESTAMP)");
                            q.executeUpdate(
                                    "INSERT INTO TON.COMPOSIZIONE_STRATI SELECT"
                                        + " 2,numero_strato,nome FROM TON.COMPOSIZIONE_STRATI WHERE"
                                        + " composizione_id=1");
                            q.executeUpdate(
                                    "INSERT INTO TON.COMPOSIZIONE_INGREDIENTI SELECT"
                                        + " 2,numero_strato,polvere_revisione_id,percentuale_massa"
                                        + " FROM TON.COMPOSIZIONE_INGREDIENTI WHERE"
                                        + " composizione_id=1");
                            q.executeUpdate(
                                    "INSERT INTO"
                                        + " TON.MODELLI_DISCO(codice,numero_versione,diametro_pressatura_mm,sovramateriale_superiore_mm,sovramateriale_inferiore_mm,pressione_kg_cm2,grammi_per_mm,stato,approvato_il)"
                                        + " SELECT"
                                        + " 'ALT',1,diametro_pressatura_mm,sovramateriale_superiore_mm,sovramateriale_inferiore_mm,pressione_kg_cm2,grammi_per_mm,'APPROVATA',CURRENT_TIMESTAMP"
                                        + " FROM TON.MODELLI_DISCO WHERE modello_id=1");
                            q.executeUpdate(
                                    "INSERT INTO TON.MODELLO_STRATI SELECT"
                                            + " 2,numero_strato,percentuale_altezza FROM"
                                            + " TON.MODELLO_STRATI WHERE modello_id=1");
                            q.executeUpdate(
                                    "INSERT INTO"
                                        + " TON.MODELLO_DIAMETRI(modello_id,diametro_articolo_mm,grammi_per_mm,stampo_id,stampo_revisione,codice,nome,diametro_mm,stampo_versione_id)"
                                        + " SELECT"
                                        + " 2,diametro_articolo_mm,grammi_per_mm,stampo_id,stampo_revisione,codice,nome,diametro_mm,stampo_versione_id"
                                        + " FROM TON.MODELLO_DIAMETRI WHERE modello_id=1");
                            q.executeUpdate(
                                    "UPDATE TON.CONFIGURAZIONI_PRODOTTO SET"
                                        + " composizione_id=2,modello_id=2 WHERE configurazione_id="
                                            + f.replacement);
                        }
                        return null;
                    });
            var choice =
                    f.selection().specifications().stream()
                            .filter(c -> c.id() == f.replacement)
                            .findFirst()
                            .orElseThrow();
            assertEquals(
                    List.of("Composizione modificata", "Modello disco modificato"),
                    choice.warnings());
        }
    }

    private static List<String> rawReadings(LotConfigurationFixture f) {
        return rows(
                f,
                "SELECT"
                    + " disco_id,numero_revisione,micrometro,bilancia,registrato_il,operatore_id,operatore_nome"
                    + " FROM TON.DISCO_MISURE_REVISIONI ORDER BY disco_id,numero_revisione");
    }

    private static List<String> rows(LotConfigurationFixture f, String sql) {
        return f.source.db.withConnection(
                c -> {
                    var saved = new ArrayList<String>();
                    try (var q = c.createStatement();
                            var r = q.executeQuery(sql)) {
                        while (r.next()) {
                            var line = new ArrayList<String>();
                            for (int i = 1; i <= r.getMetaData().getColumnCount(); i++)
                                line.add(Objects.toString(r.getString(i), ""));
                            saved.add(String.join("|", line));
                        }
                    }
                    return saved;
                });
    }
}
