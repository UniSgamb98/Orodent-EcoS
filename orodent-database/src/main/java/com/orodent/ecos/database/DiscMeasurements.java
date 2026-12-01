package com.orodent.ecos.database;

import com.google.gson.*;

import java.math.*;
import java.util.*;

/** Explicit one-based column mapping. Original readings remain separate from normalized inputs. */
public final class DiscMeasurements {
    private DiscMeasurements() {}

    public record Mapping(int diameterColumn, int heightColumn) {
        public Mapping {
            if (diameterColumn < 1
                    || heightColumn < 1
                    || diameterColumn > 32
                    || heightColumn > 32
                    || diameterColumn == heightColumn)
                throw new IllegalArgumentException(
                        "Le colonne di D e Hmedia devono essere diverse, tra 1 e 32.");
        }

        public static Mapping standard() {
            return new Mapping(1, 2);
        }

        public String json() {
            var j = new JsonObject();
            j.addProperty("D", diameterColumn);
            j.addProperty("Hmedia", heightColumn);
            j.addProperty("P", "bilancia");
            return j.toString();
        }

        public Map<String, BigDecimal> inputs(String micrometer, String scale) {
            String[] columns = micrometer.split("\\t", -1);
            if (columns.length < Math.max(diameterColumn, heightColumn))
                throw new IllegalArgumentException(
                        "La lettura del micrometro non contiene le colonne di diametro e altezza"
                                + " media configurate.");
            return Map.of(
                    "D",
                    number(columns[diameterColumn - 1], "Diametro medio"),
                    "Hmedia",
                    number(columns[heightColumn - 1], "Altezza media"),
                    "P",
                    number(scale, "Peso"));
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
