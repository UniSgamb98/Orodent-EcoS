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

/** Buffered transform controls; only Applica publishes a replacement draft. */
final class ScenarioTransformEditor extends VBox {
    private final ScenarioEditing state;
    private Product shownProduct;
    private final ComboBox<Product> transformProduct = new ComboBox<>();
    private final TextField common = new TextField();
    private final TableView<EditRow> transforms =
            edit(
                    new String[] {"Articolo", "Base effettiva €/art.", "Eccezione scenario €/art."},
                    new boolean[] {false, false, true},
                    this::changed);

    ScenarioTransformEditor(ScenarioEditing state) {
        this.state = state;
        setSpacing(10);
        common.setId("scenarios-transform-common");
        VBox transformPane =
                new VBox(
                        10,
                        new Label("Prodotto"),
                        transformProduct,
                        field("Trasformazione comune scenario €/articolo", common),
                        new Label(
                                "Eccezione vuota: eredita il costo comune. Zero: costo esplicito."),
                        transforms,
                        button("Applica trasformazione allo scenario", this::applyTransform),
                        button(
                                "Ripristina trasformazione del prodotto",
                                () -> {
                                    var p = transformProduct.getValue();
                                    if (p != null) {
                                        var map = new HashMap<>(state.draft.transforms());
                                        map.remove(p.id());
                                        state.change(
                                                state.draft.state(
                                                        state.draft.name(),
                                                        state.draft.notes(),
                                                        state.draft.archived(),
                                                        state.draft.selection(),
                                                        state.draft.products(),
                                                        state.draft.prices(),
                                                        state.draft.recipes(),
                                                        state.draft.models(),
                                                        map));
                                    }
                                }));
        common.textProperty().addListener((o, b, a) -> changed());
        transformProduct.setOnAction(
                e -> {
                    if (!state.rendering && transformProduct.getValue() != null) {
                        if (state.discard()) loadTransform(transformProduct.getValue());
                        else {
                            state.rendering = true;
                            transformProduct.setValue(shownProduct);
                            state.rendering = false;
                        }
                    }
                });
        disableProperty().bind(transformProduct.valueProperty().isNull());
        getChildren().setAll(new ArrayList<>(transformPane.getChildren()));
    }

    void show() {
        var previousProduct = transformProduct.getValue();
        values(
                transformProduct,
                state.draft.base().catalogue().products().stream()
                        .filter(p -> state.draft.products().contains(p.id()))
                        .toList(),
                previousProduct);
        loadTransform(transformProduct.getValue());
    }

    private void loadTransform(Product product) {
        shownProduct = product;
        boolean before = state.rendering;
        state.rendering = true;
        try {
            transforms.getItems().clear();
            if (product == null) {
                common.clear();
                return;
            }
            Parameters base = state.draft.base().catalogue().parameters(product.id()),
                    value = state.draft.transforms().getOrDefault(product.id(), base);
            common.setText(edit(value.commonCost()));
            for (Article a : state.draft.base().catalogue().articles())
                if (a.productId() == product.id())
                    transforms
                            .getItems()
                            .add(
                                    new EditRow(
                                            a.id(),
                                            0,
                                            a.code(),
                                            a.code(),
                                            edit(base.forArticle(a.id())),
                                            edit(value.overrides().get(a.id()))));
        } finally {
            state.rendering = before;
        }
    }

    private void applyTransform() {
        state.error(
                () -> {
                    Product product = transformProduct.getValue();
                    if (product == null)
                        throw new IllegalArgumentException("Seleziona un prodotto.");
                    var overrides = new HashMap<Long, BigDecimal>();
                    for (EditRow row : transforms.getItems()) {
                        var value = decimal(row.get(2), row.get(0), true);
                        if (value != null) overrides.put(row.id, value);
                    }
                    Parameters parameters =
                            new Parameters(
                                    state.draft
                                            .base()
                                            .catalogue()
                                            .parameters(product.id())
                                            .version(),
                                    decimal(common.getText(), "Trasformazione comune", true),
                                    overrides);
                    var map = new HashMap<>(state.draft.transforms());
                    if (parameters.sameValues(
                            state.draft.base().catalogue().parameters(product.id())))
                        map.remove(product.id());
                    else map.put(product.id(), parameters);
                    state.change(
                            state.draft.state(
                                    state.draft.name(),
                                    state.draft.notes(),
                                    state.draft.archived(),
                                    state.draft.selection(),
                                    state.draft.products(),
                                    state.draft.prices(),
                                    state.draft.recipes(),
                                    state.draft.models(),
                                    map));
                });
    }

    private void changed() {
        state.changed();
    }
}
