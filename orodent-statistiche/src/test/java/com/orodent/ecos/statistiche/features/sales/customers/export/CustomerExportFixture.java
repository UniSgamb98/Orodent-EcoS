package com.orodent.ecos.statistiche.features.sales.customers.export;

import com.orodent.ecos.statistiche.features.sales.analysis.model.*;
import com.orodent.ecos.statistiche.features.sales.customers.model.*;
import com.orodent.ecos.statistiche.features.sales.projection.model.*;

import java.math.BigDecimal;
import java.time.*;
import java.util.*;

public final class CustomerExportFixture {
    private CustomerExportFixture() {}

    public static final LocalDate DATE = LocalDate.of(2026, 12, 2);

    public static CustomerAnalysisItem customer(String code, String name) {
        return new CustomerAnalysisItem(
                code, name, new BigDecimal("1234.56"), new BigDecimal("12.5"), 2, DATE, "26_EU");
    }

    public static CustomerOverviewData overview() {
        var first = customer("0007", "Cliente è; Alfa");
        var second = customer("B2", "Secondo");
        return new CustomerOverviewData(
                new AnalysisPageData<>(
                        List.of(2026, 2025),
                        2026,
                        new AnalysisSummary(
                                new BigDecimal("2469.12"),
                                new BigDecimal("25"),
                                BigDecimal.ZERO,
                                2),
                        List.of(first, second)),
                new CustomerFollowUpData(
                        2026,
                        DATE,
                        List.of(
                                new CustomerFollowUpItem(
                                        first,
                                        DATE.minusDays(50),
                                        50,
                                        new CustomerFrequency(BigDecimal.TEN, BigDecimal.TEN, 4)),
                                new CustomerFollowUpItem(
                                        second,
                                        DATE.minusDays(2),
                                        2,
                                        new CustomerFrequency(
                                                BigDecimal.TEN, BigDecimal.TEN, 4)))));
    }

    public static CustomerDetailData detail() {
        var c =
                new CustomerDetail(
                        "0007",
                        "Cliente è; Alfa",
                        "IT",
                        null,
                        "26_EU",
                        "Mario",
                        "UE",
                        new BigDecimal("1234.56"),
                        new BigDecimal("12.5"),
                        2,
                        new BigDecimal("617.28"),
                        new BigDecimal("6.25"),
                        null,
                        new BigDecimal("50.5"),
                        DATE.minusDays(100),
                        DATE.minusDays(50),
                        50);
        var period =
                new CustomerTrendPeriod(
                        DATE.minusYears(1),
                        DATE,
                        DATE.minusYears(2),
                        DATE.minusYears(1).minusDays(1));
        var totals = new CustomerPeriodTotals(c.revenue(), c.quantity(), 2);
        var missing =
                new CustomerTrendComparison(
                        period,
                        totals,
                        CustomerPeriodTotals.empty(),
                        null,
                        null,
                        null,
                        false,
                        true);
        var annual =
                new CustomerTrendComparison(
                        period,
                        totals,
                        totals,
                        BigDecimal.ZERO,
                        new BigDecimal("25"),
                        new BigDecimal("-50"),
                        true,
                        false);
        var trend =
                new CustomerTrendData(
                        new CustomerTrendSummary(
                                CustomerTrendStatus.INSUFFICIENT_DATA,
                                missing,
                                annual,
                                "Storico incompleto <nota>"),
                        List.of(new CustomerTrendPoint(2026, 11, 2, new BigDecimal("1.5"))));
        var projection =
                new RevenueProjection(
                        2026,
                        c.revenue(),
                        new BigDecimal("265.44"),
                        new BigDecimal("1500"),
                        DATE.minusMonths(11),
                        DATE,
                        ProjectionMethod.SEASONAL,
                        ProjectionConfidence.MEDIUM,
                        3);
        var monthly =
                new MonthlyProjection(
                        MetricProjection.fromRevenue(projection),
                        List.of(
                                new MonthlyProjection.Point(
                                        12, c.revenue(), projection.projectedRemainingRevenue())),
                        true);
        return new CustomerDetailData(
                c,
                List.of(
                        new CustomerYearSummary(2025, new BigDecimal("2000"), BigDecimal.TEN, 1),
                        new CustomerYearSummary(2026, c.revenue(), c.quantity(), 2)),
                List.of(
                        new CustomerMonthlyValue(2025, 12, BigDecimal.ZERO, BigDecimal.ZERO, 0),
                        new CustomerMonthlyValue(2026, 12, c.revenue(), c.quantity(), 2)),
                List.of(new CustomerProductItem("00123", "=1+1", c.revenue(), c.quantity())),
                trend,
                projection,
                new MonthlyProjections(monthly, null));
    }
}
