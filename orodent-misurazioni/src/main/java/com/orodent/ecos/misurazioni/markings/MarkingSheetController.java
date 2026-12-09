package com.orodent.ecos.misurazioni.markings;

import com.orodent.ecos.misurazioni.jobs.model.MeasurementJobs.Key;

import javafx.application.Platform;
import javafx.stage.Window;

import java.util.concurrent.CompletionException;
import java.util.function.BiFunction;
import java.util.function.Consumer;

/** Loads the latest saved snapshot, prints directly, and reports back to the existing workspace. */
public final class MarkingSheetController implements AutoCloseable {
    public record Outcome(String message, boolean error) {}

    private boolean closed;

    public MarkingSheetController(
            MarkingSheetService service,
            Window owner,
            Key key,
            Consumer<Outcome> onFinished,
            BiFunction<MarkingSheet, Window, Boolean> printJob) {
        service.load(key)
                .whenComplete(
                        (sheet, error) ->
                                Platform.runLater(
                                        () -> {
                                            if (closed) return;
                                            Outcome result;
                                            try {
                                                if (error != null)
                                                    throw new CompletionException(error);
                                                MarkingSheetPage.validate(
                                                        sheet,
                                                        MarkingSheetPage.BODY_WIDTH,
                                                        MarkingSheetPage.BODY_HEIGHT);
                                                boolean printed = printJob.apply(sheet, owner);
                                                String message =
                                                        printed
                                                                ? "Foglio marcature inviato alla"
                                                                      + " stampante · "
                                                                        + sheet.lines().size()
                                                                        + " dischi · "
                                                                        + sheet.pageCount()
                                                                        + (sheet.pageCount() == 1
                                                                                ? " pagina."
                                                                                : " pagine.")
                                                                : "Stampa del foglio marcature"
                                                                      + " annullata.";
                                                if (sheet.omitted() > 0)
                                                    message +=
                                                            " "
                                                                    + sheet.omitted()
                                                                    + " dischi esclusi: marcatura"
                                                                    + " salvata non disponibile.";
                                                if (sheet.job().status().equals("Dischi marcati"))
                                                    message +=
                                                            " Marcature archiviate: usa Reinvia a"
                                                                + " Claricom per renderle"
                                                                + " nuovamente disponibili al"
                                                                + " terminale.";
                                                result = new Outcome(message, false);
                                            } catch (RuntimeException failure) {
                                                result =
                                                        new Outcome(
                                                                "Impossibile stampare il foglio"
                                                                    + " marcature: "
                                                                        + message(failure),
                                                                true);
                                            }
                                            if (closed) return;
                                            closed = true;
                                            onFinished.accept(result);
                                        }));
    }

    private static String message(Throwable e) {
        while (e instanceof CompletionException && e.getCause() != null) e = e.getCause();
        return e instanceof IllegalArgumentException || e instanceof IllegalStateException
                ? e.getMessage()
                : "Aggiorna il lavoro e riprova.";
    }

    @Override
    public void close() {
        closed = true;
    }
}
