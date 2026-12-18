package com.orodent.ecos.costi.consumption;

import com.orodent.ecos.costi.consumption.Consumption.*;
import com.orodent.ecos.module.csv.CsvExportDialog;
import com.orodent.ecos.module.view.*;
import com.orodent.ecos.module.xlsx.XlsxExportDialog;

import javafx.scene.input.Clipboard;
import javafx.stage.Window;

import java.time.LocalDate;
import java.util.concurrent.*;
import java.util.function.*;

/** Coordinates the temporary source independently of database productions and their tab state. */
final class ExcelHistoryController implements AutoCloseable {
    private final ExcelHistoryView view;
    private final ConsumptionService service;
    private final Executor workers;
    private final Supplier<Request> request;
    private final Supplier<Window> owner;
    private final Runnable changed;
    private final FxRequests reads = new FxRequests("Consumi / storico Excel");
    private ExcelHistory.Result result;
    private boolean busy;

    ExcelHistoryController(
            ExcelHistoryView view,
            ConsumptionService service,
            Executor workers,
            Supplier<Request> request,
            BiConsumer<LocalDate, LocalDate> period,
            Supplier<Window> owner,
            Runnable changed) {
        this.view = view;
        this.service = service;
        this.workers = workers;
        this.request = request;
        this.owner = owner;
        this.changed = changed;
        view.input.textProperty().addListener((o, b, a) -> invalidate());
        view.paste.setOnAction(
                e -> {
                    String text = Clipboard.getSystemClipboard().getString();
                    if (text == null || text.isBlank())
                        view.message("Gli appunti non contengono una selezione Excel.");
                    else if (text.length() > ExcelHistory.MAX_CHARS)
                        view.message("Selezione troppo grande: massimo 8 MiB di testo.");
                    else view.input.setText(text);
                });
        view.clear.setOnAction(e -> view.input.clear());
        view.calculate.setOnAction(e -> load());
        view.period.setOnAction(
                e -> {
                    busy = true;
                    controls();
                    String captured = view.input.getText();
                    reads.read(
                            "load",
                            CompletableFuture.supplyAsync(
                                    () -> ExcelHistory.parse(captured), workers),
                            (rows, error) -> {
                                busy = false;
                                if (error != null) view.message(error.getMessage());
                                else if (rows.stream().anyMatch(row -> row.date() == null))
                                    view.message(
                                            "Correggi le date prima di usare il periodo delle"
                                                    + " righe.");
                                else {
                                    LocalDate from =
                                            rows.stream()
                                                    .map(ExcelHistory.Row::date)
                                                    .min(LocalDate::compareTo)
                                                    .orElseThrow();
                                    LocalDate through =
                                            rows.stream()
                                                    .map(ExcelHistory.Row::date)
                                                    .max(LocalDate::compareTo)
                                                    .orElseThrow();
                                    period.accept(from, through);
                                    view.message(
                                            "Periodo impostato dalle righe. Puoi ampliarlo in alto"
                                                    + " per includere giorni senza produzione; lo"
                                                    + " storico deve terminare prima di oggi.");
                                }
                                controls();
                            });
                });
        view.metric.setOnAction(e -> render());
        view.onChanged(this::render);
        view.busy(false);
    }

    void load() {
        Request settings;
        try {
            settings = request.get();
        } catch (RuntimeException error) {
            view.message(error.getMessage());
            return;
        }
        result = null;
        view.clearResults();
        busy = true;
        controls();
        view.message("Riconoscimento articoli e calcolo consumi…");
        reads.read(
                "load",
                service.excel(view.input.getText(), settings),
                (data, error) -> {
                    busy = false;
                    if (error != null) view.message(error.getMessage());
                    else {
                        result = data;
                        view.show(data);
                        view.message(
                                "Calcolo aggiornato · Storico Excel separato dalle produzioni e"
                                        + " dalle vendite registrate.");
                    }
                    controls();
                });
    }

    void invalidate() {
        reads.clear();
        result = null;
        busy = false;
        view.clearResults();
        view.message("Dati o periodo modificati: premi Calcola consumi.");
        controls();
    }

    private void render() {
        if (result != null) view.render(result.analysis());
        controls();
    }

    private void controls() {
        view.busy(busy);
        changed.run();
    }

    boolean ready() {
        return result != null && !busy && !view.selected(result.analysis()).isEmpty();
    }

    boolean excelReady() {
        return result != null && !busy;
    }

    void exportExcel() {
        if (!excelReady()) return;
        var captured = result;
        var visible =
                view.selected(captured.analysis()).stream()
                        .map(s -> s.powder().id())
                        .collect(java.util.stream.Collectors.toSet());
        var data =
                new ConsumptionExcel.Data(
                        captured.analysis(),
                        "STORICO_EXCEL",
                        captured.analysis().series(),
                        visible,
                        captured.rows(),
                        java.util.List.of(),
                        java.util.List.of(),
                        null,
                        null,
                        view.metric.getValue());
        XlsxExportDialog.show(
                owner.get(),
                "Esporta consumi da Excel",
                "consumi-storico-excel.xlsx",
                () -> ConsumptionExcel.workbook(data),
                workers);
    }

    boolean busy() {
        return busy;
    }

    boolean hasInput() {
        return !view.input.getText().isBlank();
    }

    void export(boolean daily) {
        if (!ready()) return;
        Analysis analysis = result.analysis();
        if (daily) {
            busy = true;
            controls();
            var selected = view.selected(analysis);
            reads.read(
                    "export",
                    CompletableFuture.supplyAsync(
                            () -> ConsumptionCsv.points(analysis, selected), workers),
                    (rows, error) -> {
                        busy = false;
                        controls();
                        if (error != null) view.message(error.getMessage());
                        else
                            CsvExportDialog.show(
                                    owner.get(),
                                    "Consumi da Excel",
                                    "Serie teoriche dello storico incollato",
                                    "consumi-excel-giornalieri.csv",
                                    rows,
                                    ConsumptionCsv.points(),
                                    workers);
                    });
        } else
            CsvExportDialog.show(
                    owner.get(),
                    "Consumi da Excel",
                    "Fabbisogni ricostruiti dalla selezione Excel",
                    "fabbisogni-excel.csv",
                    java.util.List.copyOf(view.balances.getItems()),
                    ConsumptionCsv.balances(analysis, "STORICO_EXCEL"),
                    workers);
    }

    @Override
    public void close() {
        reads.close();
        result = null;
    }
}
