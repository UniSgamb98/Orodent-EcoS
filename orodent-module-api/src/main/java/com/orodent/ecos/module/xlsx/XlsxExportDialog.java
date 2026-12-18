package com.orodent.ecos.module.xlsx;

import com.orodent.ecos.core.xlsx.XlsxWorkbook;

import javafx.application.Platform;
import javafx.scene.control.*;
import javafx.stage.FileChooser;
import javafx.stage.Window;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;
import java.util.concurrent.*;
import java.util.function.*;

/** Shared XLSX save flow. Capture the data before calling; build and write on the worker. */
public final class XlsxExportDialog {
    private XlsxExportDialog() {}

    public static void show(
            Window owner,
            String title,
            String fileName,
            Supplier<XlsxWorkbook> workbook,
            Executor workers) {
        show(
                owner,
                title,
                fileName,
                path -> CompletableFuture.supplyAsync(() -> workbook.get().save(path), workers));
    }

    public static void show(
            Window owner,
            String title,
            String fileName,
            Function<Path, CompletableFuture<Path>> operation) {
        FileChooser chooser = new FileChooser();
        chooser.setTitle(title);
        chooser.setInitialFileName(fileName);
        chooser.getExtensionFilters().add(new FileChooser.ExtensionFilter("File Excel", "*.xlsx"));
        var chosen = chooser.showSaveDialog(owner);
        if (chosen == null) return;
        Path target = chosen.toPath();
        if (!chosen.getName().toLowerCase(Locale.ROOT).endsWith(".xlsx")) {
            target = target.resolveSibling(chosen.getName() + ".xlsx");
            if (Files.exists(target)) {
                Alert confirm =
                        new Alert(
                                Alert.AlertType.CONFIRMATION,
                                "Il file "
                                        + target.getFileName()
                                        + " esiste già. Vuoi sostituirlo?",
                                ButtonType.CANCEL,
                                ButtonType.OK);
                if (owner != null) confirm.initOwner(owner);
                confirm.setHeaderText("Sostituisci file Excel");
                if (confirm.showAndWait().orElse(ButtonType.CANCEL) != ButtonType.OK) return;
            }
        }
        save(owner, title, target, operation);
    }

    static void save(
            Window owner,
            String title,
            Path target,
            Function<Path, CompletableFuture<Path>> operation) {
        Dialog<Void> dialog = new Dialog<>();
        if (owner != null) dialog.initOwner(owner);
        dialog.setTitle(title);
        dialog.setHeaderText("Esportazione Excel in corso…");
        Label status = new Label("Preparazione dei fogli e salvataggio del file.");
        status.setWrapText(true);
        status.setId("xlsx-export-status");
        status.setMaxWidth(620);
        dialog.getDialogPane().setContent(status);
        dialog.getDialogPane().getButtonTypes().add(ButtonType.CLOSE);
        Button close = (Button) dialog.getDialogPane().lookupButton(ButtonType.CLOSE);
        close.setDisable(true);
        boolean[] writing = {true};
        dialog.setOnCloseRequest(
                event -> {
                    if (writing[0]) event.consume();
                });
        dialog.show();
        CompletableFuture<Path> future;
        try {
            future = operation.apply(target);
        } catch (RuntimeException error) {
            future = CompletableFuture.failedFuture(error);
        }
        future.whenComplete(
                (path, error) ->
                        Platform.runLater(
                                () -> {
                                    writing[0] = false;
                                    close.setDisable(false);
                                    dialog.setHeaderText(
                                            error == null
                                                    ? "File Excel esportato"
                                                    : "Esportazione non riuscita");
                                    Throwable cause = error;
                                    while (cause instanceof CompletionException
                                            && cause.getCause() != null) cause = cause.getCause();
                                    status.setText(
                                            error == null
                                                    ? "Salvato in " + path
                                                    : cause.getMessage());
                                }));
    }
}
