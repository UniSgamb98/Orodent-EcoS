package com.orodent.ecos.statistiche.features.sales.products.service;

import static org.junit.jupiter.api.Assertions.*;

import com.orodent.ecos.statistiche.features.sales.products.model.*;
import com.orodent.ecos.statistiche.features.sales.products.repository.*;

import org.junit.jupiter.api.Test;

import java.sql.*;
import java.time.*;
import java.util.*;

class ProductLazyLoadingTest {
    @Test
    void deferredGroupDetailsMatchEagerHistoryForEveryGroupingAndKeepDiscontinuedCodes()
            throws Exception {
        Class.forName("org.apache.derby.jdbc.EmbeddedDriver");
        String url = "jdbc:derby:memory:lazy" + UUID.randomUUID().toString().replace("-", "");
        try (var anchor = DriverManager.getConnection(url + ";create=true")) {
            try (var sql = anchor.createStatement()) {
                sql.executeUpdate("CREATE SCHEMA ANAGRAFICHE");
                sql.executeUpdate(
                        "CREATE TABLE ANAGRAFICHE.CLIENTI (codice_cliente VARCHAR(20) PRIMARY KEY,"
                                + " ragione_sociale VARCHAR(100))");
                sql.executeUpdate(
                        "INSERT INTO ANAGRAFICHE.CLIENTI VALUES ('C1','Cliente Uno'),('C2','Cliente"
                                + " Due')");
                sql.executeUpdate("CREATE SCHEMA VENDITE");
                sql.executeUpdate(
                        "CREATE TABLE VENDITE.VENDITE_DETTAGLIO (codice_prodotto VARCHAR(30),"
                            + " descrizione_prodotto VARCHAR(100), data_vendita DATE,"
                            + " codice_cliente VARCHAR(20), documento_id VARCHAR(20),"
                            + " tipo_operazione VARCHAR(20), importo_netto DECIMAL(15,2), quantita"
                            + " DECIMAL(15,3))");
                sql.executeUpdate(
                        "INSERT INTO VENDITE.VENDITE_DETTAGLIO VALUES ('ZR9812MSTA2','Vecchio"
                            + " formato',DATE('2023-01-01'),'C1','D1','VENDITA',90,9),('ZR9818MSTA2','Thor"
                            + " A2',DATE('2024-02-29'),'C1','D1','VENDITA',100,10),('ZR9818MSTA2','Thor"
                            + " A2',DATE('2025-01-01'),'C1','D1','VENDITA',100,10),('ZR9818MSTA3','Thor"
                            + " A3',DATE('2025-02-01'),'C1','D1','VENDITA',200,20),('ZR9818MSTA2','Thor"
                            + " A2',DATE('2026-01-01'),'C1','D1','VENDITA',100,10),('ZR9818MSTA2','Thor"
                            + " A2',DATE('2026-01-01'),'C1','D1','VENDITA',50,5),('ZR9818MSTA3','Thor"
                            + " A3',DATE('2026-01-02'),'C1','D1','VENDITA',80,8),('ZR9818MSTA2','Thor"
                            + " A2',DATE('2026-01-03'),'C2','D1','VENDITA',60,6),('ZR9818MSTA2','Thor"
                            + " A2',DATE('2026-02-01'),'C1','R1','RESO',30,3),('ZR9818MSTA2','Thor"
                            + " A2',DATE('2026-03-01'),'C1','N1','NOTA_CREDITO',-20,-2),('ZR9818MSTA2','Thor"
                            + " A2',DATE('2026-12-31'),'C1','D9','VENDITA',900,90),('ALTRO','Descrizione"
                            + " A',DATE('2026-01-01'),'C1','D1','VENDITA',10,1),('ALTRO','Descrizione"
                            + " Z',DATE('2026-01-01'),'C1','D1','VENDITA',20,2)");
            }
            var service =
                    new ProductAnalysisService(
                            () -> {
                                try {
                                    return DriverManager.getConnection(url);
                                } catch (SQLException failure) {
                                    throw new IllegalStateException(failure);
                                }
                            },
                            Runnable::run,
                            ProductAnalysisRepositoryImpl::new,
                            Clock.fixed(Instant.parse("2026-07-14T12:00:00Z"), ZoneOffset.UTC));
            var repository = new ProductAnalysisRepositoryImpl(anchor);
            var calculator = new ProductAnalysisCalculator();
            for (int year : List.of(2024, 2026))
                for (ProductGrouping grouping : ProductGrouping.values()) {
                    var actual = service.load(year, grouping).join();
                    var metadata = actual.snapshot();
                    var eager =
                            new ProductSalesSnapshot(
                                    metadata.years(),
                                    year,
                                    metadata.reference(),
                                    metadata.dataFrom(),
                                    repository.loadSales(
                                            LocalDate.of(2023, 1, 1), LocalDate.of(year, 12, 31)));
                    var expected = calculator.overview(eager, grouping);
                    assertEquals(expected.groups(), actual.groups());
                    assertEquals(expected.classifiedTotals(), actual.classifiedTotals());
                    assertEquals(expected.unclassified(), actual.unclassified());
                    assertEquals(expected.unclassifiedTotals(), actual.unclassifiedTotals());
                    assertTrue(
                            metadata.sales().stream()
                                    .allMatch(row -> row.date().getYear() >= year - 1));
                    for (var group : actual.groups()) {
                        var detail = service.detail(metadata, group).join();
                        var old = calculator.detail(eager, group);
                        assertEquals(old.monthly(), detail.monthly());
                        assertEquals(old.customers(), detail.customers());
                        assertEquals(old.variants(), detail.variants());
                        assertEquals(old.pace(), detail.pace());
                        assertEquals(old.monthlyProjections(), detail.monthlyProjections());
                        assertTrue(
                                detail.snapshot().sales().stream()
                                        .allMatch(
                                                row ->
                                                        new ProductCodeParser()
                                                                .parse(row.code())
                                                                .map(group.key()::matches)
                                                                .orElse(false)));
                        if (new ProductCodeParser()
                                .parse("ZR9812MSTA2")
                                .map(group.key()::matches)
                                .orElse(false))
                            assertTrue(
                                    detail.snapshot().sales().stream()
                                            .anyMatch(row -> row.date().getYear() == 2023));
                    }
                }
        } finally {
            try {
                DriverManager.getConnection(url + ";drop=true");
            } catch (SQLException expected) {
                if (!"08006".equals(expected.getSQLState())) throw expected;
            }
        }
    }
}
