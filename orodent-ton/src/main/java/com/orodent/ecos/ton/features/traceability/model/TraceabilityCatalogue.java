package com.orodent.ecos.ton.features.traceability.model;

import com.orodent.ecos.database.TraceabilityBrowser.Scope;

import java.time.LocalDate;
import java.util.*;

/** Facets share the same produced scopes so either search direction yields the same history. */
public record TraceabilityCatalogue(List<Scope> scopes) {
    public TraceabilityCatalogue {
        scopes = List.copyOf(scopes);
    }

    public record Selection(
            String line, String product, String article, String title, String subtitle) {
        public boolean matches(Scope s) {
            if (article != null) return article.equals(s.article());
            if (product != null)
                return product.equals(s.productCode()) && line.equals(s.lineCode());
            return line.equals(s.lineCode());
        }

        public static Selection line(Scope s) {
            return new Selection(s.lineCode(), null, null, s.lineName(), s.lineCode());
        }

        public static Selection product(Scope s) {
            return new Selection(
                    s.lineCode(), s.productCode(), null, s.productName(), s.productCode());
        }

        public static Selection article(Scope s) {
            return new Selection(
                    s.lineCode(), s.productCode(), s.article(), s.article(), s.format());
        }

        public boolean same(Selection other) {
            return other != null
                    && Objects.equals(line, other.line)
                    && Objects.equals(product, other.product)
                    && Objects.equals(article, other.article);
        }
    }

    public record Lot(String code, LocalDate producedOn, int count, int articles) {}

    public List<Scope> matching(String articleQuery, String lotQuery) {
        String[] tokens = normalized(articleQuery).split("\\s+");
        String lot = normalized(lotQuery);
        return scopes.stream()
                .filter(s -> normalized(s.lot()).contains(lot))
                .filter(
                        s -> {
                            String text =
                                    normalized(
                                            s.lineCode()
                                                    + " "
                                                    + s.lineName()
                                                    + " "
                                                    + s.productCode()
                                                    + " "
                                                    + s.productName()
                                                    + " "
                                                    + s.article()
                                                    + " "
                                                    + s.format());
                            return Arrays.stream(tokens).allMatch(text::contains);
                        })
                .toList();
    }

    public static List<Lot> lots(List<Scope> scopes, Selection selection) {
        Map<String, List<Scope>> groups = new HashMap<>();
        for (Scope scope : scopes)
            if (selection == null || selection.matches(scope))
                groups.computeIfAbsent(scope.lot(), ignored -> new ArrayList<>()).add(scope);
        return groups.entrySet().stream()
                .map(
                        e ->
                                new Lot(
                                        e.getKey(),
                                        e.getValue().stream()
                                                .map(Scope::producedOn)
                                                .filter(Objects::nonNull)
                                                .max(Comparator.naturalOrder())
                                                .orElse(null),
                                        e.getValue().stream().mapToInt(Scope::count).sum(),
                                        e.getValue().size()))
                .sorted(
                        Comparator.comparing(
                                        Lot::producedOn,
                                        Comparator.nullsLast(Comparator.reverseOrder()))
                                .thenComparing(Lot::code, String.CASE_INSENSITIVE_ORDER))
                .toList();
    }

    private static String normalized(String text) {
        return Objects.requireNonNullElse(text, "")
                .strip()
                .toLowerCase(Locale.ROOT)
                .replace('×', 'x')
                .replace(',', '.')
                .replaceAll("\\s*x\\s*", "x");
    }
}
