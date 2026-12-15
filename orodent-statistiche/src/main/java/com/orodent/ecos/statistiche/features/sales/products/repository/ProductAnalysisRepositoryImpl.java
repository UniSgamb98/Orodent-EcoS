package com.orodent.ecos.statistiche.features.sales.products.repository;

import com.orodent.ecos.database.repository.RepositoryException;
import com.orodent.ecos.statistiche.features.sales.products.model.ProductSale;
import com.orodent.ecos.statistiche.features.sales.projection.model.SalesDataCoverage;

import java.sql.*;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

public final class ProductAnalysisRepositoryImpl implements ProductAnalysisRepository {
    private final Connection connection;

    public ProductAnalysisRepositoryImpl(Connection connection) {
        this.connection = connection;
    }

    @Override
    public List<Integer> findYears() {
        try (var statement =
                        connection.prepareStatement(
                                "SELECT DISTINCT YEAR(data_vendita) FROM VENDITE.VENDITE_DETTAGLIO"
                                        + " ORDER BY 1 DESC");
                var result = statement.executeQuery()) {
            List<Integer> years = new ArrayList<>();
            while (result.next()) years.add(result.getInt(1));
            return List.copyOf(years);
        } catch (SQLException failure) {
            throw failure(failure);
        }
    }

    @Override
    public SalesDataCoverage loadCoverage() {
        try (var statement =
                        connection.prepareStatement(
                                "SELECT MIN(data_vendita), MAX(data_vendita) FROM"
                                        + " VENDITE.VENDITE_DETTAGLIO");
                var result = statement.executeQuery()) {
            result.next();
            return result.getDate(1) == null
                    ? null
                    : new SalesDataCoverage(
                            result.getDate(1).toLocalDate(), result.getDate(2).toLocalDate());
        } catch (SQLException failure) {
            throw failure(failure);
        }
    }

    @Override
    public List<ProductSale> loadSales(LocalDate from, LocalDate through) {
        return readSales(from, through, null);
    }

    @Override
    public List<ProductSale> loadOverviewSales(LocalDate from, LocalDate through) {
        // Read comparison rows without the names join or a database-wide sort. Preserve the same
        // document/date/operation aggregates as loadSales; small Java aggregates avoid Derby's
        // external GROUP BY/ORDER BY sort on a result whose documents are often all distinct.
        String sql =
                """
SELECT codice_prodotto, descrizione_prodotto, data_vendita, codice_cliente,
       documento_id, tipo_operazione,
       CASE WHEN tipo_operazione='VENDITA' THEN COALESCE(importo_netto,0)
            ELSE -ABS(COALESCE(importo_netto,0)) END fatturato,
       CASE WHEN tipo_operazione='VENDITA' THEN quantita ELSE -ABS(quantita) END quantita
FROM VENDITE.VENDITE_DETTAGLIO WHERE data_vendita BETWEEN ? AND ?
""";
        var values = new java.util.HashMap<OverviewKey, OverviewAmounts>();
        try (var statement = connection.prepareStatement(sql)) {
            statement.setDate(1, Date.valueOf(from));
            statement.setDate(2, Date.valueOf(through));
            try (var rows = statement.executeQuery()) {
                while (rows.next()) {
                    var key =
                            new OverviewKey(
                                    rows.getString("codice_prodotto"),
                                    rows.getDate("data_vendita").toLocalDate(),
                                    rows.getString("codice_cliente"),
                                    rows.getString("documento_id"),
                                    rows.getString("tipo_operazione"));
                    var amount = values.computeIfAbsent(key, k -> new OverviewAmounts());
                    amount.add(
                            rows.getString("descrizione_prodotto"),
                            rows.getBigDecimal("fatturato"),
                            rows.getBigDecimal("quantita"));
                }
            }
        } catch (SQLException failure) {
            throw failure(failure);
        }
        var strings = java.util.Comparator.nullsLast(java.util.Comparator.<String>naturalOrder());
        var order =
                java.util.Comparator.comparing(OverviewKey::date)
                        .thenComparing(OverviewKey::code, strings)
                        .thenComparing(OverviewKey::customer, strings)
                        .thenComparing(OverviewKey::document, strings)
                        .thenComparing(OverviewKey::operation, strings);
        return values.entrySet().stream()
                .sorted(java.util.Map.Entry.comparingByKey(order))
                .map(
                        entry -> {
                            var key = entry.getKey();
                            var amount = entry.getValue();
                            return new ProductSale(
                                    key.code(),
                                    amount.description,
                                    key.date(),
                                    key.customer(),
                                    key.customer(),
                                    key.document(),
                                    "VENDITA".equals(key.operation()),
                                    amount.revenue,
                                    amount.quantity);
                        })
                .toList();
    }

    private record OverviewKey(
            String code, LocalDate date, String customer, String document, String operation) {}

    private static final class OverviewAmounts {
        private String description;
        private java.math.BigDecimal revenue, quantity;

        void add(String text, java.math.BigDecimal net, java.math.BigDecimal units) {
            if (text != null && (description == null || text.compareTo(description) > 0))
                description = text;
            if (net != null) revenue = revenue == null ? net : revenue.add(net);
            if (units != null) quantity = quantity == null ? units : quantity.add(units);
        }
    }

    @Override
    public List<ProductSale> loadSales(LocalDate from, LocalDate through, List<String> codes) {
        return codes.isEmpty() ? List.of() : readSales(from, through, codes);
    }

    @Override
    public List<String> loadCodes(LocalDate from, LocalDate through) {
        String sql =
                "SELECT DISTINCT codice_prodotto FROM VENDITE.VENDITE_DETTAGLIO WHERE data_vendita"
                        + " BETWEEN ? AND ?";
        try (var statement = connection.prepareStatement(sql)) {
            statement.setDate(1, Date.valueOf(from));
            statement.setDate(2, Date.valueOf(through));
            try (var rows = statement.executeQuery()) {
                var codes = new ArrayList<String>();
                while (rows.next()) codes.add(rows.getString(1));
                return List.copyOf(codes);
            }
        } catch (SQLException failure) {
            throw failure(failure);
        }
    }

    private List<ProductSale> readSales(LocalDate from, LocalDate through, List<String> codes) {
        String sql =
                """
SELECT v.codice_prodotto, MAX(v.descrizione_prodotto) descrizione, v.data_vendita,
       v.codice_cliente, COALESCE(MAX(c.ragione_sociale), v.codice_cliente) nome,
       v.documento_id, v.tipo_operazione,
       SUM(CASE WHEN v.tipo_operazione='VENDITA' THEN COALESCE(v.importo_netto,0)
           ELSE -ABS(COALESCE(v.importo_netto,0)) END) fatturato,
       SUM(CASE WHEN v.tipo_operazione='VENDITA' THEN v.quantita ELSE -ABS(v.quantita) END) quantita
FROM VENDITE.VENDITE_DETTAGLIO v LEFT JOIN ANAGRAFICHE.CLIENTI c ON c.codice_cliente=v.codice_cliente
WHERE v.data_vendita BETWEEN ? AND ? %s
GROUP BY v.codice_prodotto, v.data_vendita, v.codice_cliente, v.documento_id, v.tipo_operazione
ORDER BY v.data_vendita, v.codice_prodotto, v.codice_cliente
"""
                        .formatted(
                                codes == null
                                        ? ""
                                        : "AND v.codice_prodotto IN ("
                                                + String.join(
                                                        ",",
                                                        java.util.Collections.nCopies(
                                                                codes.size(), "?"))
                                                + ")");
        try (var statement = connection.prepareStatement(sql)) {
            statement.setDate(1, Date.valueOf(from));
            statement.setDate(2, Date.valueOf(through));
            if (codes != null)
                for (int i = 0; i < codes.size(); i++) statement.setString(i + 3, codes.get(i));
            try (var result = statement.executeQuery()) {
                List<ProductSale> sales = new ArrayList<>();
                while (result.next())
                    sales.add(
                            new ProductSale(
                                    result.getString("codice_prodotto"),
                                    result.getString("descrizione"),
                                    result.getDate("data_vendita").toLocalDate(),
                                    result.getString("codice_cliente"),
                                    result.getString("nome"),
                                    result.getString("documento_id"),
                                    "VENDITA".equals(result.getString("tipo_operazione")),
                                    result.getBigDecimal("fatturato"),
                                    result.getBigDecimal("quantita")));
                return List.copyOf(sales);
            }
        } catch (SQLException failure) {
            throw failure(failure);
        }
    }

    private RepositoryException failure(SQLException failure) {
        return new RepositoryException(
                "Errore durante il caricamento dell'analisi prodotti", failure);
    }
}
