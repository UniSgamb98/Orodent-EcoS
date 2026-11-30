package com.orodent.ecos.ton.features.catalog.service;

import static org.junit.jupiter.api.Assertions.*;

import com.orodent.ecos.core.ConnectionProvider;
import com.orodent.ecos.database.DatabaseSchema;
import com.orodent.ecos.ton.features.catalog.model.CatalogKind;
import com.orodent.ecos.ton.features.catalog.model.CatalogModels.*;
import com.orodent.ecos.ton.features.catalog.repository.*;

import org.junit.jupiter.api.*;

import java.math.BigDecimal;
import java.sql.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;

class CatalogServiceTest {
    private String url, previousLog;
    private ConnectionProvider db;
    private ExecutorService workers;
    private CatalogService service;
    private SpecificationService specs;
    private final AtomicInteger opened = new AtomicInteger(), onWorker = new AtomicInteger();

    @BeforeEach
    void open() throws Exception {
        previousLog = System.getProperty("derby.stream.error.file");
        System.setProperty("derby.stream.error.file", "target/ton-catalogues.log");
        Class.forName("org.apache.derby.jdbc.EmbeddedDriver");
        url = "jdbc:derby:memory:catalogue_" + UUID.randomUUID().toString().replace("-", "");
        db =
                () -> {
                    try {
                        return DriverManager.getConnection(url + ";create=true", "APP", "pw");
                    } catch (SQLException e) {
                        throw new IllegalStateException(e);
                    }
                };
        new DatabaseSchema(db).initialize();
        db.withTransaction(
                c -> {
                    com.orodent.ecos.ton.CubatureTestRules.register(c, "legacy");
                    com.orodent.ecos.ton.CubatureTestRules.register(c, "dosi-v1");
                    com.orodent.ecos.ton.CubatureTestRules.register(c, "other");
                    com.orodent.ecos.ton.CubatureTestRules.register(c, "v1");
                    com.orodent.ecos.ton.CubatureTestRules.register(c, "v2");
                    return null;
                });
        workers = Executors.newFixedThreadPool(2, r -> new Thread(r, "catalogue-worker"));
        ConnectionProvider tracked =
                () -> {
                    opened.incrementAndGet();
                    if (Thread.currentThread().getName().equals("catalogue-worker"))
                        onWorker.incrementAndGet();
                    return db.openConnection();
                };
        service = new CatalogService(tracked, workers);
        specs = new SpecificationService(tracked, workers);
    }

    @AfterEach
    void close() throws Exception {
        workers.shutdown();
        assertTrue(workers.awaitTermination(5, TimeUnit.SECONDS));
        try {
            DriverManager.getConnection(url + ";drop=true", "APP", "pw");
        } catch (SQLException e) {
            assertEquals("08006", e.getSQLState());
        } finally {
            if (previousLog == null) System.clearProperty("derby.stream.error.file");
            else System.setProperty("derby.stream.error.file", previousLog);
        }
    }

    @Test
    void upgradesExistingSpecificationsAndPinsMarkingSnapshotsWithExactUsages() {
        var product = product(line(), "A1");
        technical(product.id());
        product =
                (Product)
                        specs.save(product, null, new SpecificationDraft(1, 1, "v1", ""), true)
                                .join()
                                .entry();
        var old = specs.page(product, 0, "", "").join().rows().getFirst();
        assertNull(old.markingVersionId());
        removeTechnicalHistoryMigration();
        execute(
                "ALTER TABLE TON.CONFIGURAZIONI_PRODOTTO DROP CONSTRAINT fk_ton_cfg_marcatura",
                "ALTER TABLE TON.CONFIGURAZIONI_PRODOTTO DROP COLUMN marcatura_versione_id",
                "DELETE FROM ECOS.ECOS_SCHEMA_HISTORY WHERE version=35");
        new DatabaseSchema(db).initialize();
        new DatabaseSchema(db).initialize();
        assertEquals(old, specs.page(product, 0, "", "").join().rows().getFirst());
        var marking =
                new com.orodent.ecos.ton.features.marking.service.MarkingTemplateService(
                        db, workers);
        var content =
                new com.orodent.ecos.ton.features.marking.model.MarkingTemplates.Draft(
                        "DORSO",
                        "Dorso",
                        "",
                        true,
                        "{codice_articolo} LOT {lotto}",
                        null,
                        Map.of(),
                        ",");
        var first = marking.save(null, null, content, true).join();
        var draft = marking.copy(first.entry(), first.selected()).join();
        product = (Product) specs.copy(product, old).join().entry();
        var copy = specs.page(product, 0, "", "").join().rows().getFirst();
        final var currentProduct = product;
        assertThrows(
                CompletionException.class,
                () ->
                        specs.save(
                                        currentProduct,
                                        copy,
                                        new SpecificationDraft(
                                                1, 1, "v1", "", null, null, draft.selected().id()),
                                        true)
                                .join());
        var second = marking.save(draft.entry(), draft.selected(), content, true).join();
        product =
                (Product)
                        specs.save(
                                        product,
                                        copy,
                                        new SpecificationDraft(
                                                1, 1, "v1", "", null, null, first.selected().id()),
                                        true)
                                .join()
                                .entry();
        var pinned = specs.page(product, 0, "", "").join().rows().getFirst();
        assertEquals(first.selected().id(), pinned.markingVersionId());
        assertTrue(pinned.markingLabel().contains("v1"));
        product = (Product) specs.copy(product, pinned).join().entry();
        var page = specs.page(product, 0, "", "").join();
        var next = page.rows().getFirst();
        assertEquals(first.selected().id(), next.markingVersionId());
        assertEquals(2, page.markingTemplates().size());
        product =
                (Product)
                        specs.save(
                                        product,
                                        next,
                                        new SpecificationDraft(
                                                1, 1, "v1", "", null, null, second.selected().id()),
                                        true)
                                .join()
                                .entry();
        var finalPage = specs.page(product, 0, "", "").join();
        assertEquals(second.selected().id(), finalPage.rows().getFirst().markingVersionId());
        assertEquals(first.selected().id(), finalPage.rows().get(1).markingVersionId());
        assertNull(finalPage.rows().getLast().markingVersionId());
        assertEquals(
                2, marking.usages(first.selected().id()).join().getFirst().specificationVersion());
        assertEquals(
                3, marking.usages(second.selected().id()).join().getFirst().specificationVersion());
        assertEquals(second.selected().id(), draft.selected().id());
        assertFalse(marking.usages(draft.selected().id()).join().isEmpty());
        assertEquals(
                product.id(), marking.usages(first.selected().id()).join().getFirst().productId());
    }

    @Test
    void pinsTheChosenLabelVersionAndCarriesItIntoNewSpecificationDrafts() {
        var product = product(line(), "A1");
        technical(product.id());
        var documents =
                new com.orodent.ecos.ton.features.documents.service.DocumentTemplateService(
                        db, workers);
        String model =
                """
{"schemaVersion":5,"purpose":"ETICHETTA","title":"Scatola","page":{"format":"custom","width":100,"height":65,"orientation":"portrait","margin":3},"content":{"type":"doc","content":[{"type":"paragraph","content":[{"type":"labelField","attrs":{"key":"article"}}]}]}}
""";
        var label =
                documents
                        .create(
                                new com.orodent.ecos.ton.features.documents.model.DocumentTemplates
                                        .Draft("BOX", model),
                                true)
                        .join();
        product =
                (Product)
                        specs.save(
                                        product,
                                        null,
                                        new SpecificationDraft(
                                                1, 1, "v1", "", null, label.template().id()),
                                        true)
                                .join()
                                .entry();
        var first = specs.page(product, 0, "", "").join().rows().getFirst();
        assertEquals(label.template().id(), first.labelTemplateId());
        var label2 = documents.newVersion(label.template()).join();
        label2 =
                documents
                        .save(
                                label2.template(),
                                new com.orodent.ecos.ton.features.documents.model.DocumentTemplates
                                        .Draft("BOX", model.replace("65", "70")),
                                true)
                        .join();
        product = (Product) service.load(CatalogKind.PRODUCTS, product.id()).join().entry();
        var automatic = specs.page(product, 0, "", "").join().rows().getFirst();
        assertEquals(1, automatic.number());
        assertEquals(2, automatic.functionalRevision());
        assertEquals(label2.template().id(), automatic.labelTemplateId());
        assertEquals(automatic.id(), product.defaultSpecification());
        product = (Product) specs.copy(product, first).join().entry();
        var page = specs.page(product, 0, "", "").join();
        var copied = page.rows().getFirst();
        assertEquals(label.template().id(), copied.labelTemplateId());
        assertEquals(2, page.labelTemplates().size());
        product =
                (Product)
                        specs.save(
                                        product,
                                        copied,
                                        new SpecificationDraft(
                                                1,
                                                1,
                                                "v1",
                                                "",
                                                copied.calculationVersionId(),
                                                label2.template().id()),
                                        true)
                                .join()
                                .entry();
        var finalPage = specs.page(product, 0, "", "").join();
        assertEquals(label2.template().id(), finalPage.rows().getFirst().labelTemplateId());
        assertEquals(label.template().id(), finalPage.rows().getLast().labelTemplateId());
    }

    @Test
    void gtinIsValidatedAndVersionedWithTheArticle() {
        var product = product(line(), "A1");
        var article = article(product, "GTIN-TEST");
        var changed =
                (Article)
                        service.save(
                                        article,
                                        new ArticleDraft(
                                                article.code(),
                                                article.name(),
                                                product.id(),
                                                article.diameter(),
                                                article.height(),
                                                "",
                                                true,
                                                "4006381333931"))
                                .join()
                                .entry();
        assertEquals("04006381333931", changed.gtin());
        var history = service.allHistory(CatalogKind.ARTICLES, article.id()).join();
        assertEquals("04006381333931", ((Article) history.rows().getFirst().snapshot()).gtin());
        assertNull(((Article) history.rows().getLast().snapshot()).gtin());
        assertEquals(
                changed.gtin(),
                ((ArticleDraft)
                                com.orodent.ecos.ton.features.catalog.model.CatalogModels.draft(
                                        changed))
                        .gtin());
        assertThrows(
                IllegalArgumentException.class,
                () ->
                        new ArticleDraft(
                                "BAD",
                                "",
                                product.id(),
                                article.diameter(),
                                article.height(),
                                "",
                                true,
                                "4006381333932"));
    }

    @Test
    void completeRevisionSheetIncludesSnapshotsBeyondTheFirstPage() {
        Line current = line();
        long id = current.id();
        for (int number = 2; number <= 52; number++)
            current =
                    (Line)
                            service.save(
                                            current,
                                            new LineDraft(
                                                    current.code(),
                                                    "Nome " + number,
                                                    current.technology(),
                                                    current.material(),
                                                    "Nota " + number,
                                                    true))
                                    .join()
                                    .entry();
        var complete = service.allHistory(CatalogKind.LINES, id).join();
        assertEquals(52, complete.rows().size());
        assertEquals("Nome 52", complete.rows().getFirst().snapshot().name());
        assertEquals("Linea", complete.rows().getLast().snapshot().name());
        assertEquals(50, service.history(CatalogKind.LINES, id, 0).join().rows().size());
    }

    @Test
    void generatesProductIdentityFromTheCurrentLineAndCanonicalColor() {
        Line line =
                (Line)
                        service.create(new LineDraft("MST", "Thor", "", "", "", true))
                                .join()
                                .entry();
        ProductDraft pending = ProductDraft.configured(line.id(), " a0 ", "Nota", true);
        Product product = (Product) service.create(pending).join().entry();
        assertEquals("MSTA0", product.code());
        assertEquals("Thor A0", product.name());
        assertEquals("Nota", product.meta().notes());
        assertEquals(product, service.load(CatalogKind.PRODUCTS, product.id()).join().entry());

        ProductDraft beforeRename = ProductDraft.configured(line.id(), " a3.5 ", "", true);
        service.save(line, new LineDraft("MS", "Thor aggiornata", "", "", "", true)).join();
        Product shade = (Product) service.create(beforeRename).join().entry();
        assertEquals("MSA3.5", shade.code());
        assertEquals("Thor aggiornata A3.5", shade.name());
        Product uncolored =
                (Product)
                        service.create(ProductDraft.configured(line.id(), "Senza colore", "", true))
                                .join()
                                .entry();
        assertEquals("MS", uncolored.code());
        assertEquals("Thor aggiornata Senza colore", uncolored.name());
    }

    @Test
    void regeneratesUnusedProductsAndKeepsHistoryWhenSelectionsChange() {
        Line line = line();
        Product product =
                (Product)
                        service.create(ProductDraft.configured(line.id(), "A0", "", true))
                                .join()
                                .entry();
        Product changed =
                (Product)
                        service.save(
                                        product,
                                        ProductDraft.configured(
                                                line.id(), "A1", "Nuova nota", true))
                                .join()
                                .entry();
        assertEquals(product.id(), changed.id());
        assertEquals("ZR-MSTA1", changed.code());
        assertEquals("Linea A1", changed.name());
        var history = service.history(CatalogKind.PRODUCTS, product.id(), 0).join();
        assertEquals(2, history.total());
        assertEquals("ZR-MSTA0", history.rows().get(1).snapshot().code());
        assertEquals("Linea A0", history.rows().get(1).snapshot().name());

        Line other =
                (Line) service.create(new LineDraft("HT", "High", "", "", "", true)).join().entry();
        Product moved =
                (Product)
                        service.save(changed, ProductDraft.configured(other.id(), "A1", "", true))
                                .join()
                                .entry();
        assertEquals("HTA1", moved.code());
        assertEquals("High A1", moved.name());
        article(moved, "ARTICLE");
        Product used = (Product) service.load(CatalogKind.PRODUCTS, moved.id()).join().entry();
        assertThrows(
                CompletionException.class,
                () ->
                        service.save(used, ProductDraft.configured(other.id(), "A2", "", true))
                                .join());
        assertEquals(3, service.history(CatalogKind.PRODUCTS, product.id(), 0).join().total());
    }

    @Test
    void automaticProductDuplicatesRollbackWithoutChangingIdentityOrHistory() {
        Line line = line();
        Product first =
                (Product)
                        service.create(ProductDraft.configured(line.id(), "A0", "", true))
                                .join()
                                .entry();
        Product second =
                (Product)
                        service.create(ProductDraft.configured(line.id(), "A1", "", true))
                                .join()
                                .entry();
        assertThrows(
                CompletionException.class,
                () -> service.create(ProductDraft.configured(line.id(), " a0 ", "", true)).join());
        assertThrows(
                CompletionException.class,
                () ->
                        service.save(second, ProductDraft.configured(line.id(), "A0", "", true))
                                .join());
        assertEquals(first, service.load(CatalogKind.PRODUCTS, first.id()).join().entry());
        assertEquals(second, service.load(CatalogKind.PRODUCTS, second.id()).join().entry());
        assertEquals(2, service.page(CatalogKind.PRODUCTS, Filter.empty(), 0).join().total());
        assertEquals(1, service.history(CatalogKind.PRODUCTS, second.id(), 0).join().total());
    }

    @Test
    void changingNotesPreservesExistingIdentityEvenAfterLineCorrections() {
        Line line = line();
        Product legacy = product(line, "A0");
        article(legacy, "ARTICLE");
        Line currentLine = (Line) service.load(CatalogKind.LINES, line.id()).join().entry();
        service.save(
                        currentLine,
                        new LineDraft(
                                "MS",
                                "Nome corretto",
                                currentLine.technology(),
                                currentLine.material(),
                                "",
                                true))
                .join();
        Product used = (Product) service.load(CatalogKind.PRODUCTS, legacy.id()).join().entry();
        Product changed =
                (Product)
                        service.save(
                                        used,
                                        ProductDraft.configured(
                                                line.id(), "A0", "Nota aggiornata", true))
                                .join()
                                .entry();
        assertEquals(legacy.code(), changed.code());
        assertEquals(legacy.name(), changed.name());
        assertEquals("Nota aggiornata", changed.meta().notes());
        Product unchanged =
                (Product)
                        service.save(
                                        changed,
                                        ProductDraft.configured(
                                                line.id(), "A0", "Nota aggiornata", true))
                                .join()
                                .entry();
        assertEquals(changed.revision(), unchanged.revision());
        assertEquals(2, service.history(CatalogKind.PRODUCTS, legacy.id(), 0).join().total());
    }

    @Test
    void rejectsOversizedGeneratedCodesWithoutTruncatingOrInsertingRows() {
        Line line =
                (Line)
                        service.create(new LineDraft("X".repeat(50), "Linea", "", "", "", true))
                                .join()
                                .entry();
        CompletionException failure =
                assertThrows(
                        CompletionException.class,
                        () ->
                                service.create(ProductDraft.configured(line.id(), "A0", "", true))
                                        .join());
        assertInstanceOf(IllegalArgumentException.class, failure.getCause());
        assertTrue(failure.getCause().getMessage().contains("50 caratteri"));
        assertEquals(0, service.page(CatalogKind.PRODUCTS, Filter.empty(), 0).join().total());
        assertEquals(1, service.history(CatalogKind.LINES, line.id(), 0).join().total());
    }

    @Test
    void hierarchyInheritsLineAndColorAndAllIoRunsOnBorrowedWorkers() {
        Line line = line();
        Product product = product(line, "A2");
        Article article = article(product, "ZR9816MSTA2");
        assertEquals(line.id(), article.product().lineId());
        assertEquals("A2", article.product().color());
        assertTrue(article.available());
        assertEquals(
                1, service.history(CatalogKind.ARTICLES, article.id(), 0).join().rows().size());
        assertEquals(
                "CREAZIONE",
                service.history(CatalogKind.LINES, line.id(), 0).join().rows().getFirst().source());
        assertEquals(opened.get(), onWorker.get());
    }

    @Test
    void uniquenessAppliesToLineColorAndArticleFormatWithExactMeasurements() {
        Line l = line();
        Product p = product(l, " a2 ");
        assertEquals("A2", p.color());
        assertThrows(
                CompletionException.class,
                () ->
                        service.create(
                                        new ProductDraft(
                                                "OTHER", "Duplicato", l.id(), "A2", "", true))
                                .join());
        Article a = article(p, "ONE");
        assertThrows(
                CompletionException.class,
                () ->
                        service.create(
                                        new ArticleDraft(
                                                "TWO",
                                                "",
                                                p.id(),
                                                new BigDecimal("98.00"),
                                                new BigDecimal("16.0"),
                                                "",
                                                true))
                                .join());
        assertEquals(1, service.page(CatalogKind.ARTICLES, Filter.empty(), 0).join().total());
        assertThrows(
                IllegalArgumentException.class,
                () ->
                        new ArticleDraft(
                                "BAD",
                                "",
                                p.id(),
                                new BigDecimal("98.001"),
                                BigDecimal.ONE,
                                "",
                                true));
        assertThrows(
                IllegalArgumentException.class,
                () -> service.create(new ProductDraft("BAD", "", null, null, "", true)));
    }

    @Test
    void savesCompleteHistoryAndNoOpDoesNotCreateFakeRevisions() {
        Line l = line();
        LineDraft changed =
                new LineDraft(
                        l.code(), "Nome corretto", l.technology(), l.material(), "Nota", true);
        Line updated = (Line) service.save(l, changed).join().entry();
        var history = service.history(CatalogKind.LINES, l.id(), 0).join();
        assertEquals(2, history.total());
        assertEquals("Linea", history.rows().get(1).snapshot().name());
        assertEquals("Nota", history.rows().getFirst().snapshot().meta().notes());
        Line again = (Line) service.save(updated, changed).join().entry();
        assertEquals(updated.revision(), again.revision());
        assertEquals(2, service.history(CatalogKind.LINES, l.id(), 0).join().total());
    }

    @Test
    void deletionIsOnlyForUnusedEntriesAndArchivingPreservesChildren() {
        Line l = line();
        Product p = product(l, "A2");
        Article a = article(p, "ONE");
        assertFalse(service.load(CatalogKind.PRODUCTS, p.id()).join().deletable());
        assertThrows(CompletionException.class, () -> service.delete(p).join());
        service.delete(a).join();
        assertTrue(
                db.<Boolean>withConnection(
                                c ->
                                        new com.orodent.ecos.database.TechnicalHistory(c)
                                                .list(
                                                        com.orodent.ecos.database.TechnicalEntity
                                                                .ARTICLE,
                                                        Long.toString(a.id()))
                                                .isEmpty())
                        .booleanValue());
        assertTrue(service.load(CatalogKind.PRODUCTS, p.id()).join().deletable());
        service.delete(p).join();
        assertTrue(service.load(CatalogKind.LINES, l.id()).join().deletable());
        Line archived = (Line) service.setActive(l, false).join().entry();
        assertEquals(2, service.history(CatalogKind.LINES, l.id(), 0).join().total());
        assertFalse(service.load(CatalogKind.LINES, l.id()).join().deletable());
        assertThrows(CompletionException.class, () -> service.delete(archived).join());
        assertFalse(
                service.setActive(archived, true).join().entry().meta().notes().contains("fake"));
    }

    @Test
    void parentArchiveRemovesChoicesWithoutErasingExistingChildren() {
        Line l = line();
        Product p = product(l, "A2");
        Article a = article(p, "ONE");
        service.setActive(l, false).join();
        assertFalse(service.load(CatalogKind.ARTICLES, a.id()).join().entry().available());
        assertTrue(service.choices(CatalogKind.PRODUCTS, "", null).join().isEmpty());
        assertThrows(CompletionException.class, () -> article(p, "TWO"));
        assertEquals(1, service.page(CatalogKind.ARTICLES, Filter.empty(), 0).join().total());
        assertFalse(
                service.save(
                                p,
                                new ProductDraft(
                                        p.code(), "Correzione", l.id(), p.color(), "", true))
                        .join()
                        .entry()
                        .available());
    }

    @Test
    void structuralChangesAreBlockedAfterUseAndHistoricalCodesCannotBeReassigned() {
        Line l = line();
        Product p = product(l, "A2");
        Article a = article(p, "OLD");
        Line used = (Line) service.load(CatalogKind.LINES, l.id()).join().entry();
        Product usedP = (Product) service.load(CatalogKind.PRODUCTS, p.id()).join().entry();
        assertThrows(
                CompletionException.class,
                () ->
                        service.save(
                                        used,
                                        new LineDraft(
                                                l.code(),
                                                l.name(),
                                                "Altra tecnologia",
                                                l.material(),
                                                "",
                                                true))
                                .join());
        assertThrows(
                CompletionException.class,
                () ->
                        service.save(
                                        usedP,
                                        new ProductDraft(
                                                p.code(), p.name(), l.id(), "A3", "", true))
                                .join());
        service.save(
                        a,
                        new ArticleDraft(
                                "NEW", a.name(), p.id(), a.diameter(), a.height(), "", true))
                .join();
        assertThrows(
                CompletionException.class,
                () ->
                        service.create(
                                        new ArticleDraft(
                                                "OLD",
                                                "",
                                                p.id(),
                                                new BigDecimal("95"),
                                                a.height(),
                                                "",
                                                true))
                                .join());
    }

    @Test
    void savedArticlesCannotChangeProductEvenBeforeTheirFirstUse() {
        var line = line();
        var product = product(line, "A2");
        var other = product(line, "A3");
        var article = article(product, "FIXED");
        assertFalse(article.used());
        var error =
                assertThrows(
                        CompletionException.class,
                        () ->
                                service.save(
                                                article,
                                                new ArticleDraft(
                                                        article.code(),
                                                        article.name(),
                                                        other.id(),
                                                        article.diameter(),
                                                        article.height(),
                                                        "",
                                                        true))
                                        .join());
        assertTrue(error.getCause().getMessage().contains("prodotto di appartenenza"));
        var unchanged = (Article) service.load(CatalogKind.ARTICLES, article.id()).join().entry();
        assertEquals(article, unchanged);
        assertEquals(1, service.allHistory(CatalogKind.ARTICLES, article.id()).join().total());
        // Format corrections still belong to the same product and keep its technical specification.
        var corrected =
                (Article)
                        service.save(
                                        unchanged,
                                        new ArticleDraft(
                                                article.code(),
                                                article.name(),
                                                product.id(),
                                                article.diameter(),
                                                new BigDecimal("20"),
                                                "Corrected",
                                                true))
                                .join()
                                .entry();
        assertEquals(product.id(), corrected.product().id());
        assertEquals(0, new BigDecimal("20").compareTo(corrected.height()));
        assertEquals(2, service.allHistory(CatalogKind.ARTICLES, article.id()).join().total());
    }

    @Test
    void concurrentEditsHaveOneWinnerAndOneCompleteAuditSnapshot() throws Exception {
        Line l = line();
        var start = new CountDownLatch(1);
        CompletableFuture<Detail> one =
                CompletableFuture.supplyAsync(
                        () -> {
                            await(start);
                            return service.save(
                                            l,
                                            new LineDraft(
                                                    l.code(),
                                                    "Prima",
                                                    l.technology(),
                                                    l.material(),
                                                    "A",
                                                    true))
                                    .join();
                        });
        CompletableFuture<Detail> two =
                CompletableFuture.supplyAsync(
                        () -> {
                            await(start);
                            return service.save(
                                            l,
                                            new LineDraft(
                                                    l.code(),
                                                    "Seconda",
                                                    l.technology(),
                                                    l.material(),
                                                    "B",
                                                    true))
                                    .join();
                        });
        start.countDown();
        CompletableFuture.allOf(one.handle((v, e) -> null), two.handle((v, e) -> null))
                .get(10, TimeUnit.SECONDS);
        assertNotEquals(one.isCompletedExceptionally(), two.isCompletedExceptionally());
        assertEquals(2, service.history(CatalogKind.LINES, l.id(), 0).join().total());
        Entry current = service.load(CatalogKind.LINES, l.id()).join().entry();
        assertTrue(
                current.name().equals("Prima") && current.meta().notes().equals("A")
                        || current.name().equals("Seconda") && current.meta().notes().equals("B"));
    }

    @Test
    void aLateAuditFailureRollsBackMetadataAndOptimisticRevision() {
        Line l = line();
        execute(
                "INSERT INTO"
                    + " TON.LINEE_REVISIONI(linea_id,numero_revisione,codice,nome,attivo,origine)"
                    + " VALUES (1,2,'COLLISION','Collisione',TRUE,'MODIFICA')");
        assertThrows(
                CompletionException.class,
                () ->
                        service.save(
                                        l,
                                        new LineDraft(
                                                "RENAMED",
                                                "Da annullare",
                                                l.technology(),
                                                l.material(),
                                                "",
                                                true))
                                .join());
        assertEquals(l, service.load(CatalogKind.LINES, l.id()).join().entry());
    }

    @Test
    void legacyProductsCanBeCompletedWithoutGuessingOrReplacingTheirIdentity() {
        Line l = line();
        execute(
                "INSERT INTO TON.PRODOTTI(codice) VALUES ('LEGACY')",
                "INSERT INTO TON.LINEE_PRODOTTI VALUES (1,1)");
        db.withTransaction(
                c -> {
                    var entry = new CatalogRepository(c).load(CatalogKind.PRODUCTS, 1);
                    new CatalogHistoryRepository(c).record(entry, "MIGRAZIONE");
                    return null;
                });
        Detail original = service.load(CatalogKind.PRODUCTS, 1).join();
        assertFalse(original.entry().complete());
        assertEquals(1, original.previousLines().size());
        Product p =
                (Product)
                        service.save(
                                        original.entry(),
                                        new ProductDraft(
                                                "LEGACY",
                                                "Completato",
                                                l.id(),
                                                "Senza colore",
                                                "",
                                                true))
                                .join()
                                .entry();
        assertEquals(1, p.id());
        assertEquals("SENZA_COLORE", p.color());
        assertTrue(p.complete());
        assertNull(
                ((Product)
                                service.history(CatalogKind.PRODUCTS, 1, 0)
                                        .join()
                                        .rows()
                                        .get(1)
                                        .snapshot())
                        .line());
    }

    @Test
    void filteringPaginationAndLiteralSearchAreEvaluatedByTheDatabase() {
        Line l = line();
        for (int i = 0; i < 52; i++)
            service.create(
                            new ProductDraft(
                                    "P%03d".formatted(i), "Prodotto", l.id(), "X" + i, "", true))
                    .join();
        assertEquals(
                50, service.page(CatalogKind.PRODUCTS, Filter.empty(), 0).join().rows().size());
        assertEquals(
                2, service.page(CatalogKind.PRODUCTS, Filter.empty(), 50).join().rows().size());
        service.create(new ProductDraft("SPECIAL%_\\'", "Speciale", l.id(), "SPECIAL", "", true))
                .join();
        for (String filter : List.of("%", "_", "\\", "'"))
            assertEquals(
                    1,
                    service.page(
                                    CatalogKind.PRODUCTS,
                                    new Filter(filter, false, null, null, null, null),
                                    0)
                            .join()
                            .total());
        Product p =
                (Product)
                        service.page(
                                        CatalogKind.PRODUCTS,
                                        new Filter("SPECIAL", false, null, null, null, null),
                                        0)
                                .join()
                                .rows()
                                .getFirst();
        Article a = article(p, "FILTER");
        assertEquals(
                1,
                service.page(
                                CatalogKind.ARTICLES,
                                new Filter("", false, l.id(), p.id(), a.diameter(), a.height()),
                                0)
                        .join()
                        .total());
        assertEquals(
                0,
                service.page(
                                CatalogKind.ARTICLES,
                                new Filter("", false, l.id(), p.id(), new BigDecimal("95"), null),
                                0)
                        .join()
                        .total());
    }

    @Test
    void approvalFreezesTechnicalVersionsAndCapturesOriginalCatalogueSnapshots() {
        Line l = line();
        Product p = product(l, "A2");
        Product a = p;
        technical(p.id());
        Detail approved =
                specs.save(a, null, new SpecificationDraft(1, 1, "dosi-v1", "Prima"), true).join();
        Product current = (Product) approved.entry();
        Specification version = specs.page(current, 0, "", "").join().rows().getFirst();
        assertTrue(version.recorded());
        assertTrue(version.preferred());
        assertEquals(1, version.productRevision());
        assertThrows(
                IllegalArgumentException.class,
                () ->
                        specs.save(
                                current,
                                version,
                                new SpecificationDraft(1, 1, "other", ""),
                                false));
        Product renamed =
                (Product)
                        service.save(
                                        current,
                                        new ProductDraft(
                                                current.code(),
                                                "Descrizione nuova",
                                                l.id(),
                                                p.color(),
                                                "",
                                                true))
                                .join()
                                .entry();
        assertEquals(
                p.name(),
                service.history(CatalogKind.PRODUCTS, a.id(), 0).join().rows().stream()
                        .filter(x -> x.number() == version.productRevision())
                        .findFirst()
                        .orElseThrow()
                        .snapshot()
                        .name());
        specs.copy(renamed, version).join();
        var rows = specs.page(renamed, 0, "", "").join().rows();
        assertEquals("BOZZA", rows.getFirst().state());
        assertEquals("Prima", rows.get(1).notes());
        assertThrows(CompletionException.class, () -> specs.copy(renamed, version).join());
        specs.retire(renamed, version).join();
        Product retired = (Product) service.load(CatalogKind.PRODUCTS, a.id()).join().entry();
        assertNull(retired.defaultSpecification());
        assertEquals(2, specs.page(retired, 0, "", "").join().total());
    }

    @Test
    void productionSpecificationSelectsRegisteredRulesAndRejectsUnknownOrArchivedRules() {
        Product product = product(line(), "A2");
        technical(product.id());
        assertTrue(
                specs.page(product, 0, "", "").join().calculationRules().stream()
                        .anyMatch(r -> r.code().equals("v1")));
        assertThrows(
                CompletionException.class,
                () ->
                        specs.save(
                                        product,
                                        null,
                                        new SpecificationDraft(1, 1, "sconosciuta", ""),
                                        false)
                                .join());
        specs.save(product, null, new SpecificationDraft(1, 1, "v1", "Scelta dal catalogo"), false)
                .join();
        var draft = specs.page(product, 0, "", "").join().rows().getFirst();
        assertEquals("v1", draft.calculation());
        db.withTransaction(
                c -> {
                    var other =
                            com.orodent.ecos.database.CubatureRuleCatalogue.list(c, "v2", true)
                                    .getFirst();
                    var staged =
                            com.orodent.ecos.database.CubatureRuleCatalogue.save(
                                    c,
                                    other,
                                    new com.orodent.ecos.database.CubatureRuleCatalogue.Draft(
                                            other.code(), other.name(), "", false));
                    var pending =
                            com.orodent.ecos.database.CubatureRuleVersions.detail(
                                    c, staged.id(), null);
                    com.orodent.ecos.database.CubatureRuleVersions.save(
                            c,
                            pending.rule(),
                            pending.selected(),
                            new com.orodent.ecos.database.CubatureRuleCatalogue.Draft(
                                    other.code(), other.name(), "", false),
                            pending.selected().formulas(),
                            true);
                    return null;
                });
        assertThrows(
                CompletionException.class,
                () ->
                        specs.save(product, draft, new SpecificationDraft(1, 1, "v2", ""), false)
                                .join());
        assertEquals("v1", specs.page(product, 0, "", "").join().rows().getFirst().calculation());
    }

    @Test
    void invalidDependenciesPreventApprovalAndRollBackNewVersions() {
        Line l = line();
        Product p = product(l, "A2");
        Product a = p;
        technical(p.id());
        execute("UPDATE TON.MODELLO_STRATI SET percentuale_altezza=90");
        assertThrows(
                CompletionException.class,
                () -> specs.save(a, null, new SpecificationDraft(1, 1, "v1", ""), true).join());
        assertEquals(0, specs.page(a, 0, "", "").join().total());
        execute(
                "UPDATE TON.MODELLO_STRATI SET percentuale_altezza=100",
                "UPDATE TON.POLVERI SET attivo=FALSE");
        assertThrows(
                CompletionException.class,
                () -> specs.save(a, null, new SpecificationDraft(1, 1, "v1", ""), true).join());
        assertEquals(0, specs.page(a, 0, "", "").join().total());
    }

    @Test
    void concurrentVersionCreationAllocatesOnlyOneDraft() throws Exception {
        Line l = line();
        Product p = product(l, "A2");
        Product a = p;
        technical(p.id());
        Product current =
                (Product)
                        specs.save(a, null, new SpecificationDraft(1, 1, "v1", ""), true)
                                .join()
                                .entry();
        Specification approved = specs.page(current, 0, "", "").join().rows().getFirst();
        var start = new CountDownLatch(1);
        CompletableFuture<Detail> one =
                CompletableFuture.supplyAsync(
                        () -> {
                            await(start);
                            return specs.copy(current, approved).join();
                        });
        CompletableFuture<Detail> two =
                CompletableFuture.supplyAsync(
                        () -> {
                            await(start);
                            return specs.copy(current, approved).join();
                        });
        start.countDown();
        CompletableFuture.allOf(one.handle((v, e) -> null), two.handle((v, e) -> null))
                .get(10, TimeUnit.SECONDS);
        assertNotEquals(one.isCompletedExceptionally(), two.isCompletedExceptionally());
        var versions = specs.page(current, 0, "", "").join().rows();
        assertEquals(2, versions.size());
        assertEquals(2, versions.getFirst().number());
        assertEquals("BOZZA", versions.getFirst().state());
    }

    @Test
    void commandsCannotUseAnotherProductsVersionEvenWithAForgedClientSnapshot() {
        Line l = line();
        Product p = product(l, "A2");
        Product one = p;
        technical(p.id());
        Product approved =
                (Product)
                        specs.save(one, null, new SpecificationDraft(1, 1, "v1", ""), true)
                                .join()
                                .entry();
        Specification v = specs.page(approved, 0, "", "").join().rows().getFirst();
        Product other = product(l, "A3");
        Specification forged =
                new Specification(
                        v.id(),
                        other.id(),
                        v.number(),
                        v.revision(),
                        v.state(),
                        v.compositionId(),
                        v.compositionLabel(),
                        v.modelId(),
                        v.modelLabel(),
                        v.calculation(),
                        v.notes(),
                        v.approvedAt(),
                        v.lineRevision(),
                        v.productRevision(),
                        false);
        assertThrows(CompletionException.class, () -> specs.retire(other, forged).join());
        assertThrows(CompletionException.class, () -> specs.copy(other, forged).join());
        assertThrows(CompletionException.class, () -> specs.prefer(other, forged).join());
        assertEquals("APPROVATA", specs.page(approved, 0, "", "").join().rows().getFirst().state());
        assertEquals(0, specs.page(other, 0, "", "").join().total());
    }

    @Test
    void layerNumbersMustMatchAndRetirementIsAllowedAfterArchiving() {
        Line l = line();
        Product p = product(l, "A2");
        Product a = p;
        technical(p.id());
        execute("UPDATE TON.MODELLO_STRATI SET numero_strato=2");
        assertThrows(
                CompletionException.class,
                () -> specs.save(a, null, new SpecificationDraft(1, 1, "v1", ""), true).join());
        execute("UPDATE TON.MODELLO_STRATI SET numero_strato=1");
        Product approved =
                (Product)
                        specs.save(a, null, new SpecificationDraft(1, 1, "v1", ""), true)
                                .join()
                                .entry();
        Specification v = specs.page(approved, 0, "", "").join().rows().getFirst();
        Product archived = (Product) service.setActive(approved, false).join().entry();
        Product retired = (Product) specs.retire(archived, v).join().entry();
        assertFalse(retired.active());
        assertNull(retired.defaultSpecification());
        assertEquals("RITIRATA", specs.page(retired, 0, "", "").join().rows().getFirst().state());
    }

    @Test
    void legacySpecificationsNeedANewApprovalAndCannotTrustInventedClientReferences() {
        Line l = line();
        Product p = product(l, "A2");
        Product a = p;
        technical(p.id());
        execute(
                "INSERT INTO"
                    + " TON.CONFIGURAZIONI_PRODOTTO(prodotto_id,numero_versione,composizione_id,modello_id,versione_calcolo,stato,approvato_il)"
                    + " VALUES ("
                        + p.id()
                        + ",1,1,1,'legacy','APPROVATA',CURRENT_TIMESTAMP)");
        Specification old = specs.page(a, 0, "", "").join().rows().getFirst();
        assertFalse(old.recorded());
        Specification invented =
                new Specification(
                        old.id(),
                        old.productId(),
                        old.number(),
                        old.revision(),
                        old.state(),
                        old.compositionId(),
                        old.compositionLabel(),
                        old.modelId(),
                        old.modelLabel(),
                        old.calculation(),
                        old.notes(),
                        old.approvedAt(),
                        1,
                        1,
                        false);
        assertThrows(CompletionException.class, () -> specs.prefer(a, invented).join());
        assertNull(
                ((Product) service.load(CatalogKind.PRODUCTS, a.id()).join().entry())
                        .defaultSpecification());
        specs.copy(a, old).join();
        Specification draft = specs.page(a, 0, "", "").join().rows().getFirst();
        Product current =
                (Product)
                        specs.save(a, draft, new SpecificationDraft(1, 1, "v1", "Verificata"), true)
                                .join()
                                .entry();
        Specification approved = specs.page(current, 0, "", "").join().rows().getFirst();
        assertTrue(approved.recorded());
        assertTrue(approved.preferred());
        assertEquals(2, approved.number());
        assertFalse(specs.page(current, 0, "", "").join().rows().get(1).recorded());
    }

    @Test
    void productSpecificationsAreInheritedByAllHeightsAndDefaultChangesReachEveryArticle() {
        var l = line();
        var p = product(l, "A2");
        var a = article(p, "ONE");
        var b =
                (Article)
                        service.create(
                                        new ArticleDraft(
                                                "TWO",
                                                "",
                                                p.id(),
                                                new BigDecimal("98"),
                                                new BigDecimal("20"),
                                                "",
                                                true))
                                .join()
                                .entry();
        technical(p.id());
        var current =
                (Product)
                        specs.save(p, null, new SpecificationDraft(1, 1, "v1", ""), true)
                                .join()
                                .entry();
        var first = specs.page(current, 0, "", "").join().rows().getFirst();
        assertEquals(
                first.id(),
                ((Article) service.load(CatalogKind.ARTICLES, a.id()).join().entry())
                        .defaultSpecification());
        assertEquals(
                first.id(),
                ((Article) service.load(CatalogKind.ARTICLES, b.id()).join().entry())
                        .defaultSpecification());
        specs.copy(current, first).join();
        var draft = specs.page(current, 0, "", "").join().rows().getFirst();
        var approval =
                specs.save(current, draft, new SpecificationDraft(1, 1, "v2", "Changed"), true)
                        .join();
        current = (Product) approval.entry();
        assertEquals(2, approval.approval().revisions().size());
        var next = specs.page(current, 0, "", "").join().rows().getFirst();
        var preferred = current;
        assertEquals(next.id(), preferred.defaultSpecification());
        assertEquals(
                next.id(),
                ((Article) service.load(CatalogKind.ARTICLES, a.id()).join().entry())
                        .defaultSpecification());
        assertEquals(
                next.id(),
                ((Article) service.load(CatalogKind.ARTICLES, b.id()).join().entry())
                        .defaultSpecification());
        var snapshot =
                (Product)
                        service.history(CatalogKind.PRODUCTS, p.id(), 0)
                                .join()
                                .rows()
                                .get(1)
                                .snapshot();
        assertEquals(first.id(), snapshot.defaultSpecification());
    }

    private Line line() {
        return (Line)
                service.create(new LineDraft("ZR-MST", "Linea", "Multistrato", "ZR", "", true))
                        .join()
                        .entry();
    }

    private Product product(Line l, String color) {
        return (Product)
                service.create(
                                new ProductDraft(
                                        "P" + color.strip().toUpperCase(Locale.ROOT),
                                        "Prodotto",
                                        l.id(),
                                        color,
                                        "",
                                        true))
                        .join()
                        .entry();
    }

    private Article article(Product p, String code) {
        return (Article)
                service.create(
                                new ArticleDraft(
                                        code,
                                        "",
                                        p.id(),
                                        new BigDecimal("98"),
                                        new BigDecimal("16"),
                                        "",
                                        true))
                        .join()
                        .entry();
    }

    private void technical(long product) {
        execute(
                "INSERT INTO TON.POLVERI(codice,nome) VALUES ('WHITE','Bianca')",
                "INSERT INTO TON.POLVERI_REVISIONI(polvere_id,numero_versione,stato,approvato_il)"
                        + " VALUES (1,1,'APPROVATA',CURRENT_TIMESTAMP)",
                "INSERT INTO TON.COMPOSIZIONI(prodotto_id,numero_versione,stato,approvato_il)"
                        + " VALUES ("
                        + product
                        + ",1,'APPROVATA',CURRENT_TIMESTAMP)",
                "INSERT INTO TON.COMPOSIZIONE_STRATI VALUES (1,1,'Unico')",
                "INSERT INTO TON.COMPOSIZIONE_INGREDIENTI VALUES (1,1,1,100)",
                "INSERT INTO"
                    + " TON.MODELLI_DISCO(codice,numero_versione,diametro_pressatura_mm,sovramateriale_superiore_mm,sovramateriale_inferiore_mm,pressione_kg_cm2,grammi_per_mm,stato,approvato_il)"
                    + " VALUES ('MODEL',1,98,1,1,1000,20,'APPROVATA',CURRENT_TIMESTAMP)",
                "INSERT INTO TON.MODELLO_STRATI VALUES (1,1,100)");
    }

    /** Reconstruct V35 before exercising the real V34 -> current upgrade. */
    private void removeTechnicalHistoryMigration() {
        db.withTransaction(
                c -> {
                    com.orodent.ecos.ton.TechnicalHistoryFixture.beforeV36(c);
                    return null;
                });
    }

    private void execute(String... sql) {
        db.withTransaction(
                c -> {
                    for (String s : sql)
                        try (var q = c.createStatement()) {
                            q.executeUpdate(s);
                        }
                    return null;
                });
    }

    private static void await(CountDownLatch start) {
        try {
            start.await();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(e);
        }
    }
}
