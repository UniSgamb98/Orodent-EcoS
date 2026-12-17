package com.orodent.ecos.app;

import static org.junit.jupiter.api.Assertions.*;

import com.orodent.ecos.core.ConnectionProvider;
import com.orodent.ecos.database.*;

import java.math.BigDecimal;
import java.sql.*;

/** Technical choices for the application smoke; detailed editors have their own TON UI probes. */
final class TonSmokeFixtures {
    private TonSmokeFixtures() {}

    static void prepareTechnicalData(ConnectionProvider db) {
        db.withTransaction(
                c -> {
                    TechnicalApprovals.lock(c);
                    long product =
                            id(c, "SELECT prodotto_id FROM TON.PRODOTTI WHERE codice='ZR-MSA2'");
                    long powder =
                            id(
                                    c,
                                    "SELECT r.polvere_revisione_id FROM TON.POLVERI_REVISIONI r"
                                        + " JOIN TON.POLVERI p ON p.polvere_id=r.polvere_id WHERE"
                                        + " p.codice='P002' AND r.stato='APPROVATA'");
                    execute(
                            c,
                            "INSERT INTO"
                                + " TON.COMPOSIZIONI(prodotto_id,numero_versione,stato,approvato_il)"
                                + " VALUES ("
                                    + product
                                    + ",1,'APPROVATA',CURRENT_TIMESTAMP)");
                    long recipe =
                            id(
                                    c,
                                    "SELECT composizione_id FROM TON.COMPOSIZIONI WHERE"
                                        + " prodotto_id="
                                            + product);
                    execute(
                            c,
                            "INSERT INTO TON.COMPOSIZIONE_STRATI(composizione_id,numero_strato,nome) VALUES (" + recipe + ",1,'Unico')",
                            "INSERT INTO TON.COMPOSIZIONE_INGREDIENTI(composizione_id,numero_strato,polvere_revisione_id,percentuale_massa) VALUES ("
                                    + recipe
                                    + ",1,"
                                    + powder
                                    + ",100)");
                    new TechnicalApprovals(c).approve(TechnicalEntity.COMPOSITION, recipe);

                    execute(
                            c,
                            "INSERT INTO TON.STAMPI(codice,nome,diametro_mm) VALUES"
                                + " ('SMOKE-STAMPO','Stampo prova',99)");
                    long mould =
                            id(c, "SELECT stampo_id FROM TON.STAMPI WHERE codice='SMOKE-STAMPO'");
                    var diameter = MouldVersions.create(c, mould, new BigDecimal("99"));
                    MouldVersions.approve(c, diameter);
                    execute(
                            c,
                            "INSERT INTO"
                                + " TON.MODELLI_DISCO(codice,numero_versione,diametro_pressatura_mm,sovramateriale_superiore_mm,sovramateriale_inferiore_mm,pressione_kg_cm2,grammi_per_mm,stato,approvato_il)"
                                + " VALUES"
                                + " ('SMOKE-98',1,99,1,0.5,1000,20,'APPROVATA',CURRENT_TIMESTAMP)");
                    long model =
                            id(
                                    c,
                                    "SELECT modello_id FROM TON.MODELLI_DISCO WHERE"
                                        + " codice='SMOKE-98'");
                    execute(
                            c,
                            "INSERT INTO TON.MODELLO_STRATI VALUES (" + model + ",1,100)",
                            "INSERT INTO"
                                + " TON.MODELLO_DIAMETRI(modello_id,diametro_articolo_mm,grammi_per_mm,stampo_id,stampo_revisione,codice,nome,diametro_mm,stampo_versione_id)"
                                + " VALUES ("
                                    + model
                                    + ",98,20,"
                                    + mould
                                    + ",2,'SMOKE-STAMPO','Stampo prova',99,"
                                    + diameter.id()
                                    + ")");
                    new TechnicalApprovals(c).approve(TechnicalEntity.DISK_MODEL, model);
                    var draft =
                            new CubatureRuleCatalogue.Draft(
                                    "SMOKE-CALCOLO", "Calcolo prova", "", true);
                    var rule = CubatureRuleCatalogue.save(c, null, draft);
                    var first = CubatureRuleVersions.detail(c, rule.id(), null).selected();
                    CubatureRuleVersions.save(
                            c, rule, first, draft, "D * Hmedia * P = risultato", true);
                    return null;
                });
    }

    static TechnicalApprovals.Report approveNextMouldDiameter(ConnectionProvider db) {
        return db.withTransaction(
                c -> {
                    long mould =
                            id(c, "SELECT stampo_id FROM TON.STAMPI WHERE codice='SMOKE-STAMPO'");
                    var diameter = MouldVersions.create(c, mould, new BigDecimal("99.5"));
                    return MouldVersions.approve(c, diameter);
                });
    }

    static void assertEffectiveReferences(ConnectionProvider db) {
        db.withConnection(
                c -> {
                    try (var q = c.createStatement();
                            var r =
                                    q.executeQuery(
                                            "SELECT"
                                                + " v.numero_versione,v.numero_revisione,m.numero_versione,m.numero_revisione"
                                                + " FROM TON.PRODOTTI p JOIN"
                                                + " TON.CONFIGURAZIONI_PRODOTTO v ON"
                                                + " v.configurazione_id=p.configurazione_predefinita_id"
                                                + " JOIN TON.MODELLI_DISCO m ON"
                                                + " m.modello_id=v.modello_id WHERE"
                                                + " p.codice='ZR-MSA2'")) {
                        assertTrue(r.next());
                        assertEquals(2, r.getInt(1));
                        assertEquals(2, r.getInt(2));
                        assertEquals(1, r.getInt(3));
                        assertEquals(2, r.getInt(4));
                    }
                    assertEquals(
                            4,
                            id(
                                    c,
                                    "SELECT MAX(s.numero_revisione) FROM TON.ARTICOLO_STATI s JOIN"
                                        + " TON.ARTICOLI a ON a.articolo_id=s.articolo_id WHERE"
                                        + " a.codice='ZR9816MSA2'"));
                    assertEquals(
                            1,
                            id(
                                    c,
                                    "SELECT COUNT(*) FROM TON.CONFIGURAZIONI_PRODOTTO WHERE"
                                        + " numero_versione=1 AND numero_revisione=1"),
                            "La prima versione deve rimanere conservata");
                    return null;
                });
    }

    private static long id(Connection c, String sql) throws SQLException {
        try (var q = c.createStatement();
                var r = q.executeQuery(sql)) {
            if (!r.next()) throw new AssertionError(sql);
            return r.getLong(1);
        }
    }

    private static void execute(Connection c, String... sql) throws SQLException {
        for (String statement : sql)
            try (var q = c.createStatement()) {
                q.executeUpdate(statement);
            }
    }
}
