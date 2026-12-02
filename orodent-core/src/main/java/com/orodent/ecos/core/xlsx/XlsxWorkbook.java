package com.orodent.ecos.core.xlsx;

import java.io.*;
import java.math.BigDecimal;
import java.nio.file.*;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.*;
import java.util.zip.*;

import javax.xml.stream.*;

/** Small, typed OOXML tables. Strings are literal cells, never executable formulas. */
public final class XlsxWorkbook {
    private static final String MAIN = "http://schemas.openxmlformats.org/spreadsheetml/2006/main";
    private static final String REL =
            "http://schemas.openxmlformats.org/officeDocument/2006/relationships";
    private static final String PKG_REL =
            "http://schemas.openxmlformats.org/package/2006/relationships";

    public enum Format {
        AUTO,
        CURRENCY,
        DECIMAL,
        INTEGER,
        PERCENT
    }

    public record Column(String title, Format format) {
        public Column {
            Objects.requireNonNull(title);
            Objects.requireNonNull(format);
        }

        public Column(String title) {
            this(title, Format.AUTO);
        }
    }

    public record Sheet(String name, List<Column> columns, List<List<?>> rows) {
        public Sheet {
            Objects.requireNonNull(name);
            if (name.codePoints().anyMatch(c -> !xmlCharacter(c))
                    || name.isBlank()
                    || name.length() > 31
                    || name.matches(".*[\\\\/?:*\\[\\]].*")
                    || name.startsWith("'")
                    || name.endsWith("'"))
                throw new IllegalArgumentException("Nome del foglio Excel non valido: " + name);
            columns = List.copyOf(columns);
            if (columns.isEmpty() || columns.size() > 16_384 || rows.size() > 1_048_575)
                throw new IllegalArgumentException("La tabella supera i limiti di Excel.");
            var copy = new ArrayList<List<?>>();
            for (var row : rows) {
                if (row.size() != columns.size())
                    throw new IllegalArgumentException(
                            "Numero di celle non coerente nel foglio " + name);
                copy.add(Collections.unmodifiableList(new ArrayList<>(row)));
            }
            rows = List.copyOf(copy);
        }
    }

    private final List<Sheet> sheets;

    public XlsxWorkbook(List<Sheet> sheets) {
        this.sheets = List.copyOf(sheets);
        if (sheets.isEmpty()) throw new IllegalArgumentException("Aggiungi almeno un foglio.");
        var names = new HashSet<String>();
        for (var sheet : sheets)
            if (!names.add(sheet.name().toLowerCase(Locale.ROOT)))
                throw new IllegalArgumentException("Nome del foglio duplicato.");
    }

    public List<Sheet> sheets() {
        return sheets;
    }

    /** Writes completely before replacing the destination, preserving an old file on failure. */
    public Path save(Path path) {
        Path destination = path.toAbsolutePath().normalize(), temporary = null;
        try {
            temporary = Files.createTempFile(destination.getParent(), ".ecos-xlsx-", ".tmp");
            try (var zip = new ZipOutputStream(Files.newOutputStream(temporary))) {
                write(zip);
            }
            try {
                Files.move(
                        temporary,
                        destination,
                        StandardCopyOption.ATOMIC_MOVE,
                        StandardCopyOption.REPLACE_EXISTING);
            } catch (AtomicMoveNotSupportedException unsupported) {
                Files.move(temporary, destination, StandardCopyOption.REPLACE_EXISTING);
            }
            return destination;
        } catch (IOException | XMLStreamException error) {
            throw new IllegalStateException(
                    "Impossibile salvare il file Excel: " + error.getMessage(), error);
        } finally {
            if (temporary != null)
                try {
                    Files.deleteIfExists(temporary);
                } catch (IOException ignored) {
                }
        }
    }

    private void write(ZipOutputStream zip) throws IOException, XMLStreamException {
        part(
                zip,
                "[Content_Types].xml",
                x -> {
                    root(
                            x,
                            "Types",
                            "http://schemas.openxmlformats.org/package/2006/content-types");
                    empty(
                            x,
                            "Default",
                            "Extension",
                            "rels",
                            "ContentType",
                            "application/vnd.openxmlformats-package.relationships+xml");
                    empty(x, "Default", "Extension", "xml", "ContentType", "application/xml");
                    empty(
                            x,
                            "Override",
                            "PartName",
                            "/xl/workbook.xml",
                            "ContentType",
                            "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet.main+xml");
                    empty(
                            x,
                            "Override",
                            "PartName",
                            "/xl/styles.xml",
                            "ContentType",
                            "application/vnd.openxmlformats-officedocument.spreadsheetml.styles+xml");
                    for (int i = 1; i <= sheets.size(); i++)
                        empty(
                                x,
                                "Override",
                                "PartName",
                                "/xl/worksheets/sheet" + i + ".xml",
                                "ContentType",
                                "application/vnd.openxmlformats-officedocument.spreadsheetml.worksheet+xml");
                    x.writeEndElement();
                });
        part(
                zip,
                "_rels/.rels",
                x -> {
                    root(x, "Relationships", PKG_REL);
                    empty(
                            x,
                            "Relationship",
                            "Id",
                            "rId1",
                            "Type",
                            REL + "/officeDocument",
                            "Target",
                            "xl/workbook.xml");
                    x.writeEndElement();
                });
        part(
                zip,
                "xl/workbook.xml",
                x -> {
                    root(x, "workbook", MAIN);
                    x.writeNamespace("r", REL);
                    x.writeStartElement("sheets");
                    for (int i = 0; i < sheets.size(); i++) {
                        x.writeEmptyElement("sheet");
                        x.writeAttribute("name", sheets.get(i).name());
                        x.writeAttribute("sheetId", Integer.toString(i + 1));
                        x.writeAttribute("r", REL, "id", "rId" + (i + 1));
                    }
                    x.writeEndElement();
                    x.writeEndElement();
                });
        part(
                zip,
                "xl/_rels/workbook.xml.rels",
                x -> {
                    root(x, "Relationships", PKG_REL);
                    for (int i = 1; i <= sheets.size(); i++)
                        empty(
                                x,
                                "Relationship",
                                "Id",
                                "rId" + i,
                                "Type",
                                REL + "/worksheet",
                                "Target",
                                "worksheets/sheet" + i + ".xml");
                    empty(
                            x,
                            "Relationship",
                            "Id",
                            "rId" + (sheets.size() + 1),
                            "Type",
                            REL + "/styles",
                            "Target",
                            "styles.xml");
                    x.writeEndElement();
                });
        part(zip, "xl/styles.xml", XlsxWorkbook::styles);
        for (int i = 0; i < sheets.size(); i++) {
            var sheet = sheets.get(i);
            part(zip, "xl/worksheets/sheet" + (i + 1) + ".xml", x -> worksheet(x, sheet));
        }
    }

    private static void worksheet(XMLStreamWriter x, Sheet sheet) throws XMLStreamException {
        root(x, "worksheet", MAIN);
        String range = "A1:" + column(sheet.columns().size() - 1) + (sheet.rows().size() + 1);
        empty(x, "dimension", "ref", range);
        x.writeStartElement("sheetViews");
        x.writeStartElement("sheetView");
        x.writeAttribute("workbookViewId", "0");
        empty(
                x,
                "pane",
                "ySplit",
                "1",
                "topLeftCell",
                "A2",
                "activePane",
                "bottomLeft",
                "state",
                "frozen");
        x.writeEndElement();
        x.writeEndElement();
        x.writeStartElement("cols");
        for (int i = 0; i < sheet.columns().size(); i++)
            empty(
                    x,
                    "col",
                    "min",
                    "" + (i + 1),
                    "max",
                    "" + (i + 1),
                    "width",
                    Integer.toString(columnWidth(sheet, i)),
                    "customWidth",
                    "1");
        x.writeEndElement();
        x.writeStartElement("sheetData");
        x.writeStartElement("row");
        x.writeAttribute("r", "1");
        x.writeAttribute("ht", "24");
        x.writeAttribute("customHeight", "1");
        for (int i = 0; i < sheet.columns().size(); i++)
            cell(x, column(i) + "1", sheet.columns().get(i).title(), 1);
        x.writeEndElement();
        int row = 2;
        for (var values : sheet.rows()) {
            x.writeStartElement("row");
            x.writeAttribute("r", Integer.toString(row));
            for (int i = 0; i < values.size(); i++) {
                Object value = values.get(i);
                int style =
                        value instanceof LocalDate
                                ? 2
                                : switch (sheet.columns().get(i).format()) {
                                    case AUTO -> 0;
                                    case CURRENCY -> 3;
                                    case DECIMAL -> 4;
                                    case INTEGER -> 5;
                                    case PERCENT -> 6;
                                };
                if (value != null) cell(x, column(i) + row, value, style);
            }
            x.writeEndElement();
            row++;
        }
        x.writeEndElement();
        empty(x, "autoFilter", "ref", range);
        x.writeEndElement();
    }

    private static void cell(XMLStreamWriter x, String address, Object value, int style)
            throws XMLStreamException {
        x.writeStartElement("c");
        x.writeAttribute("r", address);
        x.writeAttribute("s", Integer.toString(style));
        if (value instanceof Number number) {
            if (!Double.isFinite(number.doubleValue()))
                throw new IllegalArgumentException("Valore numerico Excel non valido.");
            x.writeStartElement("v");
            x.writeCharacters(
                    number instanceof BigDecimal d ? d.toPlainString() : number.toString());
            x.writeEndElement();
        } else if (value instanceof LocalDate date) {
            if (date.getYear() < 1900 || date.getYear() > 9999)
                throw new IllegalArgumentException("Data fuori dai limiti di Excel.");
            long serial =
                    ChronoUnit.DAYS.between(LocalDate.of(1899, 12, 31), date)
                            + (date.isBefore(LocalDate.of(1900, 3, 1)) ? 0 : 1);
            x.writeStartElement("v");
            x.writeCharacters(Long.toString(serial));
            x.writeEndElement();
        } else if (value instanceof Boolean b) {
            x.writeAttribute("t", "b");
            x.writeStartElement("v");
            x.writeCharacters(b ? "1" : "0");
            x.writeEndElement();
        } else {
            String text = cleanText(value.toString());
            if (text.length() > 32767)
                throw new IllegalArgumentException(
                        "Un testo supera i 32767 caratteri consentiti da Excel.");
            x.writeAttribute("t", "inlineStr");
            x.writeStartElement("is");
            x.writeStartElement("t");
            x.writeAttribute("xml", "http://www.w3.org/XML/1998/namespace", "space", "preserve");
            x.writeCharacters(text);
            x.writeEndElement();
            x.writeEndElement();
        }
        x.writeEndElement();
    }

    private static void styles(XMLStreamWriter x) throws XMLStreamException {
        root(x, "styleSheet", MAIN);
        x.writeStartElement("numFmts");
        x.writeAttribute("count", "4");
        String[] formats = {"dd/mm/yyyy", "#,##0.00\" €\"", "#,##0.###", "0.0%"};
        for (int i = 0; i < formats.length; i++)
            empty(x, "numFmt", "numFmtId", "" + (164 + i), "formatCode", formats[i]);
        x.writeEndElement();
        x.writeStartElement("fonts");
        x.writeAttribute("count", "2");
        for (int i = 0; i < 2; i++) {
            x.writeStartElement("font");
            empty(x, "sz", "val", "11");
            empty(x, "name", "val", "Calibri");
            if (i == 1) {
                x.writeEmptyElement("b");
                empty(x, "color", "rgb", "FFFFFFFF");
            }
            x.writeEndElement();
        }
        x.writeEndElement();
        x.writeStartElement("fills");
        x.writeAttribute("count", "3");
        for (String pattern : List.of("none", "gray125", "solid")) {
            x.writeStartElement("fill");
            x.writeStartElement("patternFill");
            x.writeAttribute("patternType", pattern);
            if (pattern.equals("solid")) empty(x, "fgColor", "rgb", "FF1D5268");
            x.writeEndElement();
            x.writeEndElement();
        }
        x.writeEndElement();
        x.writeStartElement("borders");
        x.writeAttribute("count", "1");
        x.writeEmptyElement("border");
        x.writeEndElement();
        x.writeStartElement("cellStyleXfs");
        x.writeAttribute("count", "1");
        empty(x, "xf", "numFmtId", "0", "fontId", "0", "fillId", "0", "borderId", "0");
        x.writeEndElement();
        x.writeStartElement("cellXfs");
        x.writeAttribute("count", "7");
        int[] numbers = {0, 0, 164, 165, 166, 3, 167};
        for (int i = 0; i < numbers.length; i++) {
            x.writeStartElement("xf");
            x.writeAttribute("numFmtId", "" + numbers[i]);
            x.writeAttribute("fontId", i == 1 ? "1" : "0");
            x.writeAttribute("fillId", i == 1 ? "2" : "0");
            x.writeAttribute("borderId", "0");
            x.writeAttribute("xfId", "0");
            x.writeAttribute("applyAlignment", "1");
            if (numbers[i] != 0) x.writeAttribute("applyNumberFormat", "1");
            empty(x, "alignment", "vertical", "top", "wrapText", "1");
            x.writeEndElement();
        }
        x.writeEndElement();
        x.writeStartElement("cellStyles");
        x.writeAttribute("count", "1");
        empty(x, "cellStyle", "name", "Normal", "xfId", "0", "builtinId", "0");
        x.writeEndElement();
        x.writeEndElement();
    }

    private static int columnWidth(Sheet sheet, int index) {
        int width = Math.min(60, Math.max(22, sheet.columns().get(index).title().length() + 3));
        for (var row : sheet.rows()) {
            if (row.get(index) instanceof String text) {
                int length = text.lines().mapToInt(String::length).max().orElse(0);
                width = Math.min(60, Math.max(width, length + 2));
            }
        }
        return width;
    }

    private static boolean xmlCharacter(int c) {
        return c == 9
                || c == 10
                || c == 13
                || c >= 32 && c <= 0xD7FF
                || c >= 0xE000 && c <= 0xFFFD
                || c >= 0x10000 && c <= 0x10FFFF;
    }

    private static String cleanText(String text) {
        var result = new StringBuilder();
        text.codePoints().filter(XlsxWorkbook::xmlCharacter).forEach(result::appendCodePoint);
        return result.toString();
    }

    private static String column(int index) {
        var result = new StringBuilder();
        do {
            result.insert(0, (char) ('A' + index % 26));
            index = index / 26 - 1;
        } while (index >= 0);
        return result.toString();
    }

    @FunctionalInterface
    private interface XmlPart {
        void write(XMLStreamWriter x) throws XMLStreamException;
    }

    private static void part(ZipOutputStream zip, String name, XmlPart body)
            throws IOException, XMLStreamException {
        zip.putNextEntry(new ZipEntry(name));
        var x = XMLOutputFactory.newFactory().createXMLStreamWriter(zip, "UTF-8");
        x.writeStartDocument("UTF-8", "1.0");
        body.write(x);
        x.writeEndDocument();
        x.flush();
        zip.closeEntry();
    }

    private static void root(XMLStreamWriter x, String name, String ns) throws XMLStreamException {
        x.writeStartElement(name);
        x.writeDefaultNamespace(ns);
    }

    private static void empty(XMLStreamWriter x, String name, String... attributes)
            throws XMLStreamException {
        x.writeEmptyElement(name);
        for (int i = 0; i < attributes.length; i += 2)
            x.writeAttribute(attributes[i], attributes[i + 1]);
    }
}
