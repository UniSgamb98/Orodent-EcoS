package com.orodent.ecos.ton.features.traceability.view;

import static com.orodent.ecos.ton.features.traceability.model.LotFacts.*;

import com.google.gson.*;
import com.orodent.ecos.database.DiscTraceability.Lookup;
import com.orodent.ecos.database.TraceabilityBrowser.Scope;
import com.orodent.ecos.ton.features.technical.view.TechnicalUi;
import com.orodent.ecos.ton.features.traceability.model.LotFacts;

import javafx.application.Platform;
import javafx.geometry.*;
import javafx.scene.Node;
import javafx.scene.control.*;
import javafx.scene.layout.*;

import java.util.*;
import java.util.function.Supplier;

/** A single scrolling sheet of human-readable, immutable lot facts. */
public final class LotFactsView extends ScrollPane {
    private final VBox sheet = box();
    private final Map<String, TitledPane> sections = new HashMap<>();
    private LotFacts facts;
    private Scope scope;
    private Lookup lookup;

    public LotFactsView() {
        setId("ton-trace-common");
        getStyleClass().add("trace-lot-scroll");
        setFitToWidth(true);
        setMinSize(0, 0);
        sheet.getStyleClass().add("trace-lot-sheet");
        setContent(sheet);
        clear();
    }

    public void clear() {
        facts = null;
        scope = null;
        lookup = null;
        sections.clear();
        setVvalue(0);
        sheet.getChildren()
                .setAll(
                        label(
                                "Seleziona un articolo e un lotto per consultarne i dati.",
                                "muted-label"));
    }

    public void show(Scope scope, Lookup lookup) {
        clear();
        this.scope = scope;
        this.lookup = lookup;
        facts = new LotFacts(lookup);
        sheet.getChildren().clear();
        var selected = box();
        if (!lookup.homogeneous() || facts.profiles().size() > 1) {
            var warning =
                    label(
                            "Questo lotto contiene configurazioni storiche differenti. Seleziona"
                                    + " quella da consultare; i dati delle varianti rimangono"
                                    + " separati.",
                            "trace-lot-warning");
            warning.setId("ton-trace-lot-variants-warning");
            var picker = new ComboBox<String>();
            picker.setId("ton-trace-lot-variant");
            picker.setPromptText("Seleziona una configurazione storica…");
            picker.setMaxWidth(Double.MAX_VALUE);
            for (int i = 0; i < facts.profiles().size(); i++) {
                var profile = facts.profiles().get(i);
                picker.getItems()
                        .add(
                                "Configurazione "
                                        + (i + 1)
                                        + " · "
                                        + display(child(profile, "identita"), "data_produzione")
                                        + " · "
                                        + version(component(profile, "prodotto")));
            }
            picker.getSelectionModel()
                    .selectedIndexProperty()
                    .addListener(
                            (o, b, a) -> {
                                if (a.intValue() >= 0)
                                    profile(selected, facts.profiles().get(a.intValue()));
                            });
            sheet.getChildren().addAll(warning, picker);
        } else if (!facts.profiles().isEmpty()) profile(selected, facts.profiles().getFirst());
        sheet.getChildren().add(selected);
        sheet.getChildren().add(section("productions", "Produzioni", () -> productions()));
        sheet.getChildren().add(section("documents", "Etichette e documenti", () -> documents()));
        sheet.getChildren()
                .add(
                        section(
                                "technical",
                                "Dettagli tecnici",
                                () -> {
                                    var text =
                                            readOnly(
                                                    new GsonBuilder()
                                                            .setPrettyPrinting()
                                                            .create()
                                                            .toJson(facts.saved()));
                                    text.setId("ton-trace-lot-raw");
                                    text.setPrefRowCount(16);
                                    return new VBox(
                                            10,
                                            label(
                                                    "Registrazione storica completa, inclusi gli"
                                                        + " identificativi interni e i contenuti"
                                                        + " originali.",
                                                    "muted-label"),
                                            text);
                                }));
    }

    private void profile(VBox target, JsonObject profile) {
        for (String key :
                List.of("configuration", "identity", "composition", "model", "rules", "firing"))
            sections.remove(key);
        target.getChildren().clear();
        JsonObject identity = child(profile, "identita");
        var summary =
                new FlowPane(
                        10,
                        10,
                        metric(
                                "Produzione",
                                display(identity, "data_produzione"),
                                "ton-trace-lot-produced"),
                        metric(
                                "Scadenza",
                                display(identity, "data_scadenza"),
                                "ton-trace-lot-expiry"),
                        metric(
                                "Dischi nel lotto",
                                Integer.toString(lookup.count()),
                                "ton-trace-lot-count"));
        summary.setId("ton-trace-lot-summary");
        var identityPane =
                section(
                        "identity",
                        "Anagrafica articolo e prodotto",
                        () -> {
                            var content = box();
                            content.getChildren()
                                    .addAll(
                                            label("Articolo e lotto", "trace-section-title"),
                                            fields(identity));
                            for (String key : List.of("prodotto", "articolo")) {
                                var snapshot = component(profile, key);
                                content.getChildren()
                                        .addAll(
                                                label(
                                                        key.equals("prodotto")
                                                                ? "Prodotto utilizzato"
                                                                : "Articolo utilizzato",
                                                        "trace-section-title"),
                                                snapshotDetails(snapshot));
                            }
                            return content;
                        });
        var composition =
                section("composition", "Composizione e polveri", () -> composition(profile));
        var model = section("model", "Modello disco e stampi", () -> model(profile));
        var rules =
                section(
                        "rules",
                        "Regole di cubatura e marcatura",
                        () -> {
                            var content = box();
                            for (String key : List.of("calcolo", "marcatura")) {
                                var snapshot = component(profile, key);
                                content.getChildren()
                                        .addAll(
                                                label(
                                                        key.equals("calcolo")
                                                                ? "Regola di cubatura"
                                                                : "Modello di marcatura",
                                                        "trace-section-title"),
                                                snapshotDetails(snapshot));
                            }
                            content.getChildren()
                                    .add(
                                            label(
                                                    "Il testo effettivamente calcolato per ciascun"
                                                            + " disco è consultabile nella scheda"
                                                            + " Dischi.",
                                                    "muted-label"));
                            return content;
                        });
        var firing =
                section(
                        "firing",
                        "Cottura",
                        () -> {
                            var content = box();
                            var oven = new JsonObject();
                            for (String key :
                                    List.of(
                                            "forno_codice",
                                            "forno_nome",
                                            "forno_revisione",
                                            "temperatura_finale_c"))
                                if (identity.has(key)) oven.add(key, identity.get(key));
                            content.getChildren().add(fields(oven));
                            for (String key :
                                    List.of("programma_cottura", "programma_precedente")) {
                                var snapshot = component(profile, key);
                                if (snapshot.size() > 0)
                                    content.getChildren()
                                            .addAll(
                                                    label(
                                                            key.equals("programma_cottura")
                                                                    ? "Programma utilizzato"
                                                                    : "Programma precedente",
                                                            "trace-section-title"),
                                                    snapshotDetails(snapshot));
                            }
                            return content;
                        });
        var configuration =
                section(
                        "configuration",
                        "Configurazione utilizzata",
                        () -> {
                            var rows = new ArrayList<List<Node>>();
                            for (String[] item :
                                    List.of(
                                            new String[] {"prodotto", "Prodotto", "identity"},
                                            new String[] {"articolo", "Articolo", "identity"},
                                            new String[] {
                                                "composizione", "Composizione", "composition"
                                            },
                                            new String[] {
                                                "modello_disco", "Modello disco", "model"
                                            },
                                            new String[] {"calcolo", "Cubatura", "rules"},
                                            new String[] {"marcatura", "Marcatura", "rules"},
                                            new String[] {"etichetta", "Etichetta", "documents"},
                                            new String[] {
                                                "programma_cottura",
                                                "Programma di cottura",
                                                "firing"
                                            })) {
                                var snapshot = component(profile, item[0]);
                                String fallback =
                                        item[0].equals("composizione")
                                                ? name(
                                                        component(profile, "prodotto"),
                                                        text(identity, "prodotto_codice"))
                                                : item[0].equals("articolo")
                                                        ? scope.article()
                                                        : item[0].equals("prodotto")
                                                                ? text(identity, "prodotto_codice")
                                                                : "";
                                var open = new Button("Apri");
                                open.getStyleClass().add("trace-lot-open");
                                open.setAccessibleText("Apri " + item[1]);
                                open.setDisable(snapshot.size() == 0);
                                open.setOnAction(e -> open(item[2]));
                                rows.add(
                                        List.of(
                                                label(item[1], "trace-section-title"),
                                                label(
                                                        snapshot.size() == 0
                                                                ? MISSING
                                                                : name(snapshot, fallback),
                                                        ""),
                                                label(version(snapshot), "muted-label"),
                                                open));
                            }
                            var description =
                                    label(
                                            "Versioni e revisioni effettivamente utilizzate,"
                                                    + " conservate con il lotto.",
                                            "muted-label");
                            return new VBox(
                                    10,
                                    description,
                                    table(
                                            List.of(
                                                    "Elemento",
                                                    "Riferimento",
                                                    "Versione / revisione",
                                                    ""),
                                            rows,
                                            24,
                                            35,
                                            25,
                                            16));
                        });
        configuration.setExpanded(true);
        target.getChildren()
                .addAll(summary, configuration, composition, model, rules, firing, identityPane);
    }

    private Node composition(JsonObject profile) {
        var content = box();
        var composition = component(profile, "composizione");
        if (composition.size() == 0) return missing();
        content.getChildren().add(fields(record(composition)));
        var powders = child(child(profile, "caratteristiche"), "polveri");
        var ingredients = ordered(composition.get("COMPOSIZIONE_INGREDIENTI"), "NUMERO_STRATO");
        var layers = ordered(composition.get("COMPOSIZIONE_STRATI"), "NUMERO_STRATO");
        // Historical snapshots may contain ingredients even if the layer metadata was not saved.
        var layerNumbers = new TreeSet<Integer>();
        for (var row : layers) addLayer(layerNumbers, row);
        for (var row : ingredients) addLayer(layerNumbers, row);
        for (int number : layerNumbers) {
            var layer =
                    layers.stream()
                            .filter(r -> text(r, "NUMERO_STRATO").equals("" + number))
                            .findFirst()
                            .orElse(new JsonObject());
            content.getChildren()
                    .add(
                            label(
                                    "Strato "
                                            + number
                                            + (text(layer, "NOME").isBlank()
                                                    ? ""
                                                    : " · " + text(layer, "NOME")),
                                    "trace-section-title"));
            content.getChildren().add(fieldsWithout(layer, Set.of("NUMERO_STRATO", "NOME")));
            var rows = new ArrayList<List<Node>>();
            for (var ingredient : ingredients)
                if (text(ingredient, "NUMERO_STRATO").equals("" + number)) {
                    String id = text(ingredient, "POLVERE_REVISIONE_ID");
                    rows.add(
                            List.of(
                                    label(facts.powderName(id), ""),
                                    label(version(child(powders, id)), "muted-label"),
                                    label(display(ingredient, "PERCENTUALE_MASSA"), "")));
                }
            content.getChildren()
                    .add(
                            table(
                                    List.of("Polvere", "Versione", "Percentuale in massa"),
                                    rows,
                                    47,
                                    20,
                                    33));
        }
        content.getChildren().add(label("Schede delle polveri utilizzate", "trace-section-title"));
        if (powders.size() == 0) content.getChildren().add(missing());
        for (var entry : powders.entrySet()) {
            var snapshot = object(entry.getValue());
            content.getChildren()
                    .add(
                            lazy(
                                    facts.powderName(entry.getKey()) + " · " + version(snapshot),
                                    () -> snapshotDetails(snapshot)));
        }
        return content;
    }

    private static void addLayer(Set<Integer> numbers, JsonObject row) {
        try {
            numbers.add(Integer.parseInt(text(row, "NUMERO_STRATO")));
        } catch (NumberFormatException ignored) {
        }
    }

    private Node model(JsonObject profile) {
        var content = box();
        var model = component(profile, "modello_disco");
        if (model.size() == 0) return missing();
        content.getChildren().add(fields(record(model)));
        var moulds = child(child(profile, "caratteristiche"), "diametri_stampi");
        for (String key :
                List.of(
                        "MODELLO_STRATI",
                        "MODELLO_SOVRAMATERIALI",
                        "MODELLO_DIAMETRI",
                        "MODELLO_DIAM_STAMPI",
                        "MODELLO_STAMPO_RIF",
                        "MODELLO_STAMPI_AMMESSI")) {
            var records = objects(model.get(key));
            if (records.isEmpty()) continue;
            var rows = new JsonArray();
            records.stream()
                    .sorted(
                            Comparator.comparing(
                                    r ->
                                            numeric(
                                                    r,
                                                    key.equals("MODELLO_STRATI")
                                                            ? "NUMERO_STRATO"
                                                            : "DIAMETRO_ARTICOLO_MM")))
                    .forEach(
                            row -> {
                                var copy = row.deepCopy();
                                String id = text(row, "STAMPO_VERSIONE_ID");
                                if (!id.isBlank())
                                    copy.addProperty(
                                            "Versione diametro stampo", version(child(moulds, id)));
                                rows.add(copy);
                            });
            content.getChildren()
                    .addAll(label(collectionTitle(key), "trace-section-title"), rows(rows));
        }
        if (moulds.size() > 0)
            content.getChildren()
                    .add(
                            lazy(
                                    "Schede dei diametri degli stampi",
                                    () -> {
                                        var details = box();
                                        for (var entry : moulds.entrySet())
                                            details.getChildren()
                                                    .add(snapshotDetails(object(entry.getValue())));
                                        return details;
                                    }));
        return content;
    }

    private static java.math.BigDecimal numeric(JsonObject row, String key) {
        try {
            return new java.math.BigDecimal(text(row, key));
        } catch (NumberFormatException e) {
            return java.math.BigDecimal.ZERO;
        }
    }

    private Node productions() {
        var content = box();
        var plans = objects(facts.saved().get("produzioni"));
        if (plans.isEmpty()) return missing();
        content.getChildren()
                .add(
                        label(
                                "Piani associati all’articolo e al lotto. Quantità e pesi restano"
                                    + " quelli registrati nel piano. Le quantità dei piani possono"
                                    + " comprendere altri articoli o dischi assegnati ad altri"
                                    + " lotti.",
                                "muted-label"));
        var rows = new ArrayList<List<Node>>();
        for (var entry : plans) {
            var plan = child(entry, "piano_conservato");
            rows.add(
                    List.of(
                            label(first(text(entry, "riferimento")), ""),
                            label(display(plan, "date"), ""),
                            label(planArticleQuantity(plan), ""),
                            label(display(plan, "count"), "")));
        }
        content.getChildren()
                .add(
                        table(
                                List.of(
                                        "Produzione",
                                        "Data",
                                        "Articolo nel piano",
                                        "Dischi nel piano"),
                                rows,
                                27,
                                25,
                                24,
                                24));
        for (var entry : plans)
            content.getChildren()
                    .add(lazy(first(text(entry, "riferimento")), () -> production(entry)));
        return content;
    }

    private String planArticleQuantity(JsonObject plan) {
        var formats = objects(plan.get("formats"));
        var matches =
                formats.stream()
                        .filter(f -> scope.article().equals(text(child(f, "article"), "code")))
                        .toList();
        if (matches.isEmpty()) return MISSING;
        int total = 0;
        for (var format : matches) {
            try {
                total += Integer.parseInt(text(format, "quantity"));
            } catch (NumberFormatException e) {
                return MISSING;
            }
        }
        return Integer.toString(total);
    }

    private Node production(JsonObject entry) {
        var plan = child(entry, "piano_conservato");
        var content = box();
        if (plan.isEmpty()) return fields(entry);
        content.getChildren()
                .addAll(
                        fields(plan),
                        label("Prodotto nel piano", "trace-section-title"),
                        fields(child(plan, "product")));
        for (var format : objects(plan.get("formats"))) {
            var article = child(format, "article");
            content.getChildren()
                    .add(
                            lazy(
                                    "Articolo "
                                            + first(text(article, "code"))
                                            + " · "
                                            + display(format, "quantity")
                                            + " dischi",
                                    () -> {
                                        var details = box();
                                        details.getChildren().add(fields(article));
                                        for (var dose : ordered(article.get("doses"), "number")) {
                                            details.getChildren()
                                                    .addAll(
                                                            label(
                                                                    "Strato "
                                                                            + first(
                                                                                    text(
                                                                                            dose,
                                                                                            "number")),
                                                                    "trace-section-title"),
                                                            fields(dose),
                                                            rows(dose.get("powders")));
                                        }
                                        return details;
                                    }));
        }
        for (var mixture : ordered(plan.get("mixtures"), "number"))
            content.getChildren()
                    .add(
                            lazy(
                                    "Miscela " + first(text(mixture, "number")),
                                    () ->
                                            new VBox(
                                                    10,
                                                    fields(mixture),
                                                    rows(mixture.get("powders")))));
        var template = child(plan, "template");
        if (!template.isEmpty())
            content.getChildren()
                    .addAll(
                            label("Modello documento utilizzato", "trace-section-title"),
                            fields(template),
                            documentPage(text(template, "content")));
        return content;
    }

    private Node documents() {
        var content = box();
        if (facts.profiles().size() > 1)
            content.getChildren()
                    .add(
                            label(
                                    "Modelli conservati per ciascuna configurazione storica.",
                                    "muted-label"));
        for (int i = 0; i < facts.profiles().size(); i++) {
            var template = component(facts.profiles().get(i), "etichetta");
            if (template.size() > 0) {
                content.getChildren()
                        .addAll(
                                label(
                                        (facts.profiles().size() > 1
                                                        ? "Configurazione " + (i + 1) + " · "
                                                        : "")
                                                + name(template, "")
                                                + " · "
                                                + version(template),
                                        "trace-section-title"),
                                snapshotDetails(template));
                content.getChildren()
                        .add(documentPage(text(record(template), "CONTENUTO_MODELLO")));
            }
        }
        var emitted = objects(facts.saved().get("etichette_emesse"));
        content.getChildren().add(label("Etichette emesse", "trace-section-title"));
        if (emitted.isEmpty())
            content.getChildren().add(label("Nessuna etichetta emessa registrata.", "muted-label"));
        for (var entry : emitted)
            content.getChildren()
                    .add(
                            lazy(
                                    "Etichetta · " + display(entry, "emessa_il"),
                                    () ->
                                            new VBox(
                                                    10,
                                                    fields(entry),
                                                    fields(child(entry, "dati_conservati")))));
        return content;
    }

    private static Node documentPage(String raw) {
        if (raw.isBlank()) return label("Contenuto del modello non registrato.", "muted-label");
        try {
            var data = object(JsonParser.parseString(raw));
            return new VBox(
                    10,
                    label("Impostazioni del documento conservato", "trace-section-title"),
                    fields(child(data, "page")));
        } catch (JsonParseException e) {
            return label(
                    "Il contenuto originale è disponibile nei dettagli tecnici.", "muted-label");
        }
    }

    private static Node snapshotDetails(JsonObject snapshot) {
        if (snapshot.size() == 0) return missing();
        var content = box();
        var meta = child(snapshot, "anagrafica");
        if (meta.size() > 0) content.getChildren().add(fields(meta));
        content.getChildren().add(fields(record(snapshot)));
        for (var entry : snapshot.entrySet())
            if (entry.getValue().isJsonArray() && entry.getValue().getAsJsonArray().size() > 0)
                content.getChildren()
                        .addAll(
                                label(collectionTitle(entry.getKey()), "trace-section-title"),
                                rows(entry.getValue()));
        return content;
    }

    private static Node fields(JsonObject object) {
        return fieldsWithout(object, Set.of());
    }

    private static Node fieldsWithout(JsonObject object, Set<String> excluded) {
        var grid = new GridPane();
        grid.setHgap(16);
        grid.setVgap(8);
        grid.setMaxWidth(Double.MAX_VALUE);
        var names = new ColumnConstraints();
        names.setPercentWidth(42);
        var values = new ColumnConstraints();
        values.setPercentWidth(58);
        grid.getColumnConstraints().addAll(names, values);
        int index = 0;
        for (var entry : object.entrySet()) {
            String key = entry.getKey();
            var value = entry.getValue();
            if (excluded.contains(key)
                    || internal(key)
                    || Set.of(
                                    "NUMERO_VERSIONE",
                                    "NUMERO_REVISIONE",
                                    "CREATO_IL",
                                    "APPROVATO_IL",
                                    "STATO")
                            .contains(key)
                    || Set.of("NOTE", "notes", "DESCRIZIONE", "description", "reason").contains(key)
                            && text(object, key).isBlank()
                    || (!value.isJsonNull() && !value.isJsonPrimitive())) continue;
            grid.add(label(title(key), "muted-label"), 0, index);
            Node shown =
                    key.equals("FORMULE") || key.equals("TESTO")
                            ? readOnly(display(key, value))
                            : label(display(key, value), "trace-lot-value");
            grid.add(shown, 1, index++);
        }
        return index == 0 ? object.isEmpty() ? missing() : new VBox() : grid;
    }

    private static Node rows(JsonElement value) {
        var records = objects(value);
        if (records.isEmpty()) return missing();
        if (records.getFirst().has("NUMERO_PASSO")) records = ordered(value, "NUMERO_PASSO");
        var columns = new LinkedHashSet<String>();
        for (var row : records)
            for (var entry : row.entrySet())
                if (!internal(entry.getKey())
                        && (entry.getValue().isJsonPrimitive() || entry.getValue().isJsonNull()))
                    columns.add(entry.getKey());
        if (columns.isEmpty()) return missing();
        if (columns.size() > 6) {
            var cards = box();
            for (var row : records) cards.getChildren().add(fields(row));
            return cards;
        }
        var rows = new ArrayList<List<Node>>();
        for (var row : records)
            rows.add(columns.stream().map(k -> (Node) label(display(row, k), "")).toList());
        return table(columns.stream().map(LotFacts::title).toList(), rows);
    }

    private static GridPane table(List<String> headers, List<List<Node>> rows, double... weights) {
        var grid = new GridPane();
        grid.setMaxWidth(Double.MAX_VALUE);
        grid.setMinWidth(0);
        grid.getStyleClass().add("trace-lot-table");
        for (int col = 0; col < headers.size(); col++) {
            var constraint = new ColumnConstraints();
            constraint.setPercentWidth(
                    weights.length > col ? weights[col] : 100.0 / headers.size());
            grid.getColumnConstraints().add(constraint);
            var heading = label(headers.get(col), "trace-lot-table-heading");
            heading.setMaxSize(Double.MAX_VALUE, Double.MAX_VALUE);
            grid.add(heading, col, 0);
        }
        for (int row = 0; row < rows.size(); row++)
            for (int col = 0; col < headers.size(); col++) {
                var cell = new StackPane(rows.get(row).get(col));
                cell.setAlignment(Pos.CENTER_LEFT);
                cell.setMinWidth(0);
                cell.getStyleClass().add("trace-lot-table-cell");
                grid.add(cell, col, row + 1);
            }
        return grid;
    }

    private TitledPane section(String key, String title, Supplier<Node> content) {
        var pane = lazy(title, content);
        pane.setId("ton-trace-lot-" + key);
        sections.put(key, pane);
        return pane;
    }

    private static TitledPane lazy(String title, Supplier<Node> build) {
        var pane = new TitledPane();
        pane.setText(title);
        pane.setAnimated(false);
        pane.setExpanded(false);
        pane.setMinWidth(0);
        pane.setMaxWidth(Double.MAX_VALUE);
        pane.getStyleClass().add("trace-lot-section");
        pane.expandedProperty()
                .addListener(
                        (o, b, a) -> {
                            if (a && pane.getContent() == null) pane.setContent(build.get());
                        });
        return pane;
    }

    private void open(String key) {
        var target = sections.get(key);
        if (target == null) return;
        target.setExpanded(true);
        Platform.runLater(
                () -> {
                    if (!sections.containsValue(target) || !target.isExpanded()) return;
                    sheet.applyCss();
                    sheet.layout();
                    double range = sheet.getHeight() - getViewportBounds().getHeight();
                    if (range > 0)
                        setVvalue(
                                Math.max(
                                        0,
                                        Math.min(
                                                1,
                                                (target.localToScene(0, 0).getY()
                                                                - sheet.localToScene(0, 0).getY())
                                                        / range)));
                });
    }

    private static VBox metric(String heading, String value, String id) {
        var text = label(value, "trace-lot-metric-value");
        text.setId(id);
        var card = new VBox(5, label(heading, "muted-label"), text);
        card.getStyleClass().add("trace-metric");
        return card;
    }

    private static TextArea readOnly(String text) {
        var area = new TextArea(text);
        area.setEditable(false);
        area.setWrapText(true);
        area.setPrefRowCount(4);
        area.setMinWidth(0);
        return area;
    }

    private static VBox box() {
        var box = new VBox(14);
        box.setMinWidth(0);
        box.setMinHeight(Region.USE_PREF_SIZE);
        return box;
    }

    private static Label label(String text, String style) {
        var label = TechnicalUi.label(text, style);
        label.setMaxWidth(Double.MAX_VALUE);
        return label;
    }

    private static Node missing() {
        return label(MISSING, "muted-label");
    }

    private static String collectionTitle(String key) {
        return switch (key) {
            case "POLVERE_OSSIDI" -> "Composizione degli ossidi";
            case "MODELLO_STRATI" -> "Altezza degli strati";
            case "MODELLO_SOVRAMATERIALI" -> "Sovramateriali per fascia di altezza";
            case "MODELLO_DIAMETRI" -> "Diametri articolo e stampi di riferimento";
            case "MODELLO_DIAM_STAMPI", "MODELLO_STAMPI_AMMESSI" -> "Stampi ammessi";
            case "MODELLO_STAMPO_RIF" -> "Stampo di riferimento";
            case "PROGRAMMA_PASSI" -> "Passi del programma di cottura";
            default -> title(key);
        };
    }
}
