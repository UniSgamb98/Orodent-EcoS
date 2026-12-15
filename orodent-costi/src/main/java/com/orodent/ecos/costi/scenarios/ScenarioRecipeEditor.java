package com.orodent.ecos.costi.scenarios;

import static com.orodent.ecos.costi.scenarios.ScenarioEditing.*;
import static com.orodent.ecos.costi.scenarios.ScenarioTables.*;

import com.orodent.ecos.core.PowderAppearance;
import com.orodent.ecos.costi.products.model.ProductCosts.*;
import com.orodent.ecos.costi.scenarios.Scenarios.*;

import javafx.beans.property.*;
import javafx.collections.*;
import javafx.scene.control.*;
import javafx.scene.layout.*;

import java.math.BigDecimal;
import java.util.*;

/** Buffered recipe controls; only Applica publishes a replacement draft. */
final class ScenarioRecipeEditor extends VBox {
    private final ScenarioEditing state;
    private final ComboBox<Recipe> recipeSource = new ComboBox<>();
    private final ListView<Integer> layers = new ListView<>();
    private final TableView<EditRow> ingredients =
            edit(
                    new String[] {"Polvere / revisione", "Scenario massa %"},
                    new boolean[] {false, true},
                    this::changed);
    private final Map<Integer, ObservableList<EditRow>> recipeRows = new TreeMap<>();
    private Recipe recipeTemplate, shownRecipe;
    private final Label recipeAffected = new Label(), recipeTotal = new Label();

    ScenarioRecipeEditor(ScenarioEditing state) {
        this.state = state;
        setSpacing(10);
        state.powderColumn(ingredients);
        recipeSource.setId("scenarios-recipe-source");
        recipeAffected.setWrapText(true);
        layers.setPrefWidth(145);
        layers.setMaxWidth(180);
        layers.setPrefHeight(230);
        layers.setCellFactory(
                v ->
                        new ListCell<>() {
                            protected void updateItem(Integer layer, boolean empty) {
                                super.updateItem(layer, empty);
                                setText(
                                        empty || layer == null
                                                ? null
                                                : "Strato "
                                                        + layer
                                                        + " · "
                                                        + layerTotal(layer)
                                                        + "%");
                            }
                        });
        layers.getSelectionModel()
                .selectedItemProperty()
                .addListener(
                        (o, b, a) -> {
                            if (a != null) {
                                ingredients.setItems(recipeRows.get(a));
                                recipeTotal.setText(
                                        "Strato "
                                                + a
                                                + ": "
                                                + layerTotal(a)
                                                + "% · Obiettivo 100%");
                            }
                        });
        ingredients.setId("scenarios-recipe-ingredients");
        Button applyRecipe = button("Applica ricetta allo scenario", this::applyRecipe);
        applyRecipe.setId("scenarios-apply-recipe");
        VBox recipePane =
                new VBox(
                        10,
                        new Label("Composizione di partenza"),
                        recipeSource,
                        recipeAffected,
                        new HBox(
                                10,
                                button("Configurazioni coinvolte…", () -> affected(true)),
                                button("Carica alternativa approvata…", this::recipeAlternative),
                                button(
                                        "Ripristina originale",
                                        () -> {
                                            if (recipeSource.getValue() != null) {
                                                resetRecipe();
                                            }
                                        })),
                        new HBox(
                                14,
                                layers,
                                new VBox(
                                        8,
                                        ingredients,
                                        recipeTotal,
                                        new FlowPane(
                                                8,
                                                8,
                                                button("Aggiungi polvere…", this::addPowder),
                                                button(
                                                        "Rimuovi polvere",
                                                        () -> {
                                                            Integer layer =
                                                                    layers.getSelectionModel()
                                                                            .getSelectedItem();
                                                            var row =
                                                                    ingredients
                                                                            .getSelectionModel()
                                                                            .getSelectedItem();
                                                            if (layer != null && row != null) {
                                                                recipeRows.get(layer).remove(row);
                                                                changed();
                                                            }
                                                        }),
                                                button("Copia da strato…", this::copyLayer)))),
                        new FlowPane(
                                8,
                                8,
                                button(
                                        "Aggiungi strato",
                                        () -> {
                                            recipeRows.put(
                                                    recipeRows.size() + 1,
                                                    FXCollections.observableArrayList());
                                            showLayers(recipeRows.size());
                                            changed();
                                        }),
                                button("Rimuovi strato", this::removeLayer),
                                button("↑ Strato", () -> moveLayer(-1)),
                                button("↓ Strato", () -> moveLayer(1))),
                        applyRecipe,
                        new Label(
                                "Ogni strato deve totalizzare 100%. La copia non modifica né"
                                        + " approva composizioni in TON."));
        recipeSource.setOnAction(
                e -> {
                    if (!state.rendering && recipeSource.getValue() != null) {
                        if (state.discard()) loadRecipe(recipeSource.getValue());
                        else {
                            state.rendering = true;
                            recipeSource.setValue(shownRecipe);
                            state.rendering = false;
                        }
                    }
                });
        disableProperty().bind(recipeSource.valueProperty().isNull());
        getChildren().setAll(new ArrayList<>(recipePane.getChildren()));
    }

    void show() {
        var previousRecipe = recipeSource.getValue();
        var recipeIds =
                state.sourceSpecs().stream()
                        .map(Specification::compositionId)
                        .collect(java.util.stream.Collectors.toSet());
        recipeSource.setConverter(
                new javafx.util.StringConverter<>() {
                    public String toString(Recipe r) {
                        return r == null ? "" : state.recipeLabel(r);
                    }

                    public Recipe fromString(String s) {
                        return null;
                    }
                });
        values(
                recipeSource,
                recipeIds.stream()
                        .map(id -> state.draft.base().catalogue().recipes().get(id))
                        .filter(Objects::nonNull)
                        .sorted(Comparator.comparing(state::recipeLabel))
                        .toList(),
                previousRecipe);
        loadRecipe(recipeSource.getValue());
    }

    private EditRow ingredient(Ingredient p) {
        return new EditRow(
                p.powderId(),
                p.technicalVersion(),
                p.code(),
                p.code() + " · v" + p.technicalVersion(),
                edit(p.percent()));
    }

    private void loadRecipe(Recipe source) {
        shownRecipe = source;
        boolean before = state.rendering;
        state.rendering = true;
        try {
            recipeRows.clear();
            recipeTemplate =
                    source == null ? null : state.draft.recipes().getOrDefault(source.id(), source);
            if (recipeTemplate != null)
                recipeTemplate
                        .layers()
                        .forEach(
                                (n, list) ->
                                        recipeRows.put(
                                                n,
                                                FXCollections.observableArrayList(
                                                        list.stream()
                                                                .sorted(
                                                                        Comparator.comparing(
                                                                                p ->
                                                                                        state
                                                                                                .appearance(
                                                                                                        p
                                                                                                                .powderId(),
                                                                                                        p
                                                                                                                .technicalVersion(),
                                                                                                        p
                                                                                                                .code()),
                                                                                PowderAppearance
                                                                                        .order()))
                                                                .map(this::ingredient)
                                                                .toList())));
            showLayers(1);
            recipeAffected.setText(
                    source == null
                            ? "Nessuna composizione nelle configurazioni predefinite dell'ambito."
                            : state.affectedText(true, source.id())
                                    + "\nScenario: "
                                    + state.recipeLabel(recipeTemplate)
                                    + (state.draft.recipes().containsKey(source.id())
                                            ? " · copia locale"
                                            : " · originale"));
        } finally {
            state.rendering = before;
        }
    }

    private void showLayers(int keep) {
        layers.getItems().setAll(recipeRows.keySet());
        layers.getSelectionModel().select(Integer.valueOf(keep));
        if (layers.getSelectionModel().getSelectedItem() == null && !layers.getItems().isEmpty())
            layers.getSelectionModel().selectFirst();
        if (layers.getItems().isEmpty()) ingredients.setItems(FXCollections.observableArrayList());
        else if (layers.getSelectionModel().getSelectedItem() != null)
            ingredients.setItems(recipeRows.get(layers.getSelectionModel().getSelectedItem()));
    }

    private String layerTotal(int n) {
        try {
            return edit(
                    recipeRows.getOrDefault(n, FXCollections.observableArrayList()).stream()
                            .map(r -> decimal(r.get(1), "Percentuale", false))
                            .reduce(BigDecimal.ZERO, BigDecimal::add));
        } catch (RuntimeException e) {
            return "?";
        }
    }

    private void resetRecipe() {
        if (recipeSource.getValue() == null || !state.discard()) return;
        var map = new HashMap<>(state.draft.recipes());
        map.remove(recipeSource.getValue().id());
        state.change(
                state.draft.state(
                        state.draft.name(),
                        state.draft.notes(),
                        state.draft.archived(),
                        state.draft.selection(),
                        state.draft.products(),
                        state.draft.prices(),
                        map,
                        state.draft.models(),
                        state.draft.transforms()));
    }

    private void applyRecipe() {
        state.error(
                () -> {
                    Recipe source = recipeSource.getValue();
                    if (source == null)
                        throw new IllegalArgumentException("Seleziona una composizione.");
                    var layers = new TreeMap<Integer, List<Ingredient>>();
                    for (var entry : recipeRows.entrySet()) {
                        var list = new ArrayList<Ingredient>();
                        for (EditRow row : entry.getValue()) {
                            var percent = decimal(row.get(1), row.get(0), false);
                            if (percent.signum() != 0)
                                list.add(new Ingredient(row.id, row.label, row.version, percent));
                        }
                        layers.put(entry.getKey(), list);
                    }
                    Recipe recipe =
                            new Recipe(
                                    recipeTemplate.id(),
                                    recipeTemplate.version(),
                                    "SCENARIO",
                                    layers);
                    ScenarioEngine.validateRecipe(recipe);
                    var map = new HashMap<>(state.draft.recipes());
                    if (recipe.layers().equals(source.layers()) && recipe.id() == source.id())
                        map.remove(source.id());
                    else map.put(source.id(), recipe);
                    state.change(
                            state.draft.state(
                                    state.draft.name(),
                                    state.draft.notes(),
                                    state.draft.archived(),
                                    state.draft.selection(),
                                    state.draft.products(),
                                    state.draft.prices(),
                                    map,
                                    state.draft.models(),
                                    state.draft.transforms()));
                });
    }

    private void addPowder() {
        Integer n = layers.getSelectionModel().getSelectedItem();
        if (n == null) return;
        var selected =
                state.choose(
                        "Aggiungi polvere",
                        state.draft.base().powders().stream()
                                .sorted(
                                        Comparator.comparing(
                                                p ->
                                                        state.appearance(
                                                                p.id(),
                                                                p.technicalVersion(),
                                                                p.code()),
                                                PowderAppearance.order()))
                                .toList(),
                        Powder::toString);
        if (selected != null) {
            recipeRows
                    .get(n)
                    .add(
                            ingredient(
                                    new Ingredient(
                                            selected.id(),
                                            selected.code(),
                                            selected.technicalVersion(),
                                            BigDecimal.ZERO)));
            recipeRows
                    .get(n)
                    .sort(Comparator.comparing(state::appearance, PowderAppearance.order()));
            changed();
        }
    }

    private void recipeAlternative() {
        Recipe source = recipeSource.getValue();
        if (source == null) return;
        Long product = state.draft.base().recipeProducts().get(source.id());
        Recipe choice =
                state.choose(
                        "Composizioni approvate del prodotto",
                        state.draft.base().catalogue().recipes().values().stream()
                                .filter(
                                        r ->
                                                r.state().equals("APPROVATA")
                                                        && Objects.equals(
                                                                product,
                                                                state.draft
                                                                        .base()
                                                                        .recipeProducts()
                                                                        .get(r.id())))
                                .sorted(Comparator.comparingInt(Recipe::version).reversed())
                                .toList(),
                        state::recipeLabel);
        if (choice != null && state.discard()) {
            loadRecipe(source);
            recipeTemplate = choice;
            recipeRows.clear();
            choice.layers()
                    .forEach(
                            (n, list) ->
                                    recipeRows.put(
                                            n,
                                            FXCollections.observableArrayList(
                                                    list.stream()
                                                            .sorted(
                                                                    Comparator.comparing(
                                                                            p ->
                                                                                    state
                                                                                            .appearance(
                                                                                                    p
                                                                                                            .powderId(),
                                                                                                    p
                                                                                                            .technicalVersion(),
                                                                                                    p
                                                                                                            .code()),
                                                                            PowderAppearance
                                                                                    .order()))
                                                            .map(this::ingredient)
                                                            .toList())));
            showLayers(1);
            changed();
        }
    }

    private void copyLayer() {
        Integer target = layers.getSelectionModel().getSelectedItem();
        if (target == null) return;
        Integer source =
                state.choose(
                        "Copia miscela da strato",
                        recipeRows.keySet().stream().filter(n -> !n.equals(target)).toList(),
                        n -> "Strato " + n);
        if (source != null) {
            recipeRows.put(
                    target,
                    FXCollections.observableArrayList(
                            recipeRows.get(source).stream()
                                    .map(
                                            r ->
                                                    new EditRow(
                                                            r.id, r.version, r.label, r.get(0),
                                                            r.get(1)))
                                    .toList()));
            ingredients.setItems(recipeRows.get(target));
            changed();
        }
    }

    private void removeLayer() {
        Integer selected = layers.getSelectionModel().getSelectedItem();
        if (selected == null) return;
        recipeRows.remove(selected);
        var lists = new ArrayList<>(recipeRows.values());
        recipeRows.clear();
        for (int i = 0; i < lists.size(); i++) recipeRows.put(i + 1, lists.get(i));
        showLayers(1);
        changed();
    }

    private void moveLayer(int direction) {
        Integer n = layers.getSelectionModel().getSelectedItem();
        if (n == null || !recipeRows.containsKey(n + direction)) return;
        var list = recipeRows.get(n);
        recipeRows.put(n, recipeRows.get(n + direction));
        recipeRows.put(n + direction, list);
        showLayers(n + direction);
        changed();
    }

    private void changed() {
        state.changed();
    }

    void refreshTotals() {
        layers.refresh();
        Integer n = layers.getSelectionModel().getSelectedItem();
        if (n != null)
            recipeTotal.setText("Strato " + n + ": " + layerTotal(n) + "% · Obiettivo 100%");
    }

    private void affected(boolean ignored) {
        state.affected(true, recipeSource.getValue() == null ? null : recipeSource.getValue().id());
    }
}
