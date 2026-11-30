package com.orodent.ecos.ton.features.equipment.controller;

import static com.orodent.ecos.ton.features.equipment.model.Equipment.*;

import com.orodent.ecos.ton.features.equipment.service.EquipmentService;
import com.orodent.ecos.ton.features.equipment.view.EquipmentView;
import com.orodent.ecos.ton.navigation.FeatureController;

import javafx.animation.PauseTransition;
import javafx.application.Platform;
import javafx.beans.property.*;
import javafx.beans.value.ChangeListener;
import javafx.scene.control.*;
import javafx.util.Duration;

import java.util.*;
import java.util.concurrent.*;

/** Reads can be abandoned; saves finish once and are never replayed automatically. */
public final class EquipmentController implements FeatureController {
    private final EquipmentView view;
    private final EquipmentService service;
    private final BooleanProperty saving = new SimpleBooleanProperty();
    private final PauseTransition debounce = new PauseTransition(Duration.millis(250));
    private final ChangeListener<String> query = (o, a, b) -> debounce.playFromStart();
    private CompletableFuture<?> reading;
    private long request;
    private Entry original;
    private List<String> baseline = List.of();
    private volatile boolean disposed;

    public EquipmentController(EquipmentView view, EquipmentService service) {
        this.view = view;
        this.service = service;
        if (view.kind == Kind.MOULDS) {
            view.mouldDiameter.create.setOnAction(e -> diameterCommand(0));
            view.mouldDiameter.save.setOnAction(e -> diameterCommand(1));
            view.mouldDiameter.approve.setOnAction(e -> diameterCommand(2));
            view.mouldHistory
                    .refresh()
                    .setOnAction(
                            e -> {
                                if (canLeave()) loadDiameter();
                            });
            view.mouldHistory.onOpen(
                    () -> {
                        var entry = view.mouldHistory.table().getSelectionModel().getSelectedItem();
                        if (entry == null) return;
                        var data =
                                com.google.gson.JsonParser.parseString(entry.data())
                                        .getAsJsonObject()
                                        .getAsJsonObject("record");
                        var dialog = new Alert(Alert.AlertType.INFORMATION);
                        dialog.initOwner(view.getScene().getWindow());
                        dialog.setTitle("Storico dello stampo");
                        dialog.setHeaderText(
                                entry.description() + " · v" + entry.version() + " · sola lettura");
                        dialog.setContentText(
                                "Diametro: "
                                        + data.get("DIAMETRO_MM")
                                                .getAsBigDecimal()
                                                .stripTrailingZeros()
                                                .toPlainString()
                                        + " mm\nOrigine: "
                                        + entry.origin()
                                        + "\nCreata: "
                                        + entry.created()
                                                .format(
                                                        java.time.format.DateTimeFormatter
                                                                .ofPattern("dd/MM/yyyy HH:mm:ss")));
                        dialog.showAndWait();
                    });
        }
        debounce.setOnFinished(e -> loadList());
        view.listing.search().textProperty().addListener(query);
        view.listing.search().setOnAction(e -> loadList());
        view.listing.refresh().setOnAction(e -> loadList());
        view.archived.setOnAction(e -> loadList());
        view.listing
                .create()
                .setOnAction(
                        e -> {
                            if (saving.get()) return;
                            cancelRead();
                            original = null;
                            view.showEntry(null);
                            baseline = view.fingerprint();
                        });
        view.listing.onOpen(
                () -> {
                    var selected = view.listing.table().getSelectionModel().getSelectedItem();
                    if (selected != null) open(selected.id());
                });
        view.back.setOnAction(e -> back());
        view.cancel.setOnAction(e -> back());
        view.reload.setOnAction(
                e -> {
                    if (original != null && canLeave()) open(original.id());
                });
        view.save.setOnAction(e -> save());
    }

    public void start() {
        loadList();
    }

    private void cancelRead() {
        debounce.stop();
        request++;
        if (reading != null) reading.cancel(false);
        reading = null;
    }

    private void loadList() {
        if (disposed || saving.get() || view.editing()) return;
        cancelRead();
        long token = request;
        view.listing.loading();
        reading =
                service.list(view.kind, view.listing.search().getText(), view.archived.isSelected())
                        .whenComplete(
                                (rows, error) ->
                                        Platform.runLater(
                                                () -> {
                                                    if (disposed || request != token) return;
                                                    if (error != null)
                                                        view.listing.error(message(error));
                                                    else view.listing.showRows(rows);
                                                }));
    }

    private void open(long id) {
        if (disposed || saving.get()) return;
        cancelRead();
        long token = request;
        view.busy(true);
        reading =
                service.load(view.kind, id)
                        .whenComplete(
                                (row, error) ->
                                        Platform.runLater(
                                                () -> {
                                                    if (disposed || request != token) return;
                                                    view.busy(false);
                                                    if (error != null) {
                                                        if (view.editing())
                                                            view.feedback(message(error), true);
                                                        else view.listing.error(message(error));
                                                        return;
                                                    }
                                                    original = row;
                                                    view.showEntry(row);
                                                    baseline = view.fingerprint();
                                                    loadDiameter();
                                                }));
    }

    private void save() {
        if (disposed || saving.get() || !view.editing()) return;
        Draft draft;
        try {
            draft = view.draft();
            draft.validate(view.kind);
        } catch (IllegalArgumentException invalid) {
            view.feedback(invalid.getMessage(), true);
            return;
        }
        cancelRead();
        saving.set(true);
        view.busy(true);
        service.save(view.kind, original, draft)
                .whenComplete(
                        (row, error) ->
                                Platform.runLater(
                                        () -> {
                                            saving.set(false);
                                            if (disposed) return;
                                            view.busy(false);
                                            if (error != null) {
                                                view.feedback(message(error), true);
                                                return;
                                            }
                                            original = row;
                                            if (view.kind == Kind.MOULDS) {
                                                boolean preserve =
                                                        view.mouldDiameter.versions.getValue()
                                                                != null;
                                                view.showEntry(row, preserve);
                                                baseline = view.fingerprint();
                                                if (!preserve) loadDiameter();
                                                view.feedback(
                                                        "Anagrafica salvata. Il diametro diventa"
                                                                + " operativo solo all'approvazione"
                                                                + " della sua versione.",
                                                        false);
                                            } else {
                                                view.showList();
                                                baseline = List.of();
                                                loadList();
                                            }
                                        }));
    }

    private void back() {
        if (canLeave()) {
            cancelRead();
            view.showList();
            baseline = List.of();
            loadList();
        }
    }

    private void loadDiameter() {
        if (view.kind != Kind.MOULDS || original == null || disposed) return;
        long token = request;
        view.mouldDiameter.setDisable(true);
        view.mouldHistory.loading();
        reading =
                service.mouldDetails(original.id())
                        .whenComplete(
                                (detail, error) ->
                                        Platform.runLater(
                                                () -> {
                                                    if (disposed || token != request) return;
                                                    view.mouldDiameter.setDisable(false);
                                                    if (error != null) {
                                                        view.mouldHistory.error(message(error));
                                                        return;
                                                    }
                                                    view.mouldDiameter.show(detail.versions());
                                                    view.mouldHistory.show(detail.history());
                                                }));
    }

    private void diameterCommand(int command) {
        if (disposed || saving.get() || original == null) return;
        if (!baseline.equals(view.fingerprint())) {
            view.feedback(
                    "Salva prima le modifiche dell'anagrafica. Il diametro in lavorazione verrà"
                            + " mantenuto.",
                    true);
            return;
        }
        var selected = view.mouldDiameter.versions.getValue();
        java.util.concurrent.CompletableFuture<?> future;
        try {
            if (command != 0 && (selected == null || !selected.editable()))
                throw new IllegalArgumentException("Apri una bozza del diametro.");
            java.math.BigDecimal value =
                    command == 0
                            ? (selected == null ? original.dimension() : selected.diameter())
                            : view.mouldDiameter.diameter();
            cancelRead();
            saving.set(true);
            view.busy(true);
            if (command == 0) future = service.newDiameter(original.id(), value);
            else if (command == 1) future = service.saveDiameter(selected, value);
            else future = service.saveAndApproveDiameter(selected, value);
        } catch (RuntimeException error) {
            saving.set(false);
            view.busy(false);
            view.feedback(message(error), true);
            return;
        }
        future.whenComplete(
                (result, error) ->
                        Platform.runLater(
                                () -> {
                                    saving.set(false);
                                    if (disposed) return;
                                    view.busy(false);
                                    if (error != null) {
                                        view.feedback(message(error), true);
                                        return;
                                    }
                                    if (result
                                            instanceof
                                            com.orodent.ecos.database.TechnicalApprovals.Report
                                                            report)
                                        com.orodent.ecos.ton.features.technical.view
                                                .TechnicalApprovalReport.show(
                                                view.getScene().getWindow(), report);
                                    open(original.id());
                                }));
    }

    @Override
    public ReadOnlyBooleanProperty savingProperty() {
        return saving;
    }

    @Override
    public boolean canLeave() {
        if (saving.get()) return false;
        if (!view.editing()
                || baseline.equals(view.fingerprint())
                        && (view.mouldDiameter == null || !view.mouldDiameter.dirty())) return true;
        Alert confirm =
                new Alert(
                        Alert.AlertType.CONFIRMATION,
                        "Sono presenti modifiche non salvate. Vuoi scartarle?",
                        ButtonType.YES,
                        ButtonType.NO);
        confirm.setTitle("Modifiche non salvate");
        confirm.setHeaderText("Uscire dall’anagrafica?");
        if (view.getScene() != null) confirm.initOwner(view.getScene().getWindow());
        return confirm.showAndWait().orElse(ButtonType.NO) == ButtonType.YES;
    }

    private String message(Throwable error) {
        while (error instanceof CompletionException || error instanceof ExecutionException)
            error = error.getCause();
        return error instanceof IllegalArgumentException || error instanceof IllegalStateException
                ? error.getMessage()
                : "Impossibile completare l’operazione. Riprova con Aggiorna dati.";
    }

    @Override
    public void dispose() {
        disposed = true;
        cancelRead();
        debounce.setOnFinished(null);
        view.listing.search().textProperty().removeListener(query);
        view.listing.search().setOnAction(null);
        view.listing.refresh().setOnAction(null);
        view.archived.setOnAction(null);
        view.listing.create().setOnAction(null);
        for (var b : List.of(view.back, view.reload, view.cancel, view.save)) b.setOnAction(null);
        if (view.mouldDiameter != null)
            for (var b :
                    List.of(
                            view.mouldDiameter.create,
                            view.mouldDiameter.save,
                            view.mouldDiameter.approve)) b.setOnAction(null);
        view.dispose();
    }
}
