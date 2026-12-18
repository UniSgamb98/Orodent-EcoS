package com.orodent.ecos.module.xlsx;

import static org.junit.jupiter.api.Assertions.*;

import javafx.application.Platform;
import javafx.scene.control.*;
import javafx.stage.Window;

import org.junit.jupiter.api.*;

import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.*;

@Tag("javafx")
class XlsxExportDialogTest {
    @Test
    void waitsForTheWriteAndShowsSuccessSynchronousFailureAndWorkerFailure() throws Exception {
        var started = new CompletableFuture<Void>();
        Platform.startup(
                () -> {
                    Platform.setImplicitExit(false);
                    started.complete(null);
                });
        started.get(10, TimeUnit.SECONDS);
        try {
            Path target = Path.of("target", "export.xlsx");
            var write = new CompletableFuture<Path>();
            fx(
                    () -> {
                        XlsxExportDialog.save(
                                null,
                                "Test",
                                target,
                                path -> {
                                    assertEquals(target, path);
                                    return write;
                                });
                        assertTrue(closeButton().isDisabled());
                        assertFalse(write.isCancelled());
                        return null;
                    });
            var worker = Executors.newSingleThreadExecutor();
            try {
                worker.submit(() -> write.complete(target)).get(5, TimeUnit.SECONDS);
                fx(
                        () -> {
                            assertFalse(closeButton().isDisabled());
                            assertTrue(status().getText().contains("export.xlsx"));
                            closeButton().fire();
                            XlsxExportDialog.save(
                                    null,
                                    "Test",
                                    target,
                                    path -> {
                                        throw new RejectedExecutionException("Worker chiuso");
                                    });
                            return null;
                        });
                fx(
                        () -> {
                            assertFalse(closeButton().isDisabled());
                            assertEquals("Worker chiuso", status().getText());
                            closeButton().fire();
                            XlsxExportDialog.save(
                                    null,
                                    "Test",
                                    target,
                                    path ->
                                            CompletableFuture.failedFuture(
                                                    new CompletionException(
                                                            new IllegalStateException(
                                                                    "Disco pieno"))));
                            return null;
                        });
                fx(
                        () -> {
                            assertFalse(closeButton().isDisabled());
                            assertEquals("Disco pieno", status().getText());
                            closeButton().fire();
                            return null;
                        });
            } finally {
                worker.shutdown();
                assertTrue(worker.awaitTermination(5, TimeUnit.SECONDS));
            }
        } finally {
            fx(
                    () -> {
                        List.copyOf(Window.getWindows()).forEach(Window::hide);
                        return null;
                    });
            Platform.exit();
        }
    }

    private DialogPane pane() {
        return Window.getWindows().stream()
                .filter(Window::isShowing)
                .map(w -> w.getScene().getRoot())
                .filter(r -> r instanceof DialogPane p && p.lookup("#xlsx-export-status") != null)
                .map(r -> (DialogPane) r)
                .findFirst()
                .orElseThrow();
    }

    private Label status() {
        return (Label) pane().lookup("#xlsx-export-status");
    }

    private Button closeButton() {
        return (Button) pane().lookupButton(ButtonType.CLOSE);
    }

    private <T> T fx(Callable<T> action) throws Exception {
        var future = new CompletableFuture<T>();
        Platform.runLater(
                () -> {
                    try {
                        future.complete(action.call());
                    } catch (Throwable error) {
                        future.completeExceptionally(error);
                    }
                });
        return future.get(10, TimeUnit.SECONDS);
    }
}
