package com.orodent.ecos.statistiche.features.sales.products.repository;

import com.orodent.ecos.statistiche.features.sales.products.model.ProductSale;
import com.orodent.ecos.statistiche.features.sales.projection.model.SalesDataCoverage;

import java.time.LocalDate;
import java.util.List;

public interface ProductAnalysisRepository {
    List<Integer> findYears();

    SalesDataCoverage loadCoverage();

    List<ProductSale> loadSales(LocalDate from, LocalDate through);

    List<ProductSale> loadOverviewSales(LocalDate from, LocalDate through);

    List<String> loadCodes(LocalDate from, LocalDate through);

    List<ProductSale> loadSales(LocalDate from, LocalDate through, List<String> codes);
}
