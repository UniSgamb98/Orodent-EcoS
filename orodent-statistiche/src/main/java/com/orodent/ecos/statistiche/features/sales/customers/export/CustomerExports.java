package com.orodent.ecos.statistiche.features.sales.customers.export;

import com.orodent.ecos.core.csv.*;
import com.orodent.ecos.core.xlsx.XlsxWorkbook;
import com.orodent.ecos.core.xlsx.XlsxWorkbook.*;
import com.orodent.ecos.statistiche.features.sales.analysis.model.CustomerAnalysisItem;
import com.orodent.ecos.statistiche.features.sales.customers.model.*;
import com.orodent.ecos.statistiche.features.sales.projection.model.*;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.*;

/** Maps the displayed snapshot; exporting never queries or recalculates customer statistics. */
public final class CustomerExports {
    private CustomerExports() {}

    public record CustomerList(String scope, List<String> headers, List<List<?>> rows) {
        public CustomerList {
            headers = List.copyOf(headers);
            rows =
                    rows.stream()
                            .<List<?>>map(
                                    row ->
                                            (List<?>)
                                                    Collections.unmodifiableList(
                                                            new ArrayList<>(row)))
                            .toList();
        }

        public CsvExportMapper<List<?>> mapper() {
            return new CsvExportMapper<>() {
                public List<String> headers() {
                    return headers;
                }

                public List<?> map(List<?> row) {
                    return row;
                }
            };
        }
    }

    public static CustomerList customers(String scope, List<CustomerAnalysisItem> customers) {
        return new CustomerList(
                scope,
                List.of("Codice", "Ragione sociale", "Fatturato (€)", "Quantità", "PriceList"),
                customers.stream()
                        .<List<?>>map(
                                c ->
                                        row(
                                                c.code(),
                                                c.name(),
                                                c.revenue(),
                                                c.quantity(),
                                                c.priceList()))
                        .toList());
    }

    public static CustomerList followUp(
            String scope, List<CustomerFollowUpItem> customers, CustomerFrequencyBasis basis) {
        return new CustomerList(
                scope,
                List.of(
                        "Codice",
                        "Cliente",
                        "Ultimo ordine",
                        "Recenza (giorni)",
                        basis + " (giorni)",
                        "Ritardo (giorni)",
                        "Intervalli di acquisto",
                        "Storico limitato"),
                customers.stream()
                        .<List<?>>map(
                                c ->
                                        row(
                                                c.customer().code(),
                                                c.customer().name(),
                                                c.lastPurchase(),
                                                c.recencyDays(),
                                                basis.days(c.frequency()),
                                                c.delay(basis),
                                                c.frequency().intervals(),
                                                c.frequency().intervals() < 3))
                        .toList());
    }

    public static String fileCode(String code) {
        return code.replaceAll("[^\\p{L}\\p{N}._-]", "_");
    }

    public static CustomerDetailData withMonthly(
            CustomerDetailData data, List<CustomerMonthlyValue> monthly) {
        return new CustomerDetailData(
                data.detail(),
                data.yearly(),
                monthly,
                data.products(),
                data.trend(),
                data.projection(),
                data.monthlyProjections());
    }

    public static XlsxWorkbook workbook(
            CustomerDetailData data, int comparisonYears, LocalDateTime exportedAt) {
        var c = data.detail();
        var p = data.projection();
        var trend = data.trend().summary();
        var summary = new ArrayList<List<?>>();
        summary.addAll(
                List.of(
                        row("Codice cliente", c.code()),
                        row("Ragione sociale", c.name()),
                        row("Anno selezionato", p.year()),
                        row("Esportato il", exportedAt.toString()),
                        row("Anni precedenti nel confronto mensile", comparisonYears),
                        row("Paese", c.country()),
                        row("Categoria", c.category()),
                        row("PriceList", c.priceList()),
                        row("Agente", c.agent()),
                        row("Tipo cliente", c.customerType()),
                        row("Fatturato (€)", c.revenue()),
                        row("Quantità (unità)", c.quantity()),
                        row("Documenti", c.documents()),
                        row("Valore medio documento (€)", c.averageDocumentValue()),
                        row("Quantità media documento (unità)", c.averageDocumentQuantity()),
                        row("Frequenza media (giorni)", c.averageFrequencyDays()),
                        row("Frequenza tipica (giorni)", c.typicalFrequencyDays()),
                        row("Primo acquisto nell'anno", c.firstPurchase()),
                        row("Ultimo acquisto", c.lastPurchase()),
                        row("Recenza (giorni)", c.daysSinceLastPurchase()),
                        row("Stato trend", trend.status().label()),
                        row("Spiegazione trend", trend.explanation()),
                        row("Fatturato annuo proiettato (€)", p.projectedAnnualRevenue()),
                        row("Residuo previsto (€)", p.projectedRemainingRevenue()),
                        row("Fatturato registrato per la proiezione (€)", p.actualRevenue()),
                        row("Metodo proiezione", method(p.method())),
                        row("Affidabilità proiezione", p.confidence().label()),
                        row("Anni storici per la proiezione", p.historicalYears()),
                        row("Dati disponibili dal", p.dataFrom()),
                        row("Dati disponibili al", p.dataThrough()),
                        row(
                                "Nota",
                                "I valori previsti sono stime. Le celle vuote indicano dati o"
                                    + " confronti non disponibili; zero indica un valore calcolato"
                                    + " nullo.")));
        var comparisons = new ArrayList<List<?>>();
        comparisons.add(comparison("Ultimi 12 mesi completi", trend.rolling()));
        comparisons.add(comparison("Anno a pari data", trend.annual()));
        var forecasts = new ArrayList<List<?>>();
        forecast(forecasts, "Fatturato (€)", data.monthlyProjections().revenue());
        forecast(forecasts, "Quantità (unità)", data.monthlyProjections().quantity());
        return new XlsxWorkbook(
                List.of(
                        sheet("Riepilogo", cols("Informazione", "Valore"), summary),
                        sheet(
                                "Trend recente",
                                List.of(
                                        col("Confronto"),
                                        col("Dal"),
                                        col("Al"),
                                        col("Precedente dal"),
                                        col("Precedente al"),
                                        money("Fatturato attuale (€)"),
                                        money("Fatturato precedente (€)"),
                                        percent("Variazione fatturato"),
                                        decimal("Quantità attuale"),
                                        decimal("Quantità precedente"),
                                        percent("Variazione quantità"),
                                        integer("Ordini attuali"),
                                        integer("Ordini precedenti"),
                                        percent("Variazione ordini"),
                                        col("Storico completo"),
                                        col("Confronto preliminare")),
                                comparisons),
                        sheet(
                                "Ordini mensili",
                                List.of(
                                        integer("Anno"),
                                        integer("Mese"),
                                        integer("Ordini"),
                                        decimal("Media mobile 3 mesi")),
                                data.trend().points().stream()
                                        .<List<?>>map(
                                                t ->
                                                        row(
                                                                t.year(),
                                                                t.month(),
                                                                t.orders(),
                                                                t.movingAverage()))
                                        .toList()),
                        sheet(
                                "Storico annuale",
                                List.of(
                                        integer("Anno"),
                                        money("Fatturato registrato (€)"),
                                        decimal("Quantità"),
                                        integer("Documenti"),
                                        money("Valore medio documento (€)"),
                                        decimal("Quantità media documento"),
                                        money("Totale annuo proiettato (€)"),
                                        money("Residuo previsto (€)")),
                                data.yearly().stream()
                                        .<List<?>>map(
                                                y ->
                                                        row(
                                                                y.year(),
                                                                y.revenue(),
                                                                y.quantity(),
                                                                y.documents(),
                                                                y.averageDocumentValue(),
                                                                y.averageDocumentQuantity(),
                                                                y.year() == p.year()
                                                                        ? p.projectedAnnualRevenue()
                                                                        : null,
                                                                y.year() == p.year()
                                                                        ? p
                                                                                .projectedRemainingRevenue()
                                                                        : null))
                                        .toList()),
                        sheet(
                                "Andamento mensile",
                                List.of(
                                        integer("Anno"),
                                        integer("Mese"),
                                        money("Fatturato registrato (€)"),
                                        decimal("Quantità"),
                                        integer("Documenti")),
                                data.monthly().stream()
                                        .<List<?>>map(
                                                m ->
                                                        row(
                                                                m.year(),
                                                                m.month(),
                                                                m.revenue(),
                                                                m.quantity(),
                                                                m.documents()))
                                        .toList()),
                        sheet(
                                "Proiezioni mensili",
                                List.of(
                                        col("Metrica"),
                                        integer("Anno"),
                                        integer("Mese"),
                                        decimal("Registrato"),
                                        decimal("Residuo previsto (stima)"),
                                        decimal("Totale proiettato (stima)"),
                                        col("Metodo"),
                                        col("Affidabilità"),
                                        integer("Anni storici"),
                                        col("Dati dal"),
                                        col("Dati al")),
                                forecasts),
                        sheet(
                                "Prodotti",
                                List.of(
                                        col("Codice"),
                                        col("Descrizione"),
                                        money("Fatturato (€)"),
                                        decimal("Quantità")),
                                data.products().stream()
                                        .<List<?>>map(
                                                v ->
                                                        row(
                                                                v.code(),
                                                                v.description(),
                                                                v.revenue(),
                                                                v.quantity()))
                                        .toList())));
    }

    private static List<?> comparison(String name, CustomerTrendComparison t) {
        return row(
                name,
                t.period().from(),
                t.period().through(),
                t.period().previousFrom(),
                t.period().previousThrough(),
                t.current().revenue(),
                t.previous().revenue(),
                ratio(t.revenueChangePercentage()),
                t.current().quantity(),
                t.previous().quantity(),
                ratio(t.quantityChangePercentage()),
                t.current().orders(),
                t.previous().orders(),
                ratio(t.orderChangePercentage()),
                t.completeHistory(),
                t.preliminary());
    }

    private static BigDecimal ratio(BigDecimal percent) {
        return percent == null ? null : percent.movePointLeft(2);
    }

    private static void forecast(List<List<?>> rows, String metric, MonthlyProjection p) {
        if (p == null) return;
        var annual = p.annual();
        for (var point : p.points())
            rows.add(
                    row(
                            metric,
                            annual.year(),
                            point.month(),
                            point.actual(),
                            point.remaining(),
                            point.total(),
                            method(annual.method()),
                            annual.confidence().label(),
                            annual.historicalYears(),
                            annual.dataFrom(),
                            annual.dataThrough()));
    }

    private static String method(ProjectionMethod value) {
        return switch (value) {
            case ACTUAL -> "Consuntivo";
            case SEASONAL -> "Stagionale";
            case LINEAR -> "Lineare";
        };
    }

    private static List<?> row(Object... values) {
        return Arrays.asList(values);
    }

    private static Sheet sheet(String name, List<Column> columns, List<List<?>> rows) {
        return new Sheet(name, columns, rows);
    }

    private static Column col(String title) {
        return new Column(title);
    }

    private static Column money(String title) {
        return new Column(title, Format.CURRENCY);
    }

    private static Column decimal(String title) {
        return new Column(title, Format.DECIMAL);
    }

    private static Column integer(String title) {
        return new Column(title, Format.INTEGER);
    }

    private static Column percent(String title) {
        return new Column(title, Format.PERCENT);
    }

    private static List<Column> cols(String... names) {
        return Arrays.stream(names).map(CustomerExports::col).toList();
    }
}
