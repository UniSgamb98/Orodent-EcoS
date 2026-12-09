package com.orodent.ecos.ton.features.traceability.view;

import com.google.gson.*;
import com.orodent.ecos.database.DiscTraceability.Lookup;
import com.orodent.ecos.database.TraceabilityBrowser.*;
import com.orodent.ecos.ton.features.technical.view.TechnicalUi;
import com.orodent.ecos.ton.features.traceability.model.TraceabilityCatalogue.*;
import com.orodent.ecos.ton.features.traceability.service.TraceabilityService.Detail;

import javafx.beans.property.ReadOnlyStringWrapper;
import javafx.geometry.*;
import javafx.scene.control.*;
import javafx.scene.layout.*;

import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.function.Function;

/** Read-only browsing: common frozen lot facts never imply a particular disc's marking. */
public final class TraceabilityView extends VBox {
    public final TextField
            article =
                    TechnicalUi.input("ton-trace-article", "Linea, prodotto, articolo o formato…"),
            lot = TechnicalUi.input("ton-trace-lot", "Cerca lotto…"),
            number = TechnicalUi.input("ton-trace-number", "Cerca numero disco · facoltativo…");
    public final Button reset = TechnicalUi.button("Azzera filtri", "ton-trace-reset", false),
            refresh = TechnicalUi.button("Aggiorna dati", "ton-trace-refresh", false);
    public final TreeView<Selection> products = new TreeView<>();
    public final ListView<Lot> lots = new ListView<>();
    public final TableView<Disc> discs = new TableView<>();
    private final Label status = TechnicalUi.label("Caricamento…", "muted-label"),
            title = TechnicalUi.label("Seleziona un articolo e un lotto", "trace-detail-title"),
            subtitle =
                    TechnicalUi.label(
                            "Puoi partire da una linea, da un prodotto oppure dal lotto.",
                            "muted-label"),
            lotContext = TechnicalUi.label("Tutti i lotti · dal più recente", "muted-label"),
            productContext = TechnicalUi.label("Tutte le linee", "muted-label"),
            discTitle =
                    TechnicalUi.label(
                            "Seleziona un disco per consultarne misure e marcatura.",
                            "trace-section-title"),
            discStatus = TechnicalUi.label("", "muted-label");
    private final TreeView<String> common = new TreeView<>();
    private final ListView<JsonObject> revisions = new ListView<>();
    private final TextArea marking = readOnly("ton-trace-marking"),
            revisionDetail = readOnly("ton-trace-revision-detail");
    private final FlowPane metrics = new FlowPane(8, 8);
    private final Tab discTab;
    private final TabPane tabs;
    private List<Disc> allDiscs = List.of();
    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("dd/MM/yyyy"),
            TIME = DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm:ss");
    private static final Set<String> HIDDEN =
            Set.of(
                    "content",
                    "CONTENUTO_MODELLO",
                    "CONTENUTO_HTML",
                    "ANAGRAFICA_JSON",
                    "VERSIONE_MODIFICA",
                    "ORIGINE",
                    "AGGIORNATO_IL",
                    "CONFIGURAZIONE_PREDEFINITA_ID",
                    "SPECIFICHE_DA_VERIFICARE");
    private static final Map<String, String> TITLES =
            Map.ofEntries(
                    Map.entry("identita", "Articolo e lotto"),
                    Map.entry("caratteristiche", "Configurazione utilizzata"),
                    Map.entry("varianti", "Configurazioni storiche differenti"),
                    Map.entry("record", "Dati"),
                    Map.entry("anagrafica", "Anagrafica"),
                    Map.entry("NUMERO_VERSIONE", "Versione"),
                    Map.entry("NUMERO_REVISIONE", "Revisione"),
                    Map.entry("COMPOSIZIONE_INGREDIENTI", "Ingredienti"),
                    Map.entry("COMPOSIZIONE_STRATI", "Strati della composizione"),
                    Map.entry("MODELLO_STRATI", "Strati del modello"),
                    Map.entry("MODELLO_DIAMETRI", "Diametri del modello"),
                    Map.entry("MODELLO_SOVRAMATERIALI", "Sovramateriali"),
                    Map.entry("PROGRAMMA_PASSI", "Passi di cottura"),
                    Map.entry("diametri_stampi", "Diametri degli stampi"),
                    Map.entry("programma_cottura", "Programma di cottura"),
                    Map.entry("modello_disco", "Modello disco"),
                    Map.entry("DATI", "Dati"),
                    Map.entry("CALCOLO_VERSIONE_ID", "Riferimento metodo di calcolo"),
                    Map.entry("MARCATURA_VERSIONE_ID", "Riferimento marcatura"));

    public TraceabilityView() {
        super(12);
        getStyleClass().addAll("ton-technical-detail", "traceability");
        setId("ton-trace-view");
        setMinSize(0, 0);
        for (String css : List.of("technical-editor.css", "traceability.css"))
            getStylesheets()
                    .add(
                            Objects.requireNonNull(
                                            TraceabilityView.class.getResource("/ton/css/" + css))
                                    .toExternalForm());
        var intro =
                TechnicalUi.label(
                        "Cerca per linea, prodotto o lotto, poi seleziona il disco se ti serve la"
                                + " marcatura esatta.",
                        "muted-label");
        intro.setWrapText(true);
        var spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);
        var toolbar = new HBox(10, intro, spacer, reset, refresh);
        toolbar.setAlignment(Pos.CENTER_LEFT);
        reset.setMinWidth(Region.USE_PREF_SIZE);
        refresh.setMinWidth(Region.USE_PREF_SIZE);
        status.setId("ton-trace-status");
        status.setWrapText(true);
        products.setId("ton-trace-products");
        products.setShowRoot(false);
        products.setCellFactory(
                ignored ->
                        new TreeCell<>() {
                            @Override
                            protected void updateItem(Selection item, boolean empty) {
                                super.updateItem(item, empty);
                                setText(null);
                                setGraphic(null);
                                if (!empty && item != null) {
                                    var name = new Label(item.title());
                                    name.getStyleClass()
                                            .add(
                                                    item.article() == null
                                                            ? "trace-section-title"
                                                            : "trace-article");
                                    var info = TechnicalUi.label(item.subtitle(), "muted-label");
                                    setGraphic(new VBox(3, name, info));
                                }
                            }
                        });
        lots.setId("ton-trace-lots");
        lots.setPlaceholder(new Label("Nessun lotto con questi filtri."));
        lots.setCellFactory(
                ignored ->
                        new ListCell<>() {
                            @Override
                            protected void updateItem(Lot item, boolean empty) {
                                super.updateItem(item, empty);
                                setText(null);
                                setGraphic(null);
                                if (!empty && item != null) {
                                    var code =
                                            TechnicalUi.label(
                                                    "Lotto " + item.code(), "trace-section-title");
                                    setGraphic(
                                            new VBox(
                                                    5,
                                                    code,
                                                    TechnicalUi.label(
                                                            item.producedOn() == null
                                                                    ? "Data non registrata"
                                                                    : DATE.format(
                                                                            item.producedOn()),
                                                            "muted-label"),
                                                    TechnicalUi.label(
                                                            item.count()
                                                                    + " dischi · "
                                                                    + item.articles()
                                                                    + (item.articles() == 1
                                                                            ? " articolo"
                                                                            : " articoli"),
                                                            "muted-label")));
                                }
                            }
                        });
        var left = panel("Linee, prodotti e articoli", article, productContext, products);
        var middle = panel("Lotti", lot, lotContext, lots);
        title.setWrapText(true);
        subtitle.setWrapText(true);
        title.setId("ton-trace-title");
        subtitle.setId("ton-trace-subtitle");
        common.setId("ton-trace-common");
        common.setShowRoot(false);
        discs.setId("ton-trace-discs");
        discs.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY_FLEX_LAST_COLUMN);
        discs.getColumns().add(column("Disco", Disc::label, 130));
        discs.getColumns().add(column("Stato", Disc::state, 115));
        discs.getColumns()
                .add(
                        column(
                                "Ultima misura",
                                d -> d.measuredAt() == null ? "—" : TIME.format(d.measuredAt()),
                                170));
        discs.setPlaceholder(new Label("Nessun disco con questo numero."));
        discs.setPrefHeight(180);
        discs.setMinHeight(110);
        discs.setMaxHeight(210);
        number.textProperty().addListener((o, b, a) -> filterDiscs());
        revisions.setId("ton-trace-measurements");
        revisions.setPrefWidth(200);
        revisions.setMinWidth(120);
        revisions.setCellFactory(
                ignored ->
                        new ListCell<>() {
                            @Override
                            protected void updateItem(JsonObject item, boolean empty) {
                                super.updateItem(item, empty);
                                setText(
                                        empty || item == null
                                                ? null
                                                : "Misure r"
                                                        + value(item, "NUMERO_REVISIONE")
                                                        + "\n"
                                                        + savedTime(value(item, "REGISTRATO_IL")));
                            }
                        });
        revisions
                .getSelectionModel()
                .selectedItemProperty()
                .addListener((o, b, a) -> showMeasurement(a));
        var history = new SplitPane(revisions, revisionDetail);
        history.setDividerPositions(.32);
        var latest =
                new VBox(
                        10,
                        metrics,
                        TechnicalUi.label("Marcatura salvata", "trace-section-title"),
                        marking);
        latest.setPadding(new Insets(12));
        VBox.setVgrow(marking, Priority.ALWAYS);
        marking.setMinHeight(120);
        marking.setPrefHeight(180);
        var latestScroll = new ScrollPane(latest);
        latestScroll.setFitToWidth(true);
        latestScroll.setFitToHeight(true);
        var discDetails =
                new TabPane(
                        new Tab("Ultime misure e marcatura", latestScroll),
                        new Tab("Storico misure", history));
        discDetails.setId("ton-trace-disc-tabs");
        discDetails.setTabClosingPolicy(TabPane.TabClosingPolicy.UNAVAILABLE);
        discDetails.setMinSize(0, 0);
        var discContent = new VBox(10, number, discs, discTitle, discStatus, discDetails);
        discContent.setPadding(new Insets(12));
        discContent.setMinSize(0, 0);
        discTitle.setWrapText(true);
        discStatus.setWrapText(true);
        VBox.setVgrow(discDetails, Priority.ALWAYS);
        discTab = new Tab("Dischi", discContent);
        discTab.setDisable(true);
        tabs = new TabPane(new Tab("Dati del lotto", common), discTab);
        tabs.setId("ton-trace-tabs");
        tabs.getStyleClass().add("ton-editor-tabs");
        tabs.setTabClosingPolicy(TabPane.TabClosingPolicy.UNAVAILABLE);
        var detail = new VBox(10, title, subtitle, tabs);
        detail.getStyleClass().add("trace-panel");
        detail.setMinWidth(340);
        VBox.setVgrow(tabs, Priority.ALWAYS);
        left.setMinWidth(210);
        middle.setMinWidth(185);
        var columns = new SplitPane(left, middle, detail);
        columns.setId("ton-trace-columns");
        columns.setDividerPositions(.27, .47);
        VBox.setVgrow(columns, Priority.ALWAYS);
        getChildren().addAll(toolbar, columns, status);
    }

    private static VBox panel(String heading, TextField search, Label context, Control list) {
        context.setWrapText(true);
        var box =
                new VBox(
                        12, TechnicalUi.label(heading, "trace-panel-title"), search, context, list);
        box.getStyleClass().add("trace-panel");
        box.setMinHeight(0);
        VBox.setVgrow(list, Priority.ALWAYS);
        return box;
    }

    private static TextArea readOnly(String id) {
        var area = new TextArea();
        area.setId(id);
        area.setEditable(false);
        area.setWrapText(true);
        area.setMinSize(0, 0);
        return area;
    }

    private static TableColumn<Disc, String> column(
            String title, Function<Disc, String> value, double width) {
        var column = new TableColumn<Disc, String>(title);
        column.setCellValueFactory(c -> new ReadOnlyStringWrapper(value.apply(c.getValue())));
        column.setPrefWidth(width);
        column.setMinWidth(75);
        column.setSortable(false);
        return column;
    }

    public void catalogue(
            List<Scope> candidates, Selection selected, String selectedLot, List<Lot> visibleLots) {
        Set<String> expanded = new HashSet<>();
        if (products.getRoot() != null)
            for (var line : products.getRoot().getChildren())
                for (var product : line.getChildren())
                    if (product.isExpanded())
                        expanded.add(
                                product.getValue().line() + "\n" + product.getValue().product());
        var root = new TreeItem<Selection>();
        Map<String, TreeItem<Selection>> lines = new LinkedHashMap<>(),
                families = new LinkedHashMap<>();
        Set<String> articles = new HashSet<>();
        candidates.stream()
                .filter(s -> selectedLot == null || selectedLot.equals(s.lot()))
                .sorted(
                        Comparator.comparing(Scope::lineName, String.CASE_INSENSITIVE_ORDER)
                                .thenComparing(Scope::productName, String.CASE_INSENSITIVE_ORDER)
                                .thenComparing(Scope::article))
                .forEach(
                        s -> {
                            var line =
                                    lines.computeIfAbsent(
                                            s.lineCode(),
                                            k -> {
                                                var item = new TreeItem<>(Selection.line(s));
                                                root.getChildren().add(item);
                                                return item;
                                            });
                            var family =
                                    families.computeIfAbsent(
                                            s.lineCode() + "\n" + s.productCode(),
                                            k -> {
                                                var item = new TreeItem<>(Selection.product(s));
                                                line.getChildren().add(item);
                                                return item;
                                            });
                            if (articles.add(
                                    s.lineCode() + "\n" + s.productCode() + "\n" + s.article()))
                                family.getChildren().add(new TreeItem<>(Selection.article(s)));
                        });
        products.setRoot(root);
        for (var line : root.getChildren()) {
            line.setExpanded(true);
            for (var product : line.getChildren()) {
                product.setExpanded(
                        !article.getText().isBlank()
                                || expanded.contains(
                                        product.getValue().line()
                                                + "\n"
                                                + product.getValue().product())
                                || (selected != null
                                        && Objects.equals(
                                                selected.line(), product.getValue().line())
                                        && Objects.equals(
                                                selected.product(), product.getValue().product())));
                for (var item : product.getChildren())
                    if (item.getValue().same(selected)) products.getSelectionModel().select(item);
                if (product.getValue().same(selected)) products.getSelectionModel().select(product);
            }
            if (line.getValue().same(selected)) products.getSelectionModel().select(line);
        }
        lots.getItems().setAll(visibleLots);
        for (var item : visibleLots)
            if (item.code().equals(selectedLot)) lots.getSelectionModel().select(item);
        productContext.setText(
                selectedLot == null ? "Tutte le linee" : "Articoli del lotto " + selectedLot);
        lotContext.setText(
                selected == null
                        ? "Tutti i lotti · dal più recente"
                        : selected.title() + " · dal più recente");
    }

    public void busy(boolean busy) {
        refresh.setDisable(busy);
    }

    public void message(String text) {
        status.setText(text);
    }

    public void clear() {
        common.setRoot(null);
        allDiscs = List.of();
        discs.getItems().clear();
        number.clear();
        clearDisc();
        title.setText("Seleziona un articolo e un lotto");
        subtitle.setText("Puoi partire da una linea, da un prodotto oppure dal lotto.");
        discTab.setDisable(true);
        tabs.getSelectionModel().selectFirst();
    }

    public void show(Scope scope, Detail detail) {
        clear();
        title.setText(scope.productName() + " · " + scope.format());
        subtitle.setText(
                scope.article()
                        + " · Lotto "
                        + scope.lot()
                        + " · "
                        + detail.facts().count()
                        + " dischi");
        var root = new TreeItem<String>("Dati del lotto");
        add(root, "", JsonParser.parseString(detail.facts().common()));
        root.setExpanded(true);
        common.setRoot(root);
        root.getChildren().forEach(i -> i.setExpanded(true));
        allDiscs = detail.discs();
        filterDiscs();
        discTab.setDisable(false);
        if (!detail.facts().homogeneous())
            message(
                    "Lotto storico con configurazioni differenti: consulta tutte le varianti"
                            + " conservate nei dati del lotto.");
    }

    private void filterDiscs() {
        Disc selected = discs.getSelectionModel().getSelectedItem();
        String query = number.getText().strip();
        List<Disc> filtered =
                allDiscs.stream()
                        .filter(
                                d ->
                                        query.isEmpty()
                                                || (d.number() != null
                                                        && query.equals(d.number().toString())))
                        .toList();
        discs.getItems().setAll(filtered);
        if (selected != null && filtered.contains(selected))
            discs.getSelectionModel().select(selected);
    }

    public void clearDisc() {
        revisions.getItems().clear();
        marking.clear();
        revisionDetail.clear();
        metrics.getChildren().clear();
        discTitle.setText("Seleziona un disco per consultarne misure e marcatura.");
        discStatus.setText("");
    }

    public void discMessage(String text) {
        discStatus.setText(text);
    }

    public void showDisc(Lookup result) {
        clearDisc();
        discTitle.setText(
                result.number() == null
                        ? "Disco storico · numero non registrato"
                        : "Disco " + result.number());
        var saved =
                result.measurements().stream()
                        .map(s -> JsonParser.parseString(s).getAsJsonObject())
                        .toList();
        revisions.getItems().setAll(saved);
        if (saved.isEmpty()) {
            discStatus.setText("Nessuna misura o marcatura registrata per questo disco.");
            return;
        }
        var latest = saved.getFirst();
        discStatus.setText(
                "Ultima misura · r"
                        + value(latest, "NUMERO_REVISIONE")
                        + " · "
                        + savedTime(value(latest, "REGISTRATO_IL"))
                        + (value(latest, "ERRORE").isBlank()
                                ? ""
                                : " · " + value(latest, "ERRORE")));
        String raw = value(latest, "INGRESSI");
        JsonObject inputs =
                raw.isBlank() ? new JsonObject() : JsonParser.parseString(raw).getAsJsonObject();
        for (var field :
                List.of(
                        new String[] {"D", "Diametro medio", "mm"},
                        new String[] {"Dmax", "Diametro massimo", "mm"},
                        new String[] {"Hmedia", "Altezza media", "mm"},
                        new String[] {"P", "Peso", "g"})) {
            String v = value(inputs, field[0]);
            var card =
                    new VBox(
                            4,
                            TechnicalUi.label(field[1], "muted-label"),
                            TechnicalUi.label(
                                    v.isEmpty() ? "—" : v.replace('.', ',') + " " + field[2],
                                    "trace-section-title"));
            card.getStyleClass().add("trace-metric");
            metrics.getChildren().add(card);
        }
        marking.setText(
                value(latest, "MARCATURA").isBlank()
                        ? "Marcatura non disponibile per l'ultima revisione."
                        : value(latest, "MARCATURA"));
        revisions.getSelectionModel().selectFirst();
    }

    private static String savedTime(String raw) {
        if (raw.isBlank()) return "Data non registrata";
        try {
            return TIME.format(java.sql.Timestamp.valueOf(raw).toLocalDateTime());
        } catch (IllegalArgumentException invalid) {
            return raw;
        }
    }

    private static void add(TreeItem<String> parent, String key, JsonElement value) {
        if (HIDDEN.contains(key)) return;
        String name = TITLES.getOrDefault(key, key.replace('_', ' ').toLowerCase(Locale.ITALIAN));
        if (value.isJsonObject()) {
            TreeItem<String> child = key.isEmpty() ? parent : new TreeItem<>(name);
            if (child != parent) parent.getChildren().add(child);
            for (var entry : value.getAsJsonObject().entrySet())
                add(child, entry.getKey(), entry.getValue());
        } else if (value.isJsonArray()) {
            var child = new TreeItem<String>(name);
            parent.getChildren().add(child);
            int n = 0;
            for (var item : value.getAsJsonArray()) add(child, "" + (++n), item);
        } else if (!value.isJsonNull())
            parent.getChildren().add(new TreeItem<>(name + ": " + value.getAsString()));
    }

    private void showMeasurement(JsonObject item) {
        if (item == null) {
            revisionDetail.clear();
            return;
        }
        var text = new StringBuilder("Testo di marcatura calcolato\n");
        text.append(
                value(item, "MARCATURA").isEmpty()
                        ? "Non disponibile per questa revisione."
                        : value(item, "MARCATURA"));
        text.append("\n\nLetture originali\nMicrometro: ")
                .append(value(item, "MICROMETRO"))
                .append("\nBilancia: ")
                .append(value(item, "BILANCIA"));
        text.append("\n\nStato: ")
                .append(
                        value(item, "STATO").isEmpty()
                                ? "Storico precedente · elaborazione non registrata"
                                : value(item, "STATO"));
        for (var field :
                Map.of(
                                "INGRESSI",
                                "Valori utilizzati",
                                "RISULTATI",
                                "Risultati dei calcoli",
                                "MAPPATURA",
                                "Colonne degli strumenti")
                        .entrySet()) {
            String raw = value(item, field.getKey());
            if (raw.isEmpty()) continue;
            text.append("\n\n").append(field.getValue()).append("\n");
            var data = JsonParser.parseString(raw).getAsJsonObject();
            for (var entry : data.entrySet())
                text.append(entry.getKey())
                        .append(": ")
                        .append(entry.getValue().isJsonNull() ? "" : entry.getValue().getAsString())
                        .append("\n");
        }
        if (!value(item, "OPERATORE_NOME").isEmpty())
            text.append("\nOperatore: ").append(value(item, "OPERATORE_NOME"));
        if (!value(item, "ERRORE").isEmpty()) text.append("\n").append(value(item, "ERRORE"));
        revisionDetail.setText(text.toString());
        revisionDetail.positionCaret(0);
    }

    private static String value(JsonObject item, String key) {
        return item.has(key) && !item.get(key).isJsonNull() ? item.get(key).getAsString() : "";
    }
}
