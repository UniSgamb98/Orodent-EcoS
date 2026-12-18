package com.orodent.ecos.costi;

import static org.junit.jupiter.api.Assertions.*;

import com.orodent.ecos.core.xlsx.XlsxWorkbook;
import com.orodent.ecos.costi.consumption.*;
import com.orodent.ecos.costi.consumption.Consumption.*;
import com.orodent.ecos.costi.products.model.ProductCosts.*;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.math.BigDecimal;
import java.nio.file.*;
import java.time.*;
import java.util.*;
import java.util.zip.ZipFile;

class ConsumptionExcelTest {
    @TempDir Path directory;
    private static final LocalDate TODAY = LocalDate.of(2026, 12, 18);
    private static final BigDecimal RATE = new BigDecimal("2.123456789012");

    private Analysis analysis(boolean complete, Basis basis) {
        var catalogue =
                new Catalogue(
                        Instant.EPOCH,
                        List.of(),
                        List.of(
                                new Article(
                                        1, 1, "00123", BigDecimal.TEN, BigDecimal.TEN, true, 4L)),
                        Map.of(),
                        Map.of(),
                        Map.of(),
                        Map.of(),
                        Map.of());
        var powders =
                List.of(
                        new Powder(1, "001", "Bianca è", "BIANCA", null, null, null),
                        new Powder(
                                2,
                                "=1+1",
                                "Rosa",
                                "ROSA",
                                BigDecimal.ZERO,
                                TODAY,
                                new Settings(1, Unit.GIORNI, BigDecimal.TEN)));
        var arrivals =
                List.of(
                        new Arrival(1, 1, TODAY.plusDays(1), BigDecimal.TEN, "A", 1),
                        new Arrival(2, 1, TODAY.minusDays(1), BigDecimal.ONE, "B", 1),
                        new Arrival(3, 1, null, BigDecimal.ONE, "C", 1),
                        new Arrival(4, 1, TODAY.plusDays(30), BigDecimal.ONE, "D", 1));
        var snapshot =
                new Consumption.Snapshot(
                        catalogue, powders, List.of(), List.of(), Set.of(), arrivals);
        var request =
                new Request(
                        TODAY.minusDays(2),
                        TODAY.minusDays(1),
                        TODAY,
                        3,
                        CalendarMode.CALENDARIO,
                        true);
        var series = new ArrayList<Series>();
        for (Powder powder : powders) {
            var days = new TreeMap<LocalDate, BigDecimal>();
            days.put(request.from(), RATE.multiply(BigDecimal.TWO));
            days.put(request.through(), BigDecimal.ZERO);
            for (int i = 1; i <= 3; i++) days.put(TODAY.plusDays(i), complete ? RATE : null);
            var receipts = new TreeMap<LocalDate, BigDecimal>();
            if (powder.id() == 1) receipts.put(TODAY.plusDays(1), BigDecimal.TEN);
            series.add(
                    new Series(
                            powder,
                            basis,
                            days,
                            complete ? RATE : null,
                            complete ? RATE.multiply(new BigDecimal("3")) : null,
                            complete,
                            receipts));
        }
        return new Analysis(snapshot, request, series, List.of("Avviso di prova"));
    }

    private ConsumptionExcel.Data data(Analysis analysis, List<ExcelHistory.Match> matches) {
        return new ConsumptionExcel.Data(
                analysis,
                "STORICO_EXCEL",
                analysis.series(),
                Set.of(2L),
                matches,
                List.of(),
                List.of(),
                null,
                null,
                Metric.CONSUMO);
    }

    private Object cell(XlsxWorkbook workbook, String sheet, int row, String column) {
        var table =
                workbook.sheets().stream()
                        .filter(s -> s.name().equals(sheet))
                        .findFirst()
                        .orElseThrow();
        int index = table.columns().stream().map(c -> c.title()).toList().indexOf(column);
        assertTrue(index >= 0, column);
        return table.rows().get(row).get(index);
    }

    @Test
    void exportsAllPowdersOriginalRowsDatesPrecisionAndMissingStockWithoutLosingHiddenSeries()
            throws Exception {
        var analysis = analysis(true, Basis.EXCEL);
        var matches = new ArrayList<ExcelHistory.Match>();
        matches.add(
                new ExcelHistory.Match(
                        new ExcelHistory.Row(
                                1,
                                "16/12/2026",
                                "00123-",
                                "32",
                                TODAY.minusDays(2),
                                "00123",
                                new BigDecimal("32"),
                                null),
                        "v4 · predefinita",
                        "Riconosciuta",
                        true,
                        true));
        matches.add(
                new ExcelHistory.Match(
                        new ExcelHistory.Row(
                                2,
                                "20/12/2026",
                                "IGNOTO-",
                                "1",
                                TODAY.plusDays(2),
                                "IGNOTO",
                                BigDecimal.ONE,
                                null),
                        "",
                        "Fuori periodo",
                        false,
                        true));
        var captured = data(analysis, matches);
        matches.clear();
        var workbook = ConsumptionExcel.workbook(captured);
        assertEquals(
                List.of(
                        "Parametri",
                        "Riepilogo polveri",
                        "Serie giornaliere",
                        "Storico Excel",
                        "Arrivi previsti",
                        "Avvisi"),
                workbook.sheets().stream().map(s -> s.name()).toList());
        assertEquals(2, workbook.sheets().get(1).rows().size());
        assertEquals(10, workbook.sheets().get(2).rows().size());
        assertEquals(2, workbook.sheets().get(3).rows().size());
        assertEquals("001", cell(workbook, "Riepilogo polveri", 0, "Polvere"));
        assertEquals(false, cell(workbook, "Riepilogo polveri", 0, "Visibile nel grafico"));
        assertNull(cell(workbook, "Riepilogo polveri", 0, "Disponibilità stimata oggi (kg)"));
        assertEquals(
                BigDecimal.ZERO,
                cell(workbook, "Riepilogo polveri", 1, "Disponibilità stimata oggi (kg)"));
        assertEquals(
                RATE.multiply(new BigDecimal("3")),
                cell(workbook, "Riepilogo polveri", 0, "Necessaria (kg)"));
        assertEquals("00123-", cell(workbook, "Storico Excel", 0, "Codice Excel"));
        assertEquals(TODAY.minusDays(2), cell(workbook, "Storico Excel", 0, "Data"));
        assertEquals(false, cell(workbook, "Storico Excel", 1, "Inclusa nel calcolo"));
        assertEquals("Previsione", cell(workbook, "Serie giornaliere", 2, "Periodo"));
        assertEquals(RATE, cell(workbook, "Serie giornaliere", 2, "Consumo (kg)"));
        assertEquals(
                BigDecimal.TEN,
                cell(workbook, "Serie giornaliere", 2, "Arrivi inclusi del giorno (kg)"));
        assertEquals(true, cell(workbook, "Arrivi previsti", 0, "Inclusi nella previsione"));
        for (int i = 1; i <= 3; i++)
            assertEquals(false, cell(workbook, "Arrivi previsti", i, "Inclusi nella previsione"));
        assertTrue(workbook.sheets().getLast().rows().toString().contains("attualmente approvate"));
        Path file = workbook.save(directory.resolve("consumi.xlsx"));
        try (var zip = new ZipFile(file.toFile())) {
            String xml =
                    new String(
                            zip.getInputStream(zip.getEntry("xl/worksheets/sheet2.xml"))
                                    .readAllBytes(),
                            java.nio.charset.StandardCharsets.UTF_8);
            assertTrue(xml.contains("6.370370367036"));
            assertTrue(xml.contains("=1+1"));
            assertFalse(xml.contains("<f>"));
        }
        Files.copy(
                file,
                Path.of("target/consumption-export-example.xlsx"),
                StandardCopyOption.REPLACE_EXISTING);
    }

    @Test
    void incompleteForecastKeepsHistoricalZerosAndIncludesInvalidRowsAndWarnings() {
        var analysis = analysis(false, Basis.EXCEL);
        var invalid =
                new ExcelHistory.Match(
                        new ExcelHistory.Row(
                                3, "errore", "IGNOTO", "no", null, "IGNOTO", null, "Data errata"),
                        "",
                        "Da correggere",
                        false,
                        false);
        var workbook = ConsumptionExcel.workbook(data(analysis, List.of(invalid)));
        assertNull(cell(workbook, "Riepilogo polveri", 0, "Necessaria (kg)"));
        assertEquals(false, cell(workbook, "Riepilogo polveri", 0, "Previsione completa"));
        assertEquals(BigDecimal.ZERO, cell(workbook, "Serie giornaliere", 1, "Consumo (kg)"));
        assertNull(cell(workbook, "Serie giornaliere", 2, "Consumo (kg)"));
        assertNull(cell(workbook, "Storico Excel", 0, "Quantità"));
        assertEquals("no", cell(workbook, "Storico Excel", 0, "Quantità originale"));
        assertEquals("Data errata", cell(workbook, "Storico Excel", 0, "Errore lettura"));
        assertTrue(workbook.sheets().getLast().rows().toString().contains("Avviso di prova"));
    }

    @Test
    void simulationContainsPlanLayerContributionsAndBalancesAfterTheDatedProduction() {
        var analysis = analysis(true, Basis.PRODUZIONI);
        var data =
                new ConsumptionExcel.Data(
                        analysis,
                        "SIMULAZIONE",
                        analysis.series(),
                        Set.of(1L, 2L),
                        List.of(),
                        List.of(new PlanLine(1, 4, 32)),
                        List.of(new Contribution(1, "00123", 4, 2, "=1+1", BigDecimal.TEN)),
                        TODAY.plusDays(1),
                        Map.of(2L, BigDecimal.TEN),
                        Metric.DISPONIBILITA);
        var workbook = ConsumptionExcel.workbook(data);
        assertEquals("00123", cell(workbook, "Piano produzione", 0, "Articolo"));
        assertEquals(32, cell(workbook, "Piano produzione", 0, "Quantità"));
        assertEquals(TODAY.plusDays(1), cell(workbook, "Piano produzione", 0, "Data produzione"));
        assertEquals(2, cell(workbook, "Dettaglio piano", 0, "Strato"));
        assertEquals(BigDecimal.TEN, cell(workbook, "Riepilogo polveri", 1, "Necessaria (kg)"));
        assertEquals(
                RATE.negate().subtract(BigDecimal.TEN),
                cell(workbook, "Riepilogo polveri", 1, "Residuo stimato (kg)"));
        assertEquals(
                RATE.negate().subtract(BigDecimal.TEN),
                cell(workbook, "Serie giornaliere", 7, "Disponibilità dopo il piano (kg)"));
        assertEquals("PRODUZIONI", cell(workbook, "Serie giornaliere", 0, "Base"));
        assertFalse(workbook.sheets().stream().anyMatch(s -> s.name().equals("Storico Excel")));
    }
}
