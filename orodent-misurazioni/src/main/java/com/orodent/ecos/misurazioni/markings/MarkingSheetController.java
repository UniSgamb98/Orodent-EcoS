package com.orodent.ecos.misurazioni.markings;

import com.orodent.ecos.misurazioni.jobs.model.MeasurementJobs.Key;

import javafx.application.Platform;
import javafx.geometry.Insets;
import javafx.scene.control.*;
import javafx.scene.layout.*;
import javafx.stage.Window;

import java.util.concurrent.CompletionException;
import java.util.function.Function;

/**
 * Read-only snapshot: printing does not save readings, re-send exports or confirm physical marking.
 */
public final class MarkingSheetController implements AutoCloseable {
    private final Dialog<Void> dialog = new Dialog<>();
    private final VBox content = new VBox(12);
    private final Label info = new Label("Caricamento marcature salvate…"), feedback = new Label();
    private final Button print = new Button("Stampa foglio marcature");
    private final Function<MarkingSheetPreview, Boolean> printJob;
    private MarkingSheetPreview preview;
    private boolean closed, printing;

    public MarkingSheetController(
            MarkingSheetService service, Window owner, Key key, Runnable onClosed) {
        this(service, owner, key, onClosed, MarkingSheetPreview::print);
    }

    public MarkingSheetController(
            MarkingSheetService service,
            Window owner,
            Key key,
            Runnable onClosed,
            Function<MarkingSheetPreview, Boolean> printJob) {
        this.printJob = printJob;
        dialog.setTitle("Foglio marcature Claricom");
        if (owner != null) dialog.initOwner(owner);
        dialog.setResizable(true);
        dialog.getDialogPane().setId("marking-sheet-dialog");
        info.setWrapText(true);
        info.setMinHeight(Region.USE_PREF_SIZE);
        info.setId("marking-sheet-info");
        feedback.setWrapText(true);
        feedback.setMinHeight(Region.USE_PREF_SIZE);
        feedback.setId("marking-sheet-feedback");
        print.setId("marking-sheet-print");
        print.setDisable(true);
        content.setPadding(new Insets(12));
        content.setPrefSize(1000, 720);
        content.getChildren().setAll(info, new Region(), new HBox(print), feedback);
        VBox.setVgrow(content.getChildren().get(1), Priority.ALWAYS);
        dialog.getDialogPane().setContent(content);
        dialog.getDialogPane().getButtonTypes().add(ButtonType.CLOSE);
        dialog.setOnCloseRequest(
                e -> {
                    if (printing) e.consume();
                });
        dialog.setOnHidden(
                e -> {
                    closed = true;
                    onClosed.run();
                });
        print.setOnAction(e -> print());
        dialog.show();
        service.load(key)
                .whenComplete(
                        (sheet, error) ->
                                Platform.runLater(
                                        () -> {
                                            if (closed) return;
                                            if (error != null) {
                                                feedback.setText(message(error));
                                                info.setText("Foglio marcature non disponibile.");
                                                return;
                                            }
                                            try {
                                                preview = new MarkingSheetPreview(sheet);
                                                preview.setId("marking-sheet-preview");
                                                info.setText(
                                                        sheet.job().article()
                                                                + " · "
                                                                + sheet.job().name()
                                                                + " · Lotto "
                                                                + sheet.job().lot()
                                                                + "\n"
                                                                + "A4 orizzontale · 8 dischi per"
                                                                + " pagina · "
                                                                + sheet.lines().size()
                                                                + " dischi · "
                                                                + sheet.pageCount()
                                                                + (sheet.pageCount() == 1
                                                                        ? " pagina"
                                                                        : " pagine")
                                                                + (sheet.omitted() > 0
                                                                        ? "\n"
                                                                                + sheet.omitted()
                                                                                + " dischi esclusi:"
                                                                                + " marcatura"
                                                                                + " salvata non"
                                                                                + " disponibile."
                                                                        : ""));
                                                content.getChildren().set(1, preview);
                                                VBox.setVgrow(preview, Priority.ALWAYS);
                                                print.setDisable(false);
                                                feedback.setText(
                                                        sheet.job()
                                                                        .status()
                                                                        .equals("Dischi marcati")
                                                                ? "Marcature archiviate: usa"
                                                                      + " Reinvia a Claricom per"
                                                                      + " renderle nuovamente"
                                                                      + " disponibili al terminale."
                                                                : "Il foglio usa le marcature già"
                                                                      + " salvate. Le modifiche non"
                                                                      + " salvate non vengono"
                                                                      + " stampate.");
                                            } catch (RuntimeException e) {
                                                feedback.setText(message(e));
                                            }
                                        }));
    }

    private void print() {
        if (closed || printing || preview == null) return;
        printing = true;
        print.setDisable(true);
        try {
            feedback.setText(
                    printJob.apply(preview)
                            ? "Foglio marcature inviato alla stampante."
                            : "Stampa annullata. Puoi riprovare.");
        } catch (RuntimeException e) {
            feedback.setText(message(e));
        } finally {
            printing = false;
            print.setDisable(false);
        }
    }

    private static String message(Throwable e) {
        while (e instanceof CompletionException && e.getCause() != null) e = e.getCause();
        return e instanceof IllegalArgumentException || e instanceof IllegalStateException
                ? e.getMessage()
                : "Impossibile caricare il foglio marcature. Aggiorna il lavoro e riprova.";
    }

    @Override
    public void close() {
        if (closed) return;
        dialog.close();
    }
}
