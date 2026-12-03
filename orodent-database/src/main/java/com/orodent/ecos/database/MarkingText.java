package com.orodent.ecos.database;

import com.google.gson.*;
import com.orodent.ecos.core.math.FormulaProgram;
import com.orodent.ecos.database.CubatureRuleVersions.Version;

import java.math.*;
import java.util.*;
import java.util.regex.Pattern;

/** Deterministic marking text shared by the editor and frozen production jobs. */
public final class MarkingText {
    private MarkingText() {}

    private static final Pattern TOKEN = Pattern.compile("\\{([A-Za-z][A-Za-z0-9_]{0,31})\\}");

    public record Field(String name, String label, boolean numeric) {}

    public record Template(
            String text, Long ruleId, Map<String, Integer> decimals, String separator) {
        public Template {
            text = Objects.requireNonNull(text);
            decimals = Map.copyOf(decimals);
            if (!Set.of(".", ",").contains(separator))
                throw new IllegalArgumentException("Separatore decimale non valido.");
            decimals.forEach(
                    (key, value) -> {
                        if (value < 0 || value > 8)
                            throw new IllegalArgumentException(
                                    "Decimali: scegli un numero da 0 a 8.");
                    });
        }
    }

    public static List<Field> fields(Version rule) {
        var fields =
                new ArrayList<>(
                        List.of(
                                new Field("codice_articolo", "Codice articolo", false),
                                new Field("descrizione_articolo", "Descrizione articolo", false),
                                new Field("codice_prodotto", "Codice prodotto", false),
                                new Field("lotto", "Lotto", false),
                                new Field("numero_batch", "Numero batch del disco", false),
                                new Field(
                                        "diametro_nominale",
                                        "Diametro nominale articolo · mm",
                                        true),
                                new Field(
                                        "altezza_nominale", "Altezza nominale articolo · mm", true),
                                new Field("D", "Diametro medio misurato · mm", true),
                                new Field("Dmax", "Diametro massimo misurato · mm", true),
                                new Field("Hmedia", "Altezza media misurata · mm", true),
                                new Field("P", "Peso · g", true)));
        if (rule != null) {
            if (!Set.of("APPROVATA", "RITIRATA").contains(rule.state()))
                throw new IllegalArgumentException("Seleziona una regola di cubatura approvata.");
            for (String name : FormulaProgram.compile(rule.formulas()).outputs()) {
                if (fields.stream().anyMatch(f -> f.name().equals(name)))
                    throw new IllegalArgumentException(
                            "Il risultato "
                                    + name
                                    + " coincide con un campo della marcatura. Rinominalo nella"
                                    + " regola di cubatura.");
                fields.add(new Field(name, "Risultato calcolato", true));
            }
        }
        return List.copyOf(fields);
    }

    public static List<String> references(String text) {
        var names = new LinkedHashSet<String>();
        var matcher = TOKEN.matcher(text);
        int end = 0;
        while (matcher.find()) {
            checkLiteral(text.substring(end, matcher.start()));
            names.add(matcher.group(1));
            end = matcher.end();
        }
        checkLiteral(text.substring(end));
        return List.copyOf(names);
    }

    private static void checkLiteral(String text) {
        if (text.indexOf('{') >= 0 || text.indexOf('}') >= 0)
            throw new IllegalArgumentException("Campo non valido: usa {nome_variabile}.");
    }

    public static void validate(Template draft, Version rule) {
        if (draft.text().isBlank())
            throw new IllegalArgumentException("Inserisci la scritta da marcare.");
        if (!Objects.equals(draft.ruleId(), rule == null ? null : rule.id()))
            throw new IllegalArgumentException("Versione della regola di cubatura non coerente.");
        var fields = fields(rule);
        var names = fields.stream().map(Field::name).toList();
        for (String name : references(draft.text()))
            if (!names.contains(name))
                throw new IllegalArgumentException(
                        "Campo non disponibile: "
                                + name
                                + ". Scegli la regola di cubatura o correggi il nome.");
        for (String name : draft.decimals().keySet())
            if (fields.stream().noneMatch(f -> f.numeric() && f.name().equals(name)))
                throw new IllegalArgumentException("Formato numerico non valido per " + name + ".");
    }

    public static String render(Template draft, Version rule, Map<String, ?> values) {
        validate(draft, rule);
        var numeric = new HashSet<String>();
        fields(rule).stream().filter(Field::numeric).forEach(f -> numeric.add(f.name()));
        var matcher = TOKEN.matcher(draft.text());
        var result = new StringBuilder();
        int end = 0;
        while (matcher.find()) {
            result.append(draft.text(), end, matcher.start());
            String name = matcher.group(1);
            Object value = values.get(name);
            if (value == null) throw new IllegalArgumentException("Valore mancante: " + name + ".");
            if (numeric.contains(name)) {
                if (!(value instanceof BigDecimal number))
                    throw new IllegalArgumentException("Valore numerico richiesto: " + name + ".");
                if (number.precision() - number.scale() > 100 || number.scale() > 1000)
                    throw new IllegalArgumentException("Valore fuori intervallo: " + name + ".");
                result.append(
                        number.setScale(
                                        draft.decimals().getOrDefault(name, 3),
                                        RoundingMode.HALF_UP)
                                .toPlainString()
                                .replace(".", draft.separator()));
            } else result.append(value);
            end = matcher.end();
        }
        return result.append(draft.text(), end, draft.text().length()).toString();
    }

    public static String formatsJson(Map<String, Integer> formats) {
        var json = new JsonObject();
        new TreeMap<>(formats).forEach(json::addProperty);
        return json.toString();
    }

    public static Map<String, Integer> formats(String json) {
        var values = new LinkedHashMap<String, Integer>();
        JsonParser.parseString(json)
                .getAsJsonObject()
                .entrySet()
                .forEach(e -> values.put(e.getKey(), e.getValue().getAsInt()));
        return Map.copyOf(values);
    }
}
