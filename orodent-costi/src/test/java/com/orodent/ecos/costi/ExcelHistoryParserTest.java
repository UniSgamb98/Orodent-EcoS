package com.orodent.ecos.costi;

import static org.junit.jupiter.api.Assertions.*;

import com.orodent.ecos.costi.consumption.Consumption.*;
import com.orodent.ecos.costi.consumption.ExcelHistory;

import org.junit.jupiter.api.Test;

import java.time.LocalDate;

class ExcelHistoryParserTest {
    @Test
    void readsExcelColumnsSkipsHeaderAndBlankRowsAndStripsOnlyTheFinalSeparator() {
        var rows =
                ExcelHistory.parse(
                        "Data\tCodice articolo\tQuantità\tMese\r\n"
                                + "10/12/2026\tZR9816MSTA1-\t48\t12\r\n"
                                + "\t\t\tTotale mese\r\n"
                                + "2026-12-11\tA-B--\t1.024\r\n"
                                + "12/12/26\tZS9818MSA0-\t64,0\r\n"
                                + "13/12/2026\tABC\t3.000,00\r\n");
        assertEquals(4, rows.size());
        assertEquals(2, rows.getFirst().line());
        assertEquals("ZR9816MSTA1", rows.getFirst().code());
        assertEquals("ZR9816MSTA1-", rows.getFirst().sourceCode());
        assertEquals("48", rows.getFirst().quantity().toPlainString());
        assertEquals("A-B-", rows.get(1).code());
        assertEquals("1024", rows.get(1).quantity().toPlainString());
        assertEquals(LocalDate.of(2026, 12, 12), rows.get(2).date());
        assertEquals(64, rows.get(2).quantity().intValueExact());
        assertEquals(3000, rows.get(3).quantity().intValueExact());
        assertTrue(rows.stream().allMatch(row -> row.error().isEmpty()));
    }

    @Test
    void preservesBadRowsForPreviewAndRejectsFractionalNegativeMissingAndInvalidDates() {
        var rows =
                ExcelHistory.parse(
                        "29/02/2025\tABC-\t10\n"
                                + "10/12/2026\tABC-\t-1\n"
                                + "10/12/2026\tABC-\t1,5\n"
                                + "10/12/2026\t\t2\n"
                                + "ABC-\t10");
        assertEquals(5, rows.size());
        assertTrue(rows.stream().allMatch(row -> !row.error().isBlank()));
        assertNull(rows.getFirst().date());
        assertNull(rows.get(1).quantity());
        assertThrows(IllegalArgumentException.class, () -> ExcelHistory.parse("\t\t\n"));
        assertThrows(
                IllegalArgumentException.class,
                () -> ExcelHistory.parse("x".repeat(ExcelHistory.MAX_CHARS + 1)));
        assertEquals("ZR00-A0", ExcelHistory.normalizeCode(" ZR00-A0- "));
    }

    @Test
    void refusesARecognizedHeaderWithTheWrongQuantityColumn() {
        assertThrows(
                IllegalArgumentException.class,
                () -> ExcelHistory.parse("Data\tArticolo\tMese\n10/12/2026\tABC-\t12"));
        assertEquals(
                1,
                ExcelHistory.parse("Data produzione\tCodice articolo\tQ.tà\n10/12/2026\tABC-\t64")
                        .size());
    }

    @Test
    void excelMayIncludeTodayButNeverFutureDaysAndTheOriginalSourcesKeepTheirClosedPeriod() {
        LocalDate today = LocalDate.of(2026, 12, 15);
        assertThrows(
                IllegalArgumentException.class,
                () -> new Request(today, today, today, 30, CalendarMode.CALENDARIO));
        assertDoesNotThrow(
                () -> new Request(today, today, today, 30, CalendarMode.CALENDARIO, false, true));
        assertThrows(
                IllegalArgumentException.class,
                () ->
                        new Request(
                                today,
                                today.plusDays(1),
                                today,
                                30,
                                CalendarMode.CALENDARIO,
                                false,
                                true));
    }
}
