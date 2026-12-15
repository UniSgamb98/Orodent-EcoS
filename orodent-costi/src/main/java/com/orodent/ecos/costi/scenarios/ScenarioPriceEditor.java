package com.orodent.ecos.costi.scenarios;

import static com.orodent.ecos.costi.scenarios.ScenarioEditing.*;
import static com.orodent.ecos.costi.scenarios.ScenarioTables.*;

import com.orodent.ecos.core.PowderAppearance;
import com.orodent.ecos.costi.products.model.ProductCosts.*;
import com.orodent.ecos.costi.scenarios.Scenarios.*;
import com.orodent.ecos.costi.view.PriceFormats;

import javafx.beans.property.*;
import javafx.collections.*;
import javafx.collections.transformation.FilteredList;
import javafx.scene.control.*;
import javafx.scene.layout.*;

import java.math.BigDecimal;
import java.util.*;

/** Buffered price controls; only Applica publishes a replacement draft. */
final class ScenarioPriceEditor extends VBox {
    private final ScenarioEditing state;
    private final TableView<EditRow> prices =
            edit(
                    new String[] {
                        "Polvere", "Base €/kg", "Tipo modifica", "Valore", "Scenario €/kg"
                    },
                    new boolean[] {false, false, false, true, false},
                    () -> {});
    private final ObservableList<EditRow> priceRows = FXCollections.observableArrayList();
    private final TextField priceSearch = new TextField(), batchValue = new TextField();
    private final ComboBox<String> color = new ComboBox<>();

    ScenarioPriceEditor(ScenarioEditing state) {
        this.state = state;
        setSpacing(10);
        Button applyPrice = button("Applica prezzi allo scenario", this::applyPrices);
        applyPrice.setId("scenarios-apply-prices");
        var modeColumn = (TableColumn<EditRow, String>) prices.getColumns().get(2);
        modeColumn.setCellFactory(c -> ScenarioPriceCells.mode(this::priceMode));
        var valueColumn = (TableColumn<EditRow, String>) prices.getColumns().get(3);
        valueColumn.setCellFactory(c -> ScenarioPriceCells.value(this::priceChanged));
        prices.setFixedCellSize(48);
        prices.setPrefHeight(365);
        prices.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY_FLEX_LAST_COLUMN);
        prices.getColumns().get(0).setPrefWidth(240);
        modeColumn.setPrefWidth(170);
        modeColumn.setMinWidth(150);
        prices.getColumns().get(3).setMinWidth(140);
        prices.setId("scenarios-price-table");
        state.powderColumn(prices);
        color.getItems().setAll("Tutte", "BIANCA", "GIALLA", "ROSA", "GRIGIA", "ALTRE");
        color.setValue("Tutte");
        priceSearch.setPromptText("Cerca polvere per codice o nome");
        priceSearch.textProperty().addListener((o, b, a) -> filterPrices());
        color.setOnAction(e -> filterPrices());
        batchValue.setPromptText("Variazione %");
        batchValue.setPrefWidth(110);
        VBox pricePane =
                new VBox(
                        10,
                        new Label(
                                "Scegli il tipo di modifica e inserisci una percentuale o un prezzo"
                                        + " €/kg."),
                        new FlowPane(
                                10,
                                8,
                                priceSearch,
                                color,
                                new Label("Variazione di gruppo (%)"),
                                batchValue,
                                button("Applica % alle polveri visibili", this::batch),
                                button(
                                        "Ripristina polvere selezionata",
                                        () -> {
                                            var row = prices.getSelectionModel().getSelectedItem();
                                            if (row != null) {
                                                row.cells[2].set("Invariato");
                                                row.cells[3].set("");
                                                priceChanged();
                                            }
                                        })),
                        prices,
                        new Label(
                                "Le percentuali partono dalla base. I prezzi imposti valgono solo"
                                        + " nello scenario."),
                        new HBox(
                                10,
                                applyPrice,
                                button(
                                        "Ripristina tutti i prezzi",
                                        () ->
                                                state.change(
                                                        state.draft.state(
                                                                state.draft.name(),
                                                                state.draft.notes(),
                                                                state.draft.archived(),
                                                                state.draft.selection(),
                                                                state.draft.products(),
                                                                Map.of(),
                                                                state.draft.recipes(),
                                                                state.draft.models(),
                                                                state.draft.transforms())))));
        getChildren().setAll(new ArrayList<>(pricePane.getChildren()));
    }

    void show() {
        priceRows.clear();
        for (Powder p :
                state.powders.values().stream()
                        .sorted(
                                Comparator.comparing(
                                        p ->
                                                state.appearance(
                                                        p.id(), p.technicalVersion(), p.code()),
                                        PowderAppearance.order()))
                        .toList()) {
            var priceChange = state.draft.prices().get(p.id());
            var price = state.valued.prices().get(p.id());
            priceRows.add(
                    new EditRow(
                            p.id(),
                            0,
                            p.color(),
                            p.code() + " · " + p.name(),
                            price == null ? "—" : edit(price.price()),
                            priceChange == null
                                    ? "Invariato"
                                    : priceChange.mode() == PriceMode.PERCENT
                                            ? "Variazione %"
                                            : "Prezzo €/kg",
                            priceChange == null ? "" : edit(priceChange.value()),
                            ""));
        }
        filterPrices();
        priceOutput();
    }

    private void filterPrices() {
        String query = priceSearch.getText().strip().toLowerCase(Locale.ROOT);
        prices.setItems(
                new FilteredList<>(
                        priceRows,
                        r ->
                                r.get(0).toLowerCase(Locale.ROOT).contains(query)
                                        && (color.getValue() == null
                                                || color.getValue().equals("Tutte")
                                                || color.getValue().equals(r.label))));
        prices.setPrefHeight(Math.min(365, Math.max(120, 46 + prices.getItems().size() * 48)));
    }

    private void priceMode(EditRow row, String mode) {
        if (row.get(2).equals(mode)) return;
        String value = "";
        if (mode.equals("Prezzo €/kg")) {
            var original = state.valued.prices().get(row.id);
            BigDecimal base = original == null ? null : original.price();
            try {
                if (!row.get(2).equals("Invariato"))
                    base =
                            new PriceChange(
                                            row.get(2).equals("Variazione %")
                                                    ? PriceMode.PERCENT
                                                    : PriceMode.PRICE,
                                            decimal(row.get(3), "Valore", false))
                                    .apply(base);
            } catch (IllegalArgumentException ignored) {
                // An invalid buffered percentage does not become an absolute price.
            }
            value = edit(base);
        } else if (mode.equals("Variazione %")) value = "0";
        row.cells[2].set(mode);
        row.cells[3].set(value);
        priceChanged();
    }

    private void priceOutput() {
        for (EditRow row : priceRows) {
            try {
                var p = state.valued.prices().get(row.id);
                BigDecimal base = p == null ? null : p.price();
                BigDecimal value =
                        row.get(2).equals("Invariato")
                                ? base
                                : new PriceChange(
                                                row.get(2).equals("Variazione %")
                                                        ? PriceMode.PERCENT
                                                        : PriceMode.PRICE,
                                                decimal(row.get(3), "Prezzo", false))
                                        .apply(base);
                row.cells[4].set(PriceFormats.number(value, 2, 2));
            } catch (RuntimeException e) {
                row.cells[4].set("Da correggere");
            }
        }
    }

    private void priceChanged() {
        priceOutput();
        changed();
    }

    private void batch() {
        state.error(
                () -> {
                    var percent = decimal(batchValue.getText(), "Variazione %", false);
                    new PriceChange(PriceMode.PERCENT, percent);
                    for (EditRow row : prices.getItems()) {
                        row.cells[2].set("Variazione %");
                        row.cells[3].set(edit(percent));
                    }
                    priceChanged();
                });
    }

    private void applyPrices() {
        state.error(
                () -> {
                    var map = new HashMap<Long, PriceChange>();
                    for (EditRow row : priceRows)
                        if (!row.get(2).equals("Invariato"))
                            map.put(
                                    row.id,
                                    new PriceChange(
                                            row.get(2).equals("Variazione %")
                                                    ? PriceMode.PERCENT
                                                    : PriceMode.PRICE,
                                            decimal(row.get(3), row.get(0), false)));
                    state.change(
                            state.draft.state(
                                    state.draft.name(),
                                    state.draft.notes(),
                                    state.draft.archived(),
                                    state.draft.selection(),
                                    state.draft.products(),
                                    map,
                                    state.draft.recipes(),
                                    state.draft.models(),
                                    state.draft.transforms()));
                });
    }

    private void changed() {
        state.changed();
    }
}
