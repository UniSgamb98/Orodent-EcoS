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
            var changes = new LotConfigurationFixture(fixture);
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
            verifyLotSheet();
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
            verifyConfigurationChange(changes);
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
                        verifyVariants(fixture);
                        stage.close();
                        return null;
                    });
            assertTrue(errors.isEmpty(), errors.toString());
        } finally {
            Platform.exit();
        }
    }

    void verifyConfigurationChange(LotConfigurationFixture changes) throws Exception {
        fx(
                () -> {
                    selectArticle("ZR9814MSTA4");
                    return null;
                });
        read();
        await(() -> view.discs.getItems().size() == 16);
        fx(
                () -> {
                    assertFalse(view.change.isDisabled());
                    view.change.fire();
                    return null;
                });
        read();
        fx(
                () -> {
                    var dialog = changeDialog();
                    assertNotNull(dialog);
                    var spec =
                            (ComboBox<com.orodent.ecos.database.LotConfiguration.Choice>)
                                    dialog.lookup("#ton-trace-change-specification");
                    spec.getSelectionModel()
                            .select(
                                    spec.getItems().stream()
                                            .filter(c -> c.id() == changes.replacement)
                                            .findFirst()
                                            .orElseThrow());
                    assertFalse(dialog.lookup("#ton-trace-change-warnings").isVisible());
                    var program =
                            (ComboBox<com.orodent.ecos.database.LotConfiguration.Choice>)
                                    dialog.lookup("#ton-trace-change-program");
                    program.getSelectionModel()
                            .select(
                                    program.getItems().stream()
                                            .filter(c -> c.id() == changes.program)
                                            .findFirst()
                                            .orElseThrow());
                    assertTrue(
                            ((Label) dialog.lookup("#ton-trace-change-warnings"))
                                    .getText()
                                    .contains("sinterizzazione"));
                    assertTrue(
                            ((Label) dialog.lookup("#ton-trace-change-preview"))
                                    .getText()
                                    .contains("Marcatura"));
                    dialog.applyCss();
                    dialog.layout();
                    var warningBounds =
                            dialog.lookup("#ton-trace-change-warnings")
                                    .localToScene(
                                            dialog.lookup("#ton-trace-change-warnings")
                                                    .getBoundsInLocal());
                    var applyBounds =
                            dialog.lookup("#ton-trace-change-apply")
                                    .localToScene(
                                            dialog.lookup("#ton-trace-change-apply")
                                                    .getBoundsInLocal());
                    assertTrue(
                            warningBounds.getMinY() > 0
                                    && warningBounds.getMaxY() < applyBounds.getMinY());
                    var shot = dialog.getScene().snapshot(null);
                    var preview =
                            new java.awt.image.BufferedImage(
                                    (int) shot.getWidth(),
                                    (int) shot.getHeight(),
                                    java.awt.image.BufferedImage.TYPE_INT_ARGB);
                    for (int y = 0; y < preview.getHeight(); y++)
                        for (int x = 0; x < preview.getWidth(); x++)
                            preview.setRGB(x, y, shot.getPixelReader().getArgb(x, y));
                    javax.imageio.ImageIO.write(
                            preview,
                            "png",
                            Path.of("target/traceability-configuration-dialog.png").toFile());
                    ((Button) dialog.lookup("#ton-trace-change-apply")).fire();
                    assertTrue(controller.savingProperty().get());
                    assertFalse(controller.canLeave());
                    assertTrue(dialog.lookup("#ton-trace-change-apply").isDisabled());
                    return null;
                });
        read();
        read();
        read();
        await(() -> view.discs.getItems().size() == 16 && !controller.savingProperty().get());
        fx(
                () -> {
                    assertTrue(controller.canLeave());
                    assertNull(changeDialog());
                    assertTrue(
                            ((Label) view.lookup("#ton-trace-title"))
                                    .getText()
                                    .contains("Thor A4"));
                    var details = (TitledPane) view.lookup("#ton-trace-lot-rules");
                    details.setExpanded(true);
                    assertTrue(labels().contains("RETRO"));
                    details.setExpanded(false);
                    screenshot("target/traceability-configuration-updated.png");
                    return null;
                });
    }

    javafx.scene.Parent changeDialog() {
        for (var window : javafx.stage.Window.getWindows())
            if (window.getScene() != null) {
                var node = window.getScene().lookup("#ton-trace-change-dialog");
                if (node instanceof javafx.scene.Parent parent && window.isShowing()) return parent;
            }
        return null;
    }

    void verifyLotSheet() throws Exception {
        fx(
                () -> {
                    assertEquals(
                            "19/11/2026",
                            ((Label) view.lookup("#ton-trace-lot-produced")).getText());
                    assertEquals("16", ((Label) view.lookup("#ton-trace-lot-count")).getText());
                    assertTrue(
                            ((TitledPane) view.lookup("#ton-trace-lot-configuration"))
                                    .isExpanded());
                    assertTrue(view.products.getWidth() < stage.getScene().getWidth() * .24);
                    screenshot("target/traceability-lot-sheet.png");
                    var leaves =
                            view.products.lookupAll(".tree-cell").stream()
                                    .filter(
                                            n ->
                                                    n instanceof TreeCell<?> cell
                                                            && cell.getItem()
                                                                    instanceof
                                                                    com.orodent.ecos.ton.features
                                                                                            .traceability
                                                                                            .model
                                                                                            .TraceabilityCatalogue
                                                                                            .Selection
                                                                                    item
                                                            && item.article() != null)
                                    .toList();
                    assertFalse(leaves.isEmpty());
                    for (var leaf : leaves) {
                        var cell = (TreeCell<?>) leaf;
                        assertTrue(
                                cell.getHeight() <= 32,
                                "Compact article row: "
                                        + cell.getHeight()
                                        + " pref="
                                        + cell.getPrefHeight()
                                        + " padding="
                                        + cell.getPadding());
                        assertInstanceOf(Label.class, cell.getGraphic());
                        assertFalse(((Label) cell.getGraphic()).getText().contains("mm"));
                    }
                    screenshot("target/traceability-lot-sheet.png");
                    var configuration = (TitledPane) view.lookup("#ton-trace-lot-configuration");
                    var openModel =
                            view.lookupAll(".trace-lot-open").stream()
                                    .filter(n -> "Apri Modello disco".equals(n.getAccessibleText()))
                                    .map(n -> (Button) n)
                                    .findFirst()
                                    .orElseThrow();
                    openModel.fire();
                    assertTrue(((TitledPane) view.lookup("#ton-trace-lot-model")).isExpanded());
                    for (String section :
                            List.of(
                                    "composition",
                                    "model",
                                    "rules",
                                    "firing",
                                    "identity",
                                    "productions",
                                    "documents",
                                    "technical"))
                        ((TitledPane) view.lookup("#ton-trace-lot-" + section)).setExpanded(true);
                    var raw = (TextArea) view.lookup("#ton-trace-lot-raw");
                    assertFalse(raw.isEditable());
                    assertTrue(raw.getText().contains("COMPOSIZIONE_INGREDIENTI"));
                    assertTrue(raw.getText().contains("POLVERE_OSSIDI"));
                    assertFalse(raw.getText().contains("Nome attuale diverso"));
                    // Return to the recipe after exercising every lazy section.
                    for (String section :
                            List.of(
                                    "configuration",
                                    "model",
                                    "rules",
                                    "firing",
                                    "identity",
                                    "productions",
                                    "documents",
                                    "technical"))
                        ((TitledPane) view.lookup("#ton-trace-lot-" + section)).setExpanded(false);
                    var scroll = (ScrollPane) view.lookup("#ton-trace-common");
                    scroll.setVvalue(0);
                    assertTrue(labels().contains("ZPEX4.M"));
                    assertTrue(labels().contains("70 %"));
                    screenshot("target/traceability-lot-composition.png");
                    ((TitledPane) view.lookup("#ton-trace-lot-composition")).setExpanded(false);
                    configuration.setExpanded(true);
                    scroll.setVvalue(0);
                    stage.setWidth(1060);
                    stage.setHeight(780);
                    return null;
                });
        fx(
                () -> {
                    ((ScrollPane) view.lookup("#ton-trace-common")).setVvalue(0);
                    screenshot("target/traceability-lot-sheet-compact.png");
                    var summary = view.lookup("#ton-trace-lot-summary");
                    assertTrue(
                            summary.localToScene(summary.getBoundsInLocal()).getMaxX()
                                    <= stage.getScene().getWidth());
                    stage.setWidth(1600);
                    stage.setHeight(920);
                    return null;
                });
    }

    Set<String> labels() {
        var values = new HashSet<String>();
        for (var node : view.lookupAll(".label"))
            if (node instanceof Label label) values.add(label.getText());
        return values;
    }

    void verifyVariants(TraceabilityFixture fixture) {
        var service = new TraceabilityService(fixture.db, Runnable::run);
        var scope = service.catalogue().join().matching("ZR9814MSTA4", "Z-OLD").getFirst();
        var detail = service.detail(scope).join().orElseThrow().facts();
        var first = com.google.gson.JsonParser.parseString(detail.common()).getAsJsonObject();
        var second = first.deepCopy();
        second.getAsJsonObject("identita").addProperty("data_produzione", "2026-12-02");
        second.getAsJsonObject("caratteristiche")
                .getAsJsonObject("prodotto")
                .getAsJsonObject("record")
                .addProperty("NUMERO_VERSIONE", 999);
        var combined = new com.google.gson.JsonObject();
        var variants = new com.google.gson.JsonArray();
        variants.add(first);
        variants.add(second);
        combined.add("varianti", variants);
        var sheet =
                (com.orodent.ecos.ton.features.traceability.view.LotFactsView)
                        view.lookup("#ton-trace-common");
        sheet.show(
                com.orodent.ecos.ton.features.traceability.model.LotSheetMapper.map(
                        new com.orodent.ecos.database.DiscTraceability.Lookup(
                                scope.article(),
                                scope.lot(),
                                false,
                                combined.toString(),
                                16,
                                null,
                                null,
                                List.of())));
        view.applyCss();
        view.layout();
        var picker = (ComboBox<?>) view.lookup("#ton-trace-lot-variant");
        assertEquals(-1, picker.getSelectionModel().getSelectedIndex());
        assertNull(view.lookup("#ton-trace-lot-summary"));
        picker.getSelectionModel().select(1);
        view.applyCss();
        view.layout();
        assertEquals("02/12/2026", ((Label) view.lookup("#ton-trace-lot-produced")).getText());
        assertTrue(labels().contains("v999 · r1"));
        picker.getSelectionModel().select(0);
        view.applyCss();
        view.layout();
        assertEquals("19/11/2026", ((Label) view.lookup("#ton-trace-lot-produced")).getText());
        assertFalse(labels().contains("v999 · r1"));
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
