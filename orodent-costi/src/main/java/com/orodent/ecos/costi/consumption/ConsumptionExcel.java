package com.orodent.ecos.costi.consumption;

import com.orodent.ecos.core.csv.CsvExportMapper;
import com.orodent.ecos.core.xlsx.XlsxWorkbook;
import com.orodent.ecos.core.xlsx.XlsxWorkbook.*;
import com.orodent.ecos.costi.consumption.Consumption.*;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.*;

/**
 * A complete export of the calculated tab, independent of subsequent UI edits or database writes.
 */
public final class ConsumptionExcel {
    private ConsumptionExcel() {}

    public record Data(
            Analysis analysis,
            String scope,
            List<Series> series,
            Set<Long> visible,
            List<ExcelHistory.Match> history,
            List<PlanLine> plan,
            List<Contribution> contributions,
            LocalDate productionDate,
            Map<Long, BigDecimal> required,
            Metric metric) {
        public Data {
            series = List.copyOf(series);
            visible = Set.copyOf(visible);
            history = List.copyOf(history);
            plan = List.copyOf(plan);
            contributions = List.copyOf(contributions);
            required = required == null ? null : Map.copyOf(required);
        }
    }

    public static XlsxWorkbook workbook(Data data) {
        Analysis analysis = data.analysis();
        Request request = analysis.request();
        var sheets = new ArrayList<Sheet>();
        sheets.add(
                new Sheet(
                        "Parametri",
                        columns("Parametro", "Valore"),
                        List.of(
                                row("Ambito", data.scope()),
                                row("Storico dal", request.from()),
                                row("Storico al", request.through()),
                                row("Data di riferimento", request.today()),
                                row("Previsione dal", request.today().plusDays(1)),
                                row("Previsione al", request.today().plusDays(request.horizon())),
                                row("Previsione, giorni", request.horizon()),
                                row("Calendario", request.calendar().toString()),
                                row(
                                        "Giorni dello storico",
                                        Consumption.days(
                                                request.from(),
                                                request.through(),
                                                request.calendar())),
                                row(
                                        "Giorno corrente incluso nello storico",
                                        request.includeToday()),
                                row("Arrivi previsti inclusi", request.includeArrivals()),
                                row("Data produzione simulata", data.productionDate()),
                                row(
                                        "Grafico selezionato",
                                        data.metric() == Metric.CONSUMO
                                                ? "Consumo"
                                                : "Disponibilità"),
                                row(
                                        "Fonti",
                                        data.series().stream()
                                                .map(s -> s.basis().toString())
                                                .distinct()
                                                .reduce((a, b) -> a + ", " + b)
                                                .orElse("")),
                                row(
                                        "Polveri esportate",
                                        data.series().stream()
                                                .map(s -> s.powder().id())
                                                .distinct()
                                                .count()),
                                row(
                                        "Righe Excel incluse",
                                        data.history().stream()
                                                .filter(ExcelHistory.Match::included)
                                                .count()),
                                row(
                                        "Righe Excel da correggere",
                                        data.history().stream().filter(m -> !m.valid()).count()),
                                row(
                                        "Righe Excel fuori periodo",
                                        data.history().stream()
                                                .filter(m -> m.valid() && !m.included())
                                                .count()),
                                row(
                                        "Metodo previsione",
                                        "Media dei consumi per giorno dello storico, applicata ai"
                                                + " giorni futuri del calendario scelto."),
                                row(
                                        "Contenuto",
                                        "Tutte le polveri della fonte selezionata, anche quelle"
                                                + " nascoste nel grafico. La colonna Visibile nel"
                                                + " grafico riporta la selezione."),
                                row(
                                        "Celle vuote",
                                        "Valore non disponibile o non determinabile; uno zero"
                                                + " numerico indica un valore calcolato pari a"
                                                + " zero."))));

        var balanceMapper = ConsumptionCsv.balances(analysis, data.scope(), data.productionDate());
        var balanceColumns =
                new ArrayList<>(columns(balanceMapper.headers().toArray(String[]::new)));
        if (data.required() != null)
            balanceColumns.set(6, new Column("Disponibilità stimata alla produzione (kg)"));
        for (int i : List.of(4, 6, 7, 8, 9, 10, 11, 12, 13, 14))
            balanceColumns.set(i, new Column(balanceColumns.get(i).title(), Format.DECIMAL));
        balanceColumns.addAll(
                columns(
                        "Nome polvere",
                        "Visibile nel grafico",
                        "Previsione completa",
                        "Unità scorta minima impostata",
                        "Valore scorta minima impostata"));
        balanceColumns.add(new Column("Consumo storico ricostruito (kg)", Format.DECIMAL));
        var balances = new ArrayList<List<?>>();
        for (Series s : data.series()) {
            Balance b =
                    data.required() == null
                            ? SupplyProjection.forecast(s, request)
                            : SupplyProjection.order(
                                    s,
                                    request,
                                    data.productionDate(),
                                    data.required().getOrDefault(s.powder().id(), BigDecimal.ZERO));
            var values = new ArrayList<Object>(balanceMapper.map(b));
            Settings policy = s.powder().settings();
            values.addAll(
                    row(
                            s.powder().name(),
                            data.visible().contains(s.powder().id()),
                            s.complete(),
                            policy == null ? null : policy.unit().name(),
                            policy == null ? null : policy.value()));
            var historical =
                    s.daily().headMap(request.through(), true).values().stream()
                            .filter(Objects::nonNull)
                            .toList();
            values.add(
                    historical.isEmpty()
                            ? null
                            : historical.stream().reduce(BigDecimal.ZERO, BigDecimal::add));
            balances.add(values);
        }
        sheets.add(new Sheet("Riepilogo polveri", balanceColumns, balances));

        var pointMapper = ConsumptionCsv.points();
        var pointColumns = new ArrayList<>(columns(pointMapper.headers().toArray(String[]::new)));
        pointColumns.set(4, new Column("Consumo (kg)", Format.DECIMAL));
        pointColumns.set(5, new Column("Disponibilità stimata (kg)", Format.DECIMAL));
        pointColumns.addAll(
                columns(
                        "Periodo",
                        "Visibile nel grafico",
                        "Arrivi inclusi del giorno (kg)",
                        "Disponibilità dopo il piano (kg)"));
        var points = new ArrayList<List<?>>();
        for (var point : ConsumptionCsv.points(analysis, data.series())) {
            var values = new ArrayList<Object>(pointMapper.map(point));
            boolean future = point.date().isAfter(request.today());
            String period =
                    !point.date().isAfter(request.through())
                            ? "Storico"
                            : future ? "Previsione" : "Intervallo tra storico e previsione";
            BigDecimal after =
                    data.required() == null || point.available() == null
                            ? null
                            : point.date().isBefore(data.productionDate())
                                    ? point.available()
                                    : point.available()
                                            .subtract(
                                                    data.required()
                                                            .getOrDefault(
                                                                    point.series().powder().id(),
                                                                    BigDecimal.ZERO));
            values.addAll(
                    row(
                            period,
                            data.visible().contains(point.series().powder().id()),
                            point.series().arrivals().getOrDefault(point.date(), BigDecimal.ZERO),
                            after));
            points.add(values);
        }
        sheets.add(new Sheet("Serie giornaliere", pointColumns, points));
        if (!data.history().isEmpty()) {
            var rows = new ArrayList<List<?>>();
            for (var match : data.history()) {
                var r = match.row();
                rows.add(
                        row(
                                r.line(),
                                r.date(),
                                r.dateText(),
                                r.sourceCode(),
                                r.code(),
                                r.quantity(),
                                r.quantityText(),
                                match.configuration(),
                                match.status(),
                                match.included(),
                                match.valid(),
                                r.error()));
            }
            sheets.add(
                    new Sheet(
                            "Storico Excel",
                            columns(
                                    "Riga",
                                    "Data",
                                    "Data originale",
                                    "Codice Excel",
                                    "Articolo EcoS",
                                    "Quantità",
                                    "Quantità originale",
                                    "Configurazione",
                                    "Esito",
                                    "Inclusa nel calcolo",
                                    "Valida",
                                    "Errore lettura"),
                            rows));
        }
        if (data.required() != null) {
            var rows = new ArrayList<List<?>>();
            int i = 0;
            for (PlanLine line : data.plan()) {
                String code =
                        analysis.snapshot().catalogue().articles().stream()
                                .filter(a -> a.id() == line.articleId())
                                .map(a -> a.code())
                                .findFirst()
                                .orElse("");
                rows.add(
                        row(
                                ++i,
                                code,
                                line.articleId(),
                                line.specificationId(),
                                line.quantity(),
                                data.productionDate()));
            }
            sheets.add(
                    new Sheet(
                            "Piano produzione",
                            columns(
                                    "Riga",
                                    "Articolo",
                                    "Articolo ID",
                                    "Configurazione ID",
                                    "Quantità",
                                    "Data produzione"),
                            rows));
            sheets.add(
                    mapped(
                            "Dettaglio piano",
                            data.contributions(),
                            ConsumptionCsv.contributions()));
        }
        var arrivals = new ArrayList<List<?>>();
        Set<Long> powders = new HashSet<>();
        data.series().forEach(s -> powders.add(s.powder().id()));
        for (Arrival arrival : analysis.snapshot().arrivals())
            if (powders.contains(arrival.powderId())) {
                String code =
                        data.series().stream()
                                .filter(s -> s.powder().id() == arrival.powderId())
                                .findFirst()
                                .orElseThrow()
                                .powder()
                                .code();
                boolean included =
                        request.includeArrivals()
                                && arrival.expected() != null
                                && !arrival.expected().isBefore(request.today())
                                && !arrival.expected()
                                        .isAfter(request.today().plusDays(request.horizon()));
                arrivals.add(
                        row(
                                arrival.orderId(),
                                arrival.order(),
                                arrival.position(),
                                code,
                                arrival.expected(),
                                arrival.quantity(),
                                included));
            }
        sheets.add(
                new Sheet(
                        "Arrivi previsti",
                        columns(
                                "Ordine ID",
                                "Ordine",
                                "Posizione",
                                "Polvere",
                                "Consegna prevista",
                                "Quantità (kg)",
                                "Inclusi nella previsione"),
                        arrivals));
        var warnings = new ArrayList<List<?>>();
        analysis.warnings().forEach(w -> warnings.add(row(w)));
        warnings.add(
                row(
                        "Consumi teorici e disponibilità stimate a partire dalle giacenze"
                                + " dichiarate manualmente. Nessuna produzione o giacenza viene"
                                + " modificata dall'esportazione."));
        if (data.scope().equals("STORICO_EXCEL"))
            warnings.add(
                    row(
                            "Storico Excel: configurazioni predefinite attualmente approvate."
                                    + " Produzioni e vendite già registrate non sono sommate."));
        sheets.add(new Sheet("Avvisi", columns("Avviso"), warnings));
        return new XlsxWorkbook(sheets);
    }

    private static List<?> row(Object... values) {
        return Arrays.asList(values);
    }

    private static List<Column> columns(String... titles) {
        return Arrays.stream(titles).map(Column::new).toList();
    }

    private static <T> Sheet mapped(String name, List<T> rows, CsvExportMapper<T> mapper) {
        return new Sheet(
                name,
                columns(mapper.headers().toArray(String[]::new)),
                rows.stream().map(mapper::map).toList());
    }
}
