package com.orodent.ecos.ton.features.compositions.service;

import static com.orodent.ecos.ton.features.compositions.model.Compositions.*;

import java.math.*;
import java.util.*;

/**
 * The laboratory's empirical ppm rule. Percent inputs/outputs use percent points, not fractions.
 */
public final class CompositionChroma {
    private CompositionChroma() {}

    public record Result(
            Map<Long, BigDecimal> percentages,
            BigDecimal gray,
            BigDecimal chromatic,
            BigDecimal whiteTarget,
            BigDecimal whiteActual,
            BigDecimal hpTotal) {
        public Result {
            percentages = Map.copyOf(percentages);
        }

        public List<Ingredient> ingredients() {
            return percentages.entrySet().stream()
                    .filter(e -> e.getValue().signum() > 0)
                    .sorted(Map.Entry.comparingByKey())
                    .map(e -> new Ingredient(e.getKey(), e.getValue()))
                    .toList();
        }
    }

    public static ChromaGroup group(PowderRef p) {
        if (p == null) throw invalid("Seleziona una polvere per calcolare il croma.");
        return switch (Objects.toString(p.color(), "")) {
            case "BIANCA" -> ChromaGroup.BIANCA;
            case "GIALLA", "ROSA" -> ChromaGroup.CROMATICA;
            case "GRIGIA" -> ChromaGroup.GRIGIA;
            default ->
                    throw invalid(
                            p.code() + ": specifica il colore della polvere prima di usare i ppm.");
        };
    }

    public static Result calculate(Chroma input) {
        return calculate(input, 1);
    }

    /** Import can retain the database's four-decimal precision while preserving group totals. */
    public static Result calculate(Chroma input, int scale) {
        if (scale < 1 || scale > 4)
            throw invalid("Precisione percentuali: da uno a quattro decimali.");
        return compute(input, true, scale);
    }

    /** During editing, update individual percentages even while tint ratios are incomplete. */
    public static Result preview(Chroma input) {
        return preview(input, 1);
    }

    public static Result preview(Chroma input, int scale) {
        if (scale < 1 || scale > 4)
            throw invalid("Precisione percentuali: da uno a quattro decimali.");
        return compute(input, false, scale);
    }

    private static Result compute(Chroma input, boolean requireCompleteTint, int scale) {
        BigDecimal hundred = new BigDecimal("100");
        // ppm/2000 is a fraction. In percent points it is ppm/20.
        BigDecimal totalColor = input.ppm().divide(new BigDecimal("20"));
        BigDecimal gray = sum(input, ChromaGroup.GRIGIA), white = sum(input, ChromaGroup.BIANCA);
        BigDecimal budget = totalColor.subtract(input.grayIncluded() ? gray : BigDecimal.ZERO);
        if (budget.signum() < 0)
            throw invalid(
                    "Il grigio richiede almeno "
                            + plain(gray.multiply(new BigDecimal("20")))
                            + " ppm. Riduci il grigio o aumenta i ppm.");
        var colored =
                input.parts().stream().filter(p -> p.group() == ChromaGroup.CROMATICA).toList();
        BigDecimal hp = sum(input, ChromaGroup.CROMATICA);
        if (requireCompleteTint && !colored.isEmpty() && hp.compareTo(hundred) != 0)
            throw invalid("Rapporti rosa e gialle: " + plain(hp) + "%. La somma deve essere 100%.");
        if (budget.signum() > 0 && colored.isEmpty())
            throw invalid("Aggiungi almeno una polvere rosa o gialla per il croma richiesto.");
        var percentages = new LinkedHashMap<Long, BigDecimal>();
        for (var p : input.parts())
            if (p.group() != ChromaGroup.CROMATICA)
                percentages.put(p.powderRevisionId(), p.value());
        percentages.putAll(distribute(budget, colored, scale));
        BigDecimal roundedBudget = budget.setScale(scale, RoundingMode.HALF_UP);
        return new Result(
                percentages,
                gray,
                roundedBudget,
                hundred.subtract(gray).subtract(roundedBudget),
                white,
                hp);
    }

    /**
     * Round coloured percentages to the requested precision; distribute residuals to keep the
     * rounded group total exact.
     */
    private static Map<Long, BigDecimal> distribute(
            BigDecimal budget, List<ChromaPart> parts, int scale) {
        var result = new LinkedHashMap<Long, BigDecimal>();
        if (parts.isEmpty()) return result;
        record Part(long id, BigDecimal exact, BigInteger floor) {}
        var ticks = budget.setScale(scale, RoundingMode.HALF_UP).movePointRight(scale);
        var values =
                parts.stream()
                        .map(
                                p -> {
                                    var exact = ticks.multiply(p.value()).movePointLeft(2);
                                    return new Part(
                                            p.powderRevisionId(),
                                            exact,
                                            exact.setScale(0, RoundingMode.FLOOR)
                                                    .toBigIntegerExact());
                                })
                        .toList();
        int remaining =
                values.stream()
                        .map(Part::exact)
                        .reduce(BigDecimal.ZERO, BigDecimal::add)
                        .setScale(0, RoundingMode.HALF_UP)
                        .toBigIntegerExact()
                        .subtract(
                                values.stream()
                                        .map(Part::floor)
                                        .reduce(BigInteger.ZERO, BigInteger::add))
                        .intValueExact();
        var order = new ArrayList<>(values);
        order.sort(
                Comparator.<Part, BigDecimal>comparing(
                                p -> p.exact().subtract(new BigDecimal(p.floor())))
                        .reversed()
                        .thenComparingLong(Part::id));
        var bonus = new HashSet<Long>();
        for (int n = 0; n < remaining; n++) bonus.add(order.get(n).id());
        for (var p : values)
            result.put(
                    p.id(),
                    new BigDecimal(
                                    p.floor()
                                            .add(
                                                    bonus.contains(p.id())
                                                            ? BigInteger.ONE
                                                            : BigInteger.ZERO),
                                    scale)
                            .stripTrailingZeros());
        return result;
    }

    private static BigDecimal sum(Chroma c, ChromaGroup group) {
        return c.parts().stream()
                .filter(p -> p.group() == group)
                .map(ChromaPart::value)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    public static BigDecimal ppm(Layer layer, Map<Long, PowderRef> powders) {
        BigDecimal color = BigDecimal.ZERO;
        for (var i : layer.ingredients())
            if (group(powders.get(i.powderRevisionId())) == ChromaGroup.CROMATICA
                    || (group(powders.get(i.powderRevisionId())) == ChromaGroup.GRIGIA
                            && (layer.chroma() == null || layer.chroma().grayIncluded())))
                color = color.add(i.mass());
        return color.multiply(new BigDecimal("20")).stripTrailingZeros();
    }

    private static String plain(BigDecimal n) {
        return n.stripTrailingZeros().toPlainString().replace('.', ',');
    }
}
