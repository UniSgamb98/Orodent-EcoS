package com.orodent.ecos.ton.features.traceability;

import static org.junit.jupiter.api.Assertions.*;

import com.orodent.ecos.ton.features.traceability.controller.TraceabilityController;
import com.orodent.ecos.ton.features.traceability.service.TraceabilityService;
import com.orodent.ecos.ton.features.traceability.view.TraceabilityView;

import javafx.application.Platform;
import javafx.scene.*;
import javafx.scene.control.*;
import javafx.stage.Stage;

import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.*;

/** Exercises real DB reads with deliberately delayed responses and a real JavaFX layout. */
public final class TraceabilityUiProbe {
    Stage stage;
    TraceabilityView view;
    TraceabilityController controller;
    final BlockingQueue<Runnable> reads = new LinkedBlockingQueue<>();
    final List<Throwable> errors = new CopyOnWriteArrayList<>();

    public static void main(String[] args) {
        try {
            new TraceabilityUiProbe().run();
            System.exit(0);
        } catch (Throwable e) {
            e.printStackTrace();
            System.exit(1);
        }
    }

    void run() throws Exception {
        try (var fixture = new TraceabilityFixture()) {
            Platform.startup(() -> {});
            Platform.setImplicitExit(false);
            fx(
                    () -> {
                        Thread.currentThread().setUncaughtExceptionHandler((t, e) -> errors.add(e));
                        view = new TraceabilityView();
                        controller =
                                new TraceabilityController(
                                        view, new TraceabilityService(fixture.db, reads::add));
                        stage = new Stage();
                        stage.setScene(new Scene(view, 1600, 920));
                        stage.getScene()
                                .getStylesheets()
                                .add(
                                        Path.of("../orodent-app/src/main/resources/css/global.css")
                                                .toUri()
                                                .toString());
                        stage.show();
                        return null;
                    });
            read();
            await(() -> view.products.getRoot() != null);
            fx(
                    () -> {
                        var line = view.products.getRoot().getChildren().getFirst();
                        assertEquals("Thor", line.getValue().title());
                        var product = line.getChildren().getFirst();
                        assertEquals("Thor A4", product.getValue().title());
                        assertEquals(3, product.getChildren().size());
                        selectArticle("ZR9814MSTA4");
                        assertEquals(
                                List.of("A-NEW", "Z-OLD"),
                                view.lots.getItems().stream().map(l -> l.code()).toList());
                        selectLot("Z-OLD");
                        return null;
                    });
            read();
            await(() -> view.discs.getItems().size() == 16);
            fx(
                    () -> {
                        assertTrue(
                                ((TextArea) view.lookup("#ton-trace-marking")).getText().isEmpty());
                        ((TabPane) view.lookup("#ton-trace-tabs")).getSelectionModel().select(1);
                        view.discs.getSelectionModel().selectFirst();
                        return null;
                    });
            // Cancel an outstanding disc read by selecting a different lot before it completes.
            fx(
                    () -> {
                        selectLot("A-NEW");
                        return null;
                    });
            read(); // stale disc response
            read(); // new lot
            await(() -> ((Label) view.lookup("#ton-trace-subtitle")).getText().contains("A-NEW"));
            fx(
                    () -> {
                        assertTrue(marking().isEmpty());
                        selectLot("Z-OLD");
                        return null;
                    });
            read();
            await(() -> view.discs.getItems().size() == 16);
            fx(
                    () -> {
                        ((TabPane) view.lookup("#ton-trace-tabs")).getSelectionModel().select(1);
                        view.discs.getSelectionModel().selectFirst();
                        return null;
                    });
            read();
            await(() -> marking().contains("MARCATURA SALVATA r2"));
            fx(
                    () -> {
                        var history = (ListView<?>) view.lookup("#ton-trace-measurements");
                        assertEquals(2, history.getItems().size());
                        history.getSelectionModel().selectLast();
                        assertTrue(
                                ((TextArea) view.lookup("#ton-trace-revision-detail"))
                                        .getText()
                                        .contains("MARCATURA SALVATA r1"));
                        assertTrue(marking().contains("MARCATURA SALVATA r2"));
                        screenshot("target/traceability-disc.png");
                        stage.setWidth(1060);
                        stage.setHeight(780);
                        return null;
                    });
            fx(
                    () -> {
                        screenshot("target/traceability-compact.png");
                        var columns = (SplitPane) view.lookup("#ton-trace-columns");
                        for (var pane : columns.getItems()) {
                            var b = pane.localToScene(pane.getBoundsInLocal());
                            assertTrue(b.getMinX() >= 0);
                            assertTrue(b.getMaxX() <= stage.getScene().getWidth() + 1);
                        }
                        assertTrue(
                                view.number.localToScene(view.number.getBoundsInLocal()).getMaxX()
                                        < stage.getScene().getWidth());
                        view.number.setText("9999");
                        assertTrue(view.discs.getItems().isEmpty());
                        assertTrue(marking().isEmpty());
                        view.number.clear();
                        view.discs.getSelectionModel().selectLast();
                        return null;
                    });
            read();
            await(() -> ((Label) view.lookup("#ton-trace-subtitle")).getText().contains("Z-OLD"));
            fx(
                    () -> {
                        assertNull(view.discs.getSelectionModel().getSelectedItem().number());
                        assertTrue(marking().isEmpty());
                        view.reset.fire();
                        assertTrue(view.number.getText().isEmpty());
                        assertTrue(view.discs.getItems().isEmpty());
                        // Reverse lookup: one lot, several articles, no implicit disc selection.
                        view.lot.setText("Z-OLD");
                        selectLot("Z-OLD");
                        assertEquals(1, view.products.getRoot().getChildren().size());
                        assertEquals(
                                3,
                                view.products
                                        .getRoot()
                                        .getChildren()
                                        .getFirst()
                                        .getChildren()
                                        .getFirst()
                                        .getChildren()
                                        .size());
                        assertTrue(view.discs.getItems().isEmpty());
                        selectArticle("ZR9818MSTA4");
                        return null;
                    });
            read();
            await(() -> view.discs.getItems().size() == 32);
            fx(
                    () -> {
                        assertTrue(
                                ((Label) view.lookup("#ton-trace-subtitle"))
                                        .getText()
                                        .contains("ZR9818MSTA4"));
                        view.refresh.fire();
                        return null;
                    });
            read();
            read();
            await(() -> view.discs.getItems().size() == 32);
            // Disposal prevents an already scheduled catalogue result from resurrecting the screen.
            fx(
                    () -> {
                        view.refresh.fire();
                        controller.dispose();
                        return null;
                    });
            read();
            fx(
                    () -> {
                        assertTrue(view.discs.getItems().isEmpty());
                        stage.close();
                        return null;
                    });
            assertTrue(errors.isEmpty(), errors.toString());
        } finally {
            Platform.exit();
        }
    }

    void selectArticle(String article) {
        for (var line : view.products.getRoot().getChildren())
            for (var product : line.getChildren())
                for (var item : product.getChildren())
                    if (article.equals(item.getValue().article())) {
                        view.products.getSelectionModel().select(item);
                        return;
                    }
        throw new AssertionError("Missing article " + article);
    }

    void selectLot(String code) {
        view.lots
                .getSelectionModel()
                .select(
                        view.lots.getItems().stream()
                                .filter(l -> l.code().equals(code))
                                .findFirst()
                                .orElseThrow());
    }

    String marking() {
        return ((TextArea) view.lookup("#ton-trace-marking")).getText();
    }

    void read() throws Exception {
        var task = reads.poll(5, TimeUnit.SECONDS);
        assertNotNull(task, "Expected a queued database read");
        task.run();
        fx(() -> null);
    }

    void await(BooleanSupplier condition) throws Exception {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(8);
        while (System.nanoTime() < deadline) {
            if (fx(condition::getAsBoolean)) return;
            Thread.sleep(30);
        }
        throw new AssertionError("Timed out waiting for traceability UI");
    }

    <T> T fx(Callable<T> action) throws Exception {
        var task =
                new FutureTask<T>(
                        () -> {
                            if (stage != null) {
                                stage.getScene().getRoot().applyCss();
                                stage.getScene().getRoot().layout();
                            }
                            return action.call();
                        });
        Platform.runLater(task);
        return task.get(12, TimeUnit.SECONDS);
    }

    void screenshot(String file) throws Exception {
        view.applyCss();
        view.layout();
        var image = stage.getScene().snapshot(null);
        var out =
                new java.awt.image.BufferedImage(
                        (int) image.getWidth(),
                        (int) image.getHeight(),
                        java.awt.image.BufferedImage.TYPE_INT_ARGB);
        for (int y = 0; y < out.getHeight(); y++)
            for (int x = 0; x < out.getWidth(); x++)
                out.setRGB(x, y, image.getPixelReader().getArgb(x, y));
        javax.imageio.ImageIO.write(out, "png", Path.of(file).toFile());
    }
}
