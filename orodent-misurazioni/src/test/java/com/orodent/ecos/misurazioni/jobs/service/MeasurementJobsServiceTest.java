package com.orodent.ecos.misurazioni.jobs.service;

import static org.junit.jupiter.api.Assertions.*;

import com.orodent.ecos.core.ConnectionProvider;
import com.orodent.ecos.database.DatabaseSchema;
import com.orodent.ecos.misurazioni.jobs.model.MeasurementJobs.*;
import com.orodent.ecos.misurazioni.model.MeasurementBatch.Measurement;

import org.junit.jupiter.api.*;

import java.sql.*;
import java.util.*;
import java.util.concurrent.*;

class MeasurementJobsServiceTest {
    ConnectionProvider db;
    String url;
    ExecutorService workers;
    MeasurementJobsService service;

    @BeforeEach
    void setup() {
        url = "jdbc:derby:memory:jobs_" + UUID.randomUUID().toString().replace("-", "");
        db =
                () -> {
                    try {
                        return DriverManager.getConnection(url + ";create=true", "APP", "pw");
                    } catch (SQLException e) {
                        throw new IllegalStateException(e);
                    }
                };
        new DatabaseSchema(db).initialize();
        MeasurementJobsFixture.seed(db);
        workers = Executors.newFixedThreadPool(2);
        service = new MeasurementJobsService(db, workers, MeasurementJobsFixture.CLOCK);
    }

    @AfterEach
    void close() throws Exception {
        workers.shutdown();
        assertTrue(workers.awaitTermination(10, TimeUnit.SECONDS));
        try {
            DriverManager.getConnection(url + ";drop=true", "APP", "pw");
        } catch (SQLException e) {
            assertEquals("08006", e.getSQLState());
        }
    }

    @org.junit.jupiter.api.io.TempDir java.nio.file.Path claricomDir;

    static final class ExportClock extends java.time.Clock {
        java.time.Instant instant = MeasurementJobsFixture.CLOCK.instant();

        @Override
        public java.time.Instant instant() {
            return instant;
        }

        @Override
        public java.time.ZoneId getZone() {
            return java.time.ZoneId.of("Europe/Rome");
        }

        @Override
        public java.time.Clock withZone(java.time.ZoneId zone) {
            return java.time.Clock.fixed(instant, zone);
        }

        void advance(java.time.Duration time) {
            instant = instant.plus(time);
        }
    }

    com.orodent.ecos.misurazioni.claricom.ClaricomService exports(ExportClock clock) {
        var export =
                new com.orodent.ecos.misurazioni.claricom.ClaricomService(
                        db,
                        workers,
                        new com.orodent.ecos.misurazioni.claricom.ClaricomSettings(
                                claricomDir.resolve("DB_1.xls"), "produzione.ciff", 3),
                        clock);
        service =
                new MeasurementJobsService(
                        db,
                        workers,
                        clock,
                        com.orodent.ecos.database.DiscMeasurements.Mapping.standard(),
                        export);
        return export;
    }

    Detail complete(Detail detail) {
        return service.save(
                        detail,
                        detail.job().readings().stream()
                                .map(r -> new Measurement("98.1\t98.2\t14.2", "330.0"))
                                .toList(),
                        new Operator("OP", "Operatore"))
                .join();
    }

    java.util.Map<String, com.orodent.ecos.misurazioni.claricom.ClaricomWorkbook.Row> catalogue()
            throws Exception {
        try (var file =
                new com.orodent.ecos.misurazioni.claricom.ClaricomWorkbook(
                        claricomDir.resolve("DB_1.xls"))) {
            return new LinkedHashMap<>(file.rows());
        }
    }

    @Test
    void replacedLotSpecificationFeedsLabelsAndKeepsTheEffectiveProgramScopedToThatArticle() {
        var selectedKey = new Key(1, 1, 1);
        var otherKey = new Key(1, 1, 2);
        var ids =
                db.withTransaction(
                        c -> {
                            var source = com.orodent.ecos.database.ProductVersions.load(c, 1);
                            var target =
                                    com.orodent.ecos.database.ProductVersions.create(
                                            c, 1, 1L, source.metadata());
                            long label;
                            try (var q =
                                    c.prepareStatement(
                                            "INSERT INTO"
                                                + " TON.MODELLI_DOCUMENTO(codice,numero_versione,tipo,nome,contenuto_modello,stato,approvato_il)"
                                                + " VALUES ('RETRO',1,'ETICHETTA','Etichetta"
                                                + " corretta','{}','APPROVATA',CURRENT_TIMESTAMP)",
                                            Statement.RETURN_GENERATED_KEYS)) {
                                q.executeUpdate();
                                try (var r = q.getGeneratedKeys()) {
                                    r.next();
                                    label = r.getLong(1);
                                }
                            }
                            try (var q = c.createStatement()) {
                                q.executeUpdate(
                                        "INSERT INTO TON.COMPOSIZIONE_STRATI(composizione_id,numero_strato,nome) VALUES"
                                                + " (1,1,'Strato'),(2,1,'Strato')");
                                q.executeUpdate("INSERT INTO TON.MODELLO_STRATI VALUES (1,1,100)");
                                q.executeUpdate(
                                        "UPDATE TON.CONFIGURAZIONI_PRODOTTO SET"
                                            + " stato='APPROVATA',approvato_il=CURRENT_TIMESTAMP,linea_id=1,linea_revisione=1,prodotto_revisione=1,etichetta_modello_id="
                                                + label
                                                + " WHERE configurazione_id="
                                                + target.id());
                                q.executeUpdate(
                                        "INSERT INTO TON.PROGRAMMI_FAMIGLIE(codice) VALUES"
                                                + " ('ALT')");
                                q.executeUpdate(
                                        "INSERT INTO"
                                            + " TON.PROGRAMMI_COTTURA(famiglia_id,codice,numero_versione,nome,stato,approvato_il)"
                                            + " VALUES"
                                            + " (2,'ALT',1,'Alternativo','APPROVATA',CURRENT_TIMESTAMP)");
                                q.executeUpdate(
                                        "INSERT INTO TON.PROGRAMMA_PASSI VALUES (2,1,1000,3000,0)");
                            }
                            new com.orodent.ecos.database.TechnicalApprovals(c)
                                    .approve(
                                            com.orodent.ecos.database.TechnicalEntity.PRODUCT,
                                            target.id());
                            long scope;
                            try (var q = c.createStatement();
                                    var r =
                                            q.executeQuery(
                                                    "SELECT lotto_articolo_id FROM"
                                                            + " TON.LOTTO_ARTICOLI WHERE"
                                                            + " articolo_codice='ZR9814MSTA1' AND"
                                                            + " lotto_codice='L-01'")) {
                                r.next();
                                scope = r.getLong(1);
                            }
                            var baseline =
                                    com.orodent.ecos.database.LotConfiguration.options(c, scope);
                            assertTrue(
                                    baseline.specifications().stream()
                                            .anyMatch(v -> v.id() == target.id()));
                            com.orodent.ecos.database.LotConfiguration.apply(
                                    c, baseline, target.id(), 2L);
                            return new long[] {target.id(), label};
                        });
        db.withConnection(
                c -> {
                    var jobs =
                            new com.orodent.ecos.misurazioni.jobs.repository
                                            .MeasurementJobsRepository(c)
                                    .list(java.time.LocalDate.of(2026, 12, 10));
                    var selected =
                            jobs.stream()
                                    .filter(j -> j.key().equals(selectedKey))
                                    .findFirst()
                                    .orElseThrow();
                    var other =
                            jobs.stream()
                                    .filter(j -> j.key().equals(otherKey))
                                    .findFirst()
                                    .orElseThrow();
                    assertEquals(java.time.LocalDate.of(2026, 11, 27), selected.finished());
                    assertEquals(java.time.LocalDate.of(2026, 11, 25), other.finished());
                    var labels =
                            new com.orodent.ecos.misurazioni.labels.repository.LabelRepository(c);
                    var changed = labels.source(selectedKey, java.time.LocalDate.of(2026, 12, 10));
                    assertEquals(ids[1], changed.assignedTemplate());
                    assertEquals("09506000134352", changed.gtin());
                    assertNull(
                            labels.source(otherKey, java.time.LocalDate.of(2026, 12, 10))
                                    .assignedTemplate());
                    return null;
                });
    }

    @Test
    void resendCanWithdrawPreviouslyExportedTextWhenTheNewConfigurationHasNoMarking()
            throws Exception {
        var export = exports(new ExportClock());
        assignMarking();
        var key = new Key(1, 1, 1);
        complete(service.load(key).join());
        export.flush().join();
        assertEquals(3, catalogue().size());
        db.withTransaction(
                c -> {
                    try (var q = c.createStatement()) {
                        q.executeUpdate(
                                "UPDATE TON.DISCO_ELABORAZIONI SET marcatura=NULL WHERE disco_id IN"
                                    + " (1,2,3)");
                        q.executeUpdate("UPDATE TON.CLARICOM_RIGHE SET stato='RITIRA'");
                    }
                    return null;
                });
        assertEquals(0, export.send(key, null).join());
        assertTrue(catalogue().isEmpty());
    }

    @Test
    void claricomKeepsOtherLotsAndExportsExactImmutableMarkingsAsRealXls() throws Exception {
        assignMarking();
        var clock = new ExportClock();
        var export = exports(clock);
        var legacy =
                new com.orodent.ecos.misurazioni.claricom.ClaricomWorkbook.Row(
                        "OLD_001_1", "altro.ciff", "=Ø Marcatura precedente");
        try (var file =
                new com.orodent.ecos.misurazioni.claricom.ClaricomWorkbook(
                        claricomDir.resolve("DB_1.xls"))) {
            file.replace(Map.of(legacy.code(), legacy));
        }
        var saved = complete(first());
        assertFalse(saved.job().readings().isEmpty());
        assertEquals(saved.job().readings().size(), export.flush().join());
        var rows = catalogue();
        assertEquals(legacy, rows.get(legacy.code()));
        assertEquals(saved.job().readings().size() + 1, rows.size());
        for (var reading : saved.job().readings()) {
            String key =
                    saved.job().article() + "_" + saved.job().lot() + "_" + reading.discNumber();
            String exact =
                    db.withConnection(
                            c -> {
                                try (var q =
                                        c.prepareStatement(
                                                "SELECT marcatura FROM TON.DISCO_ELABORAZIONI WHERE"
                                                        + " disco_id=? AND misura_revisione=?")) {
                                    q.setLong(1, reading.discId());
                                    q.setInt(2, reading.revision());
                                    try (var r = q.executeQuery()) {
                                        assertTrue(r.next());
                                        return r.getString(1);
                                    }
                                }
                            });
            assertEquals(exact, rows.get(key).marking());
            assertEquals("produzione.ciff", rows.get(key).ciff());
        }
        assertEquals(0, export.flush().join());
        assertEquals(rows, catalogue());
        try (var in = java.nio.file.Files.newInputStream(claricomDir.resolve("DB_1.xls"));
                var xls = new org.apache.poi.hssf.usermodel.HSSFWorkbook(in)) {
            assertEquals("Foglio1", xls.getSheetName(0));
            assertEquals(
                    org.apache.poi.ss.usermodel.CellType.STRING,
                    xls.getSheetAt(0).getRow(1).getCell(2).getCellType());
        }
        assertTrue(java.nio.file.Files.exists(claricomDir.resolve("DB_1.xls.ecos.bak")));
    }

    @Test
    void claricomCleanupRequiresThreeFullDaysAndExplicitConfirmationAndResendResetsStatus()
            throws Exception {
        assignMarking();
        var clock = new ExportClock();
        var export = exports(clock);
        var saved = complete(first());
        export.flush().join();
        assertEquals("Completato", service.load(saved.job().key()).join().job().status());
        clock.advance(java.time.Duration.ofDays(3));
        assertTrue(export.previewCleanup().join().isEmpty());
        clock.advance(java.time.Duration.ofSeconds(1));
        var preview = export.previewCleanup().join();
        assertEquals(1, preview.size());
        assertEquals(saved.job().readings().size(), catalogue().size()); // Preview never removes.
        assertEquals(0, export.clean(List.of(), null).join());
        assertEquals(
                saved.job().readings().size(),
                export.clean(preview, new Operator("OP", "Marzia")).join());
        assertTrue(catalogue().isEmpty());
        assertEquals("Dischi marcati", service.load(saved.job().key()).join().job().status());
        int revisions =
                db.withConnection(
                        c -> {
                            try (var q = c.createStatement();
                                    var r =
                                            q.executeQuery(
                                                    "SELECT COUNT(*) FROM"
                                                            + " TON.DISCO_MISURE_REVISIONI")) {
                                r.next();
                                return r.getInt(1);
                            }
                        });
        export.send(saved.job().key(), null).join();
        assertEquals("Completato", service.load(saved.job().key()).join().job().status());
        assertTrue(export.previewCleanup().join().isEmpty());
        assertEquals(saved.job().readings().size(), catalogue().size());
        int afterResend =
                db.withConnection(
                        c -> {
                            try (var q = c.createStatement();
                                    var r =
                                            q.executeQuery(
                                                    "SELECT COUNT(*) FROM"
                                                            + " TON.DISCO_MISURE_REVISIONI")) {
                                r.next();
                                return r.getInt(1);
                            }
                        });
        assertEquals(revisions, afterResend);
        db.withConnection(
                c -> {
                    try (var q = c.createStatement();
                            var r =
                                    q.executeQuery(
                                            "SELECT COUNT(*) FROM TON.CLARICOM_EVENTI WHERE"
                                                + " azione='CONFERMA' AND operatore='Marzia'")) {
                        r.next();
                        assertEquals(revisions, r.getInt(1));
                    }
                    return null;
                });
    }

    @Test
    void claricomPartialWorkNeverBecomesEligibleAndClearedReadingsRetireStaleText()
            throws Exception {
        assignMarking();
        var clock = new ExportClock();
        var export = exports(clock);
        var original = first();
        assertEquals("Da iniziare", original.job().status());
        var partial =
                service.save(original, changed(original, 0, "98\t98.2\t14", "330"), null).join();
        export.flush().join();
        assertEquals("In corso", partial.job().status());
        clock.advance(java.time.Duration.ofDays(4));
        assertTrue(export.previewCleanup().join().isEmpty());
        service.save(partial, changed(partial, 0, "", ""), null).join();
        export.flush().join();
        assertTrue(catalogue().isEmpty());
        assertEquals("Da iniziare", service.load(original.job().key()).join().job().status());
    }

    @Test
    void claricomFailedFileWriteKeepsMeasurementsAndDurablePendingRowsForRetry() throws Exception {
        assignMarking();
        var export = exports(new ExportClock());
        byte[] bad = "not an Excel file".getBytes(java.nio.charset.StandardCharsets.UTF_8);
        java.nio.file.Files.write(claricomDir.resolve("DB_1.xls"), bad);
        var saved = complete(first());
        assertThrows(CompletionException.class, () -> export.flush().join());
        assertArrayEquals(bad, java.nio.file.Files.readAllBytes(claricomDir.resolve("DB_1.xls")));
        assertTrue(service.load(saved.job().key()).join().job().complete());
        java.nio.file.Files.delete(claricomDir.resolve("DB_1.xls"));
        assertEquals(saved.job().readings().size(), export.flush().join());
        assertEquals(saved.job().readings().size(), catalogue().size());
    }

    @Test
    void claricomRejectsStaleCleanupAndPreservesConcurrentExternalChanges() throws Exception {
        assignMarking();
        var clock = new ExportClock();
        var export = exports(clock);
        var saved = complete(first());
        export.flush().join();
        clock.advance(java.time.Duration.ofDays(4));
        var stale = export.previewCleanup().join();
        export.send(saved.job().key(), null).join();
        assertThrows(CompletionException.class, () -> export.clean(stale, null).join());
        clock.advance(java.time.Duration.ofDays(4));
        var fresh = export.previewCleanup().join();
        var rows = catalogue();
        var old = rows.values().iterator().next();
        rows.put(
                old.code(),
                new com.orodent.ecos.misurazioni.claricom.ClaricomWorkbook.Row(
                        old.code(), old.ciff(), "Correzione esterna"));
        try (var file =
                new com.orodent.ecos.misurazioni.claricom.ClaricomWorkbook(
                        claricomDir.resolve("DB_1.xls"))) {
            file.replace(rows);
        }
        assertThrows(CompletionException.class, () -> export.clean(fresh, null).join());
        assertEquals(rows, catalogue());
        assertEquals("Completato", service.load(saved.job().key()).join().job().status());
        rows.put(old.code(), old);
        try (var file =
                new com.orodent.ecos.misurazioni.claricom.ClaricomWorkbook(
                        claricomDir.resolve("DB_1.xls"))) {
            file.replace(rows);
        }
        export.flush().join(); // Retrying the already confirmed removal is safe.
        assertEquals("Dischi marcati", service.load(saved.job().key()).join().job().status());
    }

    @Test
    void claricomAdoptsExistingRowsAndWaitsThreeDaysBeforeOfferingTheirCleanup() throws Exception {
        var clock = new ExportClock();
        var export = exports(clock);
        var row =
                new com.orodent.ecos.misurazioni.claricom.ClaricomWorkbook.Row(
                        "LEGACY_LOT_7", "produzione.ciff", "Disco storico");
        try (var file =
                new com.orodent.ecos.misurazioni.claricom.ClaricomWorkbook(
                        claricomDir.resolve("DB_1.xls"))) {
            file.replace(Map.of(row.code(), row));
        }
        assertTrue(export.previewCleanup().join().isEmpty());
        clock.advance(java.time.Duration.ofDays(4));
        var preview = export.previewCleanup().join();
        assertEquals(1, preview.size());
        assertNull(preview.getFirst().key());
        export.clean(preview, null).join();
        assertTrue(catalogue().isEmpty());
    }

    @Test
    void claricomSerializesConcurrentJobExportsAndCannotOverwriteAFileHeldByAnotherWriter()
            throws Exception {
        assignMarking();
        var export = exports(new ExportClock());
        var jobs =
                service.list().join().stream().filter(j -> j.product().equals("ZRMSTA1")).toList();
        assertTrue(jobs.size() >= 2);
        var first = complete(service.load(jobs.get(0).key()).join());
        var second = complete(service.load(jobs.get(1).key()).join());
        try (var ch =
                        java.nio.channels.FileChannel.open(
                                claricomDir.resolve("DB_1.xls.ecos.lock"),
                                java.nio.file.StandardOpenOption.CREATE,
                                java.nio.file.StandardOpenOption.WRITE);
                var lock = ch.lock()) {
            assertThrows(CompletionException.class, () -> export.flush().join());
        }
        CompletableFuture.allOf(
                        export.send(first.job().key(), null), export.send(second.job().key(), null))
                .join();
        assertEquals(
                first.job().readings().size() + second.job().readings().size(), catalogue().size());
    }

    @Test
    void markingSheetUsesExactXlsKeysAndFrozenTextsAndDoesNotReexportOrResetRetention()
            throws Exception {
        assignMarking();
        var clock = new ExportClock();
        var export = exports(clock);
        var saved = complete(first());
        export.flush().join();
        var printService =
                new com.orodent.ecos.misurazioni.markings.MarkingSheetService(db, workers, clock);
        var sheet = printService.load(saved.job().key()).join();
        var rows = catalogue();
        assertEquals(rows.size(), sheet.lines().size());
        for (var line : sheet.lines()) {
            assertEquals(rows.get(line.code()).marking(), line.marking());
            assertEquals(line.code(), line.barcode().value());
        }
        clock.advance(java.time.Duration.ofDays(4));
        var eligible = export.previewCleanup().join();
        assertEquals(1, eligible.size());
        export.clean(eligible, null).join();
        assertTrue(catalogue().isEmpty());
        db.withTransaction(
                c -> {
                    try (var q = c.createStatement()) {
                        q.executeUpdate(
                                "UPDATE TON.MARCATURA_VERSIONI SET testo='Modello modificato dopo"
                                        + " la produzione'");
                    }
                    return null;
                });
        int events =
                db.withConnection(
                        c -> {
                            try (var q = c.createStatement();
                                    var r =
                                            q.executeQuery(
                                                    "SELECT COUNT(*) FROM TON.CLARICOM_EVENTI")) {
                                r.next();
                                return r.getInt(1);
                            }
                        });
        var historical = printService.load(saved.job().key()).join();
        assertEquals("Dischi marcati", historical.job().status());
        assertEquals(
                sheet.lines().stream().map(l -> l.code() + "|" + l.marking()).toList(),
                historical.lines().stream().map(l -> l.code() + "|" + l.marking()).toList());
        assertTrue(catalogue().isEmpty());
        int after =
                db.withConnection(
                        c -> {
                            try (var q = c.createStatement();
                                    var r =
                                            q.executeQuery(
                                                    "SELECT COUNT(*) FROM TON.CLARICOM_EVENTI")) {
                                r.next();
                                return r.getInt(1);
                            }
                        });
        assertEquals(events, after);
        assertEquals(
                saved.job().readings(),
                historical.job().readings().stream()
                        .map(
                                r ->
                                        new Reading(
                                                r.discId(),
                                                r.revision(),
                                                r.value(),
                                                r.ruleVersionId(),
                                                r.discNumber()))
                        .toList());
    }

    @Test
    void markingSheetIncludesOnlyAvailableSavedDiscsAndRejectsAnUnknownStableDiscNumber() {
        assignMarking();
        var printService =
                new com.orodent.ecos.misurazioni.markings.MarkingSheetService(
                        db, workers, MeasurementJobsFixture.CLOCK);
        var detail = first();
        assertThrows(CompletionException.class, () -> printService.load(detail.job().key()).join());
        var partial = service.save(detail, changed(detail, 0, "98\t98.2\t14", "330"), null).join();
        var sheet = printService.load(detail.job().key()).join();
        assertEquals(1, sheet.lines().size());
        assertEquals(partial.job().readings().size() - 1, sheet.omitted());
        assertEquals(
                partial.job().readings().getFirst().discId(), sheet.lines().getFirst().discId());
        db.withTransaction(
                c -> {
                    try (var q =
                            c.prepareStatement(
                                    "UPDATE TON.ARTICOLO_LOTTO_DISCHI SET"
                                            + " numero_disco=NULL,origine='MIGRAZIONE' WHERE"
                                            + " disco_id=?")) {
                        q.setLong(1, sheet.lines().getFirst().discId());
                        q.executeUpdate();
                    }
                    return null;
                });
        assertThrows(CompletionException.class, () -> printService.load(detail.job().key()).join());
    }

    @Test
    void markingSheetSeparatesDifferentProductionsOfTheSameArticleAndLot() {
        assignMarking();
        // Put a second production of the same article into the same completed load/lot.
        db.withTransaction(
                c -> {
                    try (var q = c.createStatement()) {
                        q.executeUpdate("DELETE FROM TON.ARTICOLO_LOTTO_DISCHI WHERE disco_id=6");
                        q.executeUpdate(
                                "UPDATE TON.CARICO_DISCHI SET ciclo_id=1,lotto_id=1 WHERE"
                                        + " disco_id=6");
                        q.executeUpdate(
                                "INSERT INTO"
                                    + " TON.ARTICOLO_LOTTO_DISCHI(disco_id,lotto_articolo_id,numero_disco,origine)"
                                    + " SELECT 6,lotto_articolo_id,4,'ASSEGNAZIONE' FROM"
                                    + " TON.LOTTO_ARTICOLI WHERE articolo_codice='ZR9814MSTA1' AND"
                                    + " lotto_codice='L-01'");
                    }
                    return null;
                });

        var first = complete(first());
        var other =
                service.list().join().stream()
                        .filter(
                                j ->
                                        j.article().equals(first.job().article())
                                                && j.lot().equals(first.job().lot())
                                                && !j.key().equals(first.job().key()))
                        .findFirst()
                        .orElseThrow();
        var savedOther = complete(service.load(other.key()).join());
        var printing =
                new com.orodent.ecos.misurazioni.markings.MarkingSheetService(
                        db, workers, MeasurementJobsFixture.CLOCK);
        var a = printing.load(first.job().key()).join();
        var b = printing.load(other.key()).join();
        assertEquals(first.job().readings().size(), a.lines().size());
        assertEquals(savedOther.job().readings().size(), b.lines().size());
        var codes = new HashSet<>(a.lines().stream().map(l -> l.code()).toList());
        assertTrue(b.lines().stream().noneMatch(l -> codes.contains(l.code())));
    }

    Detail first() {
        return service.load(service.list().join().getFirst().key()).join();
    }

    List<Measurement> changed(Detail d, int row, String micro, String scale) {
        var values = new ArrayList<>(d.job().readings().stream().map(Reading::value).toList());
        values.set(row, new Measurement(micro, scale));
        return values;
    }

    void assignMarking() {
        db.withTransaction(
                c -> {
                    try (var q = c.createStatement()) {
                        q.executeUpdate(
                                "INSERT INTO TON.MODELLI_MARCATURA(codice,nome) VALUES"
                                        + " ('DORSO','Dorso')");
                    }
                    try (var q =
                            c.prepareStatement(
                                    "INSERT INTO"
                                        + " TON.MARCATURA_VERSIONI(modello_id,numero_versione,numero_revisione,stato,nome,descrizione,attivo,testo,calcolo_versione_id,decimali,separatore)"
                                        + " VALUES"
                                        + " (1,1,1,'APPROVATA','Dorso','',TRUE,?,1,?,',')")) {
                        q.setString(
                                1,
                                "{codice_articolo}|{descrizione_articolo}|{lotto}|{numero_batch}|{D}|{Hmedia}|{P}|{fattore}");
                        q.setString(2, "{\"D\":2,\"Hmedia\":2,\"P\":1,\"fattore\":3}");
                        q.executeUpdate();
                    }
                    try (var q = c.createStatement()) {
                        q.executeUpdate(
                                "UPDATE TON.CONFIGURAZIONI_PRODOTTO SET marcatura_versione_id=1"
                                        + " WHERE configurazione_id=1");
                        q.executeUpdate("DELETE FROM TON.ARTICOLO_LOTTO_DISCHI");
                        q.executeUpdate("DELETE FROM TON.LOTTO_ARTICOLI");
                    }
                    com.orodent.ecos.database.TechnicalApprovals.lock(c);
                    com.orodent.ecos.database.DiscTraceability.registerLoad(c, 1);
                    com.orodent.ecos.database.DiscTraceability.registerLoad(c, 2);
                    return null;
                });
    }

    @Test
    void aMarkingWithoutItsOwnRuleCanUseAnIntentionallyEmptyArticleDescription() {
        assignMarking();
        db.withTransaction(
                c -> {
                    try (var q = c.createStatement()) {
                        q.executeUpdate(
                                "UPDATE TON.ARTICOLI_REVISIONI SET descrizione=NULL WHERE"
                                        + " articolo_id=1 AND numero_revisione=1");
                        q.executeUpdate(
                                "UPDATE TON.MARCATURA_VERSIONI SET"
                                    + " calcolo_versione_id=NULL,testo='{codice_articolo}|{descrizione_articolo}|{numero_batch}',decimali='{}'"
                                    + " WHERE marcatura_versione_id=1");
                    }
                    return null;
                });
        var detail = first();
        service.save(detail, changed(detail, 0, "98\t98.2\t14", "330"), null).join();
        var lookup =
                db.withConnection(
                        c ->
                                com.orodent.ecos.database.DiscTraceability.lookup(
                                                c, detail.job().article(), detail.job().lot(), 1)
                                        .orElseThrow());
        var result =
                com.google.gson.JsonParser.parseString(lookup.measurements().getFirst())
                        .getAsJsonObject();
        assertEquals("ZR9814MSTA1||1", result.get("MARCATURA").getAsString());
        assertEquals("COMPLETA", result.get("STATO").getAsString());
        assertEquals(
                0,
                new java.math.BigDecimal("7")
                        .compareTo(
                                com.google.gson.JsonParser.parseString(
                                                result.get("RISULTATI").getAsString())
                                        .getAsJsonObject()
                                        .get("fattore")
                                        .getAsBigDecimal()));
    }

    @Test
    void articleAndLotExposeCommonFactsAndDiscNumberAddsTheExactMarking() {
        assignMarking();
        var detail = first();
        assertEquals(1, detail.job().readings().getFirst().discNumber());
        var saved =
                service.save(
                                detail,
                                changed(detail, 0, "98,100\t98,200\t14,200", "330,0"),
                                new Operator("OP", "Operatore"))
                        .join();
        var common =
                db.withConnection(
                        c ->
                                com.orodent.ecos.database.DiscTraceability.lookup(
                                                c, detail.job().article(), detail.job().lot(), null)
                                        .orElseThrow());
        assertTrue(common.homogeneous());
        assertEquals(3, common.count());
        assertTrue(common.measurements().isEmpty());
        assertNull(common.discId());
        var lookup =
                db.withConnection(
                        c ->
                                com.orodent.ecos.database.DiscTraceability.lookup(
                                                c, detail.job().article(), detail.job().lot(), 1)
                                        .orElseThrow());
        assertEquals(saved.job().readings().getFirst().discId(), lookup.discId());
        assertEquals(1, lookup.measurements().size());
        var result =
                com.google.gson.JsonParser.parseString(lookup.measurements().getFirst())
                        .getAsJsonObject();
        assertEquals("COMPLETA", result.get("STATO").getAsString());
        assertEquals(
                "ZR9814MSTA1|Articolo ZR9814MSTA1|L-01|1|98,10|14,20|330,0|6,908",
                result.get("MARCATURA").getAsString());
        assertEquals("98,100\t98,200\t14,200", result.get("MICROMETRO").getAsString());
        assertEquals("1", result.get("CALCOLO_VERSIONE_ID").getAsString());
        assertEquals(
                1,
                com.google.gson.JsonParser.parseString(result.get("MAPPATURA").getAsString())
                        .getAsJsonObject()
                        .get("D")
                        .getAsInt());
        db.withTransaction(
                c -> {
                    try (var q = c.createStatement()) {
                        q.executeUpdate(
                                "UPDATE TON.ARTICOLI SET descrizione='Nome di oggi' WHERE"
                                        + " articolo_id=1");
                        q.executeUpdate(
                                "UPDATE TON.PRODOTTI SET descrizione='Nome prodotto di oggi' WHERE"
                                        + " prodotto_id=1");
                    }
                    return null;
                });
        var reopened =
                db.withConnection(
                        c ->
                                com.orodent.ecos.database.DiscTraceability.lookup(
                                                c, detail.job().article(), detail.job().lot(), 1)
                                        .orElseThrow());
        assertEquals(lookup, reopened);
        assertEquals("Thor A1", service.load(detail.job().key()).join().job().name());
    }

    @Test
    void maximumDiameterIsReadCalculatedAndKeptInTheExactMarking() {
        assignMarking();
        db.withTransaction(
                c -> {
                    try (var q = c.createStatement()) {
                        q.executeUpdate(
                                "UPDATE TON.REGOLA_CUBATURA_VERSIONI SET formule='Dmax - D ="
                                        + " differenza' WHERE calcolo_versione_id=1");
                        q.executeUpdate(
                                "UPDATE TON.MARCATURA_VERSIONI SET"
                                    + " testo='{D}|{Dmax}|{Hmedia}|{P}|{differenza}',decimali='{\"D\":2,\"Dmax\":2,\"Hmedia\":2,\"P\":1,\"differenza\":2}'"
                                    + " WHERE marcatura_versione_id=1");
                    }
                    return null;
                });
        var detail = service.load(service.list().join().getFirst().key()).join();
        service.save(detail, changed(detail, 0, "98\t98,25\t14", "330"), null).join();
        var result =
                db.withConnection(
                        c ->
                                com.orodent.ecos.database.DiscTraceability.lookup(
                                                c, detail.job().article(), detail.job().lot(), 1)
                                        .orElseThrow());
        var stored =
                com.google.gson.JsonParser.parseString(result.measurements().getFirst())
                        .getAsJsonObject();
        assertEquals("98,00|98,25|14,00|330,0|0,25", stored.get("MARCATURA").getAsString());
        assertEquals(
                "98.25",
                com.google.gson.JsonParser.parseString(stored.get("INGRESSI").getAsString())
                        .getAsJsonObject()
                        .get("Dmax")
                        .getAsString());
        assertEquals(
                2,
                com.google.gson.JsonParser.parseString(stored.get("MAPPATURA").getAsString())
                        .getAsJsonObject()
                        .get("Dmax")
                        .getAsInt());
        assertEquals(
                3,
                com.google.gson.JsonParser.parseString(stored.get("MAPPATURA").getAsString())
                        .getAsJsonObject()
                        .get("Hmedia")
                        .getAsInt());
    }

    @Test
    void aCorrectionWithAnotherColumnMappingKeepsTheOriginalInputsAndText() {
        assignMarking();
        var detail = first();
        var first = service.save(detail, changed(detail, 0, "98\t98.2\t14", "330"), null).join();
        var original =
                db.withConnection(
                                c ->
                                        com.orodent.ecos.database.DiscTraceability.lookup(
                                                        c,
                                                        detail.job().article(),
                                                        detail.job().lot(),
                                                        1)
                                                .orElseThrow())
                        .measurements()
                        .getFirst();
        var swapped =
                new MeasurementJobsService(
                        db,
                        workers,
                        MeasurementJobsFixture.CLOCK,
                        new com.orodent.ecos.database.DiscMeasurements.Mapping(2, 1));
        swapped.save(first, changed(first, 0, "14\t98", "331"), null).join();
        var result =
                db.withConnection(
                        c ->
                                com.orodent.ecos.database.DiscTraceability.lookup(
                                                c, detail.job().article(), detail.job().lot(), 1)
                                        .orElseThrow());
        assertEquals(2, result.measurements().size());
        assertEquals(original, result.measurements().get(1));
        var latest =
                com.google.gson.JsonParser.parseString(result.measurements().getFirst())
                        .getAsJsonObject();
        assertTrue(latest.get("MARCATURA").getAsString().endsWith("|98,00|14,00|331,0|7,000"));
        assertEquals(
                2,
                com.google.gson.JsonParser.parseString(latest.get("MAPPATURA").getAsString())
                        .getAsJsonObject()
                        .get("D")
                        .getAsInt());
        assertEquals(1, first.job().readings().getFirst().discNumber());
    }

    @Test
    void anInvalidMarkedDiscRollsBackEveryReadingAndCalculatedMarkingInTheBatch() {
        assignMarking();
        var detail = first();
        var values = changed(detail, 0, "98\t98.2\t14", "330");
        values.set(1, new Measurement("ER\tT1\t03", "331"));
        assertThrows(CompletionException.class, () -> service.save(detail, values, null).join());
        assertEquals(0, service.load(detail.job().key()).join().job().done());
        db.withConnection(
                c -> {
                    try (var q = c.createStatement();
                            var r = q.executeQuery("SELECT COUNT(*) FROM TON.DISCO_ELABORAZIONI")) {
                        r.next();
                        assertEquals(0, r.getInt(1));
                    }
                    return null;
                });
        assertEquals(1, first().job().readings().getFirst().discNumber());
    }

    @Test
    void aNewArticleLotCannotMixDifferentProductConfigurations() {
        var detail = first();
        var original =
                db.withConnection(
                        c ->
                                com.orodent.ecos.database.DiscTraceability.lookup(
                                                c, detail.job().article(), detail.job().lot(), null)
                                        .orElseThrow());
        assertThrows(
                RuntimeException.class,
                () ->
                        db.withTransaction(
                                c -> {
                                    com.orodent.ecos.database.TechnicalApprovals.lock(c);
                                    try (var q = c.createStatement()) {
                                        q.executeUpdate(
                                                "INSERT INTO"
                                                    + " TON.CONFIGURAZIONI_PRODOTTO(prodotto_id,numero_versione,composizione_id,modello_id,versione_calcolo,calcolo_versione_id,stato,approvato_il)"
                                                    + " VALUES"
                                                    + " (1,2,1,1,'RITIRO',1,'APPROVATA',CURRENT_TIMESTAMP)");
                                        q.executeUpdate(
                                                "UPDATE TON.DISCHI_PRODOTTI SET"
                                                    + " specifica_prodotto_id=3 WHERE disco_id=2");
                                        q.executeUpdate("DELETE FROM TON.ARTICOLO_LOTTO_DISCHI");
                                        q.executeUpdate("DELETE FROM TON.LOTTO_ARTICOLI");
                                    }
                                    com.orodent.ecos.database.DiscTraceability.registerLoad(c, 1);
                                    return null;
                                }));
        assertEquals(
                original,
                db.withConnection(
                        c ->
                                com.orodent.ecos.database.DiscTraceability.lookup(
                                                c, detail.job().article(), detail.job().lot(), null)
                                        .orElseThrow()));
    }

    @Test
    void onlyFinishedLoadsAreProposedAndDifferentArticlesAndProductionsStayDistinct() {
        var jobs = service.list().join();
        assertEquals(3, jobs.size());
        assertEquals(2, jobs.stream().map(Job::product).distinct().count());
        assertEquals(7, jobs.stream().mapToLong(j -> j.readings().size()).sum());
        assertEquals("Da iniziare", jobs.getFirst().status());
        assertTrue(first().ruleLabel().contains("v1"));
        assertEquals(1450, first().job().finalTemperature().intValueExact());
        assertThrows(CompletionException.class, () -> service.load(new Key(2, 2, 1)).join());
        var nextDay =
                new MeasurementJobsService(
                        db,
                        workers,
                        java.time.Clock.offset(
                                MeasurementJobsFixture.CLOCK, java.time.Duration.ofDays(1)));
        assertEquals(
                1460,
                nextDay.load(new Key(2, 2, 1)).join().job().finalTemperature().intValueExact());
        db.withTransaction(
                c -> {
                    try (var q = c.createStatement()) {
                        q.executeUpdate(
                                "UPDATE TON.CICLI_COTTURA SET temperatura_finale_c=NULL WHERE"
                                        + " ciclo_id=1");
                    }
                    return null;
                });
        assertNull(first().job().finalTemperature());
    }

    @Test
    void partialMeasurementsSurviveReopeningAndCorrectionsKeepTheirPreviousRevisions() {
        var first = first();
        var operator = new Operator(UUID.randomUUID().toString(), "Operatore X");
        var saved =
                service.save(first, changed(first, 0, "98,100\t98,200\t14,200", ""), operator)
                        .join();
        var reopened =
                new MeasurementJobsService(db, workers, MeasurementJobsFixture.CLOCK)
                        .load(first.job().key())
                        .join();
        assertEquals(saved, reopened);
        assertEquals(
                "98,100\t98,200\t14,200",
                reopened.job().readings().getFirst().value().micrometer());
        assertEquals("In corso", reopened.job().status());
        assertEquals(0, reopened.job().done());
        saved =
                service.save(
                                reopened,
                                changed(reopened, 0, "98,100\t98,200\t14,200", "330,20"),
                                operator)
                        .join();
        assertEquals(1, saved.job().done());
        var cleared =
                service.save(saved, changed(saved, 0, "98,100\t98,200\t14,200", ""), operator)
                        .join();
        assertEquals(0, cleared.job().done());
        assertEquals(3, cleared.job().readings().getFirst().revision());
        db.withConnection(
                c -> {
                    try (var q = c.createStatement();
                            var r =
                                    q.executeQuery(
                                            "SELECT"
                                                + " numero_revisione,micrometro,bilancia,calcolo_versione_id,operatore_id"
                                                + " FROM TON.DISCO_MISURE_REVISIONI ORDER BY"
                                                + " numero_revisione")) {
                        assertTrue(r.next());
                        assertEquals(1, r.getInt(1));
                        assertEquals("", r.getString(3));
                        assertEquals(1, r.getLong(4));
                        assertEquals(operator.id(), r.getString(5));
                        assertTrue(r.next());
                        assertEquals("330,20", r.getString(3));
                        assertTrue(r.next());
                        assertEquals("", r.getString(3));
                        assertFalse(r.next());
                    }
                    return null;
                });
    }

    @Test
    void completionAndClearingOnlyCountTheCurrentReadingsOfEachPhysicalDisc() {
        var first = first();
        var values =
                first.job().readings().stream()
                        .map(r -> new Measurement("98\t98.2\t14", "330"))
                        .toList();
        var done = service.save(first, values, null).join();
        assertTrue(done.job().complete());
        assertEquals("Completato", done.job().status());
        var resumed = service.save(done, changed(done, 1, "98\t98.2\t14", ""), null).join();
        assertEquals(1, resumed.job().remaining());
        assertFalse(resumed.job().complete());
        var empty =
                service.save(
                                resumed,
                                resumed.job().readings().stream()
                                        .map(r -> new Measurement("", ""))
                                        .toList(),
                                null)
                        .join();
        assertEquals(3, empty.job().remaining());
        assertFalse(empty.job().touched());
        assertEquals(3, service.list().join().size());
    }

    @Test
    void simultaneousCorrectionsCannotSilentlyOverwriteTheSameDisc() {
        var baseline = first();
        var one = service.save(baseline, changed(baseline, 0, "98\t98.2\t14", "331"), null);
        var two = service.save(baseline, changed(baseline, 0, "99\t99.1\t15", "332"), null);
        var successes =
                List.of(one, two).stream().map(f -> f.handle((v, e) -> e == null).join()).toList();
        assertEquals(1, successes.stream().filter(Boolean::booleanValue).count());
        assertEquals(1, first().job().readings().getFirst().revision());
        var other =
                service.save(baseline, changed(baseline, 1, "97\t97.1\t13", "333"), null).join();
        assertEquals(2, other.job().done());
    }

    @Test
    void aFailedBatchSaveRollsBackAllReadingsAndPreservesTheProductionTrace() {
        var first = first();
        db.withTransaction(
                c -> {
                    try (var q = c.createStatement()) {
                        q.executeUpdate(
                                "ALTER TABLE TON.DISCO_MISURE_REVISIONI ADD CONSTRAINT"
                                        + " reject_second_measure CHECK(disco_id<>2)");
                    }
                    return null;
                });
        assertThrows(
                CompletionException.class,
                () ->
                        service.save(
                                        first,
                                        first.job().readings().stream()
                                                .map(r -> new Measurement("98\t98.2\t14", "330"))
                                                .toList(),
                                        null)
                                .join());
        assertFalse(first().job().touched());
        db.withTransaction(
                c -> {
                    try (var q = c.createStatement()) {
                        q.executeUpdate(
                                "ALTER TABLE TON.DISCO_MISURE_REVISIONI DROP CONSTRAINT"
                                        + " reject_second_measure");
                    }
                    return null;
                });
        service.save(first, changed(first, 0, "98\t98.2\t14", "330"), null).join();
        db.withConnection(
                c -> {
                    try (var q = c.createStatement();
                            var r =
                                    q.executeQuery(
                                            "SELECT"
                                                + " c.temperatura_finale_c,c.programma_id,p.modello_id,p.composizione_id,m.calcolo_versione_id"
                                                + " FROM TON.DISCO_MISURE_REVISIONI m JOIN"
                                                + " TON.DISCHI_PRODOTTI d ON d.disco_id=m.disco_id"
                                                + " JOIN TON.CONFIGURAZIONI_PRODOTTO p ON"
                                                + " p.configurazione_id=d.specifica_prodotto_id"
                                                + " JOIN TON.CARICO_DISCHI a ON"
                                                + " a.disco_id=d.disco_id JOIN TON.CICLI_COTTURA c"
                                                + " ON c.ciclo_id=a.ciclo_id")) {
                        assertTrue(r.next());
                        assertEquals(1450, r.getInt(1));
                        assertEquals(1, r.getLong(2));
                        assertEquals(1, r.getLong(3));
                        assertEquals(1, r.getLong(4));
                        assertEquals(1, r.getLong(5));
                    }
                    return null;
                });
    }

    @Test
    void upgradingLabelsKeepsPreviouslyMeasuredDiscsAndLeavesLegacySpecsUnassigned() {
        service.save(first(), changed(first(), 0, "98\t98.2\t14", "330"), null).join();
        db.withTransaction(
                c -> {
                    MeasurementJobsFixture.beforeV34(c);
                    return null;
                });
        new DatabaseSchema(db).initialize();
        new DatabaseSchema(db).initialize();
        assertEquals(1, first().job().done());
        assertEquals("98\t98.2\t14", first().job().readings().getFirst().value().micrometer());
        db.withConnection(
                c -> {
                    try (var q = c.createStatement();
                            var rs =
                                    q.executeQuery(
                                            "SELECT etichetta_modello_id FROM"
                                                    + " TON.CONFIGURAZIONI_PRODOTTO WHERE"
                                                    + " configurazione_id=1")) {
                        rs.next();
                        assertNull(rs.getObject(1));
                    }
                    return null;
                });
    }

    @Test
    void upgradingFromThePreviousSchemaKeepsAllLoadAndDiscIdentities() {
        db.withTransaction(
                c -> {
                    try (var q = c.createStatement()) {
                        MeasurementJobsFixture.beforeV34(c);
                        q.executeUpdate("DROP TABLE TON.DISCO_MISURE_REVISIONI");
                        q.executeUpdate("DELETE FROM ECOS.ECOS_SCHEMA_HISTORY WHERE version=33");
                    }
                    return null;
                });
        new DatabaseSchema(db).initialize();
        new DatabaseSchema(db).initialize();
        assertEquals(3, service.list().join().size());
        assertEquals(1, first().job().readings().getFirst().discId());
        service.save(first(), changed(first(), 0, "98\t98.2\t14", "330"), null).join();
        new DatabaseSchema(db).initialize();
        assertEquals(1, first().job().done());
        db.withConnection(
                c -> {
                    try (var q = c.createStatement()) {
                        assertThrows(
                                SQLException.class,
                                () ->
                                        q.executeUpdate(
                                                "INSERT INTO"
                                                    + " TON.DISCO_MISURE_REVISIONI(disco_id,numero_revisione,micrometro,bilancia)"
                                                    + " VALUES (999,1,'','')"));
                        assertThrows(
                                SQLException.class,
                                () ->
                                        q.executeUpdate(
                                                "INSERT INTO"
                                                    + " TON.DISCO_MISURE_REVISIONI(disco_id,numero_revisione,micrometro,bilancia)"
                                                    + " VALUES (1,0,'','')"));
                    }
                    return null;
                });
    }
}
