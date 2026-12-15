package com.orodent.ecos.costi;

import static org.junit.jupiter.api.Assertions.*;

import com.orodent.ecos.core.ConnectionProvider;
import com.orodent.ecos.costi.consumption.*;
import com.orodent.ecos.costi.consumption.Consumption.*;
import com.orodent.ecos.database.DatabaseSchema;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.sql.*;
import java.time.LocalDate;
import java.util.*;

class ExcelHistoryTest {
    @Test
    void usesOnlyPastedRowsAndCurrentProductSpecificationsWhileIncompleteRowsBlockForecasts()
            throws Exception {
        System.setProperty("derby.stream.error.file", "target/excel-history.log");
        Class.forName("org.apache.derby.jdbc.EmbeddedDriver");
        String url =
                "jdbc:derby:memory:excel_history_" + UUID.randomUUID().toString().replace("-", "");
        ConnectionProvider db =
                () -> {
                    try {
                        return DriverManager.getConnection(url + ";create=true", "APP", "pw");
                    } catch (SQLException failure) {
                        throw new IllegalStateException(failure);
                    }
                };
        new DatabaseSchema(db).initialize();
        ProductCostFixture.seed(db);
        ConsumptionTest.seed(db);
        try {
            // ID 2 in the old article catalogue belongs to a different format. In the product
            // catalogue it is the active specification of the SAME article: never cross namespaces.
            ProductCostFixture.execute(
                    db,
                    "UPDATE TON.PRODOTTI SET configurazione_predefinita_id=2 WHERE prodotto_id=1");
            var service = new ConsumptionService(db, Runnable::run);
            var request =
                    new Request(
                            LocalDate.of(2026, 11, 1),
                            LocalDate.of(2026, 11, 8),
                            LocalDate.of(2026, 11, 9),
                            30,
                            CalendarMode.CALENDARIO);
            String input = "03/11/2026\tMSTA2-98-10-\t10\t11\n03/11/2026\tMSTA2-98-10-\t10";
            var result = service.excel(input, request).join();
            assertEquals(2, result.rows().size());
            assertTrue(result.rows().stream().allMatch(ExcelHistory.Match::included));
            assertTrue(
                    result.rows().stream().allMatch(row -> row.configuration().startsWith("v2")));
            assertEquals(2, result.analysis().snapshot().movements().size());
            assertTrue(
                    result.analysis().snapshot().movements().stream()
                            .allMatch(
                                    row ->
                                            row.basis() == Basis.EXCEL
                                                    && row.specificationId() == 2));
            Series white =
                    result.analysis().series().stream()
                            .filter(s -> s.powder().id() == 1)
                            .findFirst()
                            .orElseThrow();
            assertTrue(white.complete());
            value("5.7285", white.daily().get(LocalDate.of(2026, 11, 3)));
            value("0.7160625", white.rate());
            value("0", white.daily().get(LocalDate.of(2026, 11, 2)));
            assertTrue(result.analysis().series().stream().allMatch(s -> s.basis() == Basis.EXCEL));
            assertEquals(
                    "EXCEL",
                    ConsumptionCsv.points()
                            .map(
                                    ConsumptionCsv.points(result.analysis(), List.of(white))
                                            .getFirst())
                            .get(2));
            var bad =
                    service.excel(
                                    input
                                            + "\n"
                                            + "04/11/2026\tNON-ESISTE-\t1\n"
                                            + "05/11/2026\tMSTA2-98-10-\t-5",
                                    request)
                            .join();
            assertEquals(2, bad.rows().stream().filter(row -> !row.valid()).count());
            assertTrue(
                    bad.analysis().series().stream()
                            .allMatch(
                                    s ->
                                            !s.complete()
                                                    && s.rate() == null
                                                    && s.projected() == null));
            value(
                    "5.7285",
                    bad.analysis().series().getFirst().daily().get(LocalDate.of(2026, 11, 3)));
            assertTrue(bad.analysis().warnings().stream().anyMatch(w -> w.contains("NON-ESISTE")));
            var outside = service.excel(input + "\n20/11/2026\tNON-ESISTE-\t1", request).join();
            assertTrue(outside.analysis().series().stream().allMatch(Series::complete));
            assertFalse(outside.rows().getLast().included());
            assertTrue(outside.rows().getLast().status().contains("Fuori periodo"));
            var empty = service.excel("20/11/2026\tMSTA2-98-10-\t1", request).join();
            assertTrue(empty.analysis().series().stream().allMatch(s -> s.rate() == null));
            var weekdays =
                    new Request(
                            request.from(),
                            request.through(),
                            request.today(),
                            30,
                            CalendarMode.LUNEDI_VENERDI);
            assertTrue(
                    service
                            .excel("07/11/2026\tMSTA2-98-10-\t1", weekdays)
                            .join()
                            .analysis()
                            .series()
                            .stream()
                            .noneMatch(Series::complete));
            ProductCostFixture.execute(
                    db,
                    "UPDATE TON.PRODOTTI SET configurazione_predefinita_id=NULL WHERE"
                        + " prodotto_id=1");
            var missing = service.excel(input, request).join();
            assertTrue(missing.rows().stream().noneMatch(ExcelHistory.Match::valid));
            assertTrue(missing.analysis().series().stream().allMatch(s -> s.rate() == null));
            db.withConnection(
                    c -> {
                        try (var q = c.createStatement();
                                var rows = q.executeQuery("SELECT COUNT(*) FROM TON.PRODUZIONI")) {
                            rows.next();
                            assertEquals(1, rows.getInt(1));
                        }
                        return null;
                    });
            db.withConnection(
                    c -> {
                        try (var q = c.createStatement();
                                var rows =
                                        q.executeQuery(
                                                "SELECT quantita_semplice FROM COSTI.POLVERI_PREZZI"
                                                    + " WHERE polvere_id=1 AND"
                                                    + " numero_versione=2")) {
                            rows.next();
                            value("100", rows.getBigDecimal(1));
                        }
                        return null;
                    });
        } finally {
            try {
                DriverManager.getConnection(url + ";drop=true", "APP", "pw");
            } catch (SQLException expected) {
                assertEquals("08006", expected.getSQLState());
            }
        }
    }

    private void value(String expected, BigDecimal actual) {
        assertNotNull(actual);
        assertEquals(0, new BigDecimal(expected).compareTo(actual));
    }
}
