package com.orodent.ecos.ton;

import java.sql.*;
import java.util.*;

/** Reconstruct older schemas only in isolated migration-test databases. */
public final class TechnicalHistoryFixture {
    public static void beforeV35(Connection c) throws SQLException {
        beforeV36(c);
        try (var q = c.createStatement()) {
            q.executeUpdate(
                    "ALTER TABLE TON.CONFIGURAZIONI_PRODOTTO DROP CONSTRAINT fk_ton_cfg_marcatura");
            q.executeUpdate(
                    "ALTER TABLE TON.CONFIGURAZIONI_PRODOTTO DROP COLUMN marcatura_versione_id");
            q.executeUpdate("DELETE FROM ECOS.ECOS_SCHEMA_HISTORY WHERE version=35");
        }
    }

    static void beforeV41(Connection c) throws SQLException {
        try (var q = c.createStatement()) {
            q.executeUpdate("ALTER TABLE TON.COMPOSIZIONE_STRATI DROP CONSTRAINT ck_ton_cs_grigio_ppm");
            q.executeUpdate("ALTER TABLE TON.COMPOSIZIONE_STRATI DROP COLUMN grigio_nei_ppm");
            q.executeUpdate("DELETE FROM ECOS.ECOS_SCHEMA_HISTORY WHERE version=41");
        }
    }

    static void beforeV40(Connection c) throws SQLException {
        beforeV41(c);
        try (var q = c.createStatement()) {
            q.executeUpdate("ALTER TABLE TON.COMPOSIZIONE_INGREDIENTI DROP CONSTRAINT ck_ton_ci_tinta");
            q.executeUpdate("ALTER TABLE TON.COMPOSIZIONE_INGREDIENTI DROP COLUMN tinta");
            q.executeUpdate("ALTER TABLE TON.COMPOSIZIONE_STRATI DROP CONSTRAINT ck_ton_cs_ppm");
            q.executeUpdate("ALTER TABLE TON.COMPOSIZIONE_STRATI DROP COLUMN ppm_obiettivo");
            q.executeUpdate("DELETE FROM ECOS.ECOS_SCHEMA_HISTORY WHERE version=40");
        }
    }

    static void beforeV38(Connection c) throws SQLException {
        beforeV40(c);
        try (var q = c.createStatement()) {
            q.executeUpdate("DROP TABLE TON.CLARICOM_EVENTI");
            q.executeUpdate("DROP TABLE TON.CLARICOM_RIGHE");
            q.executeUpdate("DELETE FROM ECOS.ECOS_SCHEMA_HISTORY WHERE version=39");
            for (String table :
                    List.of("DISCO_ELABORAZIONI", "ARTICOLO_LOTTO_DISCHI", "LOTTO_ARTICOLI"))
                q.executeUpdate("DROP TABLE TON." + table);
            var keys = new ArrayList<String>();
            try (var r = c.getMetaData().getImportedKeys(null, "TON", "DISCHI_PRODOTTI")) {
                while (r.next())
                    if ("ARTICOLO_STATO_ID".equals(r.getString("FKCOLUMN_NAME")))
                        keys.add(r.getString("FK_NAME"));
            }
            for (String key : keys)
                q.executeUpdate(
                        "ALTER TABLE TON.DISCHI_PRODOTTI DROP CONSTRAINT \""
                                + key.replace("\"", "\"\"")
                                + "\"");
            q.executeUpdate("ALTER TABLE TON.DISCHI_PRODOTTI DROP COLUMN articolo_stato_id");
            q.executeUpdate("DELETE FROM ECOS.ECOS_SCHEMA_HISTORY WHERE version=38");
        }
    }

    public static void beforeV37(Connection c) throws SQLException {
        beforeV38(c);
        try (var q = c.createStatement()) {
            q.executeUpdate(
                    "DELETE FROM TON.STORICO_TECNICO WHERE tipo='PRODUCT' AND entita_id IN (SELECT"
                        + " configurazione_id FROM TON.CONFIGURAZIONI_PRODOTTO WHERE"
                        + " composizione_id IS NULL OR modello_id IS NULL OR versione_calcolo IS"
                        + " NULL)");
            q.executeUpdate(
                    "DELETE FROM TON.CONFIGURAZIONI_PRODOTTO WHERE composizione_id IS NULL OR"
                            + " modello_id IS NULL OR versione_calcolo IS NULL");
            q.executeUpdate(
                    "ALTER TABLE TON.CONFIGURAZIONI_PRODOTTO DROP CONSTRAINT ck_ton_cfg_complete");
            q.executeUpdate("ALTER TABLE TON.CONFIGURAZIONI_PRODOTTO DROP COLUMN anagrafica_json");
            q.executeUpdate(
                    "ALTER TABLE TON.CONFIGURAZIONI_PRODOTTO ALTER COLUMN composizione_id NOT"
                            + " NULL");
            q.executeUpdate(
                    "ALTER TABLE TON.CONFIGURAZIONI_PRODOTTO ALTER COLUMN modello_id NOT NULL");
            q.executeUpdate(
                    "ALTER TABLE TON.CONFIGURAZIONI_PRODOTTO ALTER COLUMN versione_calcolo NOT"
                            + " NULL");
            q.executeUpdate("DELETE FROM ECOS.ECOS_SCHEMA_HISTORY WHERE version=37");
        }
    }

    public static void beforeV36(Connection c) throws SQLException {
        beforeV37(c);
        try (var q = c.createStatement()) {
            for (String table :
                    List.of(
                            "CORRENTI_TECNICHE",
                            "STORICO_TECNICO",
                            "ARTICOLO_STATI",
                            "SERIALIZZAZIONE_TECNICA",
                            "OPERAZIONI_TECNICHE")) q.executeUpdate("DROP TABLE TON." + table);
            for (String table :
                    List.of(
                            "MODELLO_DIAMETRI",
                            "MODELLO_DIAM_STAMPI",
                            "MODELLO_STAMPO_RIF",
                            "MODELLO_STAMPI_AMMESSI")) {
                var keys = new ArrayList<String>();
                try (var r = c.getMetaData().getImportedKeys(null, "TON", table)) {
                    while (r.next())
                        if ("STAMPO_VERSIONE_ID".equals(r.getString("FKCOLUMN_NAME")))
                            keys.add(r.getString("FK_NAME"));
                }
                for (String key : keys)
                    q.executeUpdate(
                            "ALTER TABLE TON."
                                    + table
                                    + " DROP CONSTRAINT \""
                                    + key.replace("\"", "\"\"")
                                    + "\"");
                q.executeUpdate("ALTER TABLE TON." + table + " DROP COLUMN stampo_versione_id");
            }
            q.executeUpdate("DROP TABLE TON.STAMPO_VERSIONI");
            q.executeUpdate("ALTER TABLE TON.MODELLI_MARCATURA DROP COLUMN nome");
            q.executeUpdate("ALTER TABLE TON.PROGRAMMI_FAMIGLIE DROP COLUMN nome");
            for (String[] item :
                    new String[][] {
                        {
                            "COMPOSIZIONI",
                            "uq_ton_comp_versione",
                            "ck_ton_comp_rev_tecnica",
                            "prodotto_id"
                        },
                        {"MODELLI_DISCO", "uq_ton_md_versione", "ck_ton_md_rev_tecnica", "codice"},
                        {
                            "CONFIGURAZIONI_PRODOTTO",
                            "uq_ton_cfg_pro_ver",
                            "ck_ton_cfg_pro_rev_tecnica",
                            "prodotto_id"
                        }
                    }) {
                q.executeUpdate("ALTER TABLE TON." + item[0] + " DROP CONSTRAINT " + item[1]);
                q.executeUpdate("ALTER TABLE TON." + item[0] + " DROP CONSTRAINT " + item[2]);
                q.executeUpdate("ALTER TABLE TON." + item[0] + " DROP COLUMN numero_revisione");
                q.executeUpdate(
                        "ALTER TABLE TON."
                                + item[0]
                                + " ADD CONSTRAINT "
                                + item[1]
                                + " UNIQUE("
                                + item[3]
                                + ",numero_versione)");
            }
            q.executeUpdate("DELETE FROM ECOS.ECOS_SCHEMA_HISTORY WHERE version=36");
        }
    }
}
