package com.orodent.ecos.database;

import java.sql.*;
import java.util.*;

/**
 * Replaces the configuration of an article/lot without creating correction history. All operations
 * borrow the caller's connection; apply must run within one transaction.
 */
public final class LotConfiguration {
    private LotConfiguration() {}

    public record Choice(long id, String label, List<String> warnings, String details) {
        public Choice(long id, String label, List<String> warnings) {
            this(id, label, warnings, "");
        }

        public Choice {
            warnings = List.copyOf(warnings);
        }

        @Override
        public String toString() {
            return label;
        }
    }

    public record Selection(
            long scopeId,
            String article,
            String lot,
            String saved,
            List<Long> discs,
            List<Choice> specifications,
            List<Choice> programs) {
        public Selection {
            discs = List.copyOf(discs);
            specifications = List.copyOf(specifications);
            programs = List.copyOf(programs);
        }
    }

    public record Result(int discs, int recalculated, int claricomPending) {}

    public static Selection options(Connection c, long scope) throws SQLException {
        return LotConfigurationRepository.options(c, scope);
    }

    public static Result apply(Connection c, Selection expected, Long specification, Long program)
            throws SQLException {
        TechnicalApprovals.lock(c);
        Selection actual = options(c, expected.scopeId());
        verifySelection(expected, actual, specification, program);
        boolean recalculate = LotConfigurationRepository.replace(c, actual, specification, program);
        int recalculated = 0, pending = 0;
        if (recalculate) {
            recalculated =
                    LotMeasurementRecalculator.recalculate(c, actual.scopeId(), specification);
            pending = LotClaricomQueue.refresh(c, actual.scopeId());
        }
        return new Result(actual.discs().size(), recalculated, pending);
    }

    private static void verifySelection(
            Selection expected, Selection actual, Long specification, Long program) {
        if (!actual.saved().equals(expected.saved()) || !actual.discs().equals(expected.discs()))
            throw invalid("Il lotto è cambiato. Riapri la selezione della configurazione.");
        if (specification == null && program == null)
            throw invalid("Seleziona almeno una modifica.");
        if (specification != null
                && actual.specifications().stream().noneMatch(v -> v.id() == specification))
            throw invalid(
                    "La specifica non è approvata, compatibile o modifica anagrafica e note"
                            + " bloccate.");
        if (program != null && actual.programs().stream().noneMatch(v -> v.id() == program))
            throw invalid("Il programma non è più approvato.");
    }

    /** Effective program for this article/lot, leaving other articles in a shared cycle fixed. */
    public static long program(String saved, long cycle, long fallback) {
        return LotConfigurationRepository.program(saved, cycle, fallback);
    }

    private static IllegalArgumentException invalid(String text) {
        return new IllegalArgumentException(text);
    }
}
