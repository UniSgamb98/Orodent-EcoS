package com.orodent.ecos.costi.consumption;

import com.orodent.ecos.costi.consumption.Consumption.*;
import com.orodent.ecos.costi.view.PriceFormats;
import com.orodent.ecos.module.view.PowderCells;

import javafx.beans.property.ReadOnlyStringWrapper;
import javafx.scene.control.*;
import javafx.scene.layout.*;

import java.math.BigDecimal;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.function.Function;

/** Clipboard preview and consumption results, using the same period controls as the other tabs. */
public final class ExcelHistoryView extends VBox {
    public final TextArea input = new TextArea();
    public final Button paste = button("Incolla da Excel", "paste"),
            period = button("Usa periodo delle righe", "period"),
            calculate = button("Calcola consumi", "calculate"),
            clear = button("Svuota", "clear");
    public final TableView<ExcelHistory.Match> preview = new TableView<>();
    public final TableView<Balance> balances = new TableView<>();
    public final PowderChart chart = new PowderChart();
    public final ComboBox<Metric> metric = new ComboBox<>();
    private final FlowPane legends = new FlowPane(10, 6);
    private final Map<Long, CheckBox> enabled = new HashMap<>();
    private final Label feedback = new Label("Incolla la selezione Excel per iniziare."),
            summary = new Label();
    private final TextArea warnings = new TextArea();
    private final ProgressIndicator progress = new ProgressIndicator();
    private Runnable changed = () -> {};

    public ExcelHistoryView() {
        super(10);
        setId("consumption-excel");
        var instruction =
                new Label(
                        "Copia da Excel le colonne Data → Codice articolo → Quantità. Il trattino"
                            + " finale del codice viene rimosso; le colonne successive sono"
                            + " ignorate. Periodo e previsione si impostano in alto.");
        instruction.setWrapText(true);
        input.setId("consumption-excel-input");
        input.setPrefRowCount(5);
        input.setWrapText(false);
        input.setPromptText("10/12/2026\tZR9816MSTA1-\t48\n10/12/2026\tZR9820MSTA1-\t32");
        input.setStyle("-fx-font-family: monospace;");
        progress.setId("consumption-excel-progress");
        progress.setPrefSize(22, 22);
        progress.setVisible(false);
        progress.setManaged(false);
        feedback.setWrapText(true);
        feedback.setId("consumption-excel-feedback");
        summary.setWrapText(true);
        summary.setId("consumption-excel-summary");
        preview.setId("consumption-excel-preview");
        preview.setPrefHeight(190);
        preview.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY_FLEX_LAST_COLUMN);
        column("Riga", 50, m -> "" + m.row().line());
        column(
                "Data",
                95,
                m ->
                        m.row().date() == null
                                ? m.row().dateText()
                                : m.row().date().format(DateTimeFormatter.ofPattern("dd/MM/yyyy")));
        column("Codice Excel", 160, m -> m.row().sourceCode());
        column("Articolo EcoS", 160, m -> m.row().code());
        column(
                "Quantità",
                80,
                m ->
                        m.row().quantity() == null
                                ? m.row().quantityText()
                                : PriceFormats.number(m.row().quantity(), 0, 0));
        column("Configurazione", 150, ExcelHistory.Match::configuration);
        column("Esito", 300, ExcelHistory.Match::status);
        preview.setRowFactory(
                t ->
                        new TableRow<>() {
                            @Override
                            protected void updateItem(ExcelHistory.Match row, boolean empty) {
                                super.updateItem(row, empty);
                                setStyle(
                                        !empty && row != null && !row.valid()
                                                ? "-fx-background-color: #fff0ef;"
                                                : "");
                            }
                        });
        var source =
                new TitledPane(
                        "Dati incollati e riconoscimento articoli", new VBox(8, input, preview));
        source.setAnimated(false);
        source.setExpanded(true);
        metric.getItems().setAll(Metric.values());
        metric.setValue(Metric.CONSUMO);
        metric.setConverter(
                new javafx.util.StringConverter<>() {
                    public String toString(Metric value) {
                        return value == null
                                ? ""
                                : value == Metric.CONSUMO ? "Consumo" : "Disponibilità";
                    }

                    public Metric fromString(String value) {
                        return null;
                    }
                });
        chart.setId("consumption-excel-chart");
        balances.setId("consumption-excel-balances");
        balances.setPrefHeight(250);
        ConsumptionView.setup(balances);
        warnings.setId("consumption-excel-warnings");
        warnings.setEditable(false);
        warnings.setWrapText(true);
        warnings.setPrefRowCount(3);
        var note =
                new Label(
                        "Dati temporanei: il calcolo usa le configurazioni predefinite attualmente"
                            + " approvate. Nessuna produzione o giacenza viene modificata.");
        note.setWrapText(true);
        getChildren()
                .addAll(
                        instruction,
                        new FlowPane(8, 6, paste, period, calculate, clear, progress),
                        source,
                        feedback,
                        summary,
                        new HBox(10, new Label("Grafico"), metric),
                        legends,
                        chart,
                        balances,
                        warnings,
                        note);
    }

    public void onChanged(Runnable action) {
        changed = action;
    }

    public void message(String text) {
        feedback.setText(text);
    }

    public void busy(boolean value) {
        progress.setVisible(value);
        progress.setManaged(value);
        calculate.setDisable(value || input.getText().isBlank());
        period.setDisable(value || input.getText().isBlank());
    }

    public void clearResults() {
        preview.getItems().clear();
        balances.getItems().clear();
        legends.getChildren().clear();
        enabled.clear();
        chart.show(null, List.of(), metric.getValue());
        summary.setText("");
        warnings.clear();
    }

    public void show(ExcelHistory.Result result) {
        preview.getItems().setAll(result.rows());
        Analysis analysis = result.analysis();
        warnings.setText(String.join("\n", analysis.warnings()));
        long included = result.rows().stream().filter(ExcelHistory.Match::included).count();
        long invalid = result.rows().stream().filter(row -> !row.valid()).count();
        long outside = result.rows().size() - included - invalid;
        BigDecimal consumed =
                analysis.series().stream()
                        .flatMap(s -> s.daily().entrySet().stream())
                        .filter(e -> !e.getKey().isAfter(analysis.request().through()))
                        .map(Map.Entry::getValue)
                        .filter(Objects::nonNull)
                        .reduce(BigDecimal.ZERO, BigDecimal::add);
        summary.setText(
                included
                        + " righe incluse · "
                        + invalid
                        + " da correggere · "
                        + outside
                        + " fuori periodo · "
                        + PriceFormats.number(consumed, 0, 3)
                        + " kg ricostruiti"
                        + (analysis.series().stream().anyMatch(s -> !s.complete())
                                ? " · Previsione incompleta o non determinabile"
                                : ""));
        legends.getChildren().clear();
        enabled.clear();
        for (Series s :
                analysis.series().stream()
                        .sorted(
                                Comparator.comparing(
                                        v -> v.powder().appearance(),
                                        com.orodent.ecos.core.PowderAppearance.order()))
                        .toList()) {
            boolean used = s.daily().values().stream().anyMatch(v -> v != null && v.signum() > 0);
            if (!used) continue;
            var check = new CheckBox(s.powder().code());
            check.setSelected(true);
            check.setId("consumption-excel-powder-" + s.powder().id());
            PowderCells.color(check, s.powder().color());
            check.setOnAction(e -> changed.run());
            enabled.put(s.powder().id(), check);
            legends.getChildren().add(check);
        }
        render(analysis);
    }

    public List<Series> selected(Analysis analysis) {
        return analysis.series().stream()
                .filter(
                        s ->
                                enabled.containsKey(s.powder().id())
                                        && enabled.get(s.powder().id()).isSelected())
                .sorted(
                        Comparator.comparing(
                                s -> s.powder().appearance(),
                                com.orodent.ecos.core.PowderAppearance.order()))
                .toList();
    }

    public void render(Analysis analysis) {
        var selected = selected(analysis);
        chart.show(analysis, selected, metric.getValue());
        balances.getItems()
                .setAll(
                        selected.stream()
                                .map(s -> SupplyProjection.forecast(s, analysis.request()))
                                .toList());
    }

    private void column(String text, double width, Function<ExcelHistory.Match, String> value) {
        var c = new TableColumn<ExcelHistory.Match, String>(text);
        c.setPrefWidth(width);
        c.setCellValueFactory(row -> new ReadOnlyStringWrapper(value.apply(row.getValue())));
        preview.getColumns().add(c);
    }

    private static Button button(String text, String suffix) {
        var b = new Button(text);
        b.setId("consumption-excel-" + suffix);
        return b;
    }
}
