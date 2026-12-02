package com.orodent.ecos.statistiche.features.sales.customers.export;

import static org.junit.jupiter.api.Assertions.*;

import com.orodent.ecos.core.csv.*;
import com.orodent.ecos.statistiche.features.sales.analysis.service.SalesAnalysisService;
import com.orodent.ecos.statistiche.features.sales.customers.model.*;

import org.junit.jupiter.api.*;
import org.junit.jupiter.api.io.TempDir;

import java.math.BigDecimal;
import java.nio.file.*;
import java.time.LocalDateTime;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicReference;

class CustomerExportsTest {
    @TempDir Path directory;

    @Test
    void containsEverySectionAndKeepsMissingValuesDistinctFromZero() {
        var workbook =
                CustomerExports.workbook(
                        CustomerExportFixture.detail(), 3, LocalDateTime.of(2026, 12, 2, 10, 30));
        assertEquals(
                List.of(
                        "Riepilogo",
                        "Trend recente",
                        "Ordini mensili",
                        "Storico annuale",
                        "Andamento mensile",
                        "Proiezioni mensili",
                        "Prodotti"),
                workbook.sheets().stream().map(s -> s.name()).toList());
        var summary = workbook.sheets().get(0).rows();
        assertNull(
                summary.stream()
                        .filter(r -> r.getFirst().equals("Frequenza media (giorni)"))
                        .findFirst()
                        .orElseThrow()
                        .get(1));
        assertEquals(
                CustomerExportFixture.DATE.minusDays(50),
                summary.stream()
                        .filter(r -> r.getFirst().equals("Ultimo acquisto"))
                        .findFirst()
                        .orElseThrow()
                        .get(1));
        var comparisons = workbook.sheets().get(1).rows();
        assertNull(comparisons.get(0).get(7));
        assertEquals(new BigDecimal("0.00"), comparisons.get(1).get(7));
        assertEquals(new BigDecimal("0.25"), comparisons.get(1).get(10));
        assertEquals(new BigDecimal("-0.50"), comparisons.get(1).get(13));
        assertNull(workbook.sheets().get(3).rows().getFirst().get(6));
        assertEquals(new BigDecimal("1500"), workbook.sheets().get(3).rows().get(1).get(6));
        assertEquals(new BigDecimal("1500.00"), workbook.sheets().get(5).rows().getFirst().get(5));
        assertEquals("00123", workbook.sheets().get(6).rows().getFirst().getFirst());
        assertEquals("=1+1", workbook.sheets().get(6).rows().getFirst().get(1));
    }

    @Test
    void updatesTheMonthlySnapshotAndDoesNotMutateThePreviousDetail() {
        var old = CustomerExportFixture.detail();
        var monthly = List.of(new CustomerMonthlyValue(2023, 1, BigDecimal.ONE, BigDecimal.TEN, 1));
        var next = CustomerExports.withMonthly(old, monthly);
        assertEquals(monthly, next.monthly());
        assertEquals(2, old.monthly().size());
        assertEquals(
                2023,
                CustomerExports.workbook(next, 3, LocalDateTime.now())
                        .sheets()
                        .get(4)
                        .rows()
                        .getFirst()
                        .getFirst());
    }

    @Test
    void writesBothFormatsOnTheWorkerWithoutQueryingOrRecalculatingTheDatabase() throws Exception {
        var thread = new AtomicReference<String>();
        var worker =
                Executors.newSingleThreadExecutor(r -> new Thread(r, "customer-export-worker"));
        try {
            var service =
                    new SalesAnalysisService(
                            () -> {
                                throw new AssertionError(
                                        "An export must use the displayed snapshot");
                            },
                            r ->
                                    worker.execute(
                                            () -> {
                                                thread.set(Thread.currentThread().getName());
                                                r.run();
                                            }));
            var list =
                    CustomerExports.customers(
                            "Anno 2026",
                            List.of(CustomerExportFixture.customer("0007", "Cliente è; Alfa")));
            Path csv =
                    service.exportCustomers(directory.resolve("clienti.csv"), list)
                            .get(5, TimeUnit.SECONDS);
            var parsed = new CsvReader().read(csv, CsvReadOptions.semicolonSeparated());
            assertEquals(1, parsed.rows().size());
            assertEquals(
                    "Cliente è; Alfa", parsed.rows().getFirst().requiredValue("Ragione sociale"));
            assertEquals("1234,56", parsed.rows().getFirst().requiredValue("Fatturato (€)"));
            Path xlsx =
                    service.exportCustomer(
                                    directory.resolve("cliente.xlsx"),
                                    CustomerExportFixture.detail(),
                                    1)
                            .get(5, TimeUnit.SECONDS);
            assertTrue(Files.size(xlsx) > 0);
            assertEquals("customer-export-worker", thread.get());
            // Stable artifact for an independent spreadsheet-reader compatibility check.
            Files.copy(
                    xlsx,
                    Path.of("target/customer-export-example.xlsx"),
                    StandardCopyOption.REPLACE_EXISTING);
        } finally {
            worker.shutdownNow();
            assertTrue(worker.awaitTermination(5, TimeUnit.SECONDS));
        }
    }
}
