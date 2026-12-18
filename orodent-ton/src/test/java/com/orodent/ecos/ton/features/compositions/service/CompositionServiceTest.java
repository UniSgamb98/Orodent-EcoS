package com.orodent.ecos.ton.features.compositions.service;

import static com.orodent.ecos.ton.features.compositions.model.Compositions.*;

import static org.junit.jupiter.api.Assertions.*;

import com.orodent.ecos.core.ConnectionProvider;
import com.orodent.ecos.database.DatabaseSchema;

import org.junit.jupiter.api.*;

import java.math.BigDecimal;
import java.sql.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;

class CompositionServiceTest {
    private String url, previousLog;
    private ConnectionProvider db;
    private ExecutorService workers;
    private CompositionService service;
    private final AtomicInteger opened = new AtomicInteger(), onWorker = new AtomicInteger();

    @BeforeEach
    void open() throws Exception {
        previousLog = System.getProperty("derby.stream.error.file");
        System.setProperty("derby.stream.error.file", "target/ton-compositions.log");
        Class.forName("org.apache.derby.jdbc.EmbeddedDriver");
        url = "jdbc:derby:memory:recipes_" + UUID.randomUUID().toString().replace("-", "");
        db =
                () -> {
                    try {
                        return DriverManager.getConnection(url + ";create=true", "APP", "pw");
                    } catch (SQLException failure) {
                        throw new IllegalStateException(failure);
                    }
                };
        new DatabaseSchema(db).initialize();
        db.withTransaction(
                c -> {
                    com.orodent.ecos.ton.CubatureTestRules.register(c, "test");
                    return null;
                });
        workers = Executors.newFixedThreadPool(2, r -> new Thread(r, "recipe-worker"));
        service =
                new CompositionService(
                        () -> {
                            opened.incrementAndGet();
                            if (Thread.currentThread().getName().equals("recipe-worker"))
                                onWorker.incrementAndGet();
                            return db.openConnection();
                        },
                        workers);
        execute(
                "INSERT INTO TON.LINEE(codice,nome) VALUES ('MST','Thor')",
                "INSERT INTO TON.PRODOTTI(codice,descrizione,linea_id,colore_commerciale) VALUES"
                        + " ('MSTA2','Thor A2',1,'A2'),('MSTA3','Thor A3',1,'A3')",
                "INSERT INTO TON.POLVERI(codice,nome,colore) VALUES"
                    + " ('BI-3','Bianca','BIANCA'),('GI-5','Gialla','GIALLA'),('RO-5','Rosa','ROSA')",
                "INSERT INTO"
                    + " TON.POLVERI_REVISIONI(polvere_id,numero_versione,classe_ittria_y,stato,approvato_il)"
                    + " VALUES"
                    + " (1,1,3,'APPROVATA',CURRENT_TIMESTAMP),(1,2,3,'APPROVATA',CURRENT_TIMESTAMP),(2,1,5,'APPROVATA',CURRENT_TIMESTAMP),(3,1,5,'APPROVATA',CURRENT_TIMESTAMP)",
                "INSERT INTO TON.POLVERI_REVISIONI(polvere_id,numero_versione) VALUES (1,3)",
                "INSERT INTO TON.POLVERE_OSSIDI VALUES"
                    + " (1,'Y2O3',5.150),(1,'ZRO2',93.850),(1,'HFO2',1),(2,'Y2O3',5.200),(3,'Y2O3',9.350),(3,'ZRO2',90.650)");
    }

    @AfterEach
    void close() throws Exception {
        workers.shutdown();
        assertTrue(workers.awaitTermination(10, TimeUnit.SECONDS));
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
    void preparationResolvesApprovedVersionsAndRejectsAmbiguousAliasesWithoutWrites() {
        String json =
                """
                {"format":1,"recipes":[{"line":"Thor","product":"Thor A2",
                "powderPrefixToRemove":"ZS","grayTreatment":"subtract_gray_from_ppm",
                "layers":[{"number":1,"ppm":"1000","white":[{"code":"ZSBI-3","percent":"50"}],
                "gray":[],"tints":[{"code":"ZSGI-5","percent":"100"}]}]}]}
                """;
        var prepared = db.withConnection(c -> CompositionImportTool.prepare(c, json));
        assertEquals(
                2,
                prepared.getFirst()
                        .layers()
                        .getFirst()
                        .ingredients()
                        .getFirst()
                        .powderRevisionId());
        assertEquals(0, service.catalogue("", Filter.ALL, false).join().total());
        assertThrows(
                IllegalArgumentException.class,
                () ->
                        db.withConnection(
                                c ->
                                        CompositionImportTool.prepare(
                                                c, json.replace("Thor A2", "Mancante"))));
        execute(
                "INSERT INTO TON.POLVERI(codice,nome,colore) VALUES ('ZSBI-3','Altra','BIANCA')",
                "INSERT INTO"
                    + " TON.POLVERI_REVISIONI(polvere_id,numero_versione,classe_ittria_y,stato,approvato_il)"
                    + " VALUES (4,1,3,'APPROVATA',CURRENT_TIMESTAMP)");
        assertThrows(
                IllegalArgumentException.class,
                () -> db.withConnection(c -> CompositionImportTool.prepare(c, json)));
        assertEquals(0, service.catalogue("", Filter.ALL, false).join().total());
    }

    @Test
    void importsInOneTransactionAndRepeatedImportDoesNotDuplicateRecipes() {
        var original = service.create(recipe(1), true).join();
        var changed =
                new Draft(
                        1,
                        "Importazione",
                        List.of(
                                new Layer(
                                        1,
                                        "",
                                        List.of(
                                                new Ingredient(1, n("70")),
                                                new Ingredient(3, n("30"))),
                                        new ChromaInputs(n("600"), Map.of(3L, n("100")), false))));
        var other = recipe(2);
        var result = service.importDrafts(List.of(changed, other)).join();
        assertEquals(2, result.created().size());
        assertEquals(2, service.catalogue("", Filter.ALL, false).join().total());
        assertEquals(original.revision(), service.load(original.revision().id()).join().revision());
        assertEquals(
                changed,
                service.load(result.created().getFirst().revision().id()).join().revision().data());
        var repeated = service.importDrafts(List.of(changed, other)).join();
        assertEquals(0, repeated.created().size());
        assertEquals(2, repeated.unchanged().size());
        assertThrows(
                CompletionException.class,
                () -> service.importDrafts(List.of(recipe(1), other)).join());
        assertEquals(
                3, service.allVersions(1).join().size() + service.allVersions(2).join().size());
    }

    @Test
    void aLateImportFailureRollsBackAllEarlierRecipesAndHistory() {
        execute(
                "ALTER TABLE TON.COMPOSIZIONE_INGREDIENTI ADD CONSTRAINT test_import_mass"
                        + " CHECK(percentuale_massa<=80)");
        var invalid =
                new Draft(2, "", List.of(new Layer(1, "", List.of(new Ingredient(1, n("100"))))));
        assertThrows(
                CompletionException.class,
                () -> service.importDrafts(List.of(recipe(1), invalid)).join());
        assertEquals(0, service.catalogue("", Filter.ALL, false).join().total());
        assertTrue(service.history(1).join().isEmpty());
        assertThrows(
                IllegalArgumentException.class,
                () -> service.importDrafts(List.of(recipe(1), recipe(1))));
    }

    @Test
    void fileImportCanBeVerifiedAgainstAnIsolatedMatchingCatalogue() throws Exception {
        String filename = System.getProperty("ton.recipe.import.verify");
        Assumptions.assumeTrue(filename != null);
        String json = java.nio.file.Files.readString(java.nio.file.Path.of(filename));
        var recipes =
                com.google.gson.JsonParser.parseString(json)
                        .getAsJsonObject()
                        .getAsJsonArray("recipes");
        db.withTransaction(
                c -> {
                    var lineIds = new HashMap<String, Long>();
                    var powderCodes = new TreeMap<String, String>();
                    int code = 0;
                    for (var entry : recipes) {
                        var recipe = entry.getAsJsonObject();
                        String line = recipe.get("line").getAsString();
                        if (!lineIds.containsKey(line)) {
                            try (var q =
                                    c.prepareStatement(
                                            "INSERT INTO TON.LINEE(codice,nome) VALUES (?,?)",
                                            Statement.RETURN_GENERATED_KEYS)) {
                                q.setString(1, "IMPORT-L" + code++);
                                q.setString(2, line);
                                q.executeUpdate();
                                try (var r = q.getGeneratedKeys()) {
                                    r.next();
                                    lineIds.put(line, r.getLong(1));
                                }
                            }
                        }
                        try (var q =
                                c.prepareStatement(
                                        "INSERT INTO"
                                            + " TON.PRODOTTI(codice,descrizione,linea_id,colore_commerciale)"
                                            + " VALUES (?,?,?,?)")) {
                            q.setString(1, "IMPORT-P" + code++);
                            q.setString(2, recipe.get("product").getAsString());
                            q.setLong(3, lineIds.get(line));
                            q.setString(4, "COLOR-" + code);
                            q.executeUpdate();
                        }
                        String prefix = recipe.get("powderPrefixToRemove").getAsString();
                        for (var element : recipe.getAsJsonArray("layers")) {
                            var layer = element.getAsJsonObject();
                            for (String field : List.of("white", "gray", "tints"))
                                for (var powder : layer.getAsJsonArray(field)) {
                                    String name =
                                            powder.getAsJsonObject().get("code").getAsString();
                                    if (name.startsWith(prefix))
                                        name = name.substring(prefix.length());
                                    powderCodes.put(
                                            name,
                                            field.equals("white")
                                                    ? "BIANCA"
                                                    : field.equals("gray")
                                                            ? "GRIGIA"
                                                            : name.contains("E-")
                                                                    ? "ROSA"
                                                                    : "GIALLA");
                                }
                        }
                    }
                    for (var row : powderCodes.entrySet()) {
                        try (var q =
                                c.prepareStatement(
                                        "INSERT INTO TON.POLVERI(codice,nome,colore) VALUES"
                                                + " (?,?,?)",
                                        Statement.RETURN_GENERATED_KEYS)) {
                            q.setString(1, row.getKey());
                            q.setString(2, row.getKey());
                            q.setString(3, row.getValue());
                            q.executeUpdate();
                            try (var r = q.getGeneratedKeys()) {
                                r.next();
                                try (var revision =
                                        c.prepareStatement(
                                                "INSERT INTO"
                                                    + " TON.POLVERI_REVISIONI(polvere_id,numero_versione,classe_ittria_y,stato,approvato_il)"
                                                    + " VALUES"
                                                    + " (?,1,3,'APPROVATA',CURRENT_TIMESTAMP)")) {
                                    revision.setLong(1, r.getLong(1));
                                    revision.executeUpdate();
                                }
                            }
                        }
                    }
                    return null;
                });
        var drafts = db.withConnection(c -> CompositionImportTool.prepare(c, json));
        assertEquals(recipes.size(), drafts.size());
        assertTrue(drafts.stream().flatMap(d -> d.layers().stream()).allMatch(Layer::complete));
        var imported = service.importDrafts(drafts).join();
        assertEquals(recipes.size(), imported.created().size());
        assertEquals(recipes.size(), service.catalogue("", Filter.ALL, false).join().total());
        for (var detail : imported.created()) {
            var loaded = service.load(detail.revision().id()).join();
            assertEquals(detail.revision().data(), loaded.revision().data());
            var editor = new com.orodent.ecos.ton.features.compositions.view.RecipeState();
            editor.show(loaded.revision().data().layers(), loaded.powders());
            assertEquals(loaded.revision().data().layers(), editor.data());
            editor.dispose();
        }
        var repeated = service.importDrafts(drafts).join();
        assertEquals(0, repeated.created().size());
        assertEquals(recipes.size(), repeated.unchanged().size());
        System.out.println(
                "IMPORT VERIFIED: "
                        + drafts.size()
                        + " compositions, "
                        + drafts.stream().mapToInt(d -> d.layers().size()).sum()
                        + " layers, exact inputs, DB reload, editor reopen and idempotence");
    }

    @Test
    void preservesEntered415PpmAndThreeTintRatiosThroughSaveApprovalCopyAndHistory() {
        execute(
                "INSERT INTO TON.POLVERI(codice,nome,colore) VALUES ('BI-4','Bianca"
                        + " 4Y','BIANCA'),('GR-4','Grigia','GRIGIA'),('GI-4','Gialla 4Y','GIALLA')",
                "INSERT INTO"
                    + " TON.POLVERI_REVISIONI(polvere_id,numero_versione,classe_ittria_y,stato,approvato_il)"
                    + " VALUES"
                    + " (4,1,4,'APPROVATA',CURRENT_TIMESTAMP),(5,1,4,'APPROVATA',CURRENT_TIMESTAMP),(6,1,4,'APPROVATA',CURRENT_TIMESTAMP)");
        var state = new com.orodent.ecos.ton.features.compositions.view.RecipeState();
        var refs = new HashMap<Long, PowderRef>();
        service.allPowders().join().forEach(p -> refs.put(p.id(), p));
        state.show(
                List.of(
                        new Layer(
                                1,
                                "Prova 415 ppm",
                                List.of(
                                        new Ingredient(2, n("59.2")), new Ingredient(6, n("20")),
                                        new Ingredient(3, n("4.1")), new Ingredient(8, n("13.5")),
                                        new Ingredient(4, n("2.7")), new Ingredient(7, n("0.5"))))),
                refs);
        var layer = state.layers().getFirst();
        assertEquals(
                "416",
                layer.ppm().get()); // Legacy inverse calculation reproduces the reported drift.
        layer.ppm().set("415");
        for (var item : layer.items()) {
            if (item.powder().get().id() == 3) item.share().set("20");
            if (item.powder().get().id() == 8) item.share().set("66,5");
            if (item.powder().get().id() == 4) item.share().set("13,5");
        }
        var draft = new Draft(1, "Valori inseriti", state.data());
        var saved = service.create(draft, false).join();
        for (int n = 0; n < 5; n++) {
            var loaded = service.load(saved.revision().id()).join();
            assertEquals(draft, loaded.revision().data());
            state.show(loaded.revision().data().layers(), loaded.powders());
            assertEquals("415", state.layers().getFirst().ppm().get());
            assertEquals(draft.layers(), state.data());
            saved =
                    service.save(
                                    loaded.revision(),
                                    new Draft(1, draft.notes(), state.data()),
                                    false)
                            .join();
        }
        var approved = service.save(saved.revision(), draft, true).join();
        assertEquals(State.APPROVATA, approved.revision().state());
        assertEquals(draft, service.load(approved.revision().id()).join().revision().data());
        var history = service.history(1).join();
        assertTrue(history.stream().anyMatch(h -> h.data().toString().contains("PPM_OBIETTIVO")));
        var copy = service.copy(approved.revision()).join();
        assertEquals(draft, copy.revision().data());
        var changed = new Draft(1, "Modificata solo la nota", copy.revision().data().layers());
        var updated = service.save(copy.revision(), changed, false).join();
        assertEquals(draft.layers(), updated.revision().data().layers());
        assertEquals(draft, service.load(approved.revision().id()).join().revision().data());
        service.delete(updated.revision()).join();
        assertEquals(draft, service.load(approved.revision().id()).join().revision().data());
        state.dispose();
    }

    @Test
    void rejectsTintMetadataForUnrelatedOrNonChromaticPowders() {
        assertThrows(
                IllegalArgumentException.class,
                () ->
                        new Layer(
                                1,
                                "",
                                List.of(new Ingredient(1, n("100"))),
                                new ChromaInputs(n("415"), Map.of(3L, n("20")))));
        var wrong =
                new Draft(
                        1,
                        "",
                        List.of(
                                new Layer(
                                        1,
                                        "",
                                        List.of(new Ingredient(1, n("100"))),
                                        new ChromaInputs(n("415"), Map.of(1L, n("100"))))));
        assertThrows(CompletionException.class, () -> service.create(wrong, false).join());
        assertThrows(
                IllegalArgumentException.class, () -> new ChromaInputs(n("2000.001"), Map.of()));
        assertThrows(
                IllegalArgumentException.class,
                () -> new ChromaInputs(n("415"), Map.of(3L, n("100.1"))));
    }

    @Test
    void storesVersionedRecipeAndComputesNominalChemistryWithoutInventingMissingData() {
        Detail detail = service.create(recipe(1), true).join();
        assertEquals(State.APPROVATA, detail.revision().state());
        assertEquals("MSTA2", detail.product().code());
        assertEquals("MST", detail.product().lineCode());
        assertEquals(recipe(1), service.load(detail.revision().id()).join().revision().data());
        assertEquals(Set.of(1L, 3L), detail.powders().keySet());
        var y =
                CompositionChemistry.balance(
                        detail.revision().data().layers().getFirst(), "Y2O3", detail.powders());
        assertEquals(0, n("6.200").compareTo(y.weightPercent()));
        assertEquals(0, n("100").compareTo(y.coverage()));
        var missing =
                CompositionChemistry.balance(
                        detail.revision().data().layers().getFirst(), "HFO2", detail.powders());
        assertNull(missing.weightPercent());
        assertEquals(0, n("75").compareTo(missing.coverage()));
        assertEquals(opened.get(), onWorker.get());
    }

    @Test
    void draftCanBeIncompleteButEveryApprovedLayerNeedsExactTotalAndConsecutiveNumbers() {
        Draft partial =
                new Draft(
                        1, "", List.of(new Layer(1, "", List.of(new Ingredient(1, n("99.9999"))))));
        Revision draft = service.create(partial, false).join().revision();
        assertThrows(IllegalArgumentException.class, () -> service.save(draft, partial, true));
        assertThrows(IllegalArgumentException.class, () -> new Ingredient(1, n("0.00001")));
        assertThrows(IllegalArgumentException.class, () -> new Ingredient(1, n("100.0001")));
        Draft gap =
                new Draft(1, "", List.of(new Layer(2, "", List.of(new Ingredient(1, n("100"))))));
        assertThrows(IllegalArgumentException.class, () -> service.save(draft, gap, true));
        var empty =
                service.save(
                                draft,
                                new Draft(1, "", List.of(new Layer(1, "Strato vuoto", List.of()))),
                                false)
                        .join();
        assertEquals(0, empty.revision().data().layers().getFirst().ingredients().size());
        assertThrows(
                IllegalArgumentException.class,
                () -> service.save(empty.revision(), empty.revision().data(), true));
    }

    @Test
    void rejectsTwoRevisionsOfOnePowderAndApprovesOnlyCurrentActiveApprovedDependencies() {
        Draft duplicate =
                new Draft(
                        1,
                        "",
                        List.of(
                                new Layer(
                                        1,
                                        "",
                                        List.of(
                                                new Ingredient(1, n("50")),
                                                new Ingredient(2, n("50"))))));
        assertThrows(CompletionException.class, () -> service.create(duplicate, false).join());
        assertEquals(0, service.page("", Filter.ALL, true, 0).join().total());
        Draft unapproved =
                new Draft(1, "", List.of(new Layer(1, "", List.of(new Ingredient(5, n("100"))))));
        assertThrows(CompletionException.class, () -> service.create(unapproved, true).join());
        Revision draft = service.create(recipe(1), false).join().revision();
        execute("UPDATE TON.POLVERI_REVISIONI SET stato='RITIRATA' WHERE polvere_revisione_id=1");
        assertThrows(
                CompletionException.class, () -> service.save(draft, draft.data(), true).join());
        assertEquals(State.BOZZA, service.load(draft.id()).join().revision().state());
        execute(
                "UPDATE TON.POLVERI_REVISIONI SET stato='APPROVATA' WHERE polvere_revisione_id=1",
                "UPDATE TON.POLVERI SET attivo=FALSE WHERE polvere_id=2");
        assertThrows(
                CompletionException.class, () -> service.save(draft, draft.data(), true).join());
        assertTrue(service.powders("").join().stream().noneMatch(p -> p.id() == 3 || p.id() == 5));
    }

    @Test
    void copyingKeepsExactPowderVersionsAndDoesNotRewriteExistingArticleReferences() {
        Detail approved = service.create(recipe(1), true).join();
        seedUsage(approved.revision().id());
        Revision copy = service.copy(approved.revision()).join().revision();
        assertEquals(2, copy.number());
        assertEquals(approved.revision().data(), copy.data());
        assertThrows(
                CompletionException.class,
                () -> service.save(approved.revision(), approved.revision().data(), false).join());
        Detail updated =
                service.save(
                                copy,
                                new Draft(
                                        1,
                                        "Nuova polvere",
                                        List.of(
                                                new Layer(
                                                        1,
                                                        "",
                                                        List.of(
                                                                new Ingredient(2, n("75")),
                                                                new Ingredient(3, n("25")))))),
                                true)
                        .join();
        assertEquals(
                0,
                n("6.2375")
                        .compareTo(
                                CompositionChemistry.balance(
                                                updated.revision().data().layers().getFirst(),
                                                "Y2O3",
                                                updated.powders())
                                        .weightPercent()));
        assertEquals(1, service.usages(approved.revision().id(), 0).join().total());
        assertEquals(0, service.usages(updated.revision().id(), 0).join().total());
        assertEquals(approved.revision(), service.load(approved.revision().id()).join().revision());
        Revision retired = service.retire(approved.revision()).join().revision();
        assertEquals(State.RITIRATA, retired.state());
        assertEquals(approved.revision().data(), retired.data());
        assertEquals(1, service.usages(retired.id(), 0).join().total());
    }

    @Test
    void concurrentCopiesCreateOnlyOneDraft() throws Exception {
        Revision approved = service.create(recipe(1), true).join().revision();
        var latch = new CountDownLatch(1);
        var one =
                CompletableFuture.supplyAsync(
                        () -> {
                            await(latch);
                            return service.copy(approved).join();
                        });
        var two =
                CompletableFuture.supplyAsync(
                        () -> {
                            await(latch);
                            return service.copy(approved).join();
                        });
        latch.countDown();
        CompletableFuture.allOf(one.handle((v, e) -> null), two.handle((v, e) -> null))
                .get(15, TimeUnit.SECONDS);
        assertNotEquals(one.isCompletedExceptionally(), two.isCompletedExceptionally());
        var versions = service.versions(1, 0).join();
        assertEquals(2, versions.total());
        assertEquals(1, versions.rows().stream().filter(v -> v.state() == State.BOZZA).count());
    }

    @Test
    void staleOrForgedClientSnapshotsCannotReplaceOtherRecipes() {
        Revision original = service.create(recipe(1), false).join().revision();
        Revision updated =
                service.save(original, new Draft(1, "Corretta", original.data().layers()), false)
                        .join()
                        .revision();
        assertThrows(
                CompletionException.class,
                () -> service.save(original, original.data(), false).join());
        assertEquals(updated, service.load(updated.id()).join().revision());
        Revision forged =
                new Revision(
                        updated.id(),
                        updated.number(),
                        updated.state(),
                        updated.editVersion(),
                        updated.updated(),
                        recipe(2));
        assertThrows(
                CompletionException.class, () -> service.save(forged, recipe(2), false).join());
        Revision same = service.save(updated, updated.data(), false).join().revision();
        assertEquals(updated.editVersion(), same.editVersion());
    }

    @Test
    void aLateIngredientFailureRollsBackNotesAndAllLayers() {
        Revision original = service.create(recipe(1), false).join().revision();
        execute(
                "ALTER TABLE TON.COMPOSIZIONE_INGREDIENTI ADD CONSTRAINT test_max_mass CHECK"
                        + " (percentuale_massa<90)");
        Draft invalid =
                new Draft(
                        1,
                        "Non salvata",
                        List.of(new Layer(1, "Diverso", List.of(new Ingredient(1, n("100"))))));
        assertThrows(
                CompletionException.class, () -> service.save(original, invalid, false).join());
        assertEquals(original, service.load(original.id()).join().revision());
    }

    @Test
    void deletionsArchivesSearchAndModelStructureAreCheckedAgainstRealRows() {
        Revision draft = service.create(recipe(1), false).join().revision();
        assertTrue(service.load(draft.id()).join().deletable());
        service.delete(draft).join();
        assertEquals(0, service.page("", Filter.ALL, false, 0).join().total());
        Detail approved = service.create(recipe(1), true).join();
        assertThrows(CompletionException.class, () -> service.delete(approved.revision()).join());
        assertEquals(1, service.page("thor a2", Filter.APPROVED, false, 0).join().total());
        assertEquals(0, service.page("%", Filter.ALL, false, 0).join().total());
        execute("UPDATE TON.PRODOTTI SET attivo=FALSE WHERE prodotto_id=1");
        assertEquals(0, service.page("", Filter.ALL, false, 0).join().total());
        assertEquals(1, service.page("", Filter.ALL, true, 0).join().total());
        assertThrows(CompletionException.class, () -> service.copy(approved.revision()).join());
        seedModel("ONE", 1);
        seedModel("TWO", 2);
        assertEquals(2, service.models(List.of(1), "", false, 0).join().total());
        assertEquals(1, service.models(List.of(1), "", true, 0).join().total());
        assertEquals(0, service.models(List.of(2), "", true, 0).join().total());
    }

    @Test
    void concurrentReadsNeverMixNotesAndIngredientsFromDifferentEdits() throws Exception {
        Revision current = service.create(recipe(1), false).join().revision();
        for (int i = 0; i < 6; i++) {
            Revision before = current;
            Draft next =
                    new Draft(
                            1,
                            "Revisione " + i,
                            List.of(
                                    new Layer(
                                            1,
                                            "Solo bianca",
                                            List.of(
                                                    new Ingredient(
                                                            i % 2 == 0 ? 2 : 1, n("100"))))));
            var start = new CountDownLatch(1);
            var read =
                    CompletableFuture.supplyAsync(
                            () -> {
                                await(start);
                                return service.load(before.id()).join();
                            });
            var write =
                    CompletableFuture.supplyAsync(
                            () -> {
                                await(start);
                                return service.save(before, next, false).join();
                            });
            start.countDown();
            CompletableFuture.allOf(read, write).get(10, TimeUnit.SECONDS);
            assertTrue(
                    read.join().revision().data().equals(before.data())
                            || read.join().revision().data().equals(next));
            current = write.join().revision();
        }
    }

    @Test
    void completeUsagesRemainAccessibleBeyondTheFormerPageLimit() {
        var composition = service.create(recipe(1), true).join().revision().id();
        seedUsage(composition);
        long model = 1;
        var statements = new ArrayList<String>();
        for (int version = 2; version <= 52; version++)
            statements.add(
                    "INSERT INTO"
                        + " TON.CONFIGURAZIONI_PRODOTTO(prodotto_id,numero_versione,composizione_id,modello_id,versione_calcolo)"
                        + " VALUES (1,"
                            + version
                            + ","
                            + composition
                            + ","
                            + model
                            + ",'test')");
        execute(statements.toArray(String[]::new));
        var rows = service.allUsages(composition).join();
        assertEquals(52, rows.size());
        assertEquals(52, rows.getFirst().specification());
        assertEquals(1, rows.getLast().specification());
        assertTrue(rows.stream().allMatch(u -> u.productId() == 1));
        assertTrue(service.allUsages(Long.MAX_VALUE).join().isEmpty());
    }

    @Test
    void versionsArePagedPerProductWithoutHidingPinnedOldPowderReferences() {
        Revision first = service.create(recipe(1), true).join().revision();
        service.create(recipe(2), false).join();
        Revision current = first;
        for (int i = 2; i <= 52; i++) {
            Revision copy = service.copy(current).join().revision();
            current = service.save(copy, copy.data(), true).join().revision();
        }
        var complete = service.allVersions(1).join();
        assertEquals(52, complete.size());
        assertEquals(first.id(), complete.getLast().id());
        var recent = service.versions(1, 0).join();
        var older = service.versions(1, 50).join();
        assertEquals(52, recent.total());
        assertEquals(50, recent.rows().size());
        assertEquals(52, recent.rows().getFirst().number());
        assertEquals(2, older.rows().size());
        assertEquals(first.id(), older.rows().getLast().id());
        assertEquals(2, service.page("", Filter.ALL, false, 0).join().total());
        assertEquals(1, service.page("", Filter.DRAFT, false, 0).join().total());
        assertEquals(1, service.page("", Filter.APPROVED, false, 0).join().total());
        assertEquals(Set.of(1L, 3L), service.load(first.id()).join().powders().keySet());
    }

    @Test
    void powderChoicesShowOnlyLatestApprovedRevisionOfEachActivePowder() {
        var choices = service.powderPage("", 0).join();
        assertEquals(3, choices.total());
        assertEquals(List.of(2L, 3L, 4L), choices.rows().stream().map(PowderRef::id).toList());
        assertEquals(2, service.powders("BI-3").join().getFirst().number());
        execute(
                "INSERT INTO TON.POLVERI_REVISIONI(polvere_id,numero_versione,stato,approvato_il)"
                        + " VALUES (1,4,'RITIRATA',CURRENT_TIMESTAMP)",
                "UPDATE TON.POLVERI SET attivo=FALSE WHERE polvere_id=2",
                "UPDATE TON.POLVERI_REVISIONI SET stato='BOZZA',approvato_il=NULL WHERE"
                        + " polvere_id=3");
        var available = service.powderPage("", 0).join();
        assertEquals(1, available.total());
        assertEquals(2, available.rows().getFirst().number());
    }

    @Test
    void powderChoicesOrderBySupplierThenColorThenYttriaBeforePagination() {
        execute(
                "INSERT INTO TON.POLVERI(codice,nome,colore,fornitore) VALUES"
                        + " ('ORDER-A','Test','BIANCA',' tosoh '),"
                        + " ('ORDER-Z','Test','BIANCA','Tosoh'),"
                        + " ('ORDER-D','Test','BIANCA','Tosoh'),"
                        + " ('ORDER-C','Test','BIANCA','Tosoh'),"
                        + " ('ORDER-B','Test','GIALLA','Tosoh'),"
                        + " ('ORDER-R','Test','ROSA','Tosoh'),"
                        + " ('ORDER-G','Test','GRIGIA','Tosoh'),"
                        + " ('ORDER-S','Test','GRIGIA','Sinocera'),"
                        + " ('ORDER-N','Test','BIANCA','Tosoh'),"
                        + " ('ORDER-U','Test','BIANCA',NULL)",
                "INSERT INTO"
                    + " TON.POLVERI_REVISIONI(polvere_id,numero_versione,classe_ittria_y,stato,approvato_il)"
                    + " SELECT polvere_id,1,CASE codice WHEN 'ORDER-A' THEN 6 WHEN 'ORDER-S' THEN 6"
                    + " WHEN 'ORDER-C' THEN 4 WHEN 'ORDER-D' THEN 4 WHEN 'ORDER-N' THEN NULL ELSE 3"
                    + " END, 'APPROVATA',CURRENT_TIMESTAMP FROM TON.POLVERI WHERE codice LIKE"
                    + " 'ORDER-%'");
        var expected =
                List.of(
                        "ORDER-S", "ORDER-Z", "ORDER-C", "ORDER-D", "ORDER-A", "ORDER-N", "ORDER-B",
                        "ORDER-R", "ORDER-G", "ORDER-U");
        assertEquals(
                expected, service.powders("ORDER-").join().stream().map(PowderRef::code).toList());
        var page =
                db.withConnection(
                        c ->
                                new com.orodent.ecos.ton.features.compositions.repository
                                                .CompositionRepository(c)
                                        .choices("ORDER-", 2, 3));
        assertEquals(10, page.total());
        assertEquals(expected.subList(2, 5), page.rows().stream().map(PowderRef::code).toList());
    }

    @Test
    void powderLookupsAreBoundedWhileSelectedHistoricalRevisionsRemainReadable() {
        Revision first = service.create(recipe(1), true).join().revision();
        db.withTransaction(
                c -> {
                    for (int i = 4; i <= 58; i++) {
                        long id;
                        try (var q =
                                c.prepareStatement(
                                        "INSERT INTO"
                                            + " TON.POLVERI_REVISIONI(polvere_id,numero_versione,stato,approvato_il)"
                                            + " VALUES (1,?,'APPROVATA',CURRENT_TIMESTAMP)",
                                        Statement.RETURN_GENERATED_KEYS)) {
                            q.setInt(1, i);
                            q.executeUpdate();
                            try (var r = q.getGeneratedKeys()) {
                                r.next();
                                id = r.getLong(1);
                            }
                        }
                        try (var q =
                                c.prepareStatement(
                                        "INSERT INTO TON.POLVERE_OSSIDI VALUES (?,'Y2O3',5.2)")) {
                            q.setLong(1, id);
                            q.executeUpdate();
                        }
                    }
                    return null;
                });
        var choices = service.powders("BI-3").join();
        assertEquals(1, choices.size());
        assertEquals(58, choices.getFirst().number());
        db.withTransaction(
                c -> {
                    try (var q =
                            c.prepareStatement(
                                    "INSERT INTO TON.POLVERI(codice,nome,colore) VALUES (?,"
                                            + " 'Bianca', 'BIANCA')")) {
                        for (int i = 1; i <= 55; i++) {
                            q.setString(1, "PAGE-" + i);
                            q.addBatch();
                        }
                        q.executeBatch();
                    }
                    try (var q = c.createStatement()) {
                        for (int version = 1; version <= 2; version++)
                            q.executeUpdate(
                                    "INSERT INTO"
                                        + " TON.POLVERI_REVISIONI(polvere_id,numero_versione,stato,approvato_il)"
                                        + " SELECT polvere_id,"
                                            + version
                                            + ",'APPROVATA',CURRENT_TIMESTAMP FROM TON.POLVERI"
                                            + " WHERE codice LIKE 'PAGE-%'");
                    }
                    return null;
                });
        var recent = service.powderPage("", 0).join();
        var next = service.powderPage("", 50).join();
        assertEquals(58, recent.total());
        assertEquals(58, service.allPowders().join().size());
        assertEquals(50, recent.rows().size());
        assertEquals(8, next.rows().size());
        var all = new HashSet<Long>();
        for (var page : List.of(recent, next))
            for (var powder : page.rows()) assertTrue(all.add(powder.powderId()));
        Detail historical = service.load(first.id()).join();
        assertTrue(historical.powders().containsKey(1L));
        assertEquals(first.data(), historical.revision().data());
    }

    @Test
    void calculatedPercentagesRoundTripWithoutPersistingEditingParameters() {
        var input =
                new Chroma(
                        n("1000"),
                        List.of(
                                new ChromaPart(2, ChromaGroup.BIANCA, n("50")),
                                new ChromaPart(3, ChromaGroup.CROMATICA, n("60")),
                                new ChromaPart(4, ChromaGroup.CROMATICA, n("40"))));
        var layer = new Layer(1, "Tinta", CompositionChroma.calculate(input).ingredients());
        var draft = new Draft(1, "", List.of(layer));
        var created = service.create(draft, true).join();
        assertEquals(
                layer,
                service.load(created.revision().id()).join().revision().data().layers().getFirst());
        var copy = service.copy(created.revision()).join();
        assertEquals(draft, copy.revision().data());
    }

    @Test
    void copiesTheDefaultProductSnapshotAndAllLayersWithoutChangingTheDestinationIdentity() {
        var source =
                service.create(
                                new Draft(
                                        1,
                                        "Note origine",
                                        List.of(
                                                recipe(1).layers().getFirst(),
                                                new Layer(
                                                        2,
                                                        "Base",
                                                        List.of(new Ingredient(3, n("100")))))),
                                true)
                        .join();
        seedUsage(source.revision().id());
        execute(
                "UPDATE TON.COMPOSIZIONI SET numero_revisione=2 WHERE composizione_id="
                        + source.revision().id(),
                "UPDATE TON.CONFIGURAZIONI_PRODOTTO SET"
                    + " numero_versione=3,numero_revisione=5,stato='APPROVATA',approvato_il=CURRENT_TIMESTAMP"
                    + " WHERE configurazione_id=1",
                "UPDATE TON.PRODOTTI SET configurazione_predefinita_id=1 WHERE prodotto_id=1");
        var latestDraft =
                service.copy(service.load(source.revision().id()).join().revision()).join();
        var target = service.create(recipe(2), false).join();
        var choices = service.copySources(2).join();
        assertEquals(1, choices.size());
        var chosen = choices.getFirst();
        assertEquals(3, chosen.productVersion());
        assertEquals(5, chosen.productRevision());
        assertEquals(1, chosen.compositionVersion());
        assertEquals(2, chosen.compositionRevision());
        assertNotEquals(latestDraft.revision().id(), chosen.compositionId());
        var copied = service.recipeFromProduct(chosen).join();
        assertEquals(2, copied.revision().data().layers().size());
        assertEquals(source.revision().data(), copied.revision().data());
        assertEquals(recipe(2), service.load(target.revision().id()).join().revision().data());
        var saved =
                service.save(
                                target.revision(),
                                new Draft(
                                        2,
                                        copied.revision().data().notes(),
                                        copied.revision().data().layers()),
                                false)
                        .join();
        assertEquals(2, saved.product().id());
        assertEquals(source.revision().data().layers(), saved.revision().data().layers());
        assertEquals(copied.revision(), service.recipeFromProduct(chosen).join().revision());
    }

    @Test
    void copySourcesRequireAnActiveDefaultAndRejectAChangedSelection() {
        var source = service.create(recipe(1), true).join();
        assertTrue(service.copySources(2).join().isEmpty());
        seedUsage(source.revision().id());
        execute(
                "UPDATE TON.CONFIGURAZIONI_PRODOTTO SET"
                    + " stato='APPROVATA',approvato_il=CURRENT_TIMESTAMP WHERE configurazione_id=1",
                "UPDATE TON.PRODOTTI SET configurazione_predefinita_id=1 WHERE prodotto_id=1");
        var choice = service.copySources(2).join().getFirst();
        assertTrue(service.copySources(1).join().isEmpty());
        execute("UPDATE TON.PRODOTTI SET configurazione_predefinita_id=NULL WHERE prodotto_id=1");
        assertThrows(CompletionException.class, () -> service.recipeFromProduct(choice).join());
        execute(
                "UPDATE TON.PRODOTTI SET configurazione_predefinita_id=1 WHERE prodotto_id=1",
                "UPDATE TON.LINEE SET attivo=FALSE WHERE linea_id=1");
        assertTrue(service.copySources(2).join().isEmpty());
    }

    private Draft recipe(long product) {
        return new Draft(
                product,
                "Nota",
                List.of(
                        new Layer(
                                1,
                                "Superiore",
                                List.of(new Ingredient(1, n("75")), new Ingredient(3, n("25"))))));
    }

    private static BigDecimal n(String value) {
        return new BigDecimal(value);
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

    private void seedModel(String code, int count) {
        execute(
                "INSERT INTO"
                    + " TON.MODELLI_DISCO(codice,numero_versione,diametro_pressatura_mm,pressione_kg_cm2,grammi_per_mm,sovramateriale_superiore_mm,sovramateriale_inferiore_mm,stato,approvato_il)"
                    + " VALUES ('"
                        + code
                        + "',1,98,1000,20,1,1,'APPROVATA',CURRENT_TIMESTAMP)");
        db.withTransaction(
                c -> {
                    long id;
                    try (var q =
                            c.prepareStatement(
                                    "SELECT modello_id FROM TON.MODELLI_DISCO WHERE codice=?")) {
                        q.setString(1, code);
                        try (var r = q.executeQuery()) {
                            r.next();
                            id = r.getLong(1);
                        }
                    }
                    try (var q =
                            c.prepareStatement("INSERT INTO TON.MODELLO_STRATI VALUES (?,?,?)")) {
                        for (int i = 1; i <= count; i++) {
                            q.setLong(1, id);
                            q.setInt(2, i);
                            q.setBigDecimal(3, n(count == 1 ? "100" : "50"));
                            q.executeUpdate();
                        }
                    }
                    return null;
                });
    }

    private void seedUsage(long comp) {
        seedModel("MODEL", 1);
        execute(
                "INSERT INTO TON.ARTICOLI(codice,prodotto_id,diametro_mm,altezza_mm) VALUES"
                        + " ('ARTICLE',1,98,16)",
                "INSERT INTO"
                    + " TON.CONFIGURAZIONI_PRODOTTO(prodotto_id,numero_versione,composizione_id,modello_id,versione_calcolo)"
                    + " VALUES (1,1,"
                        + comp
                        + ",1,'test')");
    }

    private static void await(CountDownLatch l) {
        try {
            l.await();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(e);
        }
    }
}
