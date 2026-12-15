package com.orodent.ecos.ton.features.production.view;

import static com.orodent.ecos.ton.features.production.model.Production.*;
import static com.orodent.ecos.ton.features.production.service.ProductionDocumentData.number;

import com.orodent.ecos.core.PowderAppearance;
import com.orodent.ecos.module.view.PowderCells;
import com.orodent.ecos.ton.features.technical.view.*;

import javafx.beans.property.*;
import javafx.geometry.*;
import javafx.scene.control.*;
import javafx.scene.layout.*;

import java.math.BigDecimal;
import java.util.*;

/** Dosage table and powder mixture cards for the current production plan. */
final class ProductionWeighing extends VBox {
    private Catalogues catalogues;

    ProductionWeighing() {
        super(16);
    }

    void show(Plan p, Catalogues catalogues) {
        this.catalogues = catalogues;
        getChildren().clear();
        if (p.count() == 0) {
            getChildren()
                    .add(
                            label(
                                    "Inserisci i pezzi nella scheda Articoli e quantità.",
                                    "muted-label"));
            return;
        }
        var reference = p.reference();
        getChildren()
                .addAll(
                        label("Quanto pesare per ogni disco", "production-section-title"),
                        label(
                                "Ogni valore è la dose di un singolo strato, per il formato"
                                        + " richiesto.",
                                "muted-label"));
        var parameters =
                label(
                        "Composizione "
                                + p.product().code()
                                + " · v"
                                + reference.compositionVersion()
                                + "    Modello "
                                + reference.modelCode()
                                + " · v"
                                + reference.modelVersion()
                                + "\nPressione sul materiale: "
                                + number(reference.pressure())
                                + " kg/cm²    Diametro pressatura: "
                                + plain(reference.pressDiameter())
                                + " mm    Precisione: 0,1 g",
                        "production-band");
        getChildren().add(parameters);
        TableView<Format> table = new TableView<>();
        table.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY_ALL_COLUMNS);
        TechnicalUi.column(
                table,
                "Formato nominale",
                150,
                f ->
                        "Ø "
                                + plain(f.article().diameter())
                                + " × "
                                + plain(f.article().height())
                                + " mm");
        TechnicalUi.column(table, "Da pressare · mm", 150, f -> plain(f.article().thickness()));
        TechnicalUi.column(table, "Pezzi", 70, f -> "" + f.quantity());
        for (int i = 0; i < reference.doses().size(); i++) {
            final int n = i;
            TechnicalUi.column(
                    table,
                    "Strato " + (i + 1) + " · g",
                    110,
                    f -> number(f.article().doses().get(n).grams()));
        }
        table.getItems().setAll(p.formats());
        table.setMinHeight(130);
        table.setPrefHeight(38 + p.formats().size() * 38);
        getChildren().add(table);
        getChildren()
                .add(
                        label(
                                "I grammi per disco non includono la maggiorazione. I totali delle"
                                        + " miscele derivano dai valori analitici prima degli"
                                        + " arrotondamenti.",
                                "muted-label"));
        var grid = new GridPane();
        grid.setHgap(12);
        grid.setVgap(12);
        List<VBox> cards = p.mixtures().stream().map(m -> mixture(p, m)).toList();
        Runnable layout =
                () -> {
                    int columns = grid.getWidth() >= 850 ? 2 : 1;
                    if (grid.getColumnConstraints().size() == columns) return;
                    grid.getChildren().clear();
                    grid.getColumnConstraints().clear();
                    for (int i = 0; i < columns; i++) {
                        var c = new ColumnConstraints();
                        c.setPercentWidth(100.0 / columns);
                        grid.getColumnConstraints().add(c);
                    }
                    for (int i = 0; i < cards.size(); i++)
                        grid.add(cards.get(i), i % columns, i / columns);
                };
        grid.widthProperty().addListener((o, a, b) -> layout.run());
        layout.run();
        getChildren().add(grid);
    }

    private VBox mixture(Plan p, Mixture m) {
        var box = new VBox(10);
        box.setMinWidth(0);
        box.getStyleClass().add("production-mixture");
        box.getChildren()
                .addAll(
                        label(
                                "Strato " + m.number() + " · miscela da preparare",
                                "production-section-title"),
                        label(
                                m.count()
                                        + " pesate · "
                                        + p.product().code()
                                        + " · composizione v"
                                        + p.reference().compositionVersion(),
                                "muted-label"),
                        label(number(m.prepared()) + " g", "production-metric-value"));
        var grid = new GridPane();
        grid.setHgap(10);
        grid.setVgap(9);
        var col = new ColumnConstraints();
        col.setPercentWidth(60);
        var quota = new ColumnConstraints();
        quota.setPercentWidth(15);
        var mass = new ColumnConstraints();
        mass.setPercentWidth(25);
        grid.getColumnConstraints().setAll(col, quota, mass);
        grid.addRow(
                0,
                label("Polvere", "muted-label"),
                label("Quota", "muted-label"),
                label("Da pesare", "muted-label"));
        int n = 1;
        for (var w :
                m.powders().stream()
                        .sorted(
                                Comparator.comparing(
                                        w ->
                                                catalogues
                                                        .powders()
                                                        .revisions()
                                                        .getOrDefault(
                                                                w.revisionId(),
                                                                PowderAppearance.unknown(
                                                                        w.revisionId(), w.code())),
                                        PowderAppearance.order()))
                        .toList())
            grid.addRow(
                    n++,
                    PowderCells.badge(
                            w.code(),
                            catalogues
                                    .powders()
                                    .revisions()
                                    .getOrDefault(
                                            w.revisionId(),
                                            PowderAppearance.unknown(w.revisionId(), w.code()))
                                    .color()),
                    label(
                            w.percentage().stripTrailingZeros().toPlainString() + "%",
                            "production-powder-code"),
                    label(number(w.grams()) + " g", "production-field-label"));
        box.getChildren()
                .addAll(
                        grid,
                        label(
                                "Da dosare: " + number(m.needed()) + " g · preparazione +0,5%",
                                "muted-label"));
        return box;
    }

    private static Label label(String text, String style) {
        return TechnicalUi.label(text, style);
    }

    private static String plain(BigDecimal n) {
        return n == null ? "—" : n.stripTrailingZeros().toPlainString().replace('.', ',');
    }
}
