package com.orodent.ecos.misurazioni.labels.controller;

import static com.orodent.ecos.misurazioni.labels.model.Labels.*;

import com.orodent.ecos.documents.LabelPreviewPane;
import com.orodent.ecos.misurazioni.jobs.model.MeasurementJobs.*;
import com.orodent.ecos.misurazioni.labels.service.LabelService;
import com.orodent.ecos.module.ModuleContext;

import javafx.application.Platform;
import javafx.scene.Group;
import javafx.scene.Scene;
import javafx.stage.Window;

import java.util.concurrent.CompletionException;
import java.util.function.Consumer;
import java.util.function.Function;

/** Renders offscreen, preserves issued label history, and opens only the system print dialog. */
public final class LabelPrintingController implements AutoCloseable {
    public enum Mode {
        CREATE,
        REPRINT_LAST
    }

    public record Outcome(String message, boolean error) {}

    private final ModuleContext context;
    private final LabelService service;
    private final LabelPreviewPane renderer = new LabelPreviewPane();
    private final Scene renderScene = new Scene(renderer, 820, 600);
    private final Consumer<Outcome> onFinished;
    private final Function<LabelPreviewPane, Boolean> printJob;
    private Issued issued;
    private boolean closed;

    public LabelPrintingController(
            ModuleContext context,
            LabelService service,
            Window owner,
            Key key,
            Mode mode,
            Consumer<Outcome> onFinished) {
        this(context, service, owner, key, mode, onFinished, pane -> pane.print(owner));
    }

    public LabelPrintingController(
            ModuleContext context,
            LabelService service,
            Window owner,
            Key key,
            Mode mode,
            Consumer<Outcome> onFinished,
            Function<LabelPreviewPane, Boolean> printJob) {
        this.context = context;
        this.service = service;
        this.onFinished = onFinished;
        this.printJob = printJob;
        renderer.resize(820, 600);
        renderer.applyCss();
        renderer.layout();
        service.source(key)
                .whenComplete(
                        (source, error) ->
                                Platform.runLater(
                                        () -> {
                                            if (closed) return;
                                            if (error != null) {
                                                fail(error);
                                                return;
                                            }
                                            try {
                                                if (mode == Mode.REPRINT_LAST) {
                                                    issued = source.latest();
                                                    if (issued == null)
                                                        throw new IllegalArgumentException(
                                                                "Nessuna etichetta precedente"
                                                                    + " disponibile per questo"
                                                                    + " lavoro.");
                                                    renderer.stored(
                                                            issued.html(),
                                                            issued.paper(),
                                                            this::send,
                                                            this::fail);
                                                    return;
                                                }
                                                if (source.assignedTemplate() == null)
                                                    throw new IllegalArgumentException(
                                                            source.missingTemplateMessage());
                                                var template =
                                                        source.templates().stream()
                                                                .filter(
                                                                        t ->
                                                                                t.id()
                                                                                        == source
                                                                                                .assignedTemplate())
                                                                .findFirst()
                                                                .orElseThrow(
                                                                        () ->
                                                                                new IllegalArgumentException(
                                                                                        "Il modello"
                                                                                            + " etichetta"
                                                                                            + " #"
                                                                                                + source
                                                                                                        .assignedTemplate()
                                                                                                + " della"
                                                                                                + " "
                                                                                                + source.specificationLabel()
                                                                                                        .toLowerCase(
                                                                                                                java
                                                                                                                        .util
                                                                                                                        .Locale
                                                                                                                        .ITALIAN)
                                                                                                + " non è"
                                                                                                + " disponibile"
                                                                                                + " per la"
                                                                                                + " stampa."
                                                                                                + " Verifica"
                                                                                                + " il modello"
                                                                                                + " in TON"
                                                                                                + " › Documenti."));
                                                renderer.render(
                                                        template.content(),
                                                        LabelService.payload(source),
                                                        html -> {
                                                            if (closed) return;
                                                            try {
                                                                issue(
                                                                        LabelService.prepared(
                                                                                source, template,
                                                                                html));
                                                            } catch (RuntimeException failure) {
                                                                fail(failure);
                                                            }
                                                        },
                                                        this::fail);
                                            } catch (RuntimeException failure) {
                                                fail(failure);
                                            }
                                        }));
    }

    private void issue(Prepared prepared) {
        var operator =
                context.operators()
                        .current()
                        .map(o -> new Operator(o.id().toString(), o.username()))
                        .orElse(null);
        service.issue(prepared, operator)
                .whenComplete(
                        (saved, error) ->
                                Platform.runLater(
                                        () -> {
                                            if (closed) return;
                                            if (error != null) {
                                                fail(error);
                                                return;
                                            }
                                            issued = saved;
                                            send();
                                        }));
    }

    private void send() {
        if (closed) return;
        try {
            boolean accepted = printJob.apply(renderer);
            finish(
                    new Outcome(
                            accepted
                                    ? "Etichetta #" + issued.id() + " inviata alla stampante."
                                    : "Stampa annullata. L’etichetta #"
                                            + issued.id()
                                            + " resta conservata e può essere ristampata.",
                            false));
        } catch (RuntimeException failure) {
            fail(failure);
        }
    }

    private void fail(String error) {
        fail(new IllegalArgumentException(error));
    }

    private void fail(Throwable error) {
        while (error instanceof CompletionException && error.getCause() != null)
            error = error.getCause();
        String message =
                error.getMessage() == null
                        ? "Operazione etichetta non riuscita."
                        : error.getMessage();
        if (issued != null)
            message +=
                    " L’etichetta #"
                            + issued.id()
                            + " resta conservata. Usa Ristampa ultima etichetta per riprovare.";
        finish(new Outcome(message, true));
    }

    private void finish(Outcome result) {
        if (closed) return;
        close();
        onFinished.accept(result);
    }

    @Override
    public void close() {
        if (closed) return;
        closed = true;
        renderer.close();
        renderScene.setRoot(new Group());
    }
}
