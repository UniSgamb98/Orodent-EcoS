package com.orodent.ecos.ton.features.diskmodels.service;

import static com.orodent.ecos.ton.features.diskmodels.model.DiskModels.*;

import static org.junit.jupiter.api.Assertions.*;

import com.orodent.ecos.core.ConnectionProvider;
import com.orodent.ecos.database.DatabaseSchema;
import com.orodent.ecos.ton.features.equipment.model.Equipment;
import com.orodent.ecos.ton.features.equipment.service.EquipmentService;

import org.junit.jupiter.api.*;

import java.math.BigDecimal;
import java.sql.*;
import java.util.*;
import java.util.concurrent.*;

class ModelMouldServiceTest {
    String url;
    ConnectionProvider db;
    ExecutorService workers;
    DiskModelService service;
    EquipmentService equipment;

    @BeforeEach
    void open() {
        url = "jdbc:derby:memory:model_mould_" + UUID.randomUUID().toString().replace("-", "");
        db =
                () -> {
                    try {
                        return DriverManager.getConnection(url + ";create=true", "APP", "pw");
                    } catch (SQLException e) {
                        throw new IllegalStateException(e);
                    }
                };
        new DatabaseSchema(db).initialize();
        workers = Executors.newFixedThreadPool(2);
        service = new DiskModelService(db, workers);
        equipment = new EquipmentService(db, workers);
        for (String[] item : new String[][] {{"S99", "99"}, {"S992", "99.2"}, {"S988", "98.8"}}) {
            var mould =
                    equipment
                            .save(
                                    Equipment.Kind.MOULDS,
                                    null,
                                    new Equipment.Draft(item[0], item[0], n(item[1]), "", true))
                            .join();
            equipment
                    .approveDiameter(
                            equipment.mouldDetails(mould.id()).join().versions().getFirst())
                    .join();
        }
    }

    @AfterEach
    void close() throws Exception {
        workers.shutdown();
        assertTrue(workers.awaitTermination(10, TimeUnit.SECONDS));
        try {
            DriverManager.getConnection(url + ";drop=true", "APP", "pw");
        } catch (SQLException expected) {
            assertEquals("08006", expected.getSQLState());
        }
    }

    static BigDecimal n(String s) {
        return new BigDecimal(s);
    }

    Draft draft(String code, Mould ref, List<Mould> admitted) {
        return new Draft(
                code,
                n("1500"),
                n("1.5"),
                n("0.5"),
                "",
                List.of(n("30"), n("20"), n("20"), n("30")),
                List.of(),
                List.of(new DiameterGroup(n("98"), n("25"), new Moulds(ref, admitted))));
    }

    Mould ref(String code) {
        return service.moulds().join().stream()
                .filter(m -> m.code().equals(code))
                .findFirst()
                .orElseThrow();
    }

    @Test
    void metadataIsFreeButDiameterApprovalRevisesModelsAndPreservesOldSnapshots() {
        var data = draft("MODEL", ref("S99"), List.of(ref("S992")));
        var approved = service.create(data, true).join().revision();
        assertEquals(data, service.load(approved.id()).join().revision().data());
        var copy = service.copy(approved).join().revision();
        var old = equipment.load(Equipment.Kind.MOULDS, data.moulds().reference().id()).join();
        var renamed =
                equipment
                        .save(
                                Equipment.Kind.MOULDS,
                                old,
                                new Equipment.Draft(
                                        old.code(),
                                        "Nome corretto",
                                        old.dimension(),
                                        "Note interne",
                                        true))
                        .join();
        var saved = service.save(copy, copy.data(), false).join().revision();
        assertEquals(data, saved.data());
        assertThrows(
                CompletionException.class,
                () ->
                        equipment
                                .save(
                                        Equipment.Kind.MOULDS,
                                        renamed,
                                        new Equipment.Draft(
                                                renamed.code(),
                                                renamed.name(),
                                                n("99.123"),
                                                "",
                                                true))
                                .join());
        var diameter = equipment.newDiameter(old.id(), n("99.123")).join();
        assertEquals(0, n("99").compareTo(ref("S99").diameter()));
        assertThrows(CompletionException.class, () -> equipment.approveDiameter(diameter).join());
        assertTrue(equipment.mouldDetails(old.id()).join().versions().getFirst().editable());
        assertEquals(data, service.load(approved.id()).join().revision().data());
        service.delete(saved).join();
        var report = equipment.approveDiameter(diameter).join();
        assertEquals(1, report.revisions().size());
        var revised = service.load(report.revisions().getFirst().entityId()).join().revision();
        assertEquals(1, revised.number());
        assertEquals(2, revised.revision());
        assertEquals(0, n("99.123").compareTo(revised.data().diameter()));
        assertEquals(diameter.id(), revised.data().moulds().reference().diameterVersionId());
        assertEquals(data, service.load(approved.id()).join().revision().data());
        assertEquals(1, service.catalogue("MODEL", Filter.ALL).join().total());
        assertEquals(List.of(ref("S992")), revised.data().moulds().admitted());
        var next = service.copy(revised).join().revision();
        assertEquals(2, next.number());
        assertEquals(1, next.revision());
        assertEquals(
                data.moulds().reference().diameterVersionId(),
                approved.data().moulds().reference().diameterVersionId());
    }

    @Test
    void unapprovedDiametersAreUnavailableToNewModels() {
        var mould =
                equipment
                        .save(
                                Equipment.Kind.MOULDS,
                                null,
                                new Equipment.Draft("NEW", "Nuovo", n("102"), "", true))
                        .join();
        assertTrue(service.moulds().join().stream().noneMatch(m -> m.id() == mould.id()));
        assertThrows(
                CompletionException.class,
                () ->
                        service.create(
                                        draft(
                                                "PENDING",
                                                new Mould(
                                                        mould.id(),
                                                        mould.revision(),
                                                        mould.code(),
                                                        mould.name(),
                                                        mould.dimension()),
                                                List.of()),
                                        true)
                                .join());
        equipment
                .approveDiameter(equipment.mouldDetails(mould.id()).join().versions().getFirst())
                .join();
        assertEquals(0, n("102").compareTo(ref("NEW").diameter()));
    }

    @Test
    void neverAutoAdmitsOtherMouldsAndRejectsArchivedAndForgedSelections() {
        var ref = ref("S99");
        var created = service.create(draft("ONE", ref, List.of()), false).join().revision();
        assertEquals(
                List.of(), service.load(created.id()).join().revision().data().moulds().admitted());
        var old = equipment.load(Equipment.Kind.MOULDS, ref.id()).join();
        var archived =
                equipment
                        .save(
                                Equipment.Kind.MOULDS,
                                old,
                                new Equipment.Draft(
                                        old.code(), old.name(), old.dimension(), "", false))
                        .join();
        var current =
                new Mould(
                        archived.id(),
                        archived.revision(),
                        archived.code(),
                        archived.name(),
                        archived.dimension());
        var failure =
                assertThrows(
                        CompletionException.class,
                        () -> service.save(created, draft("ONE", current, List.of()), true).join());
        assertTrue(failure.getCause().getMessage().contains("archiviato"));
        var fake = new Mould(2, 1, "S992", "S992", n("101"));
        assertThrows(
                CompletionException.class,
                () -> service.create(draft("FAKE", fake, List.of()), true).join());
        assertThrows(IllegalArgumentException.class, () -> new Moulds(ref, List.of(ref)));
        service.delete(created).join();
        assertEquals(0, service.catalogue("ONE", Filter.ALL).join().total());
    }

    @Test
    void independentDiameterGroupsRoundTripAndResolveOnlyExactArticleDiameters() {
        var g98 = new DiameterGroup(n("98"), n("25"), new Moulds(ref("S99"), List.of(ref("S992"))));
        var g95 = new DiameterGroup(n("95"), n("20"), new Moulds(ref("S988"), List.of()));
        var data =
                new Draft(
                        "MULTI",
                        n("1500"),
                        n("1.5"),
                        n("0.5"),
                        "",
                        List.of(n("100")),
                        List.of(),
                        List.of(g98, g95));
        var approved = service.create(data, true).join().revision();
        assertEquals(data, service.load(approved.id()).join().revision().data());
        assertEquals(
                List.of(n("95"), n("98")),
                service
                        .catalogue("MULTI", Filter.ALL)
                        .join()
                        .rows()
                        .getFirst()
                        .articleDiameters()
                        .stream()
                        .map(BigDecimal::stripTrailingZeros)
                        .toList());
        assertEquals(0, n("25").compareTo(data.gramsFor(n("98.00"))));
        assertEquals(0, n("20").compareTo(data.gramsFor(n("95"))));
        assertEquals(0, n("99").compareTo(data.mouldDiameterFor(n("98"))));
        assertTrue(data.forArticleDiameter(n("95")).moulds().admitted().isEmpty());
        assertThrows(IllegalArgumentException.class, () -> data.gramsFor(n("97.99")));
        assertThrows(
                IllegalArgumentException.class,
                () ->
                        new Draft(
                                "DUP",
                                n("1500"),
                                n("0"),
                                n("0"),
                                "",
                                List.of(n("100")),
                                List.of(),
                                List.of(
                                        g98,
                                        new DiameterGroup(n("98.00"), n("10"), g95.moulds()))));
        var matches =
                new com.orodent.ecos.ton.features.compositions.service.CompositionService(
                                db, workers)
                        .models(List.of(1), "MULTI", true, 0)
                        .join();
        assertEquals(
                List.of(n("95"), n("98")),
                matches.rows().getFirst().articleDiameters().stream()
                        .map(BigDecimal::stripTrailingZeros)
                        .toList());
        var copied = service.copy(approved).join().revision();
        var changed =
                new Draft(
                        "MULTI",
                        n("1500"),
                        n("1.5"),
                        n("0.5"),
                        "",
                        List.of(n("100")),
                        List.of(),
                        List.of(g98));
        var saved = service.save(copied, changed, false).join().revision();
        assertEquals(List.of(g98), saved.data().diameters());
        assertEquals(data, service.load(approved.id()).join().revision().data());
        assertThrows(CompletionException.class, () -> service.save(copied, data, false).join());
        service.delete(saved).join();
        assertEquals(data, service.load(approved.id()).join().revision().data());
    }
}
