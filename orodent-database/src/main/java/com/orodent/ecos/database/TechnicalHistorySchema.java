package com.orodent.ecos.database;

import java.sql.*;
import java.util.*;

/** Client checks remain read-only; only an HOST applies the migration. */
final class TechnicalHistorySchema {
    private TechnicalHistorySchema() {}

    static void verify(Connection c) throws SQLException {
        var required =
                Map.of(
                        "OPERAZIONI_TECNICHE",
                                Map.of(
                                        "OPERAZIONE_ID",
                                        Types.VARCHAR,
                                        "ORIGINE",
                                        Types.VARCHAR,
                                        "CREATA_IL",
                                        Types.TIMESTAMP),
                        "STORICO_TECNICO",
                                Map.of(
                                        "TIPO",
                                        Types.VARCHAR,
                                        "ENTITA_ID",
                                        Types.BIGINT,
                                        "VERSIONE",
                                        Types.INTEGER,
                                        "REVISIONE",
                                        Types.INTEGER,
                                        "DATI",
                                        Types.CLOB,
                                        "ORIGINE_EVENTO",
                                        Types.VARCHAR),
                        "CORRENTI_TECNICHE",
                                Map.of(
                                        "TIPO",
                                        Types.VARCHAR,
                                        "FAMIGLIA",
                                        Types.VARCHAR,
                                        "ENTITA_ID",
                                        Types.BIGINT),
                        "STAMPO_VERSIONI",
                                Map.of(
                                        "STAMPO_VERSIONE_ID",
                                        Types.BIGINT,
                                        "STAMPO_ID",
                                        Types.BIGINT,
                                        "NUMERO_VERSIONE",
                                        Types.INTEGER,
                                        "DIAMETRO_MM",
                                        Types.DECIMAL),
                        "ARTICOLO_STATI",
                                Map.of(
                                        "ARTICOLO_STATO_ID",
                                        Types.BIGINT,
                                        "ARTICOLO_ID",
                                        Types.BIGINT,
                                        "NUMERO_REVISIONE",
                                        Types.INTEGER,
                                        "SPECIFICA_PRODOTTO_ID",
                                        Types.BIGINT),
                        "SERIALIZZAZIONE_TECNICA",
                                Map.of("ID", Types.INTEGER, "CONTATORE", Types.INTEGER));
        for (var table : required.entrySet())
            for (var column : table.getValue().entrySet())
                try (var rows =
                        c.getMetaData().getColumns(null, "TON", table.getKey(), column.getKey())) {
                    if (!rows.next() || rows.getInt("DATA_TYPE") != column.getValue())
                        throw new SQLException(
                                "Schema dello storico tecnico incompatibile: "
                                        + table.getKey()
                                        + "."
                                        + column.getKey(),
                                DatabaseSchema.INCOMPATIBLE_SCHEMA);
                }
        for (var table : List.of("MODELLI_MARCATURA", "PROGRAMMI_FAMIGLIE"))
            try (var rows = c.getMetaData().getColumns(null, "TON", table, "NOME")) {
                if (!rows.next() || rows.getInt("DATA_TYPE") != Types.VARCHAR)
                    throw new SQLException(
                            "Nome comune mancante: " + table, DatabaseSchema.INCOMPATIBLE_SCHEMA);
            }
        for (var table : List.of("COMPOSIZIONI", "MODELLI_DISCO", "CONFIGURAZIONI_PRODOTTO"))
            try (var rows = c.getMetaData().getColumns(null, "TON", table, "NUMERO_REVISIONE")) {
                if (!rows.next() || rows.getInt("DATA_TYPE") != Types.INTEGER)
                    throw new SQLException(
                            "Revisione tecnica mancante: " + table,
                            DatabaseSchema.INCOMPATIBLE_SCHEMA);
            }
    }
}
