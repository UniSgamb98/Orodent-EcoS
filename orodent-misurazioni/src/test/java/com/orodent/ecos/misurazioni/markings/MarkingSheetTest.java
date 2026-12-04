package com.orodent.ecos.misurazioni.markings;

import static org.junit.jupiter.api.Assertions.*;

import com.google.zxing.common.BitArray;
import com.google.zxing.oned.Code128Reader;
import com.orodent.ecos.misurazioni.claricom.ClaricomDisc;
import com.orodent.ecos.misurazioni.jobs.model.MeasurementJobs.*;
import com.orodent.ecos.misurazioni.model.MeasurementBatch.Measurement;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.*;

class MarkingSheetTest {
    static MarkingSheet sample(int count) {
        var readings = new ArrayList<Reading>();
        var lines = new ArrayList<MarkingSheet.Line>();
        for (int i = 0; i < count; i++)
            readings.add(
                    new Reading(100 + i, 1, new Measurement("98\t98.2\t25", "575.4"), 1L, 41 + i));
        var job =
                new Job(
                        new Key(1, 1, 1),
                        "ZRMSTA1",
                        "Thor A1",
                        "Thor",
                        "ZR9825MSTA1",
                        new BigDecimal("98"),
                        new BigDecimal("25"),
                        "261123",
                        "Forno 1",
                        LocalDate.of(2026, 11, 25),
                        new BigDecimal("1450"),
                        readings);
        for (var reading : readings) {
            String code = ClaricomDisc.identifier(job, reading);
            lines.add(
                    new MarkingSheet.Line(
                            reading.discId(),
                            reading.discNumber(),
                            code,
                            "ZR9825MSTA1  ORODENT THOR A1  Ø 98x25 mm.  Esp/Rit  1,2418 / 19,47% "
                                + " LOT 261123  Disco "
                                    + reading.discNumber()
                                    + "  Gr. 572,75",
                            Code128Barcode.encode(code)));
        }
        return new MarkingSheet(job, lines);
    }

    @Test
    void groupsEightDiscsPerPageWithoutRenumberingOrBlankTrailingPages() {
        for (int count : List.of(1, 7, 8, 9, 16, 17, 32, 64)) {
            var sheet = sample(count);
            assertEquals((count + 7) / 8, sheet.pageCount());
            var all = new ArrayList<MarkingSheet.Line>();
            for (int page = 0; page < sheet.pageCount(); page++) {
                var rows = sheet.page(page);
                assertFalse(rows.isEmpty());
                assertTrue(rows.size() <= 8);
                all.addAll(rows);
                if (page < sheet.pageCount() - 1) assertEquals(8, rows.size());
            }
            assertEquals(sheet.lines(), all);
            assertEquals(41, all.getFirst().discNumber());
            assertThrows(IndexOutOfBoundsException.class, () -> sheet.page(sheet.pageCount()));
        }
    }

    @Test
    void decodesEveryDistinctPayloadExactlyIncludingUnderscoresAndLeadingZeroes() throws Exception {
        var ids =
                new ArrayList<>(sample(32).lines().stream().map(MarkingSheet.Line::code).toList());
        ids.add("ZR9818MSTA3_001203_1");
        ids.add("ZR9818MSTA3_001203_10");
        ids.add("ZR9818MSTA3_001203_100");
        var patterns = new HashSet<String>();
        for (String id : ids) {
            var barcode = Code128Barcode.encode(id);
            var bits = new BitArray(barcode.size());
            var pattern = new StringBuilder();
            for (int i = 0; i < barcode.size(); i++) {
                if (barcode.black(i)) bits.set(i);
                pattern.append(barcode.black(i) ? '1' : '0');
            }
            assertEquals(id, new Code128Reader().decodeRow(0, bits, null).getText());
            assertTrue(patterns.add(pattern.toString()));
            for (int i = 0; i < 10; i++) {
                assertFalse(barcode.black(i));
                assertFalse(barcode.black(barcode.size() - 1 - i));
            }
        }
    }

    @Test
    void refusesControlCharactersFncAndSilentPayloadChanges() {
        for (String bad : List.of("", " ", "A\nB", "ABC\u00f1", "Ø_discovery", "X".repeat(81)))
            assertThrows(IllegalArgumentException.class, () -> Code128Barcode.encode(bad));
        var sheet = sample(2);
        var line = sheet.lines().getFirst();
        assertThrows(
                IllegalArgumentException.class,
                () -> new MarkingSheet(sheet.job(), List.of(line, line)));
        assertThrows(
                IllegalArgumentException.class,
                () ->
                        new MarkingSheet.Line(
                                line.discId(),
                                line.discNumber(),
                                line.code(),
                                line.marking(),
                                Code128Barcode.encode("OTHER")));
        var wrong =
                new MarkingSheet.Line(
                        line.discId(),
                        line.discNumber(),
                        "OTHER",
                        line.marking(),
                        Code128Barcode.encode("OTHER"));
        assertThrows(
                IllegalArgumentException.class,
                () -> new MarkingSheet(sheet.job(), List.of(wrong)));
    }
}
