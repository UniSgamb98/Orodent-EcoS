package com.orodent.ecos.database;

import java.sql.*;
import java.util.*;

/** Typed snapshot copying; SQL identifiers come exclusively from the internal entity allowlist. */
final class TechnicalSnapshots {
    private TechnicalSnapshots() {}

    record Cell(String name, int type, Object value) {}

    interface Change {
        Object apply(String table, String column, Object value) throws SQLException;
    }

    static long copy(Connection c, TechnicalEntity type, long id, Change change)
            throws SQLException {
        long result = 0;
        try (var q =
                c.prepareStatement(
                        "SELECT * FROM TON." + type.table + " WHERE " + type.key + "=?")) {
            q.setLong(1, id);
            try (var r = q.executeQuery()) {
                if (!r.next()) throw new IllegalArgumentException("Snapshot non disponibile.");
                result = insert(c, type.table, cells(r, type.table, change), true);
            }
        }
        for (var child : type.children) {
            List<List<Cell>> rows = new ArrayList<>();
            try (var q =
                    c.prepareStatement(
                            "SELECT * FROM TON."
                                    + child.table()
                                    + " WHERE "
                                    + child.parentKey()
                                    + "=?")) {
                q.setLong(1, id);
                try (var r = q.executeQuery()) {
                    while (r.next()) rows.add(cells(r, child.table(), change));
                }
            }
            for (var row : rows) {
                var mapped = new ArrayList<Cell>();
                for (var cell : row)
                    mapped.add(
                            cell.name().equalsIgnoreCase(child.parentKey())
                                    ? new Cell(cell.name(), cell.type(), result)
                                    : cell);
                insert(c, child.table(), mapped, false);
            }
        }
        return result;
    }

    private static List<Cell> cells(ResultSet r, String table, Change change) throws SQLException {
        var cells = new ArrayList<Cell>();
        var m = r.getMetaData();
        for (int i = 1; i <= m.getColumnCount(); i++) {
            if (m.isAutoIncrement(i)) continue;
            String name = m.getColumnName(i);
            int type = m.getColumnType(i);
            Object value = type == Types.CLOB ? r.getString(i) : r.getObject(i);
            cells.add(new Cell(name, type, change.apply(table, name, value)));
        }
        return cells;
    }

    private static long insert(Connection c, String table, List<Cell> cells, boolean generated)
            throws SQLException {
        String names = String.join(",", cells.stream().map(Cell::name).toList());
        String placeholders = String.join(",", Collections.nCopies(cells.size(), "?"));
        try (var q =
                c.prepareStatement(
                        "INSERT INTO TON."
                                + table
                                + "("
                                + names
                                + ") VALUES ("
                                + placeholders
                                + ")",
                        generated
                                ? Statement.RETURN_GENERATED_KEYS
                                : Statement.NO_GENERATED_KEYS)) {
            for (int i = 0; i < cells.size(); i++) {
                var cell = cells.get(i);
                if (cell.value() == null) q.setNull(i + 1, cell.type());
                else if (cell.type() == Types.CLOB) q.setString(i + 1, (String) cell.value());
                else if (cell.value() instanceof java.math.BigDecimal decimal)
                    q.setBigDecimal(i + 1, decimal);
                else q.setObject(i + 1, cell.value(), cell.type());
            }
            q.executeUpdate();
            if (!generated) return 0;
            try (var keys = q.getGeneratedKeys()) {
                if (!keys.next()) throw new SQLException("Identificativo snapshot mancante.");
                return keys.getLong(1);
            }
        }
    }
}
