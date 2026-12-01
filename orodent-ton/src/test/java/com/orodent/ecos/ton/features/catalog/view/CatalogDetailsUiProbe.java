package com.orodent.ecos.ton.features.catalog.view;

import static org.junit.jupiter.api.Assertions.*;

import com.orodent.ecos.core.ConnectionProvider;
import com.orodent.ecos.database.DatabaseSchema;
import com.orodent.ecos.database.service.*;
import com.orodent.ecos.module.*;
import com.orodent.ecos.ton.TonModule;
import com.orodent.ecos.ton.features.catalog.model.CatalogKind;
import com.orodent.ecos.ton.features.catalog.model.CatalogModels.*;
import com.orodent.ecos.ton.features.catalog.service.CatalogService;
import com.orodent.ecos.ton.features.powders.model.PowderModel;
import com.orodent.ecos.ton.features.powders.service.PowderService;
import com.orodent.ecos.ton.features.technical.view.TechnicalDetailView;
import com.orodent.ecos.ton.features.technical.view.TonListView;

import javafx.application.Platform;
import javafx.scene.*;
import javafx.scene.control.*;
import javafx.scene.input.*;
import javafx.stage.Stage;

import java.math.BigDecimal;
import java.nio.file.*;
import java.sql.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.BooleanSupplier;

/** Exercises the real module and an in-memory database, independently of other FX lifecycles. */
public final class CatalogDetailsUiProbe {
    private Stage stage;
    private ModuleSession session;
    private final List<Throwable> errors = new CopyOnWriteArrayList<>();

    public static void main(String[] args) {
        try {
            new CatalogDetailsUiProbe().run();
            System.exit(0);
        } catch (Throwable failure) {
            failure.printStackTrace();
            System.exit(1);
        }
    }

    private void run() throws Exception {
        String url =
                "jdbc:derby:memory:catalog_details_"
                        + UUID.randomUUID().toString().replace("-", "");
        ConnectionProvider db =
                () -> {
                    try {
                        return DriverManager.getConnection(url + ";create=true", "APP", "pw");
                    } catch (SQLException e) {
                        throw new IllegalStateException(e);
                    }
                };
        new DatabaseSchema(db).initialize();
        ExecutorService workers = Executors.newFixedThreadPool(3);
        var catalogues = new CatalogService(db, workers);
        Line line =
                (Line)
                        catalogues
                                .create(
                                        new LineDraft(
                                                "ZRMST", "Thor", "Multistrato", "ZR", "", true))
                                .join()
                                .entry();
        for (int i = 0; i < 55; i++)
            catalogues
                    .create(ProductDraft.configured(line.id(), String.format("A%02d", i), "", true))
                    .join();
        var products =
                catalogues
                        .catalogue(
                                CatalogKind.PRODUCTS,
                                new Filter("", true, line.id(), null, null, null))
                        .join();
        var lastProduct = products.rows().getLast();
        var compositions =
                new com.orodent.ecos.ton.features.compositions.service.CompositionService(
                        db, workers);
        var models =
                new com.orodent.ecos.ton.features.diskmodels.service.DiskModelService(db, workers);
        for (var product : products.rows())
            compositions
                    .create(
                            new com.orodent.ecos.ton.features.compositions.model.Compositions.Draft(
                                    product.id(), "", List.of()),
                            false)
                    .join();
        var mouldEntry =
                new com.orodent.ecos.ton.features.equipment.service.EquipmentService(db, workers)
                        .save(
                                com.orodent.ecos.ton.features.equipment.model.Equipment.Kind.MOULDS,
                                null,
                                new com.orodent.ecos.ton.features.equipment.model.Equipment.Draft(
                                        "S98", "Stampo 98", new BigDecimal("98"), "", true))
                        .join();
        var equipment =
                new com.orodent.ecos.ton.features.equipment.service.EquipmentService(db, workers);
        equipment
                .approveDiameter(
                        equipment.mouldDetails(mouldEntry.id()).join().versions().getFirst())
                .join();
        var mould =
                new com.orodent.ecos.ton.features.diskmodels.model.DiskModels.Mould(
                        mouldEntry.id(),
                        mouldEntry.revision(),
                        mouldEntry.code(),
                        mouldEntry.name(),
                        mouldEntry.dimension());
        for (int i = 0; i < 55; i++)
            models.create(
                            new com.orodent.ecos.ton.features.diskmodels.model.DiskModels.Draft(
                                    String.format("MODEL-%02d", i),
                                    new BigDecimal("100"),
                                    BigDecimal.ZERO,
                                    BigDecimal.ZERO,
                                    "",
                                    List.of(new BigDecimal("100")),
                                    List.of(),
                                    List.of(
                                            new com.orodent.ecos.ton.features.diskmodels.model
                                                    .DiskModels.DiameterGroup(
                                                    new BigDecimal("98"),
                                                    BigDecimal.ONE,
                                                    new com.orodent.ecos.ton.features.diskmodels
                                                            .model.DiskModels.Moulds(
                                                            mould, List.of())))),
                            i == 54)
                    .join();

        catalogues
                .create(
                        new ArticleDraft(
                                "ZR9812MSTA54",
                                "Thor A54 98 × 12",
                                lastProduct.id(),
                                new BigDecimal("98"),
                                new BigDecimal("12"),
                                "",
                                true))
                .join();
        for (int i = 0; i < 54; i++) {
            catalogues
                    .create(
                            new ArticleDraft(
                                    String.format("ZZ-ART%02d", i),
                                    "Altro formato " + i,
                                    lastProduct.id(),
                                    new BigDecimal("98"),
                                    BigDecimal.valueOf(20 + i),
                                    "",
                                    true))
                    .join();
        }
        var powders = new PowderService(db, workers);
        var target =
                powders.create(
                                new PowderModel.IdentityDraft(
                                        "Z-TARGET",
                                        "Polvere target",
                                        PowderModel.PowderColor.BIANCA,
                                        true,
                                        "Tosoh"),
                                new PowderModel.TechnicalDraft(
                                        null,
                                        null,
                                        3,
                                        "",
                                        List.of(
                                                new PowderModel.Oxide(
                                                        "Y2O3", new BigDecimal("5.150")))),
                                true)
                        .join();
        var composition =
                compositions
                        .load(
                                compositions
                                        .catalogue(
                                                "ZRMSTA54",
                                                com.orodent.ecos.ton.features.compositions.model
                                                        .Compositions.Filter.ALL,
                                                false)
                                        .join()
                                        .rows()
                                        .getFirst()
                                        .id())
                        .join();
        compositions
                .save(
                        composition.revision(),
                        new com.orodent.ecos.ton.features.compositions.model.Compositions.Draft(
                                lastProduct.id(),
                                "",
                                List.of(
                                        new com.orodent.ecos.ton.features.compositions.model
                                                .Compositions.Layer(
                                                1,
                                                "",
                                                List.of(
                                                        new com.orodent.ecos.ton.features
                                                                .compositions.model.Compositions
                                                                .Ingredient(
                                                                target.latest().id(),
                                                                new BigDecimal("100")))))),
                        true)
                .join();
        db.withTransaction(
                c -> {
                    try (var insert =
                            c.prepareStatement(
                                    "INSERT INTO TON.POLVERI(codice,nome,colore,fornitore) VALUES"
                                            + " (?,?,'BIANCA','Tosoh')")) {
                        for (int i = 0; i < 54; i++) {
                            insert.setString(1, String.format("P%03d", i));
                            insert.setString(2, "Polvere " + i);
                            insert.addBatch();
                        }
                        insert.executeBatch();
                    }
                    return null;
                });
        var documents =
                new com.orodent.ecos.ton.features.documents.service.DocumentTemplateService(
                        db, workers);
        for (int i = 0; i < 55; i++) {
            String content =
                    """
{"schemaVersion":2,"title":"Foglio %02d","page":{"orientation":"landscape","margin":15},
 "content":{"type":"doc","content":[{"type":"paragraph"}]}}
"""
                            .formatted(i);
            documents
                    .create(
                            new com.orodent.ecos.ton.features.documents.model.DocumentTemplates
                                    .Draft("DOC-%02d".formatted(i), content),
                            false)
                    .join();
        }
        Platform.startup(() -> {});
        Platform.setImplicitExit(false);
        try {
            fx(
                    () -> {
                        Thread.currentThread().setUncaughtExceptionHandler((t, e) -> errors.add(e));
                        session =
                                new TonModule()
                                        .open(
                                                new ModuleContext(
                                                        db,
                                                        workers,
                                                        new ClientiCsvImportService(db, workers),
                                                        new VenditeCsvImportService(db, workers),
                                                        () -> {}));
                        stage = new Stage();
                        stage.setScene(new Scene(session.root(), 1600, 1000));
                        stage.getScene()
                                .getStylesheets()
                                .add(
                                        Path.of("../orodent-app/src/main/resources/css/global.css")
                                                .toUri()
                                                .toString());
                        stage.show();
                        button("ton-powders-button").fire();
                        return null;
                    });
            await(
                    () ->
                            node("ton-powders-table") instanceof TableView<?> table
                                    && table.getItems().size() == 55);
            fx(
                    () -> {
                        assertCommonList("ton-powders-list");
                        assertNull(node("ton-powders-previous"));
                        assertNull(node("ton-powders-next"));
                        assertNull(node("ton-powder-open"));
                        assertEquals("Aggiorna", button("ton-powders-refresh").getText());
                        TextField search = (TextField) node("ton-powders-search");
                        search.setText("P00");
                        search.getOnAction().handle(new javafx.event.ActionEvent());
                        return null;
                    });
            await(() -> ((TableView<?>) node("ton-powders-table")).getItems().size() == 10);
            fx(
                    () -> {
                        TextField search = (TextField) node("ton-powders-search");
                        search.clear();
                        search.getOnAction().handle(new javafx.event.ActionEvent());
                        return null;
                    });
            await(() -> ((TableView<?>) node("ton-powders-table")).getItems().size() == 55);
            fx(
                    () -> {
                        assertNoCounters();
                        screenshot("target/powders-single-list.png");
                        TableView<?> table = (TableView<?>) node("ton-powders-table");
                        int targetIndex =
                                java.util.stream.IntStream.range(0, table.getItems().size())
                                        .filter(
                                                i ->
                                                        ((PowderModel.Row) table.getItems().get(i))
                                                                        .powder()
                                                                        .id()
                                                                == target.powder().id())
                                        .findFirst()
                                        .orElseThrow();
                        table.getSelectionModel().select(targetIndex);
                        table.fireEvent(doubleClick());
                        return null;
                    });
            await(() -> node("ton-powder-editor") != null);
            fx(
                    () -> {
                        assertTrue(
                                ((Label) node("ton-breadcrumb"))
                                        .getText()
                                        .endsWith("Polveri › Z-TARGET"));
                        assertRefreshOnRight("powder");
                        assertEquals(
                                target.powder().code(),
                                ((TextField) node("ton-powder-code")).getText());
                        ((TabPane) node("ton-powder-tabs")).getSelectionModel().select(2);
                        layout();
                        assertTrue(((TextField) node("ton-oxide-percent-0")).isDisabled());
                        screenshot("target/powder-shared-palette.png");
                        selectSheet("ton-powder-tabs", "Storico");
                        assertRecords(
                                "ton-powder-versions", "ton-powder-history", "ton-powder-tabs");
                        assertNull(node("ton-powder-open-version"));
                        openRecord((TableView<?>) node("ton-powder-history"), 0);
                        return null;
                    });
            await(
                    () ->
                            node("ton-powder-editor") != null
                                    && ((TabPane) node("ton-powder-tabs"))
                                            .getSelectionModel()
                                            .getSelectedItem()
                                            .getText()
                                            .equals("Dati tecnici"));
            fx(
                    () -> {
                        selectSheet("ton-powder-tabs", "Storico");
                        screenshot("target/powder-shared-versions.png");
                        // Refreshing the version list must leave local identity edits intact.
                        ((TextField) node("ton-powder-name")).setText("Nome locale non salvato");
                        button("ton-powder-versions-refresh").fire();
                        return null;
                    });
            await(() -> !button("ton-powder-versions-refresh").isDisabled());
            fx(
                    () -> {
                        assertEquals(
                                "Nome locale non salvato",
                                ((TextField) node("ton-powder-name")).getText());
                        ((TextField) node("ton-powder-name")).setText(target.powder().name());
                        selectSheet("ton-powder-tabs", "Utilizzi");
                        return null;
                    });
            await(
                    () ->
                            node("ton-powder-usages-table") instanceof TableView<?> t
                                    && t.getItems().size() == 1);
            fx(
                    () -> {
                        var uses = (TableView<?>) node("ton-powder-usages-table");
                        assertEquals(
                                "ZRMSTA54",
                                uses.getColumns().getFirst().getCellObservableValue(0).getValue());
                        assertRecords(
                                "ton-powder-usages", "ton-powder-usages-table", "ton-powder-tabs");
                        screenshot("target/powder-product-usages.png");
                        openRecord(uses, 0);
                        return null;
                    });
            await(() -> node("ton-product-editor") != null);
            fx(
                    () -> {
                        assertEquals("ZRMSTA54", ((TextField) node("ton-product-code")).getText());
                        button("ton-overview-button").fire();
                        button("ton-lines-button").fire();
                        return null;
                    });
            await(
                    () ->
                            node("ton-lines-table") instanceof TableView<?> table
                                    && !table.getItems().isEmpty());
            fx(
                    () -> {
                        TableView<?> table = (TableView<?>) node("ton-lines-table");
                        table.getSelectionModel().selectFirst();
                        table.fireEvent(doubleClick());
                        return null;
                    });
            await(() -> node("ton-line-editor") != null);
            fx(
                    () -> {
                        assertTrue(
                                ((Label) node("ton-breadcrumb"))
                                        .getText()
                                        .endsWith("Linee › ZRMST · Thor"));
                        assertNull(node("ton-line-heading"));
                        assertEquals("← Torna alle linee", button("ton-line-back").getText());
                        assertEquals("Aggiorna dati", button("ton-line-reload").getText());
                        assertNull(node("ton-line-technology"));
                        assertNull(node("ton-line-material"));
                        assertRefreshOnRight("line");
                        screenshot("target/line-shared-palette.png");
                        selectSheet("ton-line-tabs", "Storico");
                        return null;
                    });
            await(
                    () ->
                            node("ton-line-history-table") instanceof TableView<?> t
                                    && !t.getItems().isEmpty());
            fx(
                    () -> {
                        assertRecords(
                                "ton-line-history", "ton-line-history-table", "ton-line-tabs");
                        screenshot("target/line-shared-revisions.png");
                        openRecord((TableView<?>) node("ton-line-history-table"), 0);
                        var dialog =
                                javafx.stage.Window.getWindows().stream()
                                        .filter(
                                                w ->
                                                        w.isShowing()
                                                                && w.getScene().getRoot()
                                                                        instanceof DialogPane)
                                        .findFirst()
                                        .orElseThrow();
                        assertTrue(
                                ((Label)
                                                dialog.getScene()
                                                        .getRoot()
                                                        .lookup("#ton-line-history-snapshot"))
                                        .getText()
                                        .contains("Multistrato"));
                        var pane = (DialogPane) dialog.getScene().getRoot();
                        ((Button) pane.lookupButton(ButtonType.CLOSE)).fire();
                        ((TabPane) node("ton-line-tabs")).getSelectionModel().select(1);
                        return null;
                    });
            await(
                    () ->
                            node("ton-line-children-table") instanceof TableView<?> table
                                    && table.getItems().size() == 55);
            fx(
                    () -> {
                        assertNull(node("ton-line-children-open"));
                        assertNull(node("ton-line-children-next"));
                        assertNull(node("ton-line-children-previous"));
                        assertTrue(
                                stage.getScene().getRoot().lookupAll(".label").stream()
                                        .noneMatch(
                                                n ->
                                                        n instanceof Label l
                                                                && l.getText()
                                                                        .startsWith(
                                                                                "Gli elementi"
                                                                                    + " vengono"
                                                                                    + " creati")));
                        assertEvenColumns((TableView<?>) node("ton-line-children-table"));
                        assertStretchTable("ton-line-children-table", "ton-line-tabs");
                        screenshot("target/line-products-single-list.png");
                        TableView<?> table = (TableView<?>) node("ton-line-children-table");
                        table.scrollTo(54);
                        layout();
                        TableRow<?> row =
                                table.lookupAll(".table-row-cell").stream()
                                        .filter(
                                                n ->
                                                        n instanceof TableRow<?> r
                                                                && r.getIndex() == 54
                                                                && !r.isEmpty())
                                        .map(n -> (TableRow<?>) n)
                                        .findFirst()
                                        .orElseThrow();
                        row.fireEvent(doubleClick());
                        return null;
                    });
            await(() -> node("ton-product-editor") != null);
            fx(
                    () -> {
                        assertEquals("ZRMSTA54", ((TextField) node("ton-product-code")).getText());
                        assertTrue(
                                ((Label) node("ton-breadcrumb"))
                                        .getText()
                                        .endsWith("Prodotti tecnici › ZRMSTA54 · Thor A54"));
                        assertNull(node("ton-product-heading"));
                        assertRefreshOnRight("product");
                        assertParentBesideStatus("product");
                        assertEquals(
                                List.of(
                                        "Anagrafica",
                                        "Articoli",
                                        "Specifiche di produzione",
                                        "Storico"),
                                ((TabPane) node("ton-product-tabs"))
                                        .getTabs().stream().map(Tab::getText).toList());
                        selectSheet("ton-product-tabs", "Specifiche di produzione");
                        screenshot("target/product-production-specifications.png");
                        screenshot("target/product-shared-palette.png");
                        ((TabPane) node("ton-product-tabs")).getSelectionModel().select(1);
                        return null;
                    });
            await(
                    () ->
                            node("ton-product-children-table") instanceof TableView<?> table
                                    && table.getItems().size() == 55);
            fx(
                    () -> {
                        assertNull(node("ton-product-children-open"));
                        assertNull(node("ton-product-children-next"));
                        assertNull(node("ton-product-children-previous"));
                        assertNoCounters();
                        assertTrue(
                                stage.getScene().getRoot().lookupAll(".label").stream()
                                        .noneMatch(
                                                n ->
                                                        n instanceof Label l
                                                                && l.getText()
                                                                        .startsWith(
                                                                                "Gli elementi"
                                                                                    + " vengono"
                                                                                    + " creati")));
                        assertStretchTable("ton-product-children-table", "ton-product-tabs");
                        screenshot("target/product-articles-single-list.png");
                        TableView<?> table = (TableView<?>) node("ton-product-children-table");
                        layout();
                        assertEvenColumns(table);
                        TableRow<?> row =
                                table.lookupAll(".table-row-cell").stream()
                                        .filter(n -> n instanceof TableRow<?> r && !r.isEmpty())
                                        .map(n -> (TableRow<?>) n)
                                        .findFirst()
                                        .orElseThrow();
                        row.fireEvent(doubleClick());
                        return null;
                    });
            await(() -> node("ton-article-editor") != null);
            fx(
                    () -> {
                        assertTrue(
                                ((Label) node("ton-breadcrumb"))
                                        .getText()
                                        .contains("Articoli › ZR9812MSTA54"));
                        assertNull(node("ton-article-heading"));
                        assertRefreshOnRight("article");
                        assertParentBesideStatus("article");
                        assertEquals(
                                List.of("Anagrafica", "Storico"),
                                ((TabPane) node("ton-article-tabs"))
                                        .getTabs().stream().map(Tab::getText).toList());
                        assertNull(node("ton-article-spec-version"));
                        var productSummary = (TextField) node("ton-article-product-summary");
                        assertEquals("ZRMSTA54 · Thor A54", productSummary.getText());
                        assertFalse(productSummary.isEditable());
                        assertTrue(productSummary.isVisible());
                        assertFalse(node("ton-article-parent").getParent().isVisible());
                        assertTrue(node("ton-article-parent").isDisabled());
                        screenshot("target/article-shared-palette.png");
                        button("ton-article-open-parent").fire();
                        return null;
                    });
            await(() -> node("ton-product-editor") != null);
            fx(
                    () -> {
                        button("ton-product-open-parent").fire();
                        return null;
                    });
            await(() -> node("ton-line-editor") != null);
            fx(
                    () -> {
                        button("ton-line-back").fire();
                        return null;
                    });
            await(() -> node("ton-lines-table") != null);
            fx(
                    () -> {
                        assertNoCounters();
                        assertNoFooter("lines");
                        screenshot("target/lines-list-palette.png");
                        button("ton-nav-technical").fire();
                        button("ton-tech-products-button").fire();
                        return null;
                    });
            await(
                    () ->
                            node("ton-products-table") instanceof TableView<?> t
                                    && t.getItems().size() == 55);
            fx(
                    () -> {
                        assertNoCounters();
                        screenshot("target/products-list-palette.png");
                        assertNoFooter("products");
                        return null;
                    });
            fx(
                    () -> {
                        button("ton-nav-technical").fire();
                        button("ton-tech-articles-button").fire();
                        return null;
                    });
            await(
                    () ->
                            node("ton-articles-table") instanceof TableView<?> t
                                    && t.getItems().size() == 55);
            fx(
                    () -> {
                        assertNoCounters();
                        screenshot("target/articles-list-palette.png");
                        assertNoFooter("articles");
                        return null;
                    });
            fx(
                    () -> {
                        button("ton-article-new").fire();
                        return null;
                    });
            await(() -> node("ton-article-editor") != null);
            fx(
                    () -> {
                        assertTrue(node("ton-article-parent").getParent().isVisible());
                        assertFalse(node("ton-article-parent").isDisabled());
                        assertFalse(node("ton-article-product-summary").isVisible());
                        button("ton-article-back").fire();
                        return null;
                    });
            await(() -> node("ton-articles-table") != null);
            fx(
                    () -> {
                        button("ton-nav-technical").fire();
                        button("ton-tech-lines-button").fire();
                        return null;
                    });
            await(() -> node("ton-lines-table") != null);
            fx(
                    () -> {
                        new com.orodent.ecos.ton.features.compositions.view.RecipePowderChecks()
                                .verify();
                        return null;
                    });
            verifyTechnicalLists();
            verifyDocumentList();
            fx(
                    () -> {
                        button("ton-nav-technical").fire();
                        button("ton-tech-lines-button").fire();
                        return null;
                    });
            await(() -> node("ton-lines-table") != null);
            fx(
                    () -> {
                        button("ton-line-new").fire();
                        return null;
                    });
            await(() -> node("ton-line-editor") != null);
            fx(
                    () -> {
                        assertTrue(
                                ((Label) node("ton-breadcrumb"))
                                        .getText()
                                        .endsWith("Linee › Nuova linea"));
                        stage.setWidth(1000);
                        stage.setHeight(720);
                        return null;
                    });
            Thread.sleep(200);
            fx(
                    () -> {
                        screenshot("target/line-shared-palette-compact.png");
                        return null;
                    });
            verifyTraceability();
            assertTrue(errors.isEmpty(), () -> errors.toString());
        } finally {
            fx(
                    () -> {
                        session.close();
                        stage.close();
                        return null;
                    });
            workers.shutdownNow();
            workers.awaitTermination(10, TimeUnit.SECONDS);
            Platform.exit();
            try {
                DriverManager.getConnection(url + ";drop=true", "APP", "pw");
            } catch (SQLException expected) {
            }
        }
    }

    private void verifyTraceability() throws Exception {
        fx(
                () -> {
                    button("ton-nav-traceability").fire();
                    button("ton-tech-lots-button").fire();
                    return null;
                });
        await(() -> node("ton-trace-view") != null);
        fx(
                () -> {
                    button("ton-trace-search").fire();
                    assertTrue(((Label) node("ton-trace-status")).getText().contains("Inserisci"));
                    ((TextField) node("ton-trace-article")).setText("ARTICOLO-ASSENTE");
                    ((TextField) node("ton-trace-lot")).setText("LOTTO-ASSENTE");
                    button("ton-trace-search").fire();
                    return null;
                });
        await(() -> ((Label) node("ton-trace-status")).getText().contains("Nessun dato"));
        fx(
                () -> {
                    var view =
                            (com.orodent.ecos.ton.features.traceability.view.TraceabilityView)
                                    node("ton-trace-view");
                    String common =
                            "{\"identita\":{\"articolo_codice\":\"ARTICOLO\",\"lotto\":\"LOTTO\"},\"caratteristiche\":{\"prodotto\":{\"Versione\":1}}}";
                    view.show(
                            new com.orodent.ecos.database.DiscTraceability.Lookup(
                                    "ARTICOLO", "LOTTO", true, common, 2, null, null, List.of()));
                    assertTrue(((TabPane) node("ton-trace-tabs")).getTabs().get(1).isDisable());
                    var measurement = new com.google.gson.JsonObject();
                    measurement.addProperty("NUMERO_REVISIONE", 1);
                    measurement.addProperty("MARCATURA", "ARTICOLO LOTTO Disco 2\n98,10 × 14,20");
                    measurement.addProperty("STATO", "COMPLETA");
                    view.show(
                            new com.orodent.ecos.database.DiscTraceability.Lookup(
                                    "ARTICOLO",
                                    "LOTTO",
                                    true,
                                    common,
                                    2,
                                    2,
                                    15L,
                                    List.of(measurement.toString())));
                    var tabs = (TabPane) node("ton-trace-tabs");
                    assertFalse(tabs.getTabs().get(1).isDisable());
                    tabs.getSelectionModel().select(1);
                    assertTrue(
                            ((TextArea) node("ton-trace-marking"))
                                    .getText()
                                    .contains("ARTICOLO LOTTO Disco 2\n98,10 × 14,20"));
                    screenshot("target/disc-traceability.png");
                    return null;
                });
    }

    private void verifyTechnicalLists() throws Exception {
        fx(
                () -> {
                    button("ton-nav-technical").fire();
                    button("ton-tech-compositions-button").fire();
                    return null;
                });
        await(
                () ->
                        node("ton-compositions-table") instanceof TableView<?> table
                                && table.getItems().size() == 55);
        fx(
                () -> {
                    assertNoCounters();
                    assertEvenColumns((TableView<?>) node("ton-compositions-table"));
                    screenshot("target/compositions-list-palette.png");
                    var view =
                            (com.orodent.ecos.ton.features.compositions.view.CompositionsView)
                                    node("ton-compositions-view");
                    view.list().error("Errore di caricamento simulato");
                    assertTrue(node("ton-compositions-status").isVisible());
                    assertEquals(
                            "Errore di caricamento simulato",
                            ((Label) node("ton-compositions-status")).getText());
                    button("ton-compositions-refresh").fire();
                    return null;
                });
        await(() -> ((Label) node("ton-compositions-status")).getText().isEmpty());
        fx(
                () -> {
                    assertNoFooter("compositions");
                    return null;
                });
        fx(
                () -> {
                    TextField search = (TextField) node("ton-composition-search");
                    search.setText("ZRMSTA54");
                    search.getOnAction().handle(new javafx.event.ActionEvent());
                    return null;
                });
        await(() -> ((TableView<?>) node("ton-compositions-table")).getItems().size() == 1);
        fx(
                () -> {
                    var table = (TableView<?>) node("ton-compositions-table");
                    table.getSelectionModel().selectFirst();
                    table.fireEvent(doubleClick());
                    return null;
                });
        await(() -> node("ton-composition-editor") != null);
        fx(
                () -> {
                    assertRefreshOnRight("composition");
                    assertTrue(
                            ((Label) node("ton-breadcrumb"))
                                    .getText()
                                    .contains("Composizioni › ZRMSTA54"));
                    assertNull(node("ton-composition-heading"));
                    assertTrue(node("ton-composition-notes").isDisabled());
                    assertEquals(
                            "← Torna alle composizioni", button("ton-composition-back").getText());
                    screenshot("target/composition-detail-approved-shared.png");
                    stage.setWidth(1000);
                    stage.setHeight(720);
                    return null;
                });
        Thread.sleep(200);
        fx(
                () -> {
                    screenshot("target/composition-detail-compact-shared.png");
                    stage.setWidth(1600);
                    stage.setHeight(1000);
                    button("ton-composition-copy").fire();
                    return null;
                });
        await(() -> ((Label) node("ton-composition-status")).getText().startsWith("v2"));
        fx(
                () -> {
                    assertFalse(node("ton-composition-notes").isDisabled());
                    ((TabPane) node("ton-composition-tabs")).getSelectionModel().selectFirst();
                    ((TextArea) node("ton-composition-notes"))
                            .setText("Nota salvata dal contenitore comune");
                    button("ton-composition-save").fire();
                    return null;
                });
        await(() -> ((Label) node("ton-composition-feedback")).getText().contains("salvata"));
        fx(
                () -> {
                    assertEquals(
                            "Nota salvata dal contenitore comune",
                            ((TextArea) node("ton-composition-notes")).getText());
                    var versions = (ComboBox<?>) node("ton-composition-version");
                    assertEquals(2, versions.getItems().size());
                    versions.getSelectionModel().selectLast();
                    return null;
                });
        await(
                () ->
                        node("ton-composition-status") instanceof Label status
                                && status.getText().startsWith("v1"));
        fx(
                () -> {
                    assertTrue(node("ton-composition-notes").isDisabled());
                    assertEquals("", ((TextArea) node("ton-composition-notes")).getText());
                    button("ton-composition-back").fire();
                    return null;
                });
        await(
                () ->
                        node("ton-compositions-table") instanceof TableView<?> table
                                && table.getItems().size() == 1);
        fx(
                () -> {
                    button("ton-nav-technical").fire();
                    button("ton-tech-models-button").fire();
                    return null;
                });
        await(
                () ->
                        node("ton-models-table") instanceof TableView<?> table
                                && table.getItems().size() == 55);
        fx(
                () -> {
                    assertNoCounters();
                    assertEvenColumns((TableView<?>) node("ton-models-table"));
                    screenshot("target/disk-models-list-palette.png");
                    assertNoFooter("models");
                    return null;
                });
        fx(
                () -> {
                    ((TitledPane) node("ton-model-filters")).setExpanded(true);
                    ((ComboBox<?>) node("ton-model-filter")).getSelectionModel().select(2);
                    return null;
                });
        await(() -> ((TableView<?>) node("ton-models-table")).getItems().size() == 1);
        fx(
                () -> {
                    ((ComboBox<?>) node("ton-model-filter")).getSelectionModel().selectFirst();
                    return null;
                });
        await(() -> ((TableView<?>) node("ton-models-table")).getItems().size() == 55);
        fx(
                () -> {
                    TextField search = (TextField) node("ton-model-search");
                    search.setText("MODEL-54");
                    search.getOnAction().handle(new javafx.event.ActionEvent());
                    return null;
                });
        await(() -> ((TableView<?>) node("ton-models-table")).getItems().size() == 1);
        fx(
                () -> {
                    var table = (TableView<?>) node("ton-models-table");
                    table.getSelectionModel().selectFirst();
                    table.fireEvent(doubleClick());
                    return null;
                });
        await(() -> node("ton-model-editor") != null);
        fx(
                () -> {
                    assertTrue(
                            ((Label) node("ton-breadcrumb"))
                                    .getText()
                                    .endsWith("Modelli disco › MODEL-54"));
                    assertNull(node("ton-model-heading"));
                    assertNull(node("ton-model-version"));
                    assertEquals("← Torna ai modelli", button("ton-model-back").getText());
                    assertRefreshOnRight("model");
                    assertTrue(node("ton-model-reference-mould").isDisabled());
                    screenshot("target/disk-model-detail-approved.png");
                    button("ton-model-copy").fire();
                    return null;
                });
        await(
                () ->
                        node("ton-model-editor") != null
                                && ((Label) node("ton-model-status")).getText().startsWith("v2"));
        fx(
                () -> {
                    assertFalse(node("ton-model-reference-mould").isDisabled());
                    screenshot("target/disk-model-detail-draft.png");
                    ((TabPane) node("ton-model-tabs")).getSelectionModel().select(5);
                    return null;
                });
        await(
                () ->
                        node("ton-model-versions-table") instanceof TableView<?> t
                                && t.getItems().size() == 2);
        fx(
                () -> {
                    assertRecords(
                            "ton-model-versions", "ton-model-versions-table", "ton-model-tabs");
                    screenshot("target/model-shared-versions.png");
                    var table = (TableView<?>) node("ton-model-versions-table");
                    table.getSelectionModel().selectLast();
                    openRecord(table, table.getItems().size() - 1);
                    return null;
                });
        await(
                () ->
                        node("ton-model-reference-mould") != null
                                && node("ton-model-reference-mould").isDisabled());
        fx(
                () -> {
                    assertTrue(((Label) node("ton-model-status")).getText().startsWith("v1"));
                    button("ton-model-back").fire();
                    return null;
                });
        await(
                () ->
                        node("ton-models-table") instanceof TableView<?> table
                                && table.getItems().size() == 1);
        fx(
                () -> {
                    stage.setWidth(1000);
                    stage.setHeight(720);
                    return null;
                });
        Thread.sleep(150);
        fx(
                () -> {
                    screenshot("target/disk-models-list-compact.png");
                    stage.setWidth(1600);
                    stage.setHeight(1000);
                    return null;
                });
    }

    private void verifyDocumentList() throws Exception {
        fx(
                () -> {
                    button("ton-nav-documents").fire();
                    button("ton-tech-document_templates-button").fire();
                    return null;
                });
        await(
                () ->
                        node("ton-document-table") instanceof TableView<?> t
                                && t.getItems().size() == 55);
        fx(
                () -> {
                    assertCommonList("ton-document-list");
                    assertTrue(
                            stage.getScene()
                                    .getRoot()
                                    .lookupAll(".ton-technical-detail")
                                    .isEmpty());
                    var view =
                            (com.orodent.ecos.ton.features.documents.view.DocumentTemplatesView)
                                    node("ton-document-templates-view");
                    view.listingBusy(true);
                    view.listingBusy(false);
                    view.feedback("Errore di caricamento simulato", true);
                    assertFalse(button("ton-document-refresh").isDisabled());
                    assertTrue(node("ton-document-feedback").isVisible());
                    view.page(
                            new com.orodent.ecos.ton.features.documents.model.DocumentTemplates
                                    .Page(view.table.getItems().stream().toList(), 0, false));
                    assertFalse(node("ton-document-feedback").isVisible());
                    assertNull(node("ton-document-open"));
                    assertNull(node("ton-document-next"));
                    assertNull(node("ton-document-previous"));
                    assertNull(node("ton-document-webview"));
                    assertEquals("Aggiorna", button("ton-document-refresh").getText());
                    assertEvenColumns((TableView<?>) node("ton-document-table"));
                    screenshot("target/document-models-list-shared.png");
                    stage.setWidth(1000);
                    stage.setHeight(720);
                    return null;
                });
        Thread.sleep(200);
        fx(
                () -> {
                    screenshot("target/document-models-list-compact.png");
                    var table = (TableView<?>) node("ton-document-table");
                    assertTrue(table.getHeight() > 180);
                    TextField search = (TextField) node("ton-document-search");
                    search.setText("DOC-54");
                    search.getOnAction().handle(new javafx.event.ActionEvent());
                    return null;
                });
        await(() -> ((TableView<?>) node("ton-document-table")).getItems().size() == 1);
        fx(
                () -> {
                    TextField search = (TextField) node("ton-document-search");
                    search.setText("missing-document");
                    search.getOnAction().handle(new javafx.event.ActionEvent());
                    return null;
                });
        await(() -> ((TableView<?>) node("ton-document-table")).getItems().isEmpty());
        fx(
                () -> {
                    ((TextField) node("ton-document-search")).clear();
                    button("ton-document-refresh").fire();
                    stage.setWidth(1600);
                    stage.setHeight(1000);
                    return null;
                });
        await(() -> ((TableView<?>) node("ton-document-table")).getItems().size() == 55);
    }

    private void assertCommonList(String id) {
        assertInstanceOf(TonListView.class, node(id));
        assertEquals(1, stage.getScene().getRoot().lookupAll(".ton-list-page").size());
    }

    private void assertNoFooter(String plural) {
        assertCommonList(
                switch (plural) {
                    case "compositions" -> "ton-composition-list";
                    case "models" -> "ton-model-list";
                    default -> "ton-" + plural + "-list";
                });
        assertNull(node("ton-" + plural + "-next"));
        assertNull(node("ton-" + plural + "-previous"));
        String singular =
                switch (plural) {
                    case "lines" -> "line";
                    case "products" -> "product";
                    case "articles" -> "article";
                    default -> null;
                };
        assertNull(
                node(
                        "ton-"
                                + (singular == null ? plural : singular)
                                + (singular == null ? "-open" : "-edit")));
    }

    private void assertNoCounters() {
        assertTrue(
                stage.getScene().getRoot().lookupAll(".label").stream()
                        .filter(
                                n -> {
                                    for (javafx.scene.Node p = n; p != null; p = p.getParent())
                                        if (!p.isVisible()) return false;
                                    return true;
                                })
                        .noneMatch(
                                n ->
                                        n instanceof Label label
                                                && (label.getText()
                                                                .matches(
                                                                        "[0-9]+[–-][0-9]+ di"
                                                                                + " [0-9]+")
                                                        || label.getText()
                                                                .equals("Nessun collegamento"))));
    }

    private void assertRefreshOnRight(String kind) {
        layout();
        var button = node("ton-" + kind + "-reload");
        var editor = node("ton-" + kind + "-editor");
        assertInstanceOf(TechnicalDetailView.class, editor);
        assertEquals("Aggiorna dati", ((Button) button).getText());
        assertTrue(
                button.localToScene(button.getBoundsInLocal()).getMaxX()
                        > editor.localToScene(editor.getBoundsInLocal()).getMaxX() - 40);
    }

    private void assertParentBesideStatus(String kind) {
        var button = node("ton-" + kind + "-open-parent");
        var status = node("ton-" + kind + "-status");
        var card = status.getParent();
        assertSame(card.getParent(), button.getParent());
        assertFalse(button.isDisabled());
        assertTrue(button.getBoundsInParent().getMinX() > card.getBoundsInParent().getMaxX());
    }

    private void assertEvenColumns(TableView<?> table) {
        double min =
                table.getColumns().stream().mapToDouble(TableColumn::getWidth).min().orElseThrow();
        double max =
                table.getColumns().stream().mapToDouble(TableColumn::getWidth).max().orElseThrow();
        double sum = table.getColumns().stream().mapToDouble(TableColumn::getWidth).sum();
        assertTrue(max - min <= 2, "Columns should share the width evenly: " + min + ".." + max);
        assertTrue(
                sum >= table.getWidth() - 25 && sum <= table.getWidth() + 2,
                "Columns must fill the table: " + sum + " / " + table.getWidth());
    }

    private MouseEvent doubleClick() {
        return new MouseEvent(
                MouseEvent.MOUSE_CLICKED,
                5,
                5,
                5,
                5,
                MouseButton.PRIMARY,
                2,
                false,
                false,
                false,
                false,
                false,
                false,
                false,
                false,
                false,
                true,
                null);
    }

    private Node node(String id) {
        return stage.getScene().getRoot().lookup("#" + id);
    }

    private Button button(String id) {
        if (id.startsWith("ton-nav-") && node(id) == null) {
            ((Button) node("ton-menu-button")).fire();
            layout();
        }
        return (Button) Objects.requireNonNull(node(id), id);
    }

    private void layout() {
        stage.getScene().getRoot().applyCss();
        stage.getScene().getRoot().layout();
    }

    private void selectSheet(String id, String title) {
        var tabs = (TabPane) node(id);
        tabs.getSelectionModel()
                .select(
                        tabs.getTabs().stream()
                                .filter(t -> t.getText().equals(title))
                                .findFirst()
                                .orElseThrow());
        layout();
    }

    private void openRecord(TableView<?> table, int index) {
        table.scrollTo(index);
        layout();
        var row =
                table.lookupAll(".table-row-cell").stream()
                        .filter(
                                n ->
                                        n instanceof TableRow<?> r
                                                && !r.isEmpty()
                                                && r.getIndex() == index)
                        .findFirst()
                        .orElseThrow();
        row.fireEvent(doubleClick());
    }

    private void assertStretchTable(String tableId, String tabsId) {
        layout();
        var scroll =
                (ScrollPane)
                        ((TabPane) node(tabsId)).getSelectionModel().getSelectedItem().getContent();
        assertTrue(
                ((TableView<?>) node(tableId)).getHeight()
                        > scroll.getViewportBounds().getHeight() * 0.65,
                tableId + " must use the sheet height");
    }

    private void assertRecords(String base, String table, String tabs) {
        assertStretchTable(table, tabs);
        assertNull(node(base + "-previous"));
        assertNull(node(base + "-next"));
        assertNull(node(base + "-open"));
        var refresh =
                node(base + "-refresh").localToScene(node(base + "-refresh").getBoundsInLocal());
        var title = node(base + "-title").localToScene(node(base + "-title").getBoundsInLocal());
        var bounds = node(table).localToScene(node(table).getBoundsInLocal());
        assertEquals(title.getCenterY(), refresh.getCenterY(), 2, base + " title and refresh");
        assertEquals(bounds.getMaxX(), refresh.getMaxX(), 3, base + " refresh at right edge");
    }

    private void screenshot(String path) throws Exception {
        layout();
        var snap = stage.getScene().snapshot(null);
        var out =
                new java.awt.image.BufferedImage(
                        (int) snap.getWidth(),
                        (int) snap.getHeight(),
                        java.awt.image.BufferedImage.TYPE_INT_ARGB);
        for (int y = 0; y < out.getHeight(); y++)
            for (int x = 0; x < out.getWidth(); x++)
                out.setRGB(x, y, snap.getPixelReader().getArgb(x, y));
        javax.imageio.ImageIO.write(out, "png", Path.of(path).toFile());
    }

    private <T> T fx(Callable<T> task) throws Exception {
        var future =
                new FutureTask<T>(
                        () -> {
                            if (stage != null && stage.getScene() != null) layout();
                            return task.call();
                        });
        Platform.runLater(future);
        return future.get(20, TimeUnit.SECONDS);
    }

    private void await(BooleanSupplier condition) throws Exception {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(20);
        while (System.nanoTime() < deadline) {
            if (fx(condition::getAsBoolean)) return;
            Thread.sleep(40);
        }
        throw new AssertionError("UI operation timed out");
    }
}
