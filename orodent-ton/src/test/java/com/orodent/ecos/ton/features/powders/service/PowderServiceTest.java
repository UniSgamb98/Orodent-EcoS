package com.orodent.ecos.ton.features.powders.service;

import static org.junit.jupiter.api.Assertions.*;

import com.orodent.ecos.core.ConnectionProvider;
import com.orodent.ecos.database.DatabaseSchema;
import com.orodent.ecos.ton.features.powders.model.PowderModel.*;

import org.junit.jupiter.api.*;

import java.math.BigDecimal;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;

class PowderServiceTest {
    private String url, previousLog;
    private ConnectionProvider database;
    private ExecutorService workers;
    private PowderService service;
    private final AtomicInteger opened = new AtomicInteger(), onWorker = new AtomicInteger();

    @BeforeEach
    void open() throws Exception {
        previousLog = System.getProperty("derby.stream.error.file");
        System.setProperty("derby.stream.error.file", "target/ton-powders-derby.log");
        Class.forName("org.apache.derby.jdbc.EmbeddedDriver");
        url = "jdbc:derby:memory:powders_" + UUID.randomUUID().toString().replace("-", "");
        database =
                () -> {
                    try {
                        return DriverManager.getConnection(url + ";create=true", "APP", "pw");
                    } catch (SQLException e) {
                        throw new IllegalStateException(e);
                    }
                };
        new DatabaseSchema(database).initialize();
        workers = Executors.newFixedThreadPool(2, r -> new Thread(r, "powder-test-worker"));
        ConnectionProvider tracked =
                () -> {
                    opened.incrementAndGet();
                    if (Thread.currentThread().getName().equals("powder-test-worker"))
                        onWorker.incrementAndGet();
                    return database.openConnection();
                };
        service = new PowderService(tracked, workers);
    }

    @AfterEach
    void close() throws Exception {
        workers.shutdown();
        assertTrue(workers.awaitTermination(5, TimeUnit.SECONDS));
        try {
            DriverManager.getConnection(url + ";drop=true", "APP", "pw");
        } catch (SQLException expected) {
            assertEquals("08006", expected.getSQLState());
        }
        if (previousLog == null) System.clearProperty("derby.stream.error.file");
        else System.setProperty("derby.stream.error.file", previousLog);
    }

    @Test
    void usagesListProductsOnceAcrossPowderAndCompositionVersions() {
        var powder = service.create(identity("USED"), data("5.150", 3), true).join();
        var second = service.newVersion(powder, powder.latest()).join();
        var unused = service.create(identity("UNUSED"), data("5.150", 3), true).join();
        database.withTransaction(
                c -> {
                    try (var q = c.createStatement()) {
                        q.executeUpdate(
                                "INSERT INTO TON.PRODOTTI(codice,descrizione) VALUES"
                                    + " ('P1','Prodotto uno'),('P2','Prodotto due'),('P3','Altro"
                                    + " prodotto')");
                        q.executeUpdate(
                                "INSERT INTO TON.COMPOSIZIONI(prodotto_id,numero_versione) VALUES"
                                    + " (1,1),(1,2),(2,1),(3,1)");
                        q.executeUpdate(
                                "INSERT INTO TON.COMPOSIZIONE_STRATI(composizione_id,numero_strato)"
                                    + " VALUES (1,1),(1,2),(2,1),(3,1),(4,1)");
                        q.executeUpdate(
                                "INSERT INTO TON.COMPOSIZIONE_INGREDIENTI(composizione_id,numero_strato,polvere_revisione_id,percentuale_massa) VALUES (1,1,"
                                        + powder.latest().id()
                                        + ",100),(1,2,"
                                        + powder.latest().id()
                                        + ",100),(2,1,"
                                        + second.latest().id()
                                        + ",100),(3,1,"
                                        + powder.latest().id()
                                        + ",100),(4,1,"
                                        + unused.latest().id()
                                        + ",100)");
                    }
                    return null;
                });
        var rows = service.usages(powder.powder().id()).join();
        assertEquals(List.of("P1", "P2"), rows.stream().map(Usage::productCode).toList());
        assertEquals(2, rows.getFirst().compositions());
        assertEquals(1, rows.getLast().compositions());
        assertEquals("Prodotto uno", rows.getFirst().productName());
        assertEquals(
                List.of("P3"),
                service.usages(unused.powder().id()).join().stream()
                        .map(Usage::productCode)
                        .toList());
        assertTrue(service.usages(9999).join().isEmpty());
    }

    @Test
    void colorsDetermineTheOrderBeforeCodeAndUnspecifiedLegacyRowsComeLast() {
        for (var entry :
                List.of(
                        Map.entry("A-GRIGIA", PowderColor.GRIGIA),
                        Map.entry("B-ROSA", PowderColor.ROSA),
                        Map.entry("C-GIALLA", PowderColor.GIALLA),
                        Map.entry("Z-BIANCA", PowderColor.BIANCA),
                        Map.entry("Y-BIANCA", PowderColor.BIANCA))) {
            var created =
                    service.create(
                                    new IdentityDraft(
                                            entry.getKey(), entry.getKey(), entry.getValue(), true),
                                    data("5.150", 6),
                                    false)
                            .join();
            assertEquals(
                    entry.getValue(), service.load(created.powder().id()).join().powder().color());
        }
        var legacy = service.create(identity("0-LEGACY"), data("5.150", 3), true).join();
        database.withTransaction(
                connection -> {
                    try (var statement =
                            connection.prepareStatement(
                                    "UPDATE TON.POLVERI SET colore=NULL,ordine_visualizzazione=0"
                                            + " WHERE polvere_id=?")) {
                        statement.setLong(1, legacy.powder().id());
                        statement.executeUpdate();
                    }
                    return null;
                });
        assertEquals(
                List.of("Y-BIANCA", "Z-BIANCA", "C-GIALLA", "B-ROSA", "A-GRIGIA", "0-LEGACY"),
                service.findPage("", false, 0).join().rows().stream()
                        .map(r -> r.powder().code())
                        .toList());
        var unspecified = service.load(legacy.powder().id()).join();
        assertNull(unspecified.powder().color());
        assertEquals("Da specificare", unspecified.powder().colorLabel());
        var corrected =
                service.saveIdentity(
                                unspecified,
                                new IdentityDraft(
                                        "0-LEGACY", "Polvere recuperata", PowderColor.GIALLA, true))
                        .join();
        assertEquals(
                legacy.latest(),
                corrected.latest(),
                "Il colore non riscrive la scheda tecnica approvata");
        assertEquals(
                "0-LEGACY", service.findPage("", false, 0).join().rows().get(2).powder().code());
    }

    @Test
    void aMissingColorIsRejectedBeforeOpeningAnyDatabaseConnection() {
        assertThrows(
                IllegalArgumentException.class,
                () ->
                        service.create(
                                new IdentityDraft("A", "Polvere", null, true),
                                data("5.150", 6),
                                false));
        assertEquals(0, opened.get());
    }

    @Test
    void savesExactWeightsAndIndependentSixYOnBorrowedWorkers() {
        var detail = service.create(identity(" p001 "), data("5.150", 6), false).join();
        assertEquals("P001", detail.powder().code());
        assertEquals(State.BOZZA, detail.latest().state());
        assertEquals(6, detail.latest().technical().yttriaClass());
        weight("5.150", oxide(detail.latest(), "Y2O3"));
        var loaded = service.load(detail.powder().id()).join();
        assertEquals(detail, loaded);
        assertEquals(opened.get(), onWorker.get());
        assertEquals(2, opened.get());
        assertEquals(1, service.findPage("polvere", false, 0).join().total());
    }

    @Test
    void supplierIsOptionalSharedIdentityAndSurvivesTechnicalVersionChanges() {
        var created =
                service.create(
                                new IdentityDraft(
                                        "SUP",
                                        "Polvere",
                                        PowderColor.BIANCA,
                                        true,
                                        "  Azienda S.p.A.  "),
                                data("5.150", 3),
                                true)
                        .join();
        assertEquals(
                "Azienda S.p.A.", service.load(created.powder().id()).join().powder().supplier());
        var corrected =
                service.saveIdentity(
                                created,
                                new IdentityDraft(
                                        "SUP",
                                        "Polvere",
                                        PowderColor.BIANCA,
                                        true,
                                        "Nuovo fornitore"))
                        .join();
        var next = service.newVersion(corrected, corrected.latest()).join();
        assertEquals("Nuovo fornitore", next.powder().supplier());
        assertEquals(2, next.revisions().size());
        assertEquals(1, service.findPage("Nuovo fornitore", false, 0).join().total());
        assertThrows(
                IllegalArgumentException.class,
                () ->
                        new IdentityDraft(
                                "SUP", "Polvere", PowderColor.BIANCA, true, "a".repeat(151)));
        assertEquals("", identity("DEFAULT").supplier());
    }

    @Test
    void supplierIdsDriveRenameSearchSortAndArchiveChoices() {
        var suppliers =
                new com.orodent.ecos.ton.features.suppliers.service.SupplierService(
                        database, workers);
        var a =
                suppliers
                        .save(
                                null,
                                new com.orodent.ecos.database.SupplierCatalogue.Draft(
                                        "A", "Alfa", true))
                        .join();
        var b =
                suppliers
                        .save(
                                null,
                                new com.orodent.ecos.database.SupplierCatalogue.Draft(
                                        "B", "Beta", true))
                        .join();
        var pa =
                service.create(
                                new IdentityDraft("A", "One", PowderColor.BIANCA, true, "", a.id()),
                                data("5.150", 3),
                                true)
                        .join();
        service.create(
                        new IdentityDraft("B", "Two", PowderColor.BIANCA, true, "", b.id()),
                        data("5.150", 3),
                        true)
                .join();
        var renamed =
                suppliers
                        .save(
                                a,
                                new com.orodent.ecos.database.SupplierCatalogue.Draft(
                                        "AZ", "Zeta", true))
                        .join();
        var current = service.load(pa.powder().id()).join();
        assertEquals("Zeta", current.powder().supplier());
        assertEquals(a.id(), current.powder().supplierId());
        assertEquals(1, service.findAll("Zeta", false).join().total());
        assertEquals(
                List.of("B", "A"),
                service.findAll("", false).join().rows().stream()
                        .map(r -> r.powder().code())
                        .toList());
        suppliers
                .save(
                        renamed,
                        new com.orodent.ecos.database.SupplierCatalogue.Draft("AZ", "Zeta", false))
                .join();
        current = service.load(pa.powder().id()).join();
        assertTrue(current.suppliers().stream().anyMatch(s -> s.id() == a.id() && !s.active()));
        assertTrue(service.suppliers().join().stream().noneMatch(s -> s.id() == a.id()));
        service.saveIdentity(
                        current,
                        new IdentityDraft("A", "Updated", PowderColor.BIANCA, true, "", a.id()))
                .join();
        assertThrows(
                CompletionException.class,
                () ->
                        service.create(
                                        new IdentityDraft(
                                                "C", "No", PowderColor.BIANCA, true, "", a.id()),
                                        data("5.150", 3),
                                        true)
                                .join());
        assertThrows(
                CompletionException.class,
                () ->
                        service.create(
                                        new IdentityDraft(
                                                "D",
                                                "No",
                                                PowderColor.BIANCA,
                                                true,
                                                "",
                                                Long.MAX_VALUE),
                                        data("5.150", 3),
                                        true)
                                .join());
        assertEquals(2, service.findAll("", true).join().total());
    }

    @Test
    void validatesDecimalsDuplicatesAndYWithoutOpeningConnections() {
        assertThrows(
                IllegalArgumentException.class, () -> new Oxide("Y2O3", new BigDecimal("5.15001")));
        assertThrows(IllegalArgumentException.class, () -> new Oxide("Y2O3", BigDecimal.ZERO));
        assertThrows(
                IllegalArgumentException.class,
                () -> new TechnicalDraft(null, null, 0, "", List.of()));
        assertThrows(
                IllegalArgumentException.class,
                () ->
                        new TechnicalDraft(
                                null,
                                null,
                                6,
                                "",
                                List.of(
                                        new Oxide("Y₂O₃", BigDecimal.ONE),
                                        new Oxide("y2o3", BigDecimal.TEN))));
        assertEquals(12, new TechnicalDraft(null, null, 12, "", List.of()).yttriaClass());
        assertEquals(0, opened.get());
    }

    @Test
    void approvalFreezesTechnicalDataButAllowsIdentityCorrections() {
        var draft = service.create(identity("A"), data("5.150", 6), false).join();
        var approved =
                service.save(
                                draft,
                                draft.latest(),
                                draft.powder().identity(),
                                draft.latest().technical(),
                                true)
                        .join();
        assertEquals(State.APPROVATA, approved.latest().state());
        assertNotNull(approved.latest().approvedAt());
        assertThrows(
                IllegalArgumentException.class,
                () ->
                        service.save(
                                approved,
                                approved.latest(),
                                identity("A"),
                                data("9.350", 3),
                                false));
        var renamed =
                service.saveIdentity(
                                approved,
                                new IdentityDraft("A", "Nome corretto", PowderColor.ROSA, true))
                        .join();
        assertEquals(approved.latest(), renamed.latest());
        assertEquals("Nome corretto", renamed.powder().name());
        weight("5.150", oxide(service.load(renamed.powder().id()).join().latest(), "Y2O3"));
    }

    @Test
    void draftsCanBeIncompleteAndPartialAnalysesAreNeverNormalized() {
        var empty = new TechnicalDraft(null, null, null, "", List.of());
        var detail = service.create(identity("A"), empty, false).join();
        assertThrows(
                IllegalArgumentException.class,
                () ->
                        service.save(
                                detail, detail.latest(), detail.powder().identity(), empty, true));
        var tooMuch =
                new TechnicalDraft(
                        null,
                        null,
                        6,
                        "",
                        List.of(
                                new Oxide("ZrO2", new BigDecimal("99")),
                                new Oxide("Y2O3", new BigDecimal("5.150"))));
        var saved =
                service.save(detail, detail.latest(), detail.powder().identity(), tooMuch, false)
                        .join();
        assertThrows(
                IllegalArgumentException.class,
                () ->
                        service.save(
                                saved, saved.latest(), saved.powder().identity(), tooMuch, true));
        assertEquals(saved, service.load(saved.powder().id()).join());
        var partial =
                new TechnicalDraft(
                        null,
                        null,
                        6,
                        "Analisi parziale",
                        List.of(new Oxide("Y2O3", new BigDecimal("5.150"))));
        var approved =
                service.save(saved, saved.latest(), saved.powder().identity(), partial, true)
                        .join();
        weight("5.150", approved.latest().technical().total());
        assertEquals(1, approved.latest().technical().oxides().size());
    }

    @Test
    void creatingAVersionCopiesValuesAndLeavesApprovedVersionsUntouched() {
        var first = service.create(identity("A"), data("5.150", 3), true).join();
        var copied = service.newVersion(first, first.latest()).join();
        assertEquals(2, copied.latest().number());
        assertEquals(State.BOZZA, copied.latest().state());
        assertEquals(first.latest().technical(), copied.latest().technical());
        assertEquals(first.latest(), copied.revision(first.latest().id()));
        var changed =
                service.save(
                                copied,
                                copied.latest(),
                                copied.powder().identity(),
                                data("9.350", 6),
                                false)
                        .join();
        weight("5.150", oxide(changed.revision(first.latest().id()), "Y2O3"));
        weight("9.350", oxide(changed.latest(), "Y2O3"));
        CompletionException failure =
                assertThrows(
                        CompletionException.class,
                        () ->
                                service.newVersion(changed, changed.revision(first.latest().id()))
                                        .join());
        assertInstanceOf(IllegalArgumentException.class, failure.getCause());
        assertEquals(2, service.load(changed.powder().id()).join().revisions().size());
    }

    @Test
    void concurrentVersionCreationHasExactlyOneWinner() {
        var initial = service.create(identity("A"), data("5.150", 3), true).join();
        var a = service.newVersion(initial, initial.latest());
        var b = service.newVersion(initial, initial.latest());
        var errors = Arrays.asList(a.handle((v, e) -> e).join(), b.handle((v, e) -> e).join());
        assertEquals(1, errors.stream().filter(Objects::nonNull).count());
        assertInstanceOf(
                Conflict.class,
                errors.stream().filter(Objects::nonNull).findFirst().orElseThrow().getCause());
        var saved = service.load(initial.powder().id()).join();
        assertEquals(2, saved.revisions().size());
        assertEquals(2, saved.latest().number());
    }

    @Test
    void concurrentDraftEditsNeverMixTheirOxidesOrOverwriteTheWinner() {
        var initial = service.create(identity("A"), data("5.150", 3), false).join();
        var a =
                service.save(
                        initial,
                        initial.latest(),
                        initial.powder().identity(),
                        data("8.900", 6),
                        false);
        var b =
                service.save(
                        initial,
                        initial.latest(),
                        initial.powder().identity(),
                        data("9.300", 5),
                        false);
        var errors = Arrays.asList(a.handle((v, e) -> e).join(), b.handle((v, e) -> e).join());
        assertEquals(1, errors.stream().filter(Objects::nonNull).count());
        assertInstanceOf(
                Conflict.class,
                errors.stream().filter(Objects::nonNull).findFirst().orElseThrow().getCause());
        var value = service.load(initial.powder().id()).join().latest().technical();
        assertTrue(value.equals(data("8.900", 6)) || value.equals(data("9.300", 5)));
    }

    @Test
    void duplicateCodesRollBackIdentityAndTechnicalChanges() {
        service.create(identity("A"), data("5.150", 3), false).join();
        var second = service.create(identity("B"), data("9.350", 6), false).join();
        var failure =
                assertThrows(
                        CompletionException.class,
                        () ->
                                service.save(
                                                second,
                                                second.latest(),
                                                identity("a"),
                                                data("8.900", 5),
                                                false)
                                        .join());
        assertInstanceOf(IllegalArgumentException.class, failure.getCause());
        assertEquals(second, service.load(second.powder().id()).join());
        assertEquals(2, service.findPage("", true, 0).join().total());
    }

    @Test
    void aLateOxideFailureRollsBackBothTheParentAndRevisionUpdate() {
        var initial = service.create(identity("A"), data("5.150", 3), false).join();
        long id = initial.latest().id();
        database.withTransaction(
                c -> {
                    try (var s = c.createStatement()) {
                        s.executeUpdate(
                                "CREATE TABLE APP.KEEP_OXIDE(revision_id BIGINT,oxide"
                                    + " VARCHAR(30),FOREIGN KEY(revision_id,oxide) REFERENCES"
                                    + " TON.POLVERE_OSSIDI(polvere_revisione_id,ossido_codice))");
                        s.executeUpdate("INSERT INTO APP.KEEP_OXIDE VALUES (" + id + ",'Y2O3')");
                    }
                    return null;
                });
        assertThrows(
                CompletionException.class,
                () ->
                        service.save(
                                        initial,
                                        initial.latest(),
                                        new IdentityDraft(
                                                "A", "Da annullare", PowderColor.BIANCA, true),
                                        data("9.350", 6),
                                        false)
                                .join());
        assertEquals(initial, service.load(initial.powder().id()).join());
    }

    @Test
    void retirementKeepsTheOxideAndExistingRecipeReference() {
        var initial = service.create(identity("A"), data("5.150", 3), true).join();
        database.withTransaction(
                c -> {
                    try (var s = c.createStatement()) {
                        s.executeUpdate("INSERT INTO TON.PRODOTTI(codice) VALUES ('ZR A2')");
                        s.executeUpdate(
                                "INSERT INTO TON.COMPOSIZIONI(prodotto_id,numero_versione) VALUES"
                                        + " (1,1)");
                        s.executeUpdate(
                                "INSERT INTO TON.COMPOSIZIONE_STRATI(composizione_id,numero_strato)"
                                        + " VALUES (1,1)");
                        s.executeUpdate(
                                "INSERT INTO TON.COMPOSIZIONE_INGREDIENTI(composizione_id,numero_strato,polvere_revisione_id,percentuale_massa) VALUES (1,1,"
                                        + initial.latest().id()
                                        + ",100)");
                    }
                    return null;
                });
        var retired = service.retire(initial, initial.latest()).join();
        assertEquals(State.RITIRATA, retired.latest().state());
        assertEquals(initial.latest().technical(), retired.latest().technical());
        database.withConnection(
                c -> {
                    try (var s = c.createStatement();
                            var rows =
                                    s.executeQuery(
                                            "SELECT COUNT(*) FROM TON.COMPOSIZIONE_INGREDIENTI")) {
                        rows.next();
                        assertEquals(1, rows.getInt(1));
                    }
                    return null;
                });
        assertEquals(
                State.BOZZA, service.newVersion(retired, retired.latest()).join().latest().state());
    }

    @Test
    void archiveAndReactivateKeepIdentityAndHistoricalVersions() {
        var initial = service.create(identity("A"), data("5.150", 3), false).join();
        var archived =
                service.saveIdentity(
                                initial,
                                new IdentityDraft("A", "Polvere A", PowderColor.BIANCA, false))
                        .join();
        assertEquals(0, service.findPage("", false, 0).join().total());
        assertEquals(1, service.findPage("", true, 0).join().total());
        var active = service.saveIdentity(archived, identity("A")).join();
        assertEquals(initial.powder().id(), active.powder().id());
        assertEquals(initial.latest(), active.latest());
    }

    @Test
    void listPaginationAndLiteralSearchKeepTheApprovedAndDraftReferencesSeparate() {
        for (int i = 0; i < 52; i++)
            service.create(identity("P%03d".formatted(i)), data("5.150", 6), false).join();
        var first = service.findPage("", false, 0).join();
        var next = service.findPage("", false, 50).join();
        assertEquals(52, first.total());
        assertEquals(50, first.rows().size());
        assertTrue(first.hasNext());
        assertEquals(2, next.rows().size());
        var literal = service.create(identity("MIX%_\\A'"), data("5.150", 3), true).join();
        var draft = service.newVersion(literal, literal.latest()).join();
        for (String filter : List.of("%", "_", "\\", "'")) {
            var rows = service.findPage(filter, true, 0).join().rows();
            assertEquals(1, rows.size());
            assertEquals(1, rows.getFirst().approvedVersion());
            assertEquals(2, rows.getFirst().draftVersion());
            assertEquals(3, rows.getFirst().yttriaClass());
        }
        assertEquals(2, draft.latest().number());
    }

    private static IdentityDraft identity(String code) {
        return new IdentityDraft(code, "Polvere " + code.strip(), PowderColor.BIANCA, true);
    }

    private static TechnicalDraft data(String yttria, int yClass) {
        BigDecimal y = new BigDecimal(yttria);
        return new TechnicalDraft(
                new BigDecimal("1200"),
                null,
                yClass,
                "",
                List.of(
                        new Oxide("ZrO2", new BigDecimal("100").subtract(y)),
                        new Oxide("Y₂O₃", y)));
    }

    private static BigDecimal oxide(Revision revision, String code) {
        return revision.technical().oxides().stream()
                .filter(o -> o.code().equals(code))
                .findFirst()
                .orElseThrow()
                .weightPercent();
    }

    private static void weight(String expected, BigDecimal actual) {
        assertEquals(0, new BigDecimal(expected).compareTo(actual));
    }
}
