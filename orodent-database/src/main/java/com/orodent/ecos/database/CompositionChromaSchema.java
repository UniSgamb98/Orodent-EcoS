package com.orodent.ecos.database;

import java.sql.*;

final class CompositionChromaSchema {
    static void verify(Connection c) throws SQLException {
        for (String[] column :
                new String[][] {
                    {"COMPOSIZIONE_CROMA", "PPM_OBIETTIVO"}, {"COMPOSIZIONE_CROMA_POLVERI", "QUOTA"}
                }) {
            try (var r = c.getMetaData().getColumns(null, "TON", column[0], column[1])) {
                if (!r.next() || r.getInt("DATA_TYPE") != Types.DECIMAL)
                    throw new SQLException(
                            "Schema croma incompatibile: " + column[0] + "." + column[1],
                            DatabaseSchema.INCOMPATIBLE_SCHEMA);
            }
        }
    }

    static void verifyInputs(Connection c) throws SQLException {
        for (String[] column :
                new String[][] {
                    {"COMPOSIZIONE_STRATI", "PPM_OBIETTIVO", "7", "3"},
                    {"COMPOSIZIONE_INGREDIENTI", "TINTA", "7", "4"}
                }) {
            try (var r = c.getMetaData().getColumns(null, "TON", column[0], column[1])) {
                if (!r.next()
                        || r.getInt("DATA_TYPE") != Types.DECIMAL
                        || r.getInt("COLUMN_SIZE") != Integer.parseInt(column[2])
                        || r.getInt("DECIMAL_DIGITS") != Integer.parseInt(column[3])
                        || r.getInt("NULLABLE") != DatabaseMetaData.columnNullable)
                    throw new SQLException(
                            "Schema parametri croma incompatibile: " + column[0] + "." + column[1],
                            DatabaseSchema.INCOMPATIBLE_SCHEMA);
            }
        }
    }
}
