package com.orodent.ecos.ton.features.firingprograms.model;

import java.math.*;
import java.time.LocalDateTime;
import java.util.*;

/** Thermal setpoints and exact integer durations. Displayed h.mm is never a decimal hour. */
public final class FiringPrograms {
    private FiringPrograms() {}

    public static final String FINAL_TEMPERATURE = "Tfinale";

    /** A null target is the named Tfinale placeholder, never a missing numeric measurement. */
    public record Step(BigDecimal temperature, int rampMinutes, int holdMinutes) {
        public Step {
            if (temperature != null) temperature = requireTemperature(temperature);
            if (rampMinutes < 0 || holdMinutes < 0)
                throw new IllegalArgumentException("I tempi non possono essere negativi.");
        }

        public boolean usesFinalTemperature() {
            return temperature == null;
        }

        public String targetLabel() {
            return usesFinalTemperature()
                    ? FINAL_TEMPERATURE
                    : temperature.toPlainString().replace('.', ',');
        }

        public Step resolve(BigDecimal finalTemperature) {
            return usesFinalTemperature()
                    ? new Step(requireTemperature(finalTemperature), rampMinutes, holdMinutes)
                    : this;
        }

        public long minutes() {
            return (long) rampMinutes + holdMinutes;
        }
    }

    public static BigDecimal requireTemperature(BigDecimal value) {
        try {
            value = Objects.requireNonNull(value).setScale(2, RoundingMode.UNNECESSARY);
        } catch (NullPointerException | ArithmeticException invalid) {
            throw new IllegalArgumentException(
                    "Temperatura: inserisci un valore con massimo due decimali.");
        }
        if (value.signum() <= 0 || value.precision() > 7)
            throw new IllegalArgumentException(
                    "Temperatura: usa un valore positivo inferiore a 100000 °C.");
        return value.stripTrailingZeros();
    }

    public static BigDecimal parseTarget(String text) {
        String value = Objects.requireNonNullElse(text, "").strip();
        if (value.equalsIgnoreCase(FINAL_TEMPERATURE)) return null;
        if (!value.matches("[0-9]+([.,][0-9]+)?"))
            throw new IllegalArgumentException(
                    "Temperatura finale: indica i °C oppure Tfinale per usare la temperatura del"
                            + " carico.");
        return requireTemperature(new BigDecimal(value.replace(',', '.')));
    }

    /** A selectable, exact revision, not an automatically updated family reference. */
    public record Program(
            long id, String code, String name, int version, int revision, List<Step> steps) {
        public Program {
            steps = List.copyOf(steps);
        }

        public List<Step> resolve(BigDecimal finalTemperature) {
            return steps.stream().map(s -> s.resolve(finalTemperature)).toList();
        }

        @Override
        public String toString() {
            return code + " · v" + version + " · " + name;
        }
    }

    public record Entry(long id, String code, int token, Snapshot latest) {}

    public record Snapshot(
            long id,
            long familyId,
            int number,
            int revision,
            String state,
            String name,
            String notes,
            boolean active,
            List<Step> steps,
            LocalDateTime savedAt,
            boolean current) {
        public Snapshot {
            steps = List.copyOf(steps);
        }

        public boolean editable() {
            return current && state.equals("BOZZA");
        }

        public String label() {
            return "v" + number;
        }

        public String stateLabel() {
            return switch (state) {
                case "APPROVATA" -> "Approvata";
                case "RITIRATA" -> "Ritirata";
                default -> "Bozza";
            };
        }

        public long minutes() {
            return steps.stream().mapToLong(Step::minutes).sum();
        }
    }

    public record Detail(
            Entry entry,
            Snapshot selected,
            List<Snapshot> versions,
            com.orodent.ecos.database.TechnicalApprovals.Report approval) {
        public Detail(Entry entry, Snapshot selected, List<Snapshot> versions) {
            this(entry, selected, versions, null);
        }

        public Detail {
            versions = List.copyOf(versions);
        }
    }

    public record Draft(String code, String name, String notes, boolean active, List<Step> steps) {
        public Draft {
            code =
                    required(
                            Objects.requireNonNullElse(code, "").toUpperCase(Locale.ROOT),
                            "Codice",
                            80);
            name = required(name, "Nome", 200);
            notes = Objects.requireNonNullElse(notes, "").strip();
            if (notes.length() > 1000)
                throw new IllegalArgumentException("Note: massimo 1000 caratteri.");
            steps = List.copyOf(steps);
            if (steps.size() > 200)
                throw new IllegalArgumentException("Sono ammessi al massimo 200 step.");
        }

        public void requireApprovable() {
            if (steps.isEmpty())
                throw new IllegalArgumentException(
                        "Aggiungi almeno uno step prima di approvare il programma.");
        }
    }

    private static String required(String text, String label, int max) {
        var value = Objects.requireNonNullElse(text, "").strip();
        if (value.isEmpty() || value.length() > max)
            throw new IllegalArgumentException(label + ": inserisci da 1 a " + max + " caratteri.");
        return value;
    }

    public static int parseTime(String text, String label) {
        String value = Objects.requireNonNullElse(text, "").strip();
        if (!value.matches("[0-9]+(?:\\.[0-5][0-9])?"))
            throw new IllegalArgumentException(
                    label + ": usa ore.minuti, per esempio 1.30 oppure 0.05 (minuti da 00 a 59).");
        String[] parts = value.split("\\.");
        try {
            long minutes =
                    Math.addExact(
                            Math.multiplyExact(Long.parseLong(parts[0]), 60),
                            parts.length == 1 ? 0 : Integer.parseInt(parts[1]));
            return Math.toIntExact(minutes);
        } catch (ArithmeticException | NumberFormatException invalid) {
            throw new IllegalArgumentException(label + ": durata troppo grande.");
        }
    }

    public static String time(long minutes) {
        if (minutes < 0) throw new IllegalArgumentException("Durata negativa.");
        return String.format(Locale.ROOT, "%d.%02d", minutes / 60, minutes % 60);
    }

    public static final class Conflict extends IllegalStateException {
        public Conflict() {
            super(
                    "Il programma è stato modificato da un’altra postazione. Aggiorna i dati prima"
                            + " di salvare.");
        }
    }
}
