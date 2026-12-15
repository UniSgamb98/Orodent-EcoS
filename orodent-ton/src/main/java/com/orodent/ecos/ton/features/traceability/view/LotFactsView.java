package com.orodent.ecos.ton.features.traceability.view;

import com.orodent.ecos.ton.features.technical.view.TechnicalUi;
import com.orodent.ecos.ton.features.traceability.model.LotSheet;
import com.orodent.ecos.ton.features.traceability.model.LotSheet.*;

import javafx.application.Platform;
import javafx.geometry.*;
import javafx.scene.Node;
import javafx.scene.control.*;
import javafx.scene.layout.*;

import java.util.*;
import java.util.function.Supplier;

/** Renders prepared lot facts; historical schemas and data formatting belong to the mapper. */
public final class LotFactsView extends ScrollPane {
    private final VBox sheet = box();
    private final Map<String, TitledPane> sections = new HashMap<>();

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
        sections.clear();
        setVvalue(0);
        sheet.getChildren()
                .setAll(
                        label(
                                "Seleziona un articolo e un lotto per consultarne i dati.",
                                "muted-label"));
    }

    public void show(LotSheet facts) {
        clear();
        sheet.getChildren().clear();
        var selected = box();
        if (facts.mixed()) {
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
            facts.profiles().forEach(p -> picker.getItems().add(p.choice()));
            picker.getSelectionModel()
                    .selectedIndexProperty()
                    .addListener(
                            (o, b, a) -> {
                                if (a.intValue() >= 0)
                                    profile(
                                            selected,
                                            facts.profiles().get(a.intValue()),
                                            facts.discCount());
                            });
            sheet.getChildren().addAll(warning, picker);
        } else if (!facts.profiles().isEmpty())
            profile(selected, facts.profiles().getFirst(), facts.discCount());
        sheet.getChildren()
                .addAll(
                        selected,
                        section("productions", "Produzioni", () -> render(facts.productions())),
                        section(
                                "documents",
                                "Etichette e documenti",
                                () -> render(facts.documents())),
                        section(
                                "technical",
                                "Dettagli tecnici",
                                () -> {
                                    var text = readOnly(facts.raw());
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

    private void profile(VBox target, Profile profile, int discs) {
        for (String key :
                List.of("configuration", "identity", "composition", "model", "rules", "firing"))
            sections.remove(key);
        var summary =
                new FlowPane(
                        10,
                        10,
                        metric(
                                "Produzione",
                                profile.summary().produced(),
                                "ton-trace-lot-produced"),
                        metric("Scadenza", profile.summary().expiry(), "ton-trace-lot-expiry"),
                        metric("Dischi nel lotto", Integer.toString(discs), "ton-trace-lot-count"));
        summary.setId("ton-trace-lot-summary");
        var configuration =
                section(
                        "configuration",
                        "Configurazione utilizzata",
                        () -> {
                            var rows = new ArrayList<List<Node>>();
                            for (var ref : profile.configuration()) {
                                var open = new Button("Apri");
                                open.getStyleClass().add("trace-lot-open");
                                open.setAccessibleText("Apri " + ref.element());
                                open.setDisable(!ref.available());
                                open.setOnAction(e -> open(ref.section()));
                                rows.add(
                                        List.of(
                                                label(ref.element(), "trace-section-title"),
                                                label(ref.name(), ""),
                                                label(ref.version(), "muted-label"),
                                                open));
                            }
                            return new VBox(
                                    10,
                                    label(
                                            "Versioni e revisioni effettivamente utilizzate,"
                                                    + " conservate con il lotto.",
                                            "muted-label"),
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
        target.getChildren()
                .setAll(
                        summary,
                        configuration,
                        section(
                                "composition",
                                "Composizione e polveri",
                                () -> render(profile.composition())),
                        section("model", "Modello disco e stampi", () -> render(profile.model())),
                        section(
                                "rules",
                                "Regole di cubatura e marcatura",
                                () -> render(profile.rules())),
                        section("firing", "Cottura", () -> render(profile.firing())),
                        section(
                                "identity",
                                "Anagrafica articolo e prodotto",
                                () -> render(profile.identity())));
        configuration.setExpanded(true);
    }

    private static Node render(Content content) {
        return switch (content) {
            case Text text -> label(text.value(), text.style());
            case Group group -> {
                var box = box();
                box.setSpacing(group.spacing());
                group.items().forEach(item -> box.getChildren().add(render(item)));
                yield box;
            }
            case Fold fold -> lazy(fold.title(), () -> render(fold.content()));
            case Table data -> {
                var rows = new ArrayList<List<Node>>();
                for (var row : data.rows())
                    rows.add(row.stream().map(LotFactsView::render).toList());
                yield table(
                        data.headers(),
                        rows,
                        data.widths().stream().mapToDouble(Double::doubleValue).toArray());
            }
            case Fields fields -> {
                var grid = new GridPane();
                grid.setHgap(16);
                grid.setVgap(8);
                grid.setMaxWidth(Double.MAX_VALUE);
                for (int width : new int[] {42, 58}) {
                    var col = new ColumnConstraints();
                    col.setPercentWidth(width);
                    grid.getColumnConstraints().add(col);
                }
                int i = 0;
                for (var field : fields.items()) {
                    grid.add(label(field.name(), "muted-label"), 0, i);
                    grid.add(
                            field.multiline()
                                    ? readOnly(field.value())
                                    : label(field.value(), "trace-lot-value"),
                            1,
                            i++);
                }
                yield grid;
            }
        };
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
}
