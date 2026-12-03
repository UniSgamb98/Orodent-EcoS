package com.orodent.ecos.database;

import com.google.gson.*;

import java.math.*;
import java.util.*;

/** Explicit one-based column mapping. Original readings remain separate from normalized inputs. */
public final class DiscMeasurements {
    private DiscMeasurements() {}

    public record Mapping(int diameterColumn, Integer maximumDiameterColumn, int heightColumn) {
        /** Explicit legacy/two-column mapping; no maximum diameter is invented. */
        public Mapping(int diameterColumn, int heightColumn) {
            this(diameterColumn, null, heightColumn);
        }

        public Mapping {
            var columns = new ArrayList<Integer>(List.of(diameterColumn, heightColumn));
            if (maximumDiameterColumn != null) columns.add(maximumDiameterColumn);
            if (columns.stream().anyMatch(c -> c < 1 || c > 32)
                    || new HashSet<>(columns).size() != columns.size())
                throw new IllegalArgumentException(
                        "Le colonne di D, Dmax e Hmedia devono essere diverse, tra 1 e 32.");
        }

        public static Mapping standard() {
            return new Mapping(1, 2, 3);
        }

        public String json() {
            var j = new JsonObject();
            j.addProperty("D", diameterColumn);
            if (maximumDiameterColumn != null) j.addProperty("Dmax", maximumDiameterColumn);
            j.addProperty("Hmedia", heightColumn);
            j.addProperty("P", "bilancia");
            return j.toString();
        }

        public Map<String, BigDecimal> inputs(String micrometer, String scale) {
            String[] columns = micrometer.split("\\t", -1);
            int last =
                    Math.max(
                            diameterColumn,
                            Math.max(
                                    heightColumn,
                                    maximumDiameterColumn == null ? 0 : maximumDiameterColumn));
            if (columns.length < last)
                throw new IllegalArgumentException(
                        "La lettura del micrometro non contiene tutte le colonne configurate di"
                            + " diametro medio, massimo e altezza media.");
            var values = new LinkedHashMap<String, BigDecimal>();
            values.put("D", number(columns[diameterColumn - 1], "Diametro medio"));
            if (maximumDiameterColumn != null)
                values.put("Dmax", number(columns[maximumDiameterColumn - 1], "Diametro massimo"));
            values.put("Hmedia", number(columns[heightColumn - 1], "Altezza media"));
            values.put("P", number(scale, "Peso"));
            return Collections.unmodifiableMap(values);
        }
    }

    private static BigDecimal number(String raw, String name) {
        String text = raw.strip().replace(',', '.');
        if (!text.matches("[+]?\\d{1,9}(?:\\.\\d{1,9})?"))
            throw new IllegalArgumentException(name + ": lettura numerica non valida.");
        var result = new BigDecimal(text);
        if (result.signum() <= 0)
            throw new IllegalArgumentException(name + ": il valore deve essere positivo.");
        return result;
    }

    public static String json(Map<String, ?> values) {
        var j = new JsonObject();
        new TreeMap<>(values)
                .forEach(
                        (key, value) -> {
                            if (value instanceof Number n) j.addProperty(key, n);
                            else j.addProperty(key, Objects.toString(value, ""));
                        });
        return j.toString();
    }
}
