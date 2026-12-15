package com.orodent.ecos.costi.consumption;

import com.orodent.ecos.costi.consumption.Consumption.*;
import com.orodent.ecos.costi.products.model.ProductCosts.Article;

import java.math.BigDecimal;
import java.time.*;
import java.time.format.*;
import java.util.*;

/** Clipboard data is a temporary, independent source, never a set of TON production records. */
public final class ExcelHistory {
    public static final int MAX_CHARS = 8 * 1024 * 1024;
    private static final DateTimeFormatter DATE =
            DateTimeFormatter.ofPattern("d/M/uuuu").withResolverStyle(ResolverStyle.STRICT);
    private static final DateTimeFormatter SHORT_DATE =
            new DateTimeFormatterBuilder()
                    .appendPattern("d/M/")
                    .appendValueReduced(java.time.temporal.ChronoField.YEAR, 2, 2, 2000)
                    .toFormatter()
                    .withResolverStyle(ResolverStyle.STRICT);

    private ExcelHistory() {}

    public record Row(
            int line,
            String dateText,
            String sourceCode,
            String quantityText,
            LocalDate date,
            String code,
            BigDecimal quantity,
            String error) {}

    public record Match(
            Row row, String configuration, String status, boolean included, boolean valid) {}

    public record Result(List<Match> rows, Analysis analysis) {
        public Result {
            rows = List.copyOf(rows);
        }
    }

    public static List<Row> parse(String text) {
        if (text == null || text.isBlank())
            throw new IllegalArgumentException(
                    "Incolla le colonne Data, Codice articolo e Quantità da Excel.");
        if (text.length() > MAX_CHARS)
            throw new IllegalArgumentException(
                    "Selezione troppo grande: massimo 8 MiB di testo e 100.000 righe.");
        var rows = new ArrayList<Row>();
        String[] lines = text.split("\\R", -1);
        if (lines.length > 100001)
            throw new IllegalArgumentException("Selezione troppo grande: massimo 100.000 righe.");
        for (int i = 0; i < lines.length; i++) {
            if (lines[i].isBlank()) continue;
            String[] cells = lines[i].split(lines[i].contains("\t") ? "\t" : ";", -1);
            String dateText = cell(cells, 0), source = cell(cells, 1), amount = cell(cells, 2);
            if (dateText.isBlank() && source.isBlank() && amount.isBlank()) continue;
            if (rows.isEmpty()
                    && dateText.toLowerCase(Locale.ROOT).startsWith("data")
                    && (source.toLowerCase(Locale.ROOT).contains("articol")
                            || source.toLowerCase(Locale.ROOT).contains("codic"))) {
                String header =
                        java.text.Normalizer.normalize(amount, java.text.Normalizer.Form.NFD)
                                .replaceAll("\\p{M}", "")
                                .toLowerCase(Locale.ROOT)
                                .replace(".", "")
                                .replace(" ", "");
                if (!header.startsWith("quant")
                        && !List.of("qta", "pezzi", "pz", "cad").contains(header))
                    throw new IllegalArgumentException(
                            "La terza colonna deve contenere le quantità, non il mese o altri"
                                + " dati.");
                continue;
            }
            var errors = new ArrayList<String>();
            LocalDate date = null;
            BigDecimal quantity = null;
            if (cells.length < 3)
                errors.add("Copia tutte e tre le colonne: Data, Codice articolo, Quantità");
            try {
                date = date(dateText);
            } catch (RuntimeException invalid) {
                errors.add("Data non valida: usa gg/mm/aaaa");
            }
            String code = normalizeCode(source);
            if (code.isBlank()) errors.add("Codice articolo mancante");
            try {
                quantity = quantity(amount);
            } catch (RuntimeException invalid) {
                errors.add("Quantità non valida: usa un numero intero non negativo");
            }
            rows.add(
                    new Row(
                            i + 1,
                            dateText,
                            source,
                            amount,
                            date,
                            code,
                            quantity,
                            String.join(" · ", errors)));
        }
        if (rows.isEmpty())
            throw new IllegalArgumentException("La selezione non contiene righe da calcolare.");
        return List.copyOf(rows);
    }

    public static String normalizeCode(String code) {
        String value = Objects.requireNonNullElse(code, "").strip();
        return value.endsWith("-") ? value.substring(0, value.length() - 1).stripTrailing() : value;
    }

    private static String cell(String[] cells, int index) {
        return index < cells.length ? cells[index].strip() : "";
    }

    private static LocalDate date(String text) {
        if (text.matches("[0-9]{4}-[0-9]{2}-[0-9]{2}")) return LocalDate.parse(text);
        return LocalDate.parse(
                text, text.matches("[0-9]{1,2}/[0-9]{1,2}/[0-9]{2}") ? SHORT_DATE : DATE);
    }

    private static BigDecimal quantity(String text) {
        String value = text.replace(" ", "").replace("\u00a0", "").replace("\u202f", "");
        if (value.matches("[+]?[0-9]{1,3}(\\.[0-9]{3})+(,0+)?")) value = value.replace(".", "");
        if (!value.matches("[+]?[0-9]+([.,][0-9]+)?")) throw new IllegalArgumentException();
        BigDecimal number = new BigDecimal(value.replace(',', '.')).stripTrailingZeros();
        if (number.signum() < 0 || number.scale() > 0 || number.precision() - number.scale() > 15)
            throw new IllegalArgumentException();
        return number;
    }

    public static Result calculate(Snapshot reference, Request request, List<Row> rows) {
        var articles = new HashMap<String, Article>();
        reference.catalogue().articles().forEach(a -> articles.put(a.code(), a));
        var matches = new ArrayList<Match>();
        var movements = new ArrayList<Movement>();
        var warnings = new ArrayList<String>();
        int invalid = 0, outside = 0;
        for (Row row : rows) {
            if (row.date() != null
                    && (row.date().isBefore(request.from())
                            || row.date().isAfter(request.through()))) {
                outside++;
                matches.add(new Match(row, "", "Fuori periodo · esclusa", false, true));
                continue;
            }
            Article article = articles.get(row.code());
            var spec =
                    article == null
                            ? null
                            : reference
                                    .catalogue()
                                    .specifications()
                                    .getOrDefault(article.id(), List.of())
                                    .stream()
                                    .filter(
                                            s ->
                                                    Objects.equals(article.preferredId(), s.id())
                                                            && reference
                                                                    .approved()
                                                                    .contains(s.id()))
                                    .findFirst()
                                    .orElse(null);
            String problem =
                    !row.error().isBlank()
                            ? row.error()
                            : article == null
                                    ? "Articolo non trovato"
                                    : spec == null
                                            ? "Configurazione predefinita approvata non disponibile"
                                            : "";
            if (!problem.isBlank()) {
                invalid++;
                matches.add(new Match(row, "", problem, false, false));
                warnings.add("Riga " + row.line() + " · " + row.sourceCode() + ": " + problem);
            } else {
                matches.add(
                        new Match(
                                row,
                                "v" + spec.version() + " · predefinita",
                                "Riconosciuta",
                                true,
                                true));
                movements.add(
                        new Movement(
                                row.date(), Basis.EXCEL, article.id(), spec.id(), row.quantity()));
            }
        }
        if (outside > 0)
            warnings.add(
                    outside + " righe fuori dal periodo storico selezionato: escluse dal calcolo.");
        if (invalid > 0)
            warnings.add(
                    "Storico Excel incompleto: correggi le righe segnalate per ottenere una"
                            + " previsione affidabile.");
        if (movements.isEmpty()) warnings.add("Nessuna riga utilizzabile nel periodo selezionato.");
        if (request.through().equals(request.today()))
            warnings.add(
                    "Lo storico include oggi: il giorno corrente è contato come una giornata intera"
                            + " e può essere parziale.");
        warnings.add(
                "Storico Excel: consumo teorico con configurazioni attualmente approvate."
                        + " Produzioni e vendite già registrate non sono sommate.");
        var snapshot =
                new Snapshot(
                        reference.catalogue(),
                        reference.powders(),
                        movements,
                        warnings,
                        reference.approved(),
                        reference.arrivals(),
                        reference.catalogue());
        Analysis analysis = new ConsumptionEngine().analyseExcel(snapshot, request, invalid == 0);
        long uncalculated = analysis.series().stream().filter(s -> !s.complete()).count();
        if (invalid == 0 && !movements.isEmpty() && uncalculated > 0) {
            var allWarnings = new ArrayList<>(analysis.warnings());
            allWarnings.add(
                    "Previsione non determinabile: verifica le configurazioni e il calendario"
                            + " indicati negli avvisi.");
            analysis = new Analysis(snapshot, request, analysis.series(), allWarnings);
        }
        return new Result(matches, analysis);
    }
}
