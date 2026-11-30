package com.orodent.ecos.database;

import java.math.*;
import java.sql.*;
import java.time.LocalDateTime;
import java.util.*;

/** Diameter-only versions. Code/name/notes/availability stay on the physical mould identity. */
public final class MouldVersions {
    public record Version(
            long id,
            long mouldId,
            int number,
            String state,
            BigDecimal diameter,
            int token,
            LocalDateTime created,
            LocalDateTime approved) {
        public boolean editable() {
            return state.equals("BOZZA");
        }

        @Override
        public String toString() {
            return "v"
                    + number
                    + " · "
                    + (editable() ? "Bozza" : state.equals("APPROVATA") ? "Approvata" : "Ritirata");
        }
    }

    private MouldVersions() {}

    public static List<Version> list(Connection c, long mould) throws SQLException {
        var rows = new ArrayList<Version>();
        try (var q =
                c.prepareStatement(
                        "SELECT * FROM TON.STAMPO_VERSIONI WHERE stampo_id=? ORDER BY"
                                + " numero_versione DESC")) {
            q.setLong(1, mould);
            try (var r = q.executeQuery()) {
                while (r.next()) rows.add(map(r));
            }
        }
        return List.copyOf(rows);
    }

    public static Version load(Connection c, long id) throws SQLException {
        try (var q =
                c.prepareStatement(
                        "SELECT * FROM TON.STAMPO_VERSIONI WHERE stampo_versione_id=?")) {
            q.setLong(1, id);
            try (var r = q.executeQuery()) {
                if (!r.next())
                    throw new IllegalArgumentException("Versione dello stampo non disponibile.");
                return map(r);
            }
        }
    }

    public static Version create(Connection c, long mould, BigDecimal diameter)
            throws SQLException {
        diameter = diameter(diameter);
        TechnicalApprovals.lock(c);
        List<Version> versions = list(c, mould);
        if (versions.stream().anyMatch(Version::editable))
            throw new IllegalStateException(
                    "Esiste già una bozza del diametro. Aprila prima di crearne un'altra.");
        int number = versions.isEmpty() ? 1 : Math.addExact(versions.getFirst().number(), 1);
        long id;
        try (var q =
                c.prepareStatement(
                        "INSERT INTO"
                            + " TON.STAMPO_VERSIONI(stampo_id,numero_versione,stato,diametro_mm)"
                            + " VALUES (?,?,'BOZZA',?)",
                        Statement.RETURN_GENERATED_KEYS)) {
            q.setLong(1, mould);
            q.setInt(2, number);
            q.setBigDecimal(3, diameter);
            q.executeUpdate();
            try (var r = q.getGeneratedKeys()) {
                r.next();
                id = r.getLong(1);
            }
        }
        new TechnicalHistory(c).captureDraft(TechnicalEntity.MOULD, id);
        return load(c, id);
    }

    public static Version save(Connection c, Version expected, BigDecimal diameter)
            throws SQLException {
        diameter = diameter(diameter);
        TechnicalApprovals.lock(c);
        try (var q =
                c.prepareStatement(
                        "UPDATE TON.STAMPO_VERSIONI SET"
                            + " diametro_mm=?,versione_modifica=versione_modifica+1 WHERE"
                            + " stampo_versione_id=? AND stampo_id=? AND versione_modifica=? AND"
                            + " stato='BOZZA'")) {
            q.setBigDecimal(1, diameter);
            q.setLong(2, expected.id());
            q.setLong(3, expected.mouldId());
            q.setInt(4, expected.token());
            if (q.executeUpdate() != 1)
                throw new IllegalStateException(
                        "La bozza è cambiata o è già approvata. Ricarica lo stampo.");
        }
        new TechnicalHistory(c).captureDraft(TechnicalEntity.MOULD, expected.id());
        return load(c, expected.id());
    }

    public static TechnicalApprovals.Report approve(Connection c, Version expected)
            throws SQLException {
        TechnicalApprovals.lock(c);
        Version actual = load(c, expected.id());
        if (!actual.editable()
                || actual.token() != expected.token()
                || actual.mouldId() != expected.mouldId())
            throw new IllegalStateException(
                    "La bozza è cambiata o è già approvata. Ricarica lo stampo.");
        try (var q = c.prepareStatement("SELECT attivo FROM TON.STAMPI WHERE stampo_id=?")) {
            q.setLong(1, actual.mouldId());
            try (var r = q.executeQuery()) {
                if (!r.next() || !r.getBoolean(1))
                    throw new IllegalArgumentException(
                            "Riattiva lo stampo prima di approvare il diametro.");
            }
        }
        try (var q =
                c.prepareStatement(
                        "UPDATE TON.STAMPO_VERSIONI SET"
                            + " stato='APPROVATA',approvato_il=CURRENT_TIMESTAMP,versione_modifica=versione_modifica+1"
                            + " WHERE stampo_versione_id=? AND versione_modifica=?")) {
            q.setLong(1, actual.id());
            q.setInt(2, actual.token());
            if (q.executeUpdate() != 1)
                throw new IllegalStateException("Versione modificata da un'altra postazione.");
        }
        try (var q =
                c.prepareStatement(
                        "UPDATE TON.STAMPI SET"
                            + " diametro_mm=?,versione_modifica=versione_modifica+1,aggiornato_il=CURRENT_TIMESTAMP"
                            + " WHERE stampo_id=?")) {
            q.setBigDecimal(1, actual.diameter());
            q.setLong(2, actual.mouldId());
            q.executeUpdate();
        }
        return new TechnicalApprovals(c).approve(TechnicalEntity.MOULD, actual.id());
    }

    private static BigDecimal diameter(BigDecimal value) {
        if (value == null) throw new IllegalArgumentException("Indica il diametro dello stampo.");
        try {
            value = value.setScale(3, RoundingMode.UNNECESSARY);
            if (value.signum() <= 0 || value.precision() > 10) throw new ArithmeticException();
            return value;
        } catch (ArithmeticException e) {
            throw new IllegalArgumentException(
                    "Diametro positivo, con massimo tre decimali e sette cifre intere.");
        }
    }

    private static Version map(ResultSet r) throws SQLException {
        Timestamp approved = r.getTimestamp("approvato_il");
        return new Version(
                r.getLong("stampo_versione_id"),
                r.getLong("stampo_id"),
                r.getInt("numero_versione"),
                r.getString("stato"),
                r.getBigDecimal("diametro_mm"),
                r.getInt("versione_modifica"),
                r.getTimestamp("creato_il").toLocalDateTime(),
                approved == null ? null : approved.toLocalDateTime());
    }
}
