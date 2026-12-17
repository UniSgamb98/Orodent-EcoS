package com.orodent.ecos.database;

import static com.orodent.ecos.database.TechnicalEntity.*;

import static org.junit.jupiter.api.Assertions.*;

import com.orodent.ecos.core.ConnectionProvider;

import org.junit.jupiter.api.*;

import java.sql.*;
import java.util.*;

class TechnicalApprovalsTest {
    private String url, previousLog;
    private ConnectionProvider db;

    @BeforeEach
    void setup() {
        previousLog = System.getProperty("derby.stream.error.file");
        System.setProperty("derby.stream.error.file", "target/technical-approvals-derby.log");
        url = "jdbc:derby:memory:technical_" + UUID.randomUUID().toString().replace("-", "");
        db =
                () -> {
                    try {
                        return DriverManager.getConnection(url + ";create=true", "APP", "pw");
                    } catch (SQLException e) {
                        throw new IllegalStateException(e);
                    }
                };
        new DatabaseSchema(db).initialize();
        db.withTransaction(
                c -> {
                    CubatureRuleVersions.save(
                            c,
                            null,
                            null,
                            new CubatureRuleCatalogue.Draft("RULE", "Calcolo", "", true),
                            "D / Hmedia = fattore",
                            true);
                    sql(
                            c,
                            "INSERT INTO TON.LINEE(codice,nome) VALUES ('LINE','Linea')",
                            "INSERT INTO"
                                + " TON.PRODOTTI(codice,descrizione,linea_id,colore_commerciale)"
                                + " VALUES ('PROD','Prodotto',1,'A1')",
                            "INSERT INTO TON.ARTICOLI(codice,prodotto_id,diametro_mm,altezza_mm)"
                                    + " VALUES ('ART1',1,98,16),('ART2',1,98,18)",
                            "INSERT INTO TON.POLVERI(codice,nome,colore) VALUES"
                                    + " ('WHITE','Polvere','BIANCA')",
                            "INSERT INTO"
                                + " TON.POLVERI_REVISIONI(polvere_id,numero_versione,classe_ittria_y,stato,approvato_il)"
                                + " VALUES (1,1,4,'APPROVATA',CURRENT_TIMESTAMP)",
                            "INSERT INTO"
                                + " TON.POLVERE_OSSIDI(polvere_revisione_id,ossido_codice,percentuale_massa)"
                                + " VALUES (1,'Y2O3',7)",
                            "INSERT INTO"
                                + " TON.COMPOSIZIONI(prodotto_id,numero_versione,stato,approvato_il)"
                                + " VALUES (1,1,'APPROVATA',CURRENT_TIMESTAMP)",
                            "INSERT INTO TON.COMPOSIZIONE_STRATI(composizione_id,numero_strato,nome) VALUES (1,1,'Unico')",
                            "INSERT INTO TON.COMPOSIZIONE_INGREDIENTI(composizione_id,numero_strato,polvere_revisione_id,percentuale_massa) VALUES (1,1,1,100)",
                            "INSERT INTO"
                                + " TON.MODELLI_DISCO(codice,numero_versione,diametro_pressatura_mm,sovramateriale_superiore_mm,sovramateriale_inferiore_mm,pressione_kg_cm2,grammi_per_mm,stato,approvato_il)"
                                + " VALUES"
                                + " ('MODEL',1,98,1,1,1000,20,'APPROVATA',CURRENT_TIMESTAMP)",
                            "INSERT INTO TON.MODELLO_STRATI VALUES (1,1,100)",
                            "INSERT INTO TON.STAMPI(codice,nome,diametro_mm) VALUES"
                                    + " ('S98','Stampo',98)",
                            "INSERT INTO"
                                + " TON.STAMPO_VERSIONI(stampo_id,numero_versione,stato,diametro_mm,approvato_il)"
                                + " VALUES (1,1,'APPROVATA',98,CURRENT_TIMESTAMP)",
                            "INSERT INTO"
                                + " TON.MODELLO_DIAMETRI(modello_id,diametro_articolo_mm,grammi_per_mm,stampo_id,stampo_revisione,codice,nome,diametro_mm)"
                                + " VALUES (1,98,20,1,1,'S98','Stampo',98)",
                            "INSERT INTO TON.MODELLI_MARCATURA(codice) VALUES ('DORSO')",
                            "INSERT INTO"
                                + " TON.MARCATURA_VERSIONI(modello_id,numero_versione,numero_revisione,stato,nome,descrizione,attivo,testo,calcolo_versione_id,decimali,separatore)"
                                + " VALUES (1,1,1,'APPROVATA','Dorso','',TRUE,'LOT"
                                + " {lotto}',1,'{}',',')",
                            "INSERT INTO"
                                + " TON.CONFIGURAZIONI_PRODOTTO(prodotto_id,numero_versione,composizione_id,modello_id,versione_calcolo,calcolo_versione_id,marcatura_versione_id,stato,approvato_il)"
                                + " VALUES (1,1,1,1,'RULE',1,1,'APPROVATA',CURRENT_TIMESTAMP)",
                            "UPDATE TON.PRODOTTI SET configurazione_predefinita_id=1 WHERE"
                                    + " prodotto_id=1",
                            "INSERT INTO"
                                + " TON.PRODOTTI_REVISIONI(prodotto_id,numero_revisione,codice,descrizione,linea_id,linea_codice,colore_commerciale,attivo,configurazione_predefinita_id,specifiche_da_verificare,origine)"
                                + " VALUES"
                                + " (1,1,'PROD','Prodotto',1,'LINE','A1',TRUE,1,FALSE,'CREAZIONE')",
                            "INSERT INTO"
                                + " TON.ARTICOLI_REVISIONI(articolo_id,numero_revisione,codice,prodotto_id,prodotto_codice,linea_id,linea_codice,colore_commerciale,diametro_mm,altezza_mm,attivo,origine)"
                                + " SELECT"
                                + " articolo_id,1,codice,1,'PROD',1,'LINE','A1',diametro_mm,altezza_mm,TRUE,'CREAZIONE'"
                                + " FROM TON.ARTICOLI");
                    TechnicalHistoryMigration.apply(c);
                    return null;
                });
    }

    @AfterEach
    void close() throws Exception {
        try {
            DriverManager.getConnection(url + ";drop=true", "APP", "pw");
        } catch (SQLException e) {
            assertEquals("08006", e.getSQLState());
        } finally {
            if (previousLog == null) System.clearProperty("derby.stream.error.file");
            else System.setProperty("derby.stream.error.file", previousLog);
        }
    }

    @Test
    void powderApprovalRevisesRecipeProductAndArticlesWithoutChangingOriginalIds() {
        var report =
                db.withTransaction(
                        c -> {
                            sql(
                                    c,
                                    "INSERT INTO"
                                        + " TON.POLVERI_REVISIONI(polvere_id,numero_versione,classe_ittria_y,stato,approvato_il)"
                                        + " VALUES (1,2,5,'APPROVATA',CURRENT_TIMESTAMP)");
                            return new TechnicalApprovals(c)
                                    .approve(POWDER, 2, (connection, type, id) -> {});
                        });
        assertEquals(4, report.revisions().size());
        assertTrue(
                report.revisions().stream().allMatch(e -> e.origin().equals("Polvere WHITE · v2")));
        assertEquals(
                Set.of(COMPOSITION, PRODUCT, ARTICLE),
                new HashSet<>(
                        report.revisions().stream().map(TechnicalHistory.Entry::type).toList()));
        assertEquals(
                1,
                number(
                        "SELECT polvere_revisione_id FROM TON.COMPOSIZIONE_INGREDIENTI WHERE"
                                + " composizione_id=1"));
        assertEquals(
                2,
                number(
                        "SELECT polvere_revisione_id FROM TON.COMPOSIZIONE_INGREDIENTI WHERE"
                                + " composizione_id=2"));
        assertEquals(
                1,
                number(
                        "SELECT composizione_id FROM TON.CONFIGURAZIONI_PRODOTTO WHERE"
                                + " configurazione_id=1"));
        assertEquals(
                2,
                number(
                        "SELECT configurazione_predefinita_id FROM TON.PRODOTTI WHERE"
                                + " prodotto_id=1"));
        assertEquals(2, number("SELECT versione_modifica FROM TON.ARTICOLI WHERE articolo_id=1"));
        assertEquals(
                2,
                number(
                        "SELECT specifica_prodotto_id FROM TON.ARTICOLO_STATI WHERE articolo_id=1"
                                + " AND numero_revisione=2"));
        db.withConnection(
                c -> {
                    var history = new TechnicalHistory(c);
                    var entries = history.list(PRODUCT, "1");
                    assertEquals(2, entries.size());
                    assertEquals(1, entries.getFirst().version());
                    assertEquals(2, entries.getFirst().revision());
                    assertTrue(
                            history.list(ARTICLE, "1").stream().allMatch(e -> e.version() == null));
                    var again = new TechnicalApprovals(c).report(POWDER, 2);
                    assertEquals(report.revisions(), again.revisions());
                    return null;
                });
    }

    @Test
    void powderChangesReachTheOlderRecipeVersionStillUsedByTheCurrentProduct() {
        db.withTransaction(
                c -> {
                    sql(
                            c,
                            "INSERT INTO TON.POLVERI(codice,nome,colore) VALUES"
                                + " ('OTHER','Altra','BIANCA')",
                            "INSERT INTO"
                                + " TON.POLVERI_REVISIONI(polvere_id,numero_versione,classe_ittria_y,stato,approvato_il)"
                                + " VALUES (2,1,4,'APPROVATA',CURRENT_TIMESTAMP)",
                            "INSERT INTO"
                                + " TON.COMPOSIZIONI(prodotto_id,numero_versione,stato,approvato_il)"
                                + " VALUES (1,2,'APPROVATA',CURRENT_TIMESTAMP)",
                            "INSERT INTO TON.COMPOSIZIONE_STRATI(composizione_id,numero_strato,nome) VALUES (2,1,'Unico')",
                            "INSERT INTO TON.COMPOSIZIONE_INGREDIENTI(composizione_id,numero_strato,polvere_revisione_id,percentuale_massa) VALUES (2,1,2,100)");
                    TechnicalHistoryMigration.apply(c);
                    return null;
                });
        var report =
                db.withTransaction(
                        c -> {
                            sql(
                                    c,
                                    "INSERT INTO"
                                        + " TON.POLVERI_REVISIONI(polvere_id,numero_versione,classe_ittria_y,stato,approvato_il)"
                                        + " VALUES (1,2,4,'APPROVATA',CURRENT_TIMESTAMP)");
                            return new TechnicalApprovals(c).approve(POWDER, 3);
                        });
        assertEquals(4, report.revisions().size());
        var recipe =
                report.revisions().stream()
                        .filter(e -> e.type() == COMPOSITION)
                        .findFirst()
                        .orElseThrow();
        assertEquals(1, recipe.version());
        assertEquals(2, recipe.revision());
        assertEquals(
                recipe.entityId(),
                number(
                        "SELECT composizione_id FROM TON.CONFIGURAZIONI_PRODOTTO WHERE"
                            + " configurazione_id=2"));
        assertEquals(
                3,
                number(
                        "SELECT polvere_revisione_id FROM TON.COMPOSIZIONE_INGREDIENTI WHERE"
                            + " composizione_id="
                                + recipe.entityId()));
        assertEquals(
                2,
                db.withConnection(c -> new TechnicalHistory(c).current(COMPOSITION, "1"))
                        .entityId());
    }

    @Test
    void ruleChangesReviseTheMarkingActuallyUsedWithoutReplacingTheNewerFamilyHead() {
        db.withTransaction(
                c -> {
                    CubatureRuleVersions.save(
                            c,
                            null,
                            null,
                            new CubatureRuleCatalogue.Draft("OTHER", "Altro calcolo", "", true),
                            "D = altro",
                            true);
                    sql(
                            c,
                            "INSERT INTO"
                                + " TON.MARCATURA_VERSIONI(modello_id,numero_versione,numero_revisione,stato,nome,descrizione,attivo,testo,calcolo_versione_id,decimali,separatore)"
                                + " VALUES (1,2,1,'APPROVATA','Dorso"
                                + " diverso','',TRUE,'{codice_articolo}',2,'{}',',')");
                    TechnicalHistoryMigration.apply(c);
                    return null;
                });
        var report =
                db.withTransaction(
                        c -> {
                            sql(
                                    c,
                                    "INSERT INTO"
                                        + " TON.REGOLA_CUBATURA_VERSIONI(regola_id,numero_versione,numero_revisione,stato,codice,nome,descrizione,attivo,formule)"
                                        + " VALUES (1,2,1,'APPROVATA','RULE','Calcolo','',TRUE,'D /"
                                        + " Hmedia = fattore')");
                            return new TechnicalApprovals(c).approve(CALCULATION, 3);
                        });
        assertEquals(4, report.revisions().size());
        var marking =
                report.revisions().stream()
                        .filter(e -> e.type() == MARKING)
                        .findFirst()
                        .orElseThrow();
        assertEquals(1, marking.version());
        assertEquals(2, marking.revision());
        assertEquals(
                marking.entityId(),
                number(
                        "SELECT marcatura_versione_id FROM TON.CONFIGURAZIONI_PRODOTTO WHERE"
                            + " configurazione_id=2"));
        assertEquals(
                3,
                number(
                        "SELECT calcolo_versione_id FROM TON.CONFIGURAZIONI_PRODOTTO WHERE"
                            + " configurazione_id=2"));
        assertEquals(
                2,
                db.withConnection(c -> new TechnicalHistory(c).current(MARKING, "1")).entityId());
    }

    @Test
    void approvingAMarkingAlsoAdoptsItsChosenCalculationInCurrentProducts() {
        var report =
                db.withTransaction(
                        c -> {
                            CubatureRuleVersions.save(
                                    c,
                                    null,
                                    null,
                                    new CubatureRuleCatalogue.Draft(
                                            "OTHER", "Altro calcolo", "", true),
                                    "D = altro",
                                    true);
                            sql(
                                    c,
                                    "INSERT INTO"
                                        + " TON.MARCATURA_VERSIONI(modello_id,numero_versione,numero_revisione,stato,nome,descrizione,attivo,testo,calcolo_versione_id,decimali,separatore)"
                                        + " VALUES (1,2,1,'APPROVATA','Dorso"
                                        + " diverso','',TRUE,'{codice_articolo}',2,'{}',',')");
                            return new TechnicalApprovals(c).approve(MARKING, 2);
                        });
        assertEquals(3, report.revisions().size());
        assertEquals(
                2,
                number(
                        "SELECT calcolo_versione_id FROM TON.CONFIGURAZIONI_PRODOTTO WHERE"
                            + " configurazione_id=2"));
        assertEquals(
                2,
                number(
                        "SELECT marcatura_versione_id FROM TON.CONFIGURAZIONI_PRODOTTO WHERE"
                            + " configurazione_id=2"));
        assertEquals(
                1,
                number(
                        "SELECT calcolo_versione_id FROM TON.CONFIGURAZIONI_PRODOTTO WHERE"
                            + " configurazione_id=1"));
    }

    @Test
    void aggregateReadersShareALockAndApprovalsWaitUntilBothSnapshotsFinish() throws Exception {
        var worker = java.util.concurrent.Executors.newSingleThreadExecutor();
        var starting = new java.util.concurrent.CountDownLatch(1);
        var acquired = new java.util.concurrent.CountDownLatch(1);
        try (var first = db.openConnection();
                var second = db.openConnection()) {
            try {
                for (var c : List.of(first, second)) {
                    c.setAutoCommit(false);
                    c.setTransactionIsolation(Connection.TRANSACTION_REPEATABLE_READ);
                    c.setReadOnly(true);
                    TechnicalApprovals.readLock(c);
                }
                var write =
                        worker.submit(
                                () ->
                                        db.withTransaction(
                                                c -> {
                                                    starting.countDown();
                                                    TechnicalApprovals.lock(c);
                                                    acquired.countDown();
                                                    return null;
                                                }));
                assertTrue(starting.await(5, java.util.concurrent.TimeUnit.SECONDS));
                assertFalse(acquired.await(150, java.util.concurrent.TimeUnit.MILLISECONDS));
                first.commit();
                assertFalse(acquired.await(150, java.util.concurrent.TimeUnit.MILLISECONDS));
                second.commit();
                write.get(10, java.util.concurrent.TimeUnit.SECONDS);
                assertEquals(0, acquired.getCount());
            } finally {
                first.rollback();
                second.rollback();
            }
        } finally {
            worker.shutdownNow();
            assertTrue(worker.awaitTermination(10, java.util.concurrent.TimeUnit.SECONDS));
        }
    }

    @Test
    void approvalsCannotRunInAutocommitMode() {
        assertThrows(
                IllegalStateException.class,
                () ->
                        db.withConnection(
                                c -> {
                                    TechnicalApprovals.lock(c);
                                    return null;
                                }));
    }

    @Test
    void historicalDraftSavesDoNotBlockAnApprovedMarkingFamily() {
        var report =
                db.withTransaction(
                        c -> {
                            // Reconstruct the pre-migration append-on-save shape: only r3 was
                            // approved.
                            sql(
                                    c,
                                    "DELETE FROM TON.CORRENTI_TECNICHE WHERE tipo IN"
                                        + " ('MARKING','PRODUCT')",
                                    "DELETE FROM TON.STORICO_TECNICO WHERE tipo IN"
                                        + " ('MARKING','PRODUCT')",
                                    "UPDATE TON.MARCATURA_VERSIONI SET stato='BOZZA' WHERE"
                                        + " marcatura_versione_id=1",
                                    "INSERT INTO"
                                        + " TON.MARCATURA_VERSIONI(modello_id,numero_versione,numero_revisione,stato,nome,descrizione,attivo,testo,calcolo_versione_id,decimali,separatore)"
                                        + " VALUES"
                                        + " (1,1,2,'BOZZA','Dorso','',TRUE,'{codice_articolo}',1,'{}',','),"
                                        + " (1,1,3,'APPROVATA','Dorso','',TRUE,'{codice_articolo}',1,'{}',',')",
                                    "UPDATE TON.CONFIGURAZIONI_PRODOTTO SET marcatura_versione_id=3"
                                        + " WHERE configurazione_id=1");
                            TechnicalHistoryMigration.apply(c);
                            sql(
                                    c,
                                    "INSERT INTO"
                                        + " TON.REGOLA_CUBATURA_VERSIONI(regola_id,numero_versione,numero_revisione,stato,codice,nome,descrizione,attivo,formule)"
                                        + " VALUES (1,2,1,'APPROVATA','RULE','Calcolo','',TRUE,'D /"
                                        + " Hmedia = fattore')");
                            return new TechnicalApprovals(c).approve(CALCULATION, 2);
                        });
        assertEquals(4, report.revisions().size());
        assertEquals(
                4,
                report.revisions().stream()
                        .filter(e -> e.type() == MARKING)
                        .findFirst()
                        .orElseThrow()
                        .revision());
        assertEquals(
                1,
                number(
                        "SELECT COUNT(*) FROM TON.MARCATURA_VERSIONI WHERE numero_revisione=2 AND"
                                + " stato='BOZZA'"));
        assertEquals(
                2,
                number(
                        "SELECT numero_revisione FROM TON.CONFIGURAZIONI_PRODOTTO WHERE"
                                + " configurazione_id=2"));
    }

    @Test
    void aDiamondProducesOnlyOneProductRevisionWithTheRootOrigin() {
        var report =
                db.withTransaction(
                        c -> {
                            sql(
                                    c,
                                    "INSERT INTO"
                                        + " TON.REGOLA_CUBATURA_VERSIONI(regola_id,numero_versione,numero_revisione,stato,codice,nome,descrizione,attivo,formule)"
                                        + " VALUES (1,2,1,'APPROVATA','RULE','Calcolo','',TRUE,'D /"
                                        + " Hmedia = fattore')");
                            return new TechnicalApprovals(c)
                                    .approve(CALCULATION, 2, (connection, type, id) -> {});
                        });
        assertEquals(1, report.revisions().stream().filter(e -> e.type() == PRODUCT).count());
        assertEquals(4, report.revisions().size());
        assertTrue(
                report.revisions().stream()
                        .allMatch(e -> e.origin().equals("Regola di cubatura RULE · v2")));
        assertEquals(
                2,
                number(
                        "SELECT calcolo_versione_id FROM TON.CONFIGURAZIONI_PRODOTTO WHERE"
                                + " configurazione_id=2"));
        assertEquals(
                2,
                number(
                        "SELECT marcatura_versione_id FROM TON.CONFIGURAZIONI_PRODOTTO WHERE"
                                + " configurazione_id=2"));
        assertEquals(
                2,
                number(
                        "SELECT calcolo_versione_id FROM TON.MARCATURA_VERSIONI WHERE"
                                + " marcatura_versione_id=2"));
    }

    @Test
    void incompatibleDescendantsRollBackSourceAndEveryIntermediateCopy() {
        assertThrows(
                RuntimeException.class,
                () ->
                        db.withTransaction(
                                c -> {
                                    sql(
                                            c,
                                            "INSERT INTO"
                                                + " TON.POLVERI_REVISIONI(polvere_id,numero_versione,classe_ittria_y,stato,approvato_il)"
                                                + " VALUES (1,2,5,'APPROVATA',CURRENT_TIMESTAMP)");
                                    return new TechnicalApprovals(c)
                                            .approve(
                                                    POWDER,
                                                    2,
                                                    (connection, type, id) -> {
                                                        if (type == PRODUCT)
                                                            throw new IllegalArgumentException(
                                                                    "Strati incompatibili");
                                                    });
                                }));
        assertEquals(1, number("SELECT COUNT(*) FROM TON.POLVERI_REVISIONI"));
        assertEquals(1, number("SELECT COUNT(*) FROM TON.COMPOSIZIONI"));
        assertEquals(1, number("SELECT COUNT(*) FROM TON.CONFIGURAZIONI_PRODOTTO"));
        assertEquals(1, number("SELECT versione_modifica FROM TON.ARTICOLI WHERE articolo_id=1"));
    }

    @Test
    void manualDraftsAreProtectedAndTheirCreationDateIsStable() {
        db.withTransaction(
                c -> {
                    sql(
                            c,
                            "INSERT INTO TON.COMPOSIZIONI(prodotto_id,numero_versione,note) VALUES"
                                    + " (1,2,'Lavoro manuale')");
                    var history = new TechnicalHistory(c);
                    var op = history.begin(COMPOSITION, 2);
                    var before = history.record(COMPOSITION, 2, op, false);
                    sql(
                            c,
                            "UPDATE TON.COMPOSIZIONI SET"
                                + " note='Correzione',versione_modifica=versione_modifica+1 WHERE"
                                + " composizione_id=2");
                    var after =
                            history.record(COMPOSITION, 2, history.begin(COMPOSITION, 2), false);
                    assertEquals(before.created(), after.created());
                    assertEquals(before.revision(), after.revision());
                    assertEquals(
                            1,
                            history.list(COMPOSITION, "1").stream()
                                    .filter(e -> e.state().equals("BOZZA"))
                                    .count());
                    return null;
                });
        assertThrows(
                RuntimeException.class,
                () ->
                        db.withTransaction(
                                c -> {
                                    sql(
                                            c,
                                            "INSERT INTO"
                                                + " TON.POLVERI_REVISIONI(polvere_id,numero_versione,classe_ittria_y,stato,approvato_il)"
                                                + " VALUES (1,2,5,'APPROVATA',CURRENT_TIMESTAMP)");
                                    return new TechnicalApprovals(c)
                                            .approve(POWDER, 2, (connection, type, id) -> {});
                                }));
        assertEquals(1, number("SELECT COUNT(*) FROM TON.POLVERI_REVISIONI"));
        assertEquals(1, number("SELECT COUNT(*) FROM TON.CONFIGURAZIONI_PRODOTTO"));
    }

    @Test
    void migrationIsIdempotentAndNeverInventsLegacyOriginsOrMouldVersions() {
        new DatabaseSchema(db).initialize();
        new DatabaseSchema(db).initialize();
        db.withConnection(
                c -> {
                    var history = new TechnicalHistory(c);
                    var before = history.find(PRODUCT, 1);
                    assertTrue(before.origin().contains("origine non disponibile"));
                    assertEquals(1, history.current(PRODUCT, "1").entityId());
                    assertEquals(
                            "ART1",
                            com.google.gson.JsonParser.parseString(
                                            history.list(ARTICLE, "1").getFirst().data())
                                    .getAsJsonObject()
                                    .getAsJsonObject("anagrafica")
                                    .get("CODICE")
                                    .getAsString());
                    return null;
                });
    }

    @Test
    void mouldDiameterDraftsStayPrivateUntilApprovalAndPropagateThroughModelAndProduct() {
        var draft =
                db.withTransaction(c -> MouldVersions.create(c, 1, new java.math.BigDecimal("99")));
        var saved =
                db.withTransaction(
                        c -> MouldVersions.save(c, draft, new java.math.BigDecimal("100")));
        assertEquals(draft.created(), saved.created());
        assertEquals(98, number("SELECT diametro_mm FROM TON.STAMPI WHERE stampo_id=1"));
        assertEquals(1, number("SELECT COUNT(*) FROM TON.MODELLI_DISCO"));
        var report = db.withTransaction(c -> MouldVersions.approve(c, saved));
        assertEquals(4, report.revisions().size());
        assertTrue(report.revisions().stream().allMatch(e -> e.origin().equals("Stampo S98 · v2")));
        assertEquals(98, number("SELECT diametro_mm FROM TON.MODELLO_DIAMETRI WHERE modello_id=1"));
        assertEquals(
                100, number("SELECT diametro_mm FROM TON.MODELLO_DIAMETRI WHERE modello_id=2"));
        assertEquals(
                2,
                number("SELECT stampo_versione_id FROM TON.MODELLO_DIAMETRI WHERE modello_id=2"));
        assertEquals(
                2,
                number(
                        "SELECT modello_id FROM TON.CONFIGURAZIONI_PRODOTTO WHERE"
                                + " configurazione_id=2"));
        assertThrows(
                RuntimeException.class,
                () ->
                        db.withTransaction(
                                c ->
                                        MouldVersions.save(
                                                c, saved, new java.math.BigDecimal("101"))));
        db.withConnection(
                c -> {
                    assertNull(new TechnicalHistory(c).find(MOULD, 2).revision());
                    return null;
                });
    }

    @Test
    void aNewDirectVersionResetsRevisionAndDefaultCompatibilityChecksRunInsideTheTransaction() {
        var report =
                db.withTransaction(
                        c -> {
                            sql(
                                    c,
                                    "INSERT INTO"
                                        + " TON.CONFIGURAZIONI_PRODOTTO(prodotto_id,numero_versione,composizione_id,modello_id,versione_calcolo,calcolo_versione_id,marcatura_versione_id,stato,approvato_il)"
                                        + " VALUES"
                                        + " (1,2,1,1,'RULE',1,1,'APPROVATA',CURRENT_TIMESTAMP)");
                            return new TechnicalApprovals(c).approve(PRODUCT, 2);
                        });
        assertEquals(2, report.source().version());
        assertEquals(1, report.source().revision());
        assertEquals("Nuova versione", report.source().origin());
        assertEquals(2, report.revisions().size());
        assertTrue(
                report.revisions().stream()
                        .allMatch(
                                e ->
                                        e.type() == ARTICLE
                                                && e.origin().equals("Prodotto PROD · v2")));
    }

    @Test
    void overlappingApprovalsSerializeAndPreserveBothUpdates() throws Exception {
        db.withTransaction(
                c -> {
                    sql(
                            c,
                            "INSERT INTO"
                                + " TON.POLVERI_REVISIONI(polvere_id,numero_versione,classe_ittria_y,stato,approvato_il)"
                                + " VALUES (1,2,5,'APPROVATA',CURRENT_TIMESTAMP)",
                            "INSERT INTO"
                                + " TON.REGOLA_CUBATURA_VERSIONI(regola_id,numero_versione,numero_revisione,stato,codice,nome,descrizione,attivo,formule)"
                                + " VALUES (1,2,1,'APPROVATA','RULE','Calcolo','',TRUE,'D / Hmedia"
                                + " = fattore')");
                    return null;
                });
        var workers = java.util.concurrent.Executors.newFixedThreadPool(2);
        var start = new java.util.concurrent.CountDownLatch(1);
        try {
            var powder =
                    java.util.concurrent.CompletableFuture.supplyAsync(
                            () -> {
                                await(start);
                                return db.withTransaction(
                                        c -> new TechnicalApprovals(c).approve(POWDER, 2));
                            },
                            workers);
            var rule =
                    java.util.concurrent.CompletableFuture.supplyAsync(
                            () -> {
                                await(start);
                                return db.withTransaction(
                                        c -> new TechnicalApprovals(c).approve(CALCULATION, 2));
                            },
                            workers);
            start.countDown();
            powder.get(30, java.util.concurrent.TimeUnit.SECONDS);
            rule.get(30, java.util.concurrent.TimeUnit.SECONDS);
            assertEquals(3, number("SELECT COUNT(*) FROM TON.CONFIGURAZIONI_PRODOTTO"));
            assertEquals(
                    3, number("SELECT versione_modifica FROM TON.ARTICOLI WHERE articolo_id=1"));
            assertEquals(
                    2,
                    number(
                            "SELECT calcolo_versione_id FROM TON.CONFIGURAZIONI_PRODOTTO WHERE"
                                + " configurazione_id=(SELECT configurazione_predefinita_id FROM"
                                + " TON.PRODOTTI WHERE prodotto_id=1)"));
            assertEquals(
                    2,
                    number(
                            "SELECT i.polvere_revisione_id FROM TON.COMPOSIZIONE_INGREDIENTI i JOIN"
                                    + " TON.CONFIGURAZIONI_PRODOTTO p ON"
                                    + " p.composizione_id=i.composizione_id JOIN TON.PRODOTTI r ON"
                                    + " r.configurazione_predefinita_id=p.configurazione_id WHERE"
                                    + " r.prodotto_id=1"));
        } finally {
            workers.shutdownNow();
            assertTrue(workers.awaitTermination(10, java.util.concurrent.TimeUnit.SECONDS));
        }
    }

    private static void await(java.util.concurrent.CountDownLatch latch) {
        try {
            if (!latch.await(10, java.util.concurrent.TimeUnit.SECONDS))
                throw new IllegalStateException("Avvio concorrente scaduto.");
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(e);
        }
    }

    private int number(String sql) {
        return db.withConnection(
                c -> {
                    try (var q = c.createStatement();
                            var r = q.executeQuery(sql)) {
                        r.next();
                        return r.getInt(1);
                    }
                });
    }

    private static void sql(Connection c, String... statements) throws SQLException {
        try (var q = c.createStatement()) {
            for (String sql : statements) q.executeUpdate(sql);
        }
    }
}
