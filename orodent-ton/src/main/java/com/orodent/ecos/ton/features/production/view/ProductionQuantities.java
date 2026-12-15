package com.orodent.ecos.ton.features.production.view;

import static com.orodent.ecos.ton.features.production.model.Production.*;
import static com.orodent.ecos.ton.features.production.service.ProductionDocumentData.number;

import com.orodent.ecos.ton.features.production.view.ProductionView.QuantityRow;
import com.orodent.ecos.ton.features.technical.view.*;

import javafx.beans.binding.Bindings;
import javafx.beans.property.*;
import javafx.css.PseudoClass;
import javafx.geometry.*;
import javafx.scene.control.*;
import javafx.scene.layout.*;

import java.math.BigDecimal;
import java.util.*;
import java.util.function.LongConsumer;

/** Article quantities, availability links and editable-cell lifecycle. */
final class ProductionQuantities extends TableView<QuantityRow> {
    private final BooleanProperty locked;
    private final Runnable onInput;
    private boolean populating;

    ProductionQuantities(
            BooleanProperty locked,
            Runnable onInput,
            LongConsumer openArticle,
            Runnable openSpecifications) {
        this.locked = locked;
        this.onInput = onInput;
        this.setRowFactory(
                t ->
                        new TableRow<>() {
                            private final javafx.beans.value.ChangeListener<Number> inclusion =
                                    (o, a, b) ->
                                            pseudoClassStateChanged(
                                                    PseudoClass.getPseudoClass("included"),
                                                    b.intValue() > 0);

                            {
                                itemProperty()
                                        .addListener(
                                                (o, a, b) -> {
                                                    if (a != null)
                                                        a.quantity.removeListener(inclusion);
                                                    if (b != null)
                                                        b.quantity.addListener(inclusion);
                                                    pseudoClassStateChanged(
                                                            PseudoClass.getPseudoClass("included"),
                                                            b != null && b.quantity.get() > 0);
                                                });
                            }
                        });
        this.setId("ton-production-quantities");
        this.setMinSize(0, 150);
        this.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY_FLEX_LAST_COLUMN);
        this.setPlaceholder(
                label("Seleziona una linea, un prodotto e il diametro.", "muted-label"));
        var code = new TableColumn<QuantityRow, QuantityRow>("Articolo");
        code.setPrefWidth(210);
        code.setCellValueFactory(v -> new ReadOnlyObjectWrapper<>(v.getValue()));
        code.setCellFactory(
                c ->
                        new TableCell<>() {
                            @Override
                            protected void updateItem(QuantityRow row, boolean empty) {
                                super.updateItem(row, empty);
                                setText(null);
                                if (empty || row == null) {
                                    setGraphic(null);
                                    return;
                                }
                                var content =
                                        new VBox(
                                                3,
                                                label(row.article.code(), "production-field-label"),
                                                label(
                                                        row.article.available()
                                                                ? "Specifica v"
                                                                        + row.article
                                                                                .specificationVersion()
                                                                        + " · approvata"
                                                                : row.article.reason(),
                                                        "production-row-hint"));
                                if (!row.article.available()) {
                                    var link = new Hyperlink("Apri articolo ↗");
                                    link.setOnAction(e -> openArticle.accept(row.article.id()));
                                    var productLink = new Hyperlink("Specifiche del prodotto ↗");
                                    productLink.setOnAction(e -> openSpecifications.run());
                                    content.getChildren()
                                            .add(new FlowPane(8, 4, productLink, link));
                                }
                                setGraphic(content);
                            }
                        });
        this.getColumns().add(code);
        rowColumn("Ø · mm", 85, r -> plain(r.article.diameter()));
        rowColumn("H nominale · mm", 110, r -> plain(r.article.height()));
        var qty = new TableColumn<QuantityRow, QuantityRow>("Da produrre · pz");
        qty.setPrefWidth(125);
        qty.setCellValueFactory(v -> new ReadOnlyObjectWrapper<>(v.getValue()));
        qty.setCellFactory(c -> new QuantityCell());
        this.getColumns().add(qty);
        rowColumn(
                "Peso per disco · g",
                150,
                r -> r.article.doses().isEmpty() ? "—" : number(r.article.weight()));
        var total = new TableColumn<QuantityRow, String>("Totale da dosare · g");
        total.setPrefWidth(175);
        total.setCellValueFactory(
                v ->
                        Bindings.createStringBinding(
                                () ->
                                        v.getValue().quantity.get() == 0
                                                ? "—"
                                                : number(
                                                        v.getValue()
                                                                .article
                                                                .weight()
                                                                .multiply(
                                                                        BigDecimal.valueOf(
                                                                                v.getValue()
                                                                                        .quantity
                                                                                        .get()))),
                                v.getValue().quantity));
        this.getColumns().add(total);
    }

    void rows(Workspace value, Map<Long, Integer> values) {
        populating = true;
        try {
            this.getItems()
                    .setAll(
                            value.articles().stream()
                                    .map(a -> new QuantityRow(a, values.getOrDefault(a.id(), 0)))
                                    .toList());
            for (var row : getItems())
                row.quantity.addListener(
                        (o, a, b) -> {
                            if (!populating) onInput.run();
                        });
        } finally {
            populating = false;
        }
    }

    Map<Long, Integer> quantities() {
        var result = new TreeMap<Long, Integer>();
        for (var row : getItems()) result.put(row.article.id(), row.quantity.get());
        return result;
    }

    void clearRows() {
        getItems().clear();
    }

    void zero() {
        populating = true;
        try {
            getItems().forEach(r -> r.quantity.set(0));
        } finally {
            populating = false;
        }
        refresh();
        onInput.run();
    }

    private void rowColumn(
            String title, double width, java.util.function.Function<QuantityRow, String> value) {
        TechnicalUi.column(this, title, width, value);
    }

    private final class QuantityCell extends TableCell<QuantityRow, QuantityRow> {
        private final TextField field = new TextField();
        private boolean changing;
        private QuantityRow observed;
        private final javafx.beans.value.ChangeListener<Number> sync =
                (o, a, b) -> {
                    String text = String.valueOf(b.intValue());
                    if (!field.getText().equals(text)) {
                        changing = true;
                        try {
                            field.setText(text);
                        } finally {
                            changing = false;
                        }
                    }
                };

        QuantityCell() {
            field.getStyleClass().add("production-quantity");
            field.setMaxWidth(85);
            field.setTextFormatter(
                    new TextFormatter<String>(
                            change ->
                                    change.getControlNewText().matches("[0-9]{0,9}")
                                            ? change
                                            : null));
            field.textProperty()
                    .addListener(
                            (o, a, b) -> {
                                if (!changing && getItem() != null)
                                    getItem().quantity.set(b.isBlank() ? 0 : Integer.parseInt(b));
                            });
        }

        @Override
        protected void updateItem(QuantityRow row, boolean empty) {
            super.updateItem(row, empty);
            if (observed != null) observed.quantity.removeListener(sync);
            observed = row;
            field.disableProperty().unbind();
            if (empty || row == null) {
                setGraphic(null);
                return;
            }
            changing = true;
            try {
                field.setText("" + row.quantity.get());
                field.setId("ton-production-qty-" + row.article.id());
                field.setAccessibleText("Quantità da produrre " + row.article.code());
            } finally {
                changing = false;
            }
            row.quantity.addListener(sync);
            field.disableProperty()
                    .bind(
                            locked.or(
                                    Bindings.createBooleanBinding(
                                            () ->
                                                    !row.article.available()
                                                            && row.quantity.get() == 0,
                                            row.quantity)));
            setGraphic(field);
        }
    }

    private static Label label(String text, String style) {
        return TechnicalUi.label(text, style);
    }

    private static String plain(BigDecimal n) {
        return n == null ? "—" : n.stripTrailingZeros().toPlainString().replace('.', ',');
    }
}
