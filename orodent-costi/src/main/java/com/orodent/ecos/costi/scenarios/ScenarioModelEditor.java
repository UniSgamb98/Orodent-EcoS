package com.orodent.ecos.costi.scenarios;

import static com.orodent.ecos.costi.scenarios.ScenarioEditing.*;
import static com.orodent.ecos.costi.scenarios.ScenarioTables.*;

import com.orodent.ecos.costi.products.model.ProductCosts.*;
import com.orodent.ecos.costi.scenarios.Scenarios.*;

import javafx.beans.property.*;
import javafx.collections.*;
import javafx.scene.control.*;
import javafx.scene.layout.*;

import java.math.BigDecimal;
import java.util.*;

/** Buffered model controls; only Applica publishes a replacement draft. */
final class ScenarioModelEditor extends VBox {
    private final ScenarioEditing state;
    private final ComboBox<Model> modelSource = new ComboBox<>();
    private Model modelTemplate, shownModel;
    private final ComboBox<BigDecimal> modelDiameter = new ComboBox<>();
    private final VBox modelDiameterField =
            new VBox(5, new Label("Diametro articolo · mm"), modelDiameter);
    private final Map<BigDecimal, String> diameterDoses = new TreeMap<>();
    private final TextField grams = new TextField(),
            top = new TextField(),
            bottom = new TextField();
    private final TableView<EditRow> heights =
            edit(
                    new String[] {"Strato", "Altezza nominale %"},
                    new boolean[] {false, true},
                    this::changed);
    private final TableView<EditRow> ranges =
            edit(
                    new String[] {
                        "Da mm · incluso", "A mm · escluso", "Superiore mm", "Inferiore mm"
                    },
                    new boolean[] {true, true, true, true},
                    this::changed);
    private final Label modelAffected = new Label();

    ScenarioModelEditor(ScenarioEditing state) {
        this.state = state;
        setSpacing(10);
        grams.setId("scenarios-model-gmm");
        top.setId("scenarios-model-top");
        bottom.setId("scenarios-model-bottom");
        Button applyModel = button("Applica modello allo scenario", this::applyModel);
        applyModel.setId("scenarios-apply-model");
        modelSource.setId("scenarios-model-source");
        modelDiameter.setId("scenarios-model-diameter");
        modelDiameter.setConverter(
                new javafx.util.StringConverter<>() {
                    public String toString(BigDecimal d) {
                        return d == null ? "" : edit(d);
                    }

                    public BigDecimal fromString(String s) {
                        throw new UnsupportedOperationException();
                    }
                });
        modelDiameter
                .valueProperty()
                .addListener(
                        (o, old, value) -> {
                            if (state.rendering) return;
                            if (old != null) diameterDoses.put(old, grams.getText());
                            if (value != null) grams.setText(diameterDoses.get(value));
                        });
        modelAffected.setWrapText(true);
        VBox modelPane =
                new VBox(
                        10,
                        new Label("Modello di partenza"),
                        modelSource,
                        modelAffected,
                        new FlowPane(
                                8,
                                8,
                                button("Configurazioni coinvolte…", () -> affected(false)),
                                button("Carica alternativa approvata…", this::modelAlternative),
                                button(
                                        "Ripristina originale",
                                        () -> {
                                            if (modelSource.getValue() != null) {
                                                resetModel();
                                            }
                                        })),
                        new FlowPane(
                                12,
                                8,
                                modelDiameterField,
                                field("Coefficiente g/mm", grams),
                                field("Sovramateriale superiore mm", top),
                                field("Sovramateriale inferiore mm", bottom)),
                        new Label("Proporzioni degli strati · totale 100% dell'altezza nominale"),
                        heights,
                        new HBox(
                                8,
                                button(
                                        "Aggiungi strato",
                                        () -> {
                                            heights.getItems()
                                                    .add(
                                                            new EditRow(
                                                                    0,
                                                                    0,
                                                                    "",
                                                                    String.valueOf(
                                                                            heights.getItems()
                                                                                            .size()
                                                                                    + 1),
                                                                    "0"));
                                            changed();
                                        }),
                                button(
                                        "Rimuovi ultimo strato",
                                        () -> {
                                            if (!heights.getItems().isEmpty()) {
                                                heights.getItems().removeLast();
                                                changed();
                                            }
                                        })),
                        new Label(
                                "Eccezioni per altezza nominale · fuori dalle fasce valgono i"
                                        + " sovramateriali comuni"),
                        ranges,
                        new HBox(
                                8,
                                button(
                                        "Aggiungi fascia",
                                        () -> {
                                            ranges.getItems()
                                                    .add(new EditRow(0, 0, "", "0", "0", "0", "0"));
                                            changed();
                                        }),
                                button(
                                        "Rimuovi fascia",
                                        () -> {
                                            var row = ranges.getSelectionModel().getSelectedItem();
                                            if (row != null) {
                                                ranges.getItems().remove(row);
                                                changed();
                                            }
                                        })),
                        applyModel,
                        new Label(
                                "Le fasce non devono sovrapporsi. Numero di strati e composizione"
                                        + " devono essere compatibili."));
        ranges.setPrefHeight(180);
        heights.setPrefHeight(210);
        ranges.setId("scenarios-model-ranges");
        heights.setId("scenarios-model-layers");
        for (TextField field : List.of(grams, top, bottom))
            field.textProperty().addListener((o, b, a) -> changed());
        modelSource.setOnAction(
                e -> {
                    if (!state.rendering && modelSource.getValue() != null) {
                        if (state.discard()) loadModel(modelSource.getValue());
                        else {
                            state.rendering = true;
                            modelSource.setValue(shownModel);
                            state.rendering = false;
                        }
                    }
                });
        disableProperty().bind(modelSource.valueProperty().isNull());
        getChildren().setAll(new ArrayList<>(modelPane.getChildren()));
    }

    void show() {
        var previousModel = modelSource.getValue();
        var modelIds =
                state.sourceSpecs().stream()
                        .map(Specification::modelId)
                        .collect(java.util.stream.Collectors.toSet());
        modelSource.setConverter(
                new javafx.util.StringConverter<>() {
                    public String toString(Model m) {
                        return m == null
                                ? ""
                                : m.code()
                                        + " · v"
                                        + m.version()
                                        + " · "
                                        + m.layers().size()
                                        + " strati";
                    }

                    public Model fromString(String s) {
                        return null;
                    }
                });
        values(
                modelSource,
                modelIds.stream()
                        .map(id -> state.draft.base().catalogue().models().get(id))
                        .filter(Objects::nonNull)
                        .sorted(Comparator.comparing(Model::code).thenComparingInt(Model::version))
                        .toList(),
                previousModel);
        loadModel(modelSource.getValue());
    }

    private void resetModel() {
        if (modelSource.getValue() == null || !state.discard()) return;
        var map = new HashMap<>(state.draft.models());
        map.remove(modelSource.getValue().id());
        state.change(
                state.draft.state(
                        state.draft.name(),
                        state.draft.notes(),
                        state.draft.archived(),
                        state.draft.selection(),
                        state.draft.products(),
                        state.draft.prices(),
                        state.draft.recipes(),
                        map,
                        state.draft.transforms()));
    }

    private void loadModel(Model source) {
        shownModel = source;
        boolean before = state.rendering;
        state.rendering = true;
        try {
            modelTemplate =
                    source == null ? null : state.draft.models().getOrDefault(source.id(), source);
            grams.setText(edit(modelTemplate == null ? null : modelTemplate.gramsPerMm()));
            loadDiameterDoses();
            top.setText(edit(modelTemplate == null ? null : modelTemplate.top()));
            bottom.setText(edit(modelTemplate == null ? null : modelTemplate.bottom()));
            heights.getItems().clear();
            ranges.getItems().clear();
            if (modelTemplate != null) {
                modelTemplate.layers().entrySet().stream()
                        .sorted(Map.Entry.comparingByKey())
                        .forEach(
                                e ->
                                        heights.getItems()
                                                .add(
                                                        new EditRow(
                                                                0,
                                                                0,
                                                                "",
                                                                e.getKey().toString(),
                                                                edit(e.getValue()))));
                for (Range r : modelTemplate.ranges())
                    ranges.getItems()
                            .add(
                                    new EditRow(
                                            0,
                                            0,
                                            "",
                                            edit(r.from()),
                                            edit(r.to()),
                                            edit(r.top()),
                                            edit(r.bottom())));
            }
            modelAffected.setText(
                    source == null
                            ? "Nessun modello nell'ambito scelto."
                            : state.affectedText(false, source.id())
                                    + "\nScenario: "
                                    + modelTemplate.code()
                                    + " · v"
                                    + modelTemplate.version()
                                    + (state.draft.models().containsKey(source.id())
                                            ? " · copia locale"
                                            : " · originale"));
        } finally {
            state.rendering = before;
        }
    }

    private void modelAlternative() {
        Model source = modelSource.getValue();
        if (source == null) return;
        Model choice =
                state.choose(
                        "Modelli approvati nella fotografia",
                        state.draft.base().catalogue().models().values().stream()
                                .filter(m -> m.state().equals("APPROVATA"))
                                .sorted(
                                        Comparator.comparing(Model::code)
                                                .thenComparingInt(Model::version))
                                .toList(),
                        m ->
                                m.code()
                                        + " · v"
                                        + m.version()
                                        + " · "
                                        + m.layers().size()
                                        + " strati");
        if (choice != null && state.discard()) {
            modelTemplate = choice;
            boolean b = state.rendering;
            state.rendering = true;
            grams.setText(edit(choice.gramsPerMm()));
            loadDiameterDoses();
            top.setText(edit(choice.top()));
            bottom.setText(edit(choice.bottom()));
            heights.getItems().clear();
            choice.layers().entrySet().stream()
                    .sorted(Map.Entry.comparingByKey())
                    .forEach(
                            e ->
                                    heights.getItems()
                                            .add(
                                                    new EditRow(
                                                            0,
                                                            0,
                                                            "",
                                                            e.getKey().toString(),
                                                            edit(e.getValue()))));
            ranges.getItems()
                    .setAll(
                            choice.ranges().stream()
                                    .map(
                                            r ->
                                                    new EditRow(
                                                            0,
                                                            0,
                                                            "",
                                                            edit(r.from()),
                                                            edit(r.to()),
                                                            edit(r.top()),
                                                            edit(r.bottom())))
                                    .toList());
            state.rendering = b;
            changed();
        }
    }

    private void loadDiameterDoses() {
        diameterDoses.clear();
        if (modelTemplate != null)
            modelTemplate.diameters().forEach((d, g) -> diameterDoses.put(d, edit(g)));
        modelDiameter.getItems().setAll(diameterDoses.keySet());
        modelDiameter.getSelectionModel().selectFirst();
        boolean hasDiameters = !diameterDoses.isEmpty();
        modelDiameterField.setVisible(hasDiameters);
        modelDiameterField.setManaged(hasDiameters);
        if (hasDiameters) grams.setText(diameterDoses.get(modelDiameter.getValue()));
    }

    private void applyModel() {
        state.error(
                () -> {
                    Model source = modelSource.getValue();
                    if (source == null) throw new IllegalArgumentException("Seleziona un modello.");
                    var layer = new TreeMap<Integer, BigDecimal>();
                    for (int i = 0; i < heights.getItems().size(); i++)
                        layer.put(
                                i + 1,
                                decimal(heights.getItems().get(i).get(1), "Quota strato", false));
                    var bands =
                            ranges.getItems().stream()
                                    .map(
                                            r ->
                                                    new Range(
                                                            decimal(r.get(0), "Da mm", false),
                                                            decimal(r.get(1), "A mm", false),
                                                            decimal(
                                                                    r.get(2),
                                                                    "Superiore mm",
                                                                    false),
                                                            decimal(
                                                                    r.get(3),
                                                                    "Inferiore mm",
                                                                    false)))
                                    .sorted(Comparator.comparing(Range::from))
                                    .toList();
                    var groupDoses = new TreeMap<BigDecimal, BigDecimal>();
                    if (!diameterDoses.isEmpty()) {
                        diameterDoses.put(modelDiameter.getValue(), grams.getText());
                        diameterDoses.forEach(
                                (d, g) ->
                                        groupDoses.put(
                                                d, decimal(g, "g/mm per Ø " + edit(d), false)));
                    }
                    Model model =
                            new Model(
                                    modelTemplate.id(),
                                    modelTemplate.code(),
                                    modelTemplate.version(),
                                    "SCENARIO",
                                    groupDoses.isEmpty()
                                            ? decimal(grams.getText(), "g/mm", false)
                                            : groupDoses.firstEntry().getValue(),
                                    decimal(top.getText(), "Superiore", false),
                                    decimal(bottom.getText(), "Inferiore", false),
                                    layer,
                                    bands,
                                    groupDoses);
                    ScenarioEngine.validateModel(model);
                    var map = new HashMap<>(state.draft.models());
                    if (model.id() == source.id()
                            && model.layers().equals(source.layers())
                            && model.ranges().equals(source.ranges())
                            && model.diameters().equals(source.diameters())
                            && Objects.equals(model.gramsPerMm(), source.gramsPerMm())
                            && Objects.equals(model.top(), source.top())
                            && Objects.equals(model.bottom(), source.bottom()))
                        map.remove(source.id());
                    else map.put(source.id(), model);
                    state.change(
                            state.draft.state(
                                    state.draft.name(),
                                    state.draft.notes(),
                                    state.draft.archived(),
                                    state.draft.selection(),
                                    state.draft.products(),
                                    state.draft.prices(),
                                    state.draft.recipes(),
                                    map,
                                    state.draft.transforms()));
                });
    }

    private void changed() {
        state.changed();
    }

    private void affected(boolean ignored) {
        state.affected(false, modelSource.getValue() == null ? null : modelSource.getValue().id());
    }
}
