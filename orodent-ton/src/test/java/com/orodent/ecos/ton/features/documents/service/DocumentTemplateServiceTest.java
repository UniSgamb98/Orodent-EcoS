package com.orodent.ecos.ton.features.documents.service;

import static com.orodent.ecos.ton.features.documents.model.DocumentTemplates.*;

import static org.junit.jupiter.api.Assertions.*;

import com.orodent.ecos.core.ConnectionProvider;
import com.orodent.ecos.database.DatabaseSchema;

import org.junit.jupiter.api.*;

import java.sql.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;

class DocumentTemplateServiceTest {
    private ConnectionProvider db;
    private ExecutorService workers;
    private DocumentTemplateService service;
    private String url, oldLog;
    private final AtomicInteger opened = new AtomicInteger(), background = new AtomicInteger();

    @BeforeEach
    void setup() throws Exception {
        oldLog = System.getProperty("derby.stream.error.file");
        System.setProperty("derby.stream.error.file", "target/document-templates-test.log");
        Class.forName("org.apache.derby.jdbc.EmbeddedDriver");
        url = "jdbc:derby:memory:documents_" + UUID.randomUUID().toString().replace("-", "");
        db =
                () -> {
                    try {
                        return DriverManager.getConnection(url + ";create=true", "APP", "pw");
                    } catch (SQLException e) {
                        throw new RuntimeException(e);
                    }
                };
        new DatabaseSchema(db).initialize();
        workers = Executors.newFixedThreadPool(2, r -> new Thread(r, "document-worker"));
        service =
                new DocumentTemplateService(
                        () -> {
                            opened.incrementAndGet();
                            if (Thread.currentThread().getName().equals("document-worker"))
                                background.incrementAndGet();
                            return db.openConnection();
                        },
                        workers);
    }

    @AfterEach
    void close() throws Exception {
        workers.shutdown();
        assertTrue(workers.awaitTermination(15, TimeUnit.SECONDS));
        try {
            DriverManager.getConnection(url + ";drop=true", "APP", "pw");
        } catch (SQLException e) {
            assertEquals("08006", e.getSQLState());
        }
        if (oldLog == null) System.clearProperty("derby.stream.error.file");
        else System.setProperty("derby.stream.error.file", oldLog);
    }

    static String model(String name, boolean complete) {
        String nodes =
                complete
                        ? String.join(
                                ",",
                                List.of("identity", "press", "weighing", "mixtures", "totals")
                                        .stream()
                                        .map(
                                                k ->
                                                        "{\"type\":\"tonBlock\",\"attrs\":{\"kind\":\""
                                                                + k
                                                                + "\"}}")
                                        .toList())
                        : "{\"type\":\"paragraph\"}";
        return "{\"schemaVersion\":2,\"title\":\""
                + name
                + "\",\"page\":{\"orientation\":\"landscape\",\"margin\":15},\"content\":{\"type\":\"doc\",\"content\":["
                + nodes
                + "]}}";
    }

    @Test
    void dateMasksAreValidatedAndPreservedAcrossApprovedVersions() {
        String label =
                """
{"schemaVersion":8,"purpose":"ETICHETTA","title":"Date etichetta","page":{"format":"custom","width":100,"height":65,"orientation":"portrait","margin":3},"content":{"type":"doc","content":[{"type":"paragraph","content":[{"type":"labelField","attrs":{"key":"productionDate","dateFormat":"yymm00"}},{"type":"labelField","attrs":{"key":"expiryDate","dateFormat":"mm/yy"}}]}]}}
""";
        var first = service.create(new Draft("DATE", label), true).join();
        assertEquals(label, service.load(first.template().id()).join().content());
        var next = service.newVersion(first.template()).join();
        assertEquals(label, next.content());
        service.save(next.template(), new Draft("DATE", label.replace("yymm00", "ddmmyyyy")), true)
                .join();
        assertEquals(label, service.load(first.template().id()).join().content());
        for (String invalid :
                List.of("d/m/yyyy", "yyyyy", "mm/yy HH:mm", "x".repeat(65), "<script>"))
            assertThrows(
                    IllegalArgumentException.class,
                    () -> new Draft("BAD", label.replace("yymm00", invalid)));
        assertThrows(
                IllegalArgumentException.class,
                () ->
                        new Draft(
                                "BAD",
                                label.replace("\"dateFormat\":\"yymm00\"", "\"dateFormat\":123")));
        assertThrows(
                IllegalArgumentException.class,
                () ->
                        new Draft(
                                "BAD",
                                label.replace("\"dateFormat\":\"yymm00\"", "\"dateFormat\":null")));
        assertThrows(
                IllegalArgumentException.class,
                () ->
                        new Draft(
                                "BAD",
                                label.replace("\"key\":\"productionDate\"", "\"key\":\"lot\"")));
        assertThrows(
                IllegalArgumentException.class,
                () ->
                        new Draft(
                                "BAD",
                                label.replace("\"schemaVersion\":8", "\"schemaVersion\":7")));
    }

    @Test
    void persistsCheckedGs1OccurrencesAndRejectsAmbiguousOrUnusableLinks() {
        String label =
                """
{"schemaVersion":9,"purpose":"ETICHETTA","title":"GS1 collegato","page":{"format":"custom","width":100,"height":65,"orientation":"portrait","margin":3},"content":{"type":"doc","content":[{"type":"paragraph","content":[{"type":"labelField","attrs":{"key":"gtin","gs1":true}},{"type":"labelField","attrs":{"key":"lot","gs1":true}},{"type":"labelField","attrs":{"key":"productionDate","dateFormat":"mm/yy"}},{"type":"labelField","attrs":{"key":"productionDate","dateFormat":"yymm00","gs1":true}}]},{"type":"gs1Matrix","attrs":{"gtin":"{{gtin}}","lot":"{{lot}}","productionDate":"","expiryDate":"","size":20,"useFields":true}}]}}
""";
        var saved = service.create(new Draft("GS1_LINK", label), true).join();
        assertEquals(label, service.load(saved.template().id()).join().content());
        assertEquals(label, service.newVersion(saved.template()).join().content());
        for (String invalid :
                List.of(
                        label.replace("yymm00", "mm/yy"),
                        label.replace("\"gs1\":true", "\"gs1\":\"true\""),
                        label.replace("\"key\":\"lot\"", "\"key\":\"gtin\""),
                        label.replace("\"key\":\"lot\"", "\"key\":\"article\""),
                        label.replace("\"schemaVersion\":9", "\"schemaVersion\":8"),
                        label.replace("\"useFields\":true", "\"useFields\":null")))
            assertThrows(IllegalArgumentException.class, () -> new Draft("BAD", invalid));
        String missing =
                label.replace("\"key\":\"gtin\",\"gs1\":true", "\"key\":\"gtin\",\"gs1\":false");
        var draft = new Draft("MISSING", missing);
        assertThrows(IllegalArgumentException.class, draft::requireApprovable);
        assertEquals(label, service.load(saved.template().id()).join().content());
    }

    @Test
    void ceNumberPersistsWithItsImageAndRequiresFourDigits() {
        String label =
                """
{"schemaVersion":10,"purpose":"ETICHETTA","title":"CE numerato","page":{"format":"custom","width":100,"height":65,"orientation":"portrait","margin":3},"content":{"type":"doc","content":[{"type":"image","attrs":{"src":"data:image/png;base64,AAAA","width":"100%","symbolKey":"ce","ceNumber":"0051"}}]}}
""";
        var saved = service.create(new Draft("CE", label), true).join();
        assertEquals(label, service.load(saved.template().id()).join().content());
        assertEquals(label, service.newVersion(saved.template()).join().content());
        for (String invalid :
                List.of(
                        label.replace("0051", "051"),
                        label.replace("0051", "00051"),
                        label.replace("0051", "abcd"),
                        label.replace("\"ceNumber\":\"0051\"", "\"ceNumber\":51"),
                        label.replace("\"symbolKey\":\"ce\"", "\"symbolKey\":\"md\""),
                        label.replace("\"schemaVersion\":10", "\"schemaVersion\":9")))
            assertThrows(IllegalArgumentException.class, () -> new Draft("BAD", invalid));
        assertEquals(label, service.load(saved.template().id()).join().content());
    }

    @Test
    void labelPaperRemainsFrozenAcrossVersions() {
        String label =
                """
{"schemaVersion":5,"purpose":"ETICHETTA","title":"Scatola","page":{"format":"custom","width":100,"height":65,"orientation":"portrait","margin":3},"content":{"type":"doc","content":[{"type":"paragraph","content":[{"type":"labelField","attrs":{"key":"article"}}]}]}}
""";
        var v1 = service.create(new Draft("SCATOLA", label), true).join();
        assertEquals("ETICHETTA", v1.template().type());
        var v2 = service.newVersion(v1.template()).join();
        service.save(
                        v2.template(),
                        new Draft("SCATOLA", label.replace("\"height\":65", "\"height\":70")),
                        true)
                .join();
        assertEquals(label, service.load(v1.template().id()).join().content());
        assertEquals(100, com.orodent.ecos.documents.DocumentPaper.from(label).width());
        assertThrows(
                IllegalArgumentException.class,
                () -> new Draft("BAD", label.replace("\"margin\":3", "\"margin\":40")));
        assertThrows(
                IllegalArgumentException.class,
                () ->
                        new Draft(
                                "BAD",
                                label.replace("labelField", "tonField")
                                        .replace("article", "production")));
    }

    @Test
    void persistsLayoutApprovesAndCopiesWithoutChangingHistory() {
        var draft = new Draft("pressatura", model("Scheda laboratorio", true));
        var saved = service.create(draft, false).join();
        assertEquals("PRESSATURA", saved.template().code());
        assertEquals(draft.content(), service.load(saved.template().id()).join().content());
        var approved = service.save(saved.template(), draft, true).join();
        assertEquals(State.APPROVATA, approved.template().state());
        assertThrows(
                IllegalArgumentException.class,
                () -> service.save(approved.template(), draft, false));
        assertThrows(IllegalArgumentException.class, () -> service.delete(approved.template()));
        var copy = service.newVersion(approved.template()).join();
        assertEquals(2, copy.template().number());
        assertEquals(State.BOZZA, copy.template().state());
        assertEquals(draft.content(), copy.content());
        var edited =
                service.save(
                                copy.template(),
                                new Draft("PRESSATURA", model("Scheda aggiornata", true)),
                                false)
                        .join();
        assertEquals("Scheda aggiornata", edited.template().name());
        assertEquals(draft.content(), service.load(approved.template().id()).join().content());
        assertEquals(
                List.of(2, 1),
                service.versions("PRESSATURA").join().stream().map(Template::number).toList());
        assertEquals(List.of(edited.template()), service.page("scheda", 0).join().rows());
        assertEquals(opened.get(), background.get());
    }

    @Test
    void staleWritesAndDeletesDoNotOverwriteOtherPoststations() {
        var draft = new Draft("FOGLIO", model("Primo", false));
        var saved = service.create(draft, false).join();
        var updated =
                service.save(
                                saved.template(),
                                new Draft("FOGLIO", model("Da altra postazione", false)),
                                false)
                        .join();
        assertThrows(
                CompletionException.class,
                () -> service.save(saved.template(), draft, false).join());
        assertThrows(CompletionException.class, () -> service.delete(saved.template()).join());
        assertEquals(updated, service.load(saved.template().id()).join());
        service.delete(updated.template()).join();
        assertTrue(service.page("", 0).join().rows().isEmpty());
    }

    @Test
    void onlyOneConcurrentDraftCanBeCreatedPerCode() {
        var approved =
                service.create(new Draft("PRESSATURA", model("Operativo", true)), true).join();
        var first = service.newVersion(approved.template());
        var second = service.newVersion(approved.template());
        int successes = 0;
        for (var f : List.of(first, second)) {
            try {
                f.join();
                successes++;
            } catch (CompletionException expected) {
                assertTrue(expected.getCause() instanceof IllegalArgumentException);
            }
        }
        assertEquals(1, successes);
        assertEquals(2, service.versions("PRESSATURA").join().size());
    }

    @Test
    void validatesLayoutsAndApprovesProductionTemplatesWithoutOperationalBlocks() {
        assertThrows(IllegalArgumentException.class, () -> new Draft("", model("Foglio", true)));
        for (String payload :
                List.of(
                        "<script>bad</script>",
                        "{}",
                        model("Foglio", true) + " garbage",
                        model("Foglio", true).replace("landscape", "invalid")))
            assertThrows(IllegalArgumentException.class, () -> new Draft("TEST", payload));
        assertThrows(
                IllegalArgumentException.class,
                () -> new Draft("TEST", " ".repeat(MAX_CONTENT + 1)));
        var incomplete = new Draft("PARZIALE", model("In lavorazione", false));
        var saved = service.create(incomplete, false).join();
        assertEquals(State.BOZZA, saved.template().state());
        var approved = service.save(saved.template(), incomplete, true).join();
        assertEquals(State.APPROVATA, approved.template().state());
        assertEquals(incomplete.content(), service.load(saved.template().id()).join().content());
        var createdApproved =
                service.create(new Draft("LIBERO", incomplete.content()), true).join();
        assertEquals(State.APPROVATA, createdApproved.template().state());
        assertEquals(
                incomplete.content(),
                service.load(createdApproved.template().id()).join().content());
    }

    @Test
    void storesVersionThreeNestedLayoutsAndRejectsInvalidColumnGeometry() {
        String nested =
                """
{"type":"tonColumns","attrs":{"widths":[60,40],"gap":4},"content":[
  {"type":"tonColumn","content":[{"type":"paragraph"}]},
  {"type":"tonColumn","content":[{"type":"tonColumns","attrs":{"widths":[30,70],"gap":2},"content":[
    {"type":"tonColumn","content":[{"type":"paragraph"}]},
    {"type":"tonColumn","content":[{"type":"paragraph"}]}]}]}]}
""";
        String original = model("Colonne annidate", true);
        var json = com.google.gson.JsonParser.parseString(original).getAsJsonObject();
        json.addProperty("schemaVersion", 3);
        json.getAsJsonObject("content")
                .getAsJsonArray("content")
                .add(com.google.gson.JsonParser.parseString(nested));
        String payload = json.toString();
        var saved = service.create(new Draft("LAYOUT", payload), true).join();
        assertEquals(payload, service.load(saved.template().id()).join().content());
        var copy = service.newVersion(saved.template()).join();
        assertEquals(payload, copy.content());
        for (String invalid :
                java.util.List.of(
                        payload.replace("[60,40]", "[60,60]"),
                        payload.replace("[60,40]", "[5,95]"),
                        payload.replace("[60,40]", "[100]"),
                        payload.replace("\"gap\":4", "\"gap\":13"),
                        payload.replace("\"schemaVersion\":3", "\"schemaVersion\":11")))
            assertThrows(IllegalArgumentException.class, () -> new Draft("BAD", invalid));
        assertEquals(payload, service.load(saved.template().id()).join().content());
    }

    @Test
    void retainsVersionFourBlockPropertiesWithoutChangingApprovedRevisions() {
        var legacy = service.create(new Draft("PROPERTIES", model("Originale", true)), true).join();
        var copy = service.newVersion(legacy.template()).join();
        var json = com.google.gson.JsonParser.parseString(copy.content()).getAsJsonObject();
        json.addProperty("schemaVersion", 4);
        var attrs =
                json.getAsJsonObject("content")
                        .getAsJsonArray("content")
                        .get(2)
                        .getAsJsonObject()
                        .getAsJsonObject("attrs");
        attrs.addProperty("fontSize", "3pt");
        attrs.addProperty("showPpm", true);
        attrs.addProperty("showTitle", false);
        attrs.addProperty("formatOrder", "heightDesc");
        attrs.addProperty("pageBreakBefore", true);
        attrs.addProperty("headerColor", "#abcdef");
        attrs.add("tableWidths", com.google.gson.JsonParser.parseString("[12,16,25,12,35]"));
        String payload = json.toString();
        var saved = service.save(copy.template(), new Draft("PROPERTIES", payload), true).join();
        assertEquals(payload, service.load(saved.template().id()).join().content());
        assertEquals(legacy.content(), service.load(legacy.template().id()).join().content());
        for (String invalid :
                List.of(
                        payload.replace("[12,16,25,12,35]", "[20,20]"),
                        payload.replace("[12,16,25,12,35]", "[12,16,25,12,45]"),
                        payload.replace("3pt", "2pt"),
                        payload.replace("heightDesc", "random"),
                        payload.replace("#abcdef", "red"),
                        payload.replace("\"showTitle\":false", "\"showTitle\":\"false\"")))
            assertThrows(IllegalArgumentException.class, () -> new Draft("INVALID", invalid));
    }

    @Test
    void duplicateCodeRollsBackAndSearchIsLiteralAndPaginated() {
        var draft = new Draft("PRESSATURA", model("Nome % prova", true));
        var saved = service.create(draft, false).join();
        assertThrows(CompletionException.class, () -> service.create(draft, false).join());
        assertEquals(List.of(saved.template()), service.page("%", 0).join().rows());
        assertTrue(service.page("_", 0).join().rows().isEmpty());
        assertTrue(service.page("", 50).join().rows().isEmpty());
        assertFalse(service.page("", 0).join().more());
        assertThrows(
                IllegalArgumentException.class,
                () ->
                        service.save(
                                saved.template(),
                                new Draft("ALTRO", model("Foglio", true)),
                                false));
    }
}
