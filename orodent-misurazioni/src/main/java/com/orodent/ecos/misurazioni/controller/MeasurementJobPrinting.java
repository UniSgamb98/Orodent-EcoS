package com.orodent.ecos.misurazioni.controller;

import com.orodent.ecos.misurazioni.jobs.model.MeasurementJobs.Key;
import com.orodent.ecos.misurazioni.labels.controller.LabelPrintingController;
import com.orodent.ecos.misurazioni.labels.service.LabelService;
import com.orodent.ecos.misurazioni.markings.*;
import com.orodent.ecos.module.ModuleContext;

import javafx.stage.Window;

import java.util.function.*;

/** Owns label and marking-sheet print sessions and releases them when the jobs module closes. */
final class MeasurementJobPrinting implements AutoCloseable {
    private final ModuleContext context;
    private final Supplier<Window> owner;
    private final MeasurementJobsController.PrintSessionFactory labels;
    private final BiFunction<MarkingSheet, Window, Boolean> markingPrinter;
    private AutoCloseable label, marking;

    MeasurementJobPrinting(
            ModuleContext context,
            Supplier<Window> owner,
            MeasurementJobsController.PrintSessionFactory labels,
            BiFunction<MarkingSheet, Window, Boolean> markingPrinter) {
        this.context = context;
        this.owner = owner;
        this.labels =
                labels == null
                        ? (key, mode, done) ->
                                new LabelPrintingController(
                                        context,
                                        new LabelService(context.connections(), context.workers()),
                                        owner.get(),
                                        key,
                                        mode,
                                        done)
                        : labels;
        this.markingPrinter = markingPrinter == null ? MarkingSheetPrinter::print : markingPrinter;
    }

    void label(
            Key key,
            LabelPrintingController.Mode mode,
            Consumer<LabelPrintingController.Outcome> done) {
        label =
                labels.open(
                        key,
                        mode,
                        outcome -> {
                            label = null;
                            done.accept(outcome);
                        });
    }

    void markings(Key key, Consumer<MarkingSheetController.Outcome> done) {
        marking =
                new MarkingSheetController(
                        new MarkingSheetService(context.connections(), context.workers()),
                        owner.get(),
                        key,
                        outcome -> {
                            marking = null;
                            done.accept(outcome);
                        },
                        markingPrinter);
    }

    public void close() {
        close(label);
        close(marking);
        label = null;
        marking = null;
    }

    private static void close(AutoCloseable session) {
        if (session != null)
            try {
                session.close();
            } catch (Exception ignored) {
            }
    }
}
