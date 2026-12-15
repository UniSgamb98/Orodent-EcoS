package com.orodent.ecos.statistiche.features.sales.dashboard.repository;

import com.orodent.ecos.statistiche.features.sales.dashboard.model.MonthlySales;
import com.orodent.ecos.statistiche.features.sales.dashboard.model.SalesFilter;
import com.orodent.ecos.statistiche.features.sales.dashboard.model.SalesRankingItem;
import com.orodent.ecos.statistiche.features.sales.dashboard.model.SalesSummary;
import com.orodent.ecos.statistiche.features.sales.dashboard.model.TopCustomerHistory;
import com.orodent.ecos.statistiche.features.sales.projection.model.DailyMetricValue;
import com.orodent.ecos.statistiche.features.sales.projection.model.DailyRevenueValue;
import com.orodent.ecos.statistiche.features.sales.projection.model.SalesDataCoverage;

import java.util.List;
import java.util.Optional;

public interface SalesStatisticsRepository {

    List<Integer> findAvailableYears();

    List<TopCustomerHistory> loadTopCustomerHistory(int selectedYear, int limit);

    Optional<SalesDataCoverage> loadDataCoverage(int year);

    List<DailyRevenueValue> loadDailyRevenueHistory(int fromYear, int toYear);

    List<DailyMetricValue> loadDailyQuantityHistory(int fromYear, int toYear);

    List<DailyMetricValue> loadDailyDocumentHistory(int fromYear, int toYear);

    SalesSummary loadSummary(SalesFilter filter);

    default java.util.Map<Integer, SalesSummary> loadAnnualSummaries(List<Integer> years) {
        var summaries = new java.util.LinkedHashMap<Integer, SalesSummary>();
        for (int year : years) summaries.put(year, loadSummary(SalesFilter.wholeYear(year)));
        return java.util.Map.copyOf(summaries);
    }

    List<MonthlySales> loadMonthlySales(SalesFilter filter);

    List<SalesRankingItem> loadTopCustomers(SalesFilter filter, int limit);

    List<SalesRankingItem> loadTopProducts(SalesFilter filter, int limit);
}
