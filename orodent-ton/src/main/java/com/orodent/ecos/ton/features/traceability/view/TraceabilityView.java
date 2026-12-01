package com.orodent.ecos.ton.features.traceability.view;

import com.google.gson.*;
import com.orodent.ecos.database.DiscTraceability.Lookup;
import com.orodent.ecos.ton.features.technical.view.TechnicalUi;

import javafx.geometry.*;
import javafx.scene.control.*;
import javafx.scene.layout.*;

import java.util.*;

/** Read-only lot facts remain separate from the selected disc's measurement and marking history. */
public final class TraceabilityView extends VBox {
    public final TextField article = TechnicalUi.input("ton-trace-article", "Codice articolo"),
            lot = TechnicalUi.input("ton-trace-lot", "Lotto"),
            number = TechnicalUi.input("ton-trace-number", "Numero disco · facoltativo");
    public final Button search = TechnicalUi.button("Cerca", "ton-trace-search", true);
    private final Label status =
            TechnicalUi.label(
                    "Inserisci articolo e lotto per consultare i dati comuni. Aggiungi il numero"
                            + " disco per le misure e la marcatura.",
                    "muted-label");
    private final TreeView<String> common = new TreeView<>();
    private final ListView<JsonObject> revisions = new ListView<>();
    private final TextArea marking = new TextArea();
    private final Tab discTab;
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
        getStyleClass().add("ton-technical-detail");
        setId("ton-trace-view");
        setPadding(new Insets(16));
        setMinSize(0, 0);
        getStylesheets()
                .add(
                        Objects.requireNonNull(
                                        TraceabilityView.class.getResource(
                                                "/ton/css/technical-editor.css"))
                                .toExternalForm());
        number.setPrefWidth(260);
        article.setPrefWidth(230);
        lot.setPrefWidth(180);
        var fields = new FlowPane(10, 8, article, lot, number, search);
        fields.setAlignment(Pos.CENTER_LEFT);
        status.setId("ton-trace-status");
        status.setWrapText(true);
        common.setId("ton-trace-common");
        common.setShowRoot(false);
        revisions.setId("ton-trace-measurements");
        revisions.setPrefWidth(255);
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
                                                        + " · "
                                                        + value(item, "REGISTRATO_IL"));
                            }
                        });
        marking.setId("ton-trace-marking");
        marking.setEditable(false);
        marking.setWrapText(true);
        revisions
                .getSelectionModel()
                .selectedItemProperty()
                .addListener((o, b, a) -> showMeasurement(a));
        var details = new SplitPane(revisions, marking);
        details.setDividerPositions(.27);
        var commonTab = new Tab("Dati del lotto", common);
        discTab = new Tab("Disco", details);
        discTab.setDisable(true);
        var tabs = new TabPane(commonTab, discTab);
        tabs.setId("ton-trace-tabs");
        tabs.getStyleClass().add("ton-editor-tabs");
        tabs.setTabClosingPolicy(TabPane.TabClosingPolicy.UNAVAILABLE);
        VBox.setVgrow(tabs, Priority.ALWAYS);
        getChildren().addAll(fields, status, tabs);
    }

    public void busy(boolean busy) {
        search.setDisable(busy);
        if (busy) status.setText("Ricerca in corso…");
    }

    public void message(String text) {
        status.setText(text);
    }

    public void clear() {
        common.setRoot(null);
        revisions.getItems().clear();
        marking.clear();
        discTab.setDisable(true);
    }

    public void show(Lookup result) {
        clear();
        var root = new TreeItem<String>("Dati del lotto");
        add(root, "", JsonParser.parseString(result.common()));
        root.setExpanded(true);
        common.setRoot(root);
        for (var item : root.getChildren()) item.setExpanded(true);
        status.setText(
                result.article()
                        + " · Lotto "
                        + result.lot()
                        + " · "
                        + result.count()
                        + " dischi"
                        + (result.number() == null ? "" : " · Disco " + result.number())
                        + (result.homogeneous()
                                ? ""
                                : " · Lotto storico con configurazioni differenti: consulta tutte"
                                        + " le varianti conservate."));
        if (result.number() != null) {
            discTab.setDisable(false);
            revisions
                    .getItems()
                    .setAll(
                            result.measurements().stream()
                                    .map(s -> JsonParser.parseString(s).getAsJsonObject())
                                    .toList());
            revisions.getSelectionModel().selectFirst();
            if (revisions.getItems().isEmpty())
                marking.setText("Nessuna misura o marcatura registrata per questo disco.");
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
            marking.clear();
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
        marking.setText(text.toString());
        marking.positionCaret(0);
    }

    private static String value(JsonObject item, String key) {
        return item.has(key) && !item.get(key).isJsonNull() ? item.get(key).getAsString() : "";
    }
}
