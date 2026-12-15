package com.orodent.ecos.statistiche.features.sales.dashboard.repository;

import static org.junit.jupiter.api.Assertions.*;

import com.orodent.ecos.statistiche.features.sales.dashboard.model.*;

import org.junit.jupiter.api.Test;

import java.sql.*;
import java.time.LocalDate;
import java.util.*;

class SalesStatisticsAggregationTest {
    @Test
    void annualAndFilteredTotalsMatchIndependentQueriesWithRepeatedDocumentsReturnsAndLeapDays()
            throws Exception {
        Class.forName("org.apache.derby.jdbc.EmbeddedDriver");
        String url = "jdbc:derby:memory:summary" + UUID.randomUUID().toString().replace("-", "");
        try (var connection = DriverManager.getConnection(url + ";create=true")) {
            try (var sql = connection.createStatement()) {
                sql.executeUpdate("CREATE SCHEMA VENDITE");
                sql.executeUpdate(
                        "CREATE TABLE VENDITE.VENDITE_DETTAGLIO (data_vendita DATE, codice_cliente"
                            + " VARCHAR(20), documento_id VARCHAR(20), tipo_operazione VARCHAR(20),"
                            + " importo_netto DECIMAL(15,2), quantita DECIMAL(15,3), sconto_importo"
                            + " DECIMAL(15,2))");
                sql.executeUpdate(
                        "INSERT INTO VENDITE.VENDITE_DETTAGLIO VALUES "
                                + "(DATE('2024-02-29'),'C1','D1','VENDITA',100,10,5),"
                                + "(DATE('2024-02-29'),'C1','D1','VENDITA',50,5,NULL),"
                                + "(DATE('2024-03-01'),'C2','D1','VENDITA',20,2,1),"
                                + "(DATE('2025-01-01'),'C1','D1','VENDITA',200,20,10),"
                                + "(DATE('2025-01-02'),'C1','R1','RESO',50,5,2),"
                                + "(DATE('2025-01-03'),'C1','N1','NOTA_CREDITO',-25,-2,NULL),"
                                + "(DATE('2025-01-04'),NULL,NULL,'VENDITA',NULL,NULL,NULL),"
                                + "(DATE('2027-01-01'),'C3','D1','VENDITA',NULL,NULL,NULL)");
            }
            var repository = new SalesStatisticsRepositoryImpl(connection);
            var years = List.of(2027, 2025, 2024, 2020);
            var annual = repository.loadAnnualSummaries(years);
            for (int year : years) {
                SalesFilter filter = SalesFilter.wholeYear(year);
                same(reference(connection, filter), repository.loadSummary(filter));
                same(reference(connection, filter), annual.get(year));
            }
            for (var filter :
                    List.of(
                            new SalesFilter(LocalDate.of(2024, 2, 29), LocalDate.of(2024, 2, 29)),
                            new SalesFilter(LocalDate.of(2025, 1, 2), LocalDate.of(2025, 1, 3)),
                            new SalesFilter(LocalDate.of(2024, 3, 1), LocalDate.of(2025, 1, 2))))
                same(reference(connection, filter), repository.loadSummary(filter));
            assertEquals(1, annual.get(2024).documents());
            assertEquals(2, annual.get(2024).customers());
            assertEquals(
                    0, new java.math.BigDecimal("125").compareTo(annual.get(2025).netRevenue()));
            assertTrue(repository.loadAnnualSummaries(List.of()).isEmpty());
        } finally {
            try {
                DriverManager.getConnection(url + ";drop=true");
            } catch (SQLException expected) {
                if (!"08006".equals(expected.getSQLState())) throw expected;
            }
        }
    }

    private SalesSummary reference(Connection c, SalesFilter range) throws SQLException {
        String[] expressions = {
            "COALESCE(SUM(CASE WHEN tipo_operazione='VENDITA' THEN COALESCE(importo_netto,0) ELSE"
                + " -ABS(COALESCE(importo_netto,0)) END),0)",
            "COALESCE(SUM(CASE WHEN tipo_operazione='VENDITA' THEN quantita ELSE -ABS(quantita)"
                + " END),0)",
            "COUNT(DISTINCT codice_cliente)",
            "COUNT(DISTINCT documento_id)",
            "COALESCE(SUM(sconto_importo),0)"
        };
        var values = new ArrayList<java.math.BigDecimal>();
        for (String expression : expressions)
            try (var statement =
                    c.prepareStatement(
                            "SELECT "
                                    + expression
                                    + " FROM VENDITE.VENDITE_DETTAGLIO WHERE data_vendita BETWEEN ?"
                                    + " AND ?")) {
                statement.setDate(1, java.sql.Date.valueOf(range.from()));
                statement.setDate(2, java.sql.Date.valueOf(range.to()));
                try (var rows = statement.executeQuery()) {
                    rows.next();
                    values.add(rows.getBigDecimal(1));
                }
            }
        return new SalesSummary(
                values.get(0),
                values.get(1),
                values.get(2).intValueExact(),
                values.get(3).intValueExact(),
                values.get(4));
    }

    private void same(SalesSummary expected, SalesSummary actual) {
        assertEquals(0, expected.netRevenue().compareTo(actual.netRevenue()));
        assertEquals(0, expected.quantity().compareTo(actual.quantity()));
        assertEquals(0, expected.totalDiscount().compareTo(actual.totalDiscount()));
        assertEquals(expected.documents(), actual.documents());
        assertEquals(expected.customers(), actual.customers());
    }
}
