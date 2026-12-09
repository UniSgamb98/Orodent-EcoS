package com.orodent.ecos.misurazioni.controller;

import static com.orodent.ecos.misurazioni.jobs.model.MeasurementJobs.*;

import com.orodent.ecos.misurazioni.claricom.ClaricomService;
import com.orodent.ecos.misurazioni.config.MeasurementSettings;
import com.orodent.ecos.misurazioni.devices.DeviceConnections;
import com.orodent.ecos.misurazioni.jobs.service.MeasurementJobsService;
import com.orodent.ecos.misurazioni.jobs.view.MeasurementJobsView;
import com.orodent.ecos.misurazioni.labels.controller.LabelPrintingController;
import com.orodent.ecos.misurazioni.model.*;
import com.orodent.ecos.module.*;

import javafx.application.Platform;
import javafx.beans.value.ChangeListener;
import javafx.event.EventHandler;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.control.*;
import javafx.stage.Window;
import javafx.stage.WindowEvent;

import java.util.*;
import java.util.concurrent.*;

/** Edits stay local until the operator saves one transactional snapshot, then prints. */
public final class MeasurementJobsController implements ModuleSession {
    final MeasurementJobsView view = new MeasurementJobsView();
    final MeasurementsController acquisition;
    private final ModuleContext context;
    private final MeasurementJobsService service;
    private Detail baseline;
    private final ClaricomService claricom;
    private boolean pendingClaricom;
    private String notice = "";

    @FunctionalInterface
    interface PrintSessionFactory {
        AutoCloseable open(
                Key key,
                LabelPrintingController.Mode mode,
                java.util.function.Consumer<LabelPrintingController.Outcome> onFinished);
    }

    private final PrintSessionFactory printSessions;
    private AutoCloseable labelPrinting, markingPrinting;
    private final java.util.function.BiFunction<
                    com.orodent.ecos.misurazioni.markings.MarkingSheet, Window, Boolean>
            markingPrintJob;
    private Window window;
    private boolean printing, closed, saving, unsaved, completed;
    private final EventHandler<WindowEvent> closeRequest =
            e -> {
                if (!closed && !canLeave()) e.consume();
            };
    private final ChangeListener<Window> windowListener = (o, b, a) -> attachWindow(a);
    private final ChangeListener<Scene> sceneListener =
            (o, b, a) -> {
                if (b != null) b.windowProperty().removeListener(windowListener);
                if (a != null) a.windowProperty().addListener(windowListener);
                attachWindow(a == null ? null : a.getWindow());
            };
    private long request;

    public MeasurementJobsController(ModuleContext context, MeasurementSettings settings) {
        this(
                context,
                settings,
                new ClaricomService(context.connections(), context.workers(), settings.claricom()));
    }

    private MeasurementJobsController(
            ModuleContext context, MeasurementSettings settings, ClaricomService claricom) {
        this(
                context,
                new MeasurementJobsService(
                        context.connections(),
                        context.workers(),
                        java.time.Clock.systemDefaultZone(),
                        settings.mapping(),
                        claricom),
                DeviceConnections.fromSettings(settings),
                null,
                claricom);
    }

    MeasurementJobsController(
            ModuleContext context,
            MeasurementJobsService service,
            DeviceConnections.Factory factory) {
        this(context, service, factory, null);
    }

    MeasurementJobsController(
            ModuleContext context,
            MeasurementJobsService service,
            DeviceConnections.Factory factory,
            PrintSessionFactory printSessions) {
        this(context, service, factory, printSessions, null);
    }

    MeasurementJobsController(
            ModuleContext context,
            MeasurementJobsService service,
            DeviceConnections.Factory factory,
            PrintSessionFactory printSessions,
            ClaricomService claricom) {
        this(context, service, factory, printSessions, claricom, null);
    }

    MeasurementJobsController(
            ModuleContext context,
            MeasurementJobsService service,
            DeviceConnections.Factory factory,
            PrintSessionFactory printSessions,
            ClaricomService claricom,
            java.util.function.BiFunction<
                            com.orodent.ecos.misurazioni.markings.MarkingSheet, Window, Boolean>
                    markingPrintJob) {
        this.markingPrintJob =
                markingPrintJob == null
                        ? com.orodent.ecos.misurazioni.markings.MarkingSheetPrinter::print
                        : markingPrintJob;
        this.claricom = claricom;
        view.claricomEnabled(claricom != null);
        this.context = context;
        this.service = service;
        this.printSessions =
                printSessions == null
                        ? (key, mode, done) ->
                                new com.orodent.ecos.misurazioni.labels.controller
                                        .LabelPrintingController(
                                        context,
                                        new com.orodent.ecos.misurazioni.labels.service
                                                .LabelService(
                                                context.connections(), context.workers()),
                                        view.getScene().getWindow(),
                                        key,
                                        mode,
                                        done)
                        : printSessions;
        view.sceneProperty().addListener(sceneListener);
        acquisition = new MeasurementsController(context.showHome(), factory);
        acquisition.view.embedded();
        acquisition.onChanged(
                values -> {
                    if (baseline != null) {
                        unsaved =
                                !values.equals(
                                        baseline.job().readings().stream()
                                                .map(Reading::value)
                                                .toList());
                        view.remaining(
                                values.stream()
                                        .filter(
                                                r ->
                                                        r.micrometer().isBlank()
                                                                || r.scale().isBlank())
                                        .count());
                        view.saveStatus(unsaved ? "Modifiche non salvate" : status(), false);
                    }
                });
        acquisition.onConnectionState(
                (instrument, state) -> {
                    view.connection(instrument, state);
                    view.saving(saving || printing || acquisition.reading());
                });
        acquisition.view.reset.setOnAction(
                e -> {
                    if (baseline != null
                            && confirm(
                                    "Azzera le misure di questo lavoro? Le revisioni precedenti"
                                            + " rimangono conservate."))
                        acquisition.clearReadings();
                });
        view.home.setOnAction(
                e -> {
                    if (canLeave()) context.showHome().run();
                });
        view.printLabel.setOnAction(e -> openPrint(false));
        view.reprintLabel.setOnAction(
                e -> openPrint(false, LabelPrintingController.Mode.REPRINT_LAST));
        view.printMarkings.setOnAction(
                e -> {
                    if (baseline != null) openMarkingSheet(baseline.job().key());
                });
        view.printSelectedMarkings.setOnAction(
                e -> {
                    if (view.selected() != null) openMarkingSheet(view.selected().key());
                });
        view.saveAndPrint.setOnAction(e -> save());
        view.pending.setOnAction(e -> queue(false));
        view.completed.setOnAction(e -> queue(true));
        for (var instrument : Instrument.values())
            view.stateButton(instrument).setOnAction(e -> acquisition.toggleConnection(instrument));
        view.refresh.setOnAction(
                e -> {
                    notice = "";
                    refresh();
                });
        view.back.setOnAction(e -> queue(completed));
        view.retry.setOnAction(
                e -> {
                    if (pendingClaricom && !unsaved) exportSavedThenPrint();
                    else save();
                });
        view.cleanClaricom.setOnAction(e -> cleanupClaricom());
        view.onResend(
                job -> {
                    if (claricom != null)
                        claricomAction(
                                claricom.send(job.key(), currentOperator()),
                                "Marcature del lavoro inviate a Claricom.");
                });
        view.reload.setOnAction(
                e -> {
                    if (baseline != null && canLeave()) open(baseline.job().key());
                });
        view.onOpen(
                () -> {
                    var job = view.selected();
                    if (job != null) open(job.key());
                });
        refresh();
    }

    private void queue(boolean complete) {
        if (!canLeave()) return;
        baseline = null;
        unsaved = false;
        completed = complete;
        acquisition.persistenceState(false, false);
        view.queue(complete);
        refresh();
    }

    private void refresh() {
        if (closed || saving || printing) return;
        long token = ++request;
        view.busy(true);
        view.feedback.setText("Caricamento lavori…");
        service.list()
                .whenComplete(
                        (jobs, error) ->
                                Platform.runLater(
                                        () -> {
                                            if (closed || token != request) return;
                                            view.busy(false);
                                            if (error != null) {
                                                view.feedback.setText(message(error));
                                                return;
                                            }
                                            view.show(jobs, completed);
                                            view.feedback.setText(notice);
                                        }));
    }

    private void open(Key key) {
        if (closed || saving || printing || acquisition.reading()) return;
        long token = ++request;
        view.busy(true);
        service.load(key)
                .whenComplete(
                        (detail, error) ->
                                Platform.runLater(
                                        () -> {
                                            if (closed || token != request) return;
                                            view.busy(false);
                                            if (error != null) {
                                                view.feedback.setText(message(error));
                                                if (baseline != null)
                                                    view.saveStatus(message(error), true);
                                                return;
                                            }
                                            baseline = detail;
                                            pendingClaricom = false;
                                            view.retry.setText("Riprova salvataggio");
                                            acquisition.view.discNumbers(
                                                    detail.job().readings().stream()
                                                            .map(Reading::discNumber)
                                                            .toList());
                                            unsaved = false;
                                            acquisition
                                                    .view
                                                    .list
                                                    .getSelectionModel()
                                                    .clearSelection();
                                            acquisition.restore(
                                                    detail.job().readings().stream()
                                                            .map(Reading::value)
                                                            .toList());
                                            acquisition.persistenceState(false, false);
                                            view.showJob(detail.job(), acquisition.view);
                                            view.saveStatus(status(), false);
                                            Platform.runLater(
                                                    () -> {
                                                        if (!closed && token == request)
                                                            acquisition.focusAcquisition();
                                                    });
                                        }));
    }

    private void save() {
        if (closed || saving || printing || baseline == null || acquisition.reading()) return;
        var values = acquisition.readings();
        var expected = baseline;
        var operator =
                context.operators()
                        .current()
                        .map(o -> new Operator(o.id().toString(), o.username()))
                        .orElse(null);
        saving = true;
        view.saving(true);
        view.saveStatus("Salvataggio misure…", false);
        acquisition.persistenceState(true, true);
        service.save(expected, values, operator)
                .whenComplete(
                        (detail, error) ->
                                Platform.runLater(
                                        () -> {
                                            saving = false;
                                            if (closed) return;
                                            view.saving(false);
                                            if (error != null) {
                                                unsaved = true;
                                                acquisition.persistenceState(false, false);
                                                view.saveStatus(
                                                        "Misure non salvate: " + message(error),
                                                        true);
                                                return;
                                            }
                                            baseline = detail;
                                            pendingClaricom = false;
                                            view.retry.setText("Riprova salvataggio");
                                            acquisition.view.discNumbers(
                                                    detail.job().readings().stream()
                                                            .map(Reading::discNumber)
                                                            .toList());
                                            unsaved = false;
                                            view.remaining(detail.job().remaining());
                                            var canonical =
                                                    detail.job().readings().stream()
                                                            .map(Reading::value)
                                                            .toList();
                                            if (!canonical.equals(values))
                                                acquisition.restore(canonical);
                                            acquisition.persistenceState(false, false);
                                            view.saveStatus(status(), false);
                                            exportSavedThenPrint();
                                        }));
    }

    private Operator currentOperator() {
        return context.operators()
                .current()
                .map(o -> new Operator(o.id().toString(), o.username()))
                .orElse(null);
    }

    private void exportSavedThenPrint() {
        if (claricom == null) {
            openPrint(true);
            return;
        }
        saving = true;
        pendingClaricom = true;
        view.saving(true);
        acquisition.persistenceState(true, false);
        view.saveStatus("Misure salvate · invio marcature a Claricom…", false);
        claricom.flush()
                .whenComplete(
                        (sent, error) ->
                                Platform.runLater(
                                        () -> {
                                            saving = false;
                                            if (closed) return;
                                            view.saving(false);
                                            acquisition.persistenceState(false, false);
                                            if (error != null) {
                                                view.retry.setText("Riprova invio Claricom");
                                                view.saveStatus(
                                                        "Misure salvate in EcoS. " + message(error),
                                                        true);
                                                return;
                                            }
                                            pendingClaricom = false;
                                            view.retry.setText("Riprova salvataggio");
                                            if (sent == 0 && baseline.job().done() > 0)
                                                notice =
                                                        "Misure salvate. Nessuna marcatura da"
                                                                + " inviare: verifica la marcatura"
                                                                + " nella specifica storica del"
                                                                + " lavoro.";
                                            openPrint(true);
                                        }));
    }

    private void claricomAction(CompletableFuture<Integer> action, String success) {
        saving = true;
        view.saving(true);
        view.busy(true);
        view.feedback.setText("Aggiornamento database Claricom…");
        action.whenComplete(
                (count, error) ->
                        Platform.runLater(
                                () -> {
                                    saving = false;
                                    if (closed) return;
                                    view.saving(false);
                                    view.busy(false);
                                    if (error != null) {
                                        view.feedback.setText(message(error));
                                        return;
                                    }
                                    notice = success + " (" + count + " dischi)";
                                    refresh();
                                }));
    }

    private void cleanupClaricom() {
        if (claricom == null || saving || printing || closed) return;
        saving = true;
        view.saving(true);
        view.busy(true);
        view.feedback.setText(
                "Ricerca lavori Claricom inviati da oltre " + claricom.days() + " giorni…");
        claricom.previewCleanup()
                .whenComplete(
                        (works, error) ->
                                Platform.runLater(
                                        () -> {
                                            saving = false;
                                            if (closed) return;
                                            view.saving(false);
                                            view.busy(false);
                                            if (error != null) {
                                                view.feedback.setText(message(error));
                                                return;
                                            }
                                            if (works.isEmpty()) {
                                                view.feedback.setText(
                                                        "Nessun lavoro completato da pulire: devono"
                                                                + " essere trascorsi più di "
                                                                + claricom.days()
                                                                + " giorni dall’ultimo invio di"
                                                                + " tutti i dischi.");
                                                return;
                                            }
                                            var dialog = new Dialog<ButtonType>();
                                            dialog.setTitle("Pulisci database Claricom");
                                            dialog.setHeaderText(
                                                    "Confermi che tutti i dischi dei lavori"
                                                            + " selezionati sono stati marcati?");
                                            if (view.getScene() != null)
                                                dialog.initOwner(view.getScene().getWindow());
                                            var checks =
                                                    new LinkedHashMap<
                                                            ClaricomService.CleanupWork,
                                                            CheckBox>();
                                            var list = new javafx.scene.layout.VBox(10);
                                            for (var work : works) {
                                                var check = new CheckBox(work.toString());
                                                check.setSelected(true);
                                                check.setWrapText(true);
                                                checks.put(work, check);
                                                list.getChildren().add(check);
                                            }
                                            var scroll = new ScrollPane(list);
                                            scroll.setFitToWidth(true);
                                            scroll.setPrefViewportHeight(
                                                    Math.min(350, works.size() * 40));
                                            var explanation =
                                                    new Label(
                                                            "Saranno rimosse solo le marcature"
                                                                + " selezionate dal file Claricom."
                                                                + " Misure e storico rimangono in"
                                                                + " EcoS. I lavori passeranno a"
                                                                + " Dischi marcati.");
                                            explanation.setWrapText(true);
                                            var content =
                                                    new javafx.scene.layout.VBox(
                                                            15, explanation, scroll);
                                            content.setPrefWidth(650);
                                            dialog.getDialogPane().setContent(content);
                                            var accept =
                                                    new ButtonType(
                                                            "Conferma e pulisci",
                                                            ButtonBar.ButtonData.OK_DONE);
                                            dialog.getDialogPane()
                                                    .getButtonTypes()
                                                    .setAll(accept, ButtonType.CANCEL);
                                            var confirm =
                                                    dialog.getDialogPane().lookupButton(accept);
                                            confirm.setId("jobs-cleanup-confirm");
                                            checks.values()
                                                    .forEach(
                                                            check ->
                                                                    check.selectedProperty()
                                                                            .addListener(
                                                                                    (o, a, b) ->
                                                                                            confirm
                                                                                                    .setDisable(
                                                                                                            checks
                                                                                                                    .values()
                                                                                                                    .stream()
                                                                                                                    .noneMatch(
                                                                                                                            CheckBox
                                                                                                                                    ::isSelected))));
                                            if (dialog.showAndWait().orElse(ButtonType.CANCEL)
                                                    != accept) return;
                                            var selected =
                                                    checks.entrySet().stream()
                                                            .filter(e -> e.getValue().isSelected())
                                                            .map(Map.Entry::getKey)
                                                            .toList();
                                            claricomAction(
                                                    claricom.clean(selected, currentOperator()),
                                                    "Dischi confermati come marcati e rimossi da"
                                                            + " Claricom.");
                                        }));
    }

    private void openMarkingSheet(Key key) {
        if (closed || saving || printing || acquisition.reading()) return;
        printing = true;
        view.saving(true);
        view.busy(true);
        acquisition.persistenceState(true, false);
        markingFeedback("Preparazione foglio marcature…");
        try {
            markingPrinting =
                    new com.orodent.ecos.misurazioni.markings.MarkingSheetController(
                            new com.orodent.ecos.misurazioni.markings.MarkingSheetService(
                                    context.connections(), context.workers()),
                            view.getScene() == null ? null : view.getScene().getWindow(),
                            key,
                            outcome -> {
                                printing = false;
                                markingPrinting = null;
                                if (closed) return;
                                acquisition.persistenceState(false, false);
                                view.saving(false);
                                view.busy(false);
                                markingFeedback(outcome.message());
                                if (baseline != null)
                                    Platform.runLater(acquisition::focusAcquisition);
                            },
                            markingPrintJob);
        } catch (RuntimeException failure) {
            printing = false;
            acquisition.persistenceState(false, false);
            view.saving(false);
            view.busy(false);
            markingFeedback("Impossibile stampare il foglio marcature: " + message(failure));
        }
    }

    private void markingFeedback(String message) {
        if (baseline != null) acquisition.view.feedback.setText(message);
        else view.feedback.setText(message);
    }

    private void openPrint(boolean returnToJobs) {
        openPrint(returnToJobs, LabelPrintingController.Mode.CREATE);
    }

    private void openPrint(boolean returnToJobs, LabelPrintingController.Mode mode) {
        if (closed || saving || printing || baseline == null || acquisition.reading()) return;
        printing = true;
        view.saving(true);
        acquisition.persistenceState(true, false);
        acquisition.view.feedback.setText("Preparazione etichetta…");
        try {
            labelPrinting =
                    printSessions.open(
                            baseline.job().key(),
                            mode,
                            outcome -> {
                                printing = false;
                                labelPrinting = null;
                                if (closed) return;
                                acquisition.persistenceState(false, false);
                                view.saving(false);
                                if (returnToJobs && !outcome.error()) {
                                    notice = outcome.message();
                                    queue(completed);
                                } else {
                                    acquisition.view.feedback.setText(outcome.message());
                                    Platform.runLater(acquisition::focusAcquisition);
                                }
                            });
        } catch (RuntimeException failure) {
            printing = false;
            acquisition.persistenceState(false, false);
            view.saving(false);
            acquisition.view.feedback.setText("Impossibile aprire la stampa: " + message(failure));
        }
    }

    private String status() {
        return "Misure salvate · "
                + baseline.job().done()
                + " / "
                + baseline.job().readings().size()
                + " dischi con entrambe le letture · "
                + baseline.job().remaining()
                + " da completare";
    }

    private boolean canLeave() {
        if (saving || printing || acquisition.reading()) return false;
        return !unsaved
                || com.orodent.ecos.module.view.UnsavedChanges.confirmDiscard(
                        view.getScene() == null ? null : view.getScene().getWindow());
    }

    private boolean confirm(String text) {
        var dialog = new Alert(Alert.AlertType.CONFIRMATION, text, ButtonType.YES, ButtonType.NO);
        dialog.setTitle("Misurazioni");
        dialog.setHeaderText(null);
        if (view.getScene() != null) dialog.initOwner(view.getScene().getWindow());
        return dialog.showAndWait().orElse(ButtonType.NO) == ButtonType.YES;
    }

    private void attachWindow(Window next) {
        if (window != null)
            window.removeEventFilter(WindowEvent.WINDOW_CLOSE_REQUEST, closeRequest);
        window = next;
        if (window != null) window.addEventFilter(WindowEvent.WINDOW_CLOSE_REQUEST, closeRequest);
    }

    private String message(Throwable failure) {
        while (failure instanceof CompletionException || failure instanceof ExecutionException)
            failure = failure.getCause();
        return failure instanceof IllegalArgumentException || failure instanceof Conflict
                ? failure.getMessage()
                : "Impossibile completare l’operazione. Riprova o aggiorna i lavori.";
    }

    @Override
    public Parent root() {
        return view;
    }

    @Override
    public void close() {
        if (closed) return;
        closed = true;
        view.sceneProperty().removeListener(sceneListener);
        if (view.getScene() != null)
            view.getScene().windowProperty().removeListener(windowListener);
        attachWindow(null);
        if (labelPrinting != null)
            try {
                labelPrinting.close();
            } catch (Exception ignored) {
            }
        if (markingPrinting != null)
            try {
                markingPrinting.close();
            } catch (Exception ignored) {
            }
        request++;
        acquisition.close(); /* In-flight database writes are intentionally allowed to finish. */
    }
}
