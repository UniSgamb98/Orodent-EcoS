package com.orodent.ecos.core.xlsx;

import static org.junit.jupiter.api.Assertions.*;

import com.orodent.ecos.core.xlsx.XlsxWorkbook.*;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.w3c.dom.*;

import java.math.BigDecimal;
import java.nio.file.*;
import java.time.LocalDate;
import java.util.*;
import java.util.zip.ZipFile;

import javax.xml.parsers.DocumentBuilderFactory;

class XlsxWorkbookTest {
    @TempDir Path directory;

    @Test
    void writesTypedDatesNumbersLiteralTextAndMissingCellsAcrossSheets() throws Exception {
        Path target = directory.resolve("typed.xlsx");
        new XlsxWorkbook(
                        List.of(
                                new Sheet(
                                        "Dati & prove",
                                        List.of(
                                                new Column("Codice"),
                                                new Column("Importo", Format.CURRENCY),
                                                new Column("Data"),
                                                new Column("Mancante"),
                                                new Column("Zero"),
                                                new Column("Flag")),
                                        List.of(
                                                Arrays.asList(
                                                        "=1+1 <è>\u0000",
                                                        new BigDecimal("1234.56789"),
                                                        LocalDate.of(2026, 12, 2),
                                                        null,
                                                        0,
                                                        true))),
                                new Sheet("Vuoto", List.of(new Column("Intestazione")), List.of())))
                .save(target);
        try (var zip = new ZipFile(target.toFile())) {
            var sheet = xml(zip, "xl/worksheets/sheet1.xml");
            var text = cell(sheet, "A2");
            assertEquals("inlineStr", text.getAttribute("t"));
            assertEquals("=1+1 <è>", text.getTextContent());
            assertEquals(0, sheet.getElementsByTagNameNS("*", "f").getLength());
            assertEquals("1234.56789", cell(sheet, "B2").getTextContent());
            assertEquals("3", cell(sheet, "B2").getAttribute("s"));
            assertEquals("46358", cell(sheet, "C2").getTextContent());
            assertEquals("2", cell(sheet, "C2").getAttribute("s"));
            assertNull(cell(sheet, "D2"));
            assertEquals("0", cell(sheet, "E2").getTextContent());
            assertEquals("b", cell(sheet, "F2").getAttribute("t"));
            assertEquals(
                    2,
                    xml(zip, "xl/workbook.xml").getElementsByTagNameNS("*", "sheet").getLength());
            assertEquals(
                    1,
                    xml(zip, "xl/worksheets/sheet2.xml")
                            .getElementsByTagNameNS("*", "row")
                            .getLength());
            assertNotNull(zip.getEntry("xl/_rels/workbook.xml.rels"));
        }
    }

    @Test
    void keepsAnExistingFileAndRemovesTheTemporaryFileWhenWritingFails() throws Exception {
        Path target = directory.resolve("existing.xlsx");
        Files.writeString(target, "original");
        var workbook =
                new XlsxWorkbook(
                        List.of(
                                new Sheet(
                                        "Dati",
                                        List.of(new Column("Numero")),
                                        List.of(List.of(Double.NaN)))));
        assertThrows(IllegalArgumentException.class, () -> workbook.save(target));
        assertEquals("original", Files.readString(target));
        try (var files = Files.list(directory)) {
            assertEquals(List.of(target), files.toList());
        }
    }

    @Test
    void rejectsAmbiguousNamesAndMismatchedRows() {
        assertThrows(
                IllegalArgumentException.class,
                () -> new Sheet("non/valido", List.of(new Column("A")), List.of()));
        assertThrows(
                IllegalArgumentException.class,
                () -> new Sheet("Valido", List.of(new Column("A")), List.of(List.of(1, 2))));
        assertThrows(
                IllegalArgumentException.class,
                () ->
                        new XlsxWorkbook(
                                List.of(
                                        new Sheet("Uno", List.of(new Column("A")), List.of()),
                                        new Sheet("UNO", List.of(new Column("A")), List.of()))));
    }

    private static Document xml(ZipFile zip, String part) throws Exception {
        var factory = DocumentBuilderFactory.newInstance();
        factory.setNamespaceAware(true);
        try (var input = zip.getInputStream(zip.getEntry(part))) {
            return factory.newDocumentBuilder().parse(input);
        }
    }

    private static Element cell(Document document, String name) {
        var cells = document.getElementsByTagNameNS("*", "c");
        for (int i = 0; i < cells.getLength(); i++) {
            var cell = (Element) cells.item(i);
            if (cell.getAttribute("r").equals(name)) return cell;
        }
        return null;
    }
}
