package com.orodent.ecos.misurazioni.controller;

import com.orodent.ecos.misurazioni.claricom.ClaricomService;
import com.orodent.ecos.misurazioni.jobs.model.MeasurementJobs.Operator;

import javafx.application.Platform;
import javafx.scene.control.*;
import javafx.stage.Window;

import java.util.*;
import java.util.concurrent.CompletableFuture;
import java.util.function.*;

/** Preview, operator selection and submission of a Claricom cleanup; no job-editor state. */
final class ClaricomCleanup {
    record Result(String message, boolean cleaned) {}

    private final ClaricomService service;

    ClaricomCleanup(ClaricomService service) {
        this.service = service;
    }

    CompletableFuture<Result> run(
            Window owner, BooleanSupplier active, Supplier<Operator> operator, Runnable onSubmit) {
        var result = new CompletableFuture<Result>();
        service.previewCleanup()
                .whenComplete(
                        (works, error) ->
                                Platform.runLater(
                                        () -> {
                                            if (!active.getAsBoolean()) {
                                                result.complete(null);
                                                return;
                                            }
                                            if (error != null) {
                                                result.completeExceptionally(error);
                                                return;
                                            }
                                            try {
                                                if (works.isEmpty()) {
                                                    result.complete(
                                                            new Result(
                                                                    "Nessun lavoro completato da"
                                                                        + " pulire: devono essere"
                                                                        + " trascorsi più di "
                                                                            + service.days()
                                                                            + " giorni dall’ultimo"
                                                                            + " invio di tutti i"
                                                                            + " dischi.",
                                                                    false));
                                                    return;
                                                }
                                                var selected = select(owner, works);
                                                if (selected == null) {
                                                    result.complete(null);
                                                    return;
                                                }
                                                onSubmit.run();
                                                service.clean(selected, operator.get())
                                                        .whenComplete(
                                                                (count, failure) -> {
                                                                    if (failure != null)
                                                                        result
                                                                                .completeExceptionally(
                                                                                        failure);
                                                                    else
                                                                        result.complete(
                                                                                new Result(
                                                                                        "Dischi"
                                                                                            + " confermati"
                                                                                            + " come"
                                                                                            + " marcati"
                                                                                            + " e rimossi"
                                                                                            + " da Claricom."
                                                                                            + " ("
                                                                                                + count
                                                                                                + " dischi)",
                                                                                        true));
                                                                });
                                            } catch (RuntimeException failure) {
                                                result.completeExceptionally(failure);
                                            }
                                        }));
        return result;
    }

    private List<ClaricomService.CleanupWork> select(
            Window owner, List<ClaricomService.CleanupWork> works) {
        var dialog = new Dialog<ButtonType>();
        dialog.setTitle("Pulisci database Claricom");
        dialog.setHeaderText(
                "Confermi che tutti i dischi dei lavori" + " selezionati sono stati marcati?");
        if (owner != null) dialog.initOwner(owner);
        var checks = new LinkedHashMap<ClaricomService.CleanupWork, CheckBox>();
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
        scroll.setPrefViewportHeight(Math.min(350, works.size() * 40));
        var explanation =
                new Label(
                        "Saranno rimosse solo le marcature"
                                + " selezionate dal file Claricom."
                                + " Misure e storico rimangono in"
                                + " EcoS. I lavori passeranno a"
                                + " Dischi marcati.");
        explanation.setWrapText(true);
        var content = new javafx.scene.layout.VBox(15, explanation, scroll);
        content.setPrefWidth(650);
        dialog.getDialogPane().setContent(content);
        var accept = new ButtonType("Conferma e pulisci", ButtonBar.ButtonData.OK_DONE);
        dialog.getDialogPane().getButtonTypes().setAll(accept, ButtonType.CANCEL);
        var confirm = dialog.getDialogPane().lookupButton(accept);
        confirm.setId("jobs-cleanup-confirm");
        checks.values()
                .forEach(
                        check ->
                                check.selectedProperty()
                                        .addListener(
                                                (o, a, b) ->
                                                        confirm.setDisable(
                                                                checks.values().stream()
                                                                        .noneMatch(
                                                                                CheckBox
                                                                                        ::isSelected))));
        if (dialog.showAndWait().orElse(ButtonType.CANCEL) != accept) return null;
        var selected =
                checks.entrySet().stream()
                        .filter(e -> e.getValue().isSelected())
                        .map(Map.Entry::getKey)
                        .toList();
        return selected;
    }
}
