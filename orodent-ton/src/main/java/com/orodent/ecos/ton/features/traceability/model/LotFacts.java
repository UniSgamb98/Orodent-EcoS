package com.orodent.ecos.ton.features.traceability.model;

import com.google.gson.*;
import com.orodent.ecos.database.DiscTraceability.Lookup;

import java.math.BigDecimal;
import java.time.*;
import java.time.format.DateTimeFormatter;
import java.util.*;

/**
 * Presentation of saved facts only: no catalogue reads, recalculation or inferred version numbers.
 */
public final class LotFacts {
    public static final String MISSING = "Non registrato";
    private final JsonObject saved;
    private final List<JsonObject> profiles;
    private final Map<String, String> powderNames = new HashMap<>();
    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("dd/MM/yyyy"),
            TIME = DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm:ss");
    private static final Set<String> INTERNAL =
            Set.of(
                    "VERSIONE_MODIFICA",
                    "ORIGINE",
                    "AGGIORNATO_IL",
                    "ANAGRAFICA_JSON",
                    "CONFIGURAZIONE_PREDEFINITA_ID",
                    "SPECIFICHE_DA_VERIFICARE",
                    "CONTENUTO_MODELLO",
                    "CONTENUTO_HTML",
                    "content",
                    "id",
                    "revisionId",
                    "specificationId",
                    "compositionId",
                    "modelId",
                    "labelTemplateId",
                    "lineId",
                    "schemaVersion");

    public LotFacts(Lookup lookup) {
        saved = JsonParser.parseString(lookup.common()).getAsJsonObject();
        profiles = saved.has("varianti") ? objects(saved.get("varianti")) : List.of(saved);
        collectPowders(saved);
    }

    public JsonObject saved() {
        return saved;
    }

    public List<JsonObject> profiles() {
        return profiles;
    }

    public static JsonObject object(JsonElement value) {
        return value != null && value.isJsonObject() ? value.getAsJsonObject() : new JsonObject();
    }

    public static JsonObject child(JsonObject parent, String key) {
        return object(parent.get(key));
    }

    public static List<JsonObject> objects(JsonElement value) {
        if (value == null || !value.isJsonArray()) return List.of();
        var rows = new ArrayList<JsonObject>();
        for (var item : value.getAsJsonArray())
            if (item.isJsonObject()) rows.add(item.getAsJsonObject());
        return List.copyOf(rows);
    }

    public static String text(JsonObject parent, String key) {
        var value = parent.get(key);
        return value != null && value.isJsonPrimitive() ? value.getAsString() : "";
    }

    public static String first(String... values) {
        return Arrays.stream(values)
                .filter(v -> v != null && !v.isBlank())
                .findFirst()
                .orElse(MISSING);
    }

    public static JsonObject record(JsonObject snapshot) {
        return snapshot.has("record") ? child(snapshot, "record") : snapshot;
    }

    public static JsonObject component(JsonObject profile, String key) {
        return child(child(profile, "caratteristiche"), key);
    }

    public static String name(JsonObject snapshot, String fallback) {
        var row = record(snapshot);
        var meta = child(snapshot, "anagrafica");
        return first(
                text(meta, "CODICE"),
                text(row, "CODICE"),
                text(row, "NOME"),
                text(meta, "DESCRIZIONE"),
                fallback);
    }

    public static String version(JsonObject snapshot) {
        var row = record(snapshot);
        String v = text(row, "NUMERO_VERSIONE"), r = text(row, "NUMERO_REVISIONE");
        return v.isBlank() && r.isBlank()
                ? MISSING
                : (v.isBlank() ? "" : "v" + v)
                        + (v.isBlank() || r.isBlank() ? "" : " · ")
                        + (r.isBlank() ? "" : "r" + r);
    }

    public String powderName(String revisionId) {
        return powderNames.getOrDefault(revisionId, "Polvere · riferimento storico " + revisionId);
    }

    private void collectPowders(JsonElement value) {
        if (value.isJsonArray()) {
            for (var item : value.getAsJsonArray()) collectPowders(item);
        } else if (value.isJsonObject()) {
            var object = value.getAsJsonObject();
            if (object.has("revisionId")
                    && !text(object, "revisionId").isBlank()
                    && !text(object, "code").isBlank())
                powderNames.putIfAbsent(text(object, "revisionId"), text(object, "code"));
            for (var entry : object.entrySet()) collectPowders(entry.getValue());
        }
    }

    public static List<JsonObject> ordered(JsonElement value, String key) {
        return objects(value).stream()
                .sorted(
                        Comparator.comparing(
                                o -> {
                                    try {
                                        return new BigDecimal(text(o, key));
                                    } catch (NumberFormatException e) {
                                        return BigDecimal.ZERO;
                                    }
                                }))
                .toList();
    }

    public static boolean internal(String key) {
        return INTERNAL.contains(key)
                || key.toUpperCase(Locale.ROOT).endsWith("_ID")
                || key.endsWith("Id")
                || key.endsWith("_REVISIONE") && !key.equals("NUMERO_REVISIONE")
                || key.equals("ID");
    }

    public static String display(String key, JsonElement value) {
        if (value == null || value.isJsonNull())
            return key.equals("TEMPERATURA_OBIETTIVO_C") ? "Temperatura finale del ciclo" : MISSING;
        if (!value.isJsonPrimitive()) return value.toString();
        var primitive = value.getAsJsonPrimitive();
        if (primitive.isBoolean()) return primitive.getAsBoolean() ? "Sì" : "No";
        if (primitive.isString()
                && Set.of("diameter", "height", "temperature").contains(key)
                && primitive.getAsString().matches("[0-9]+(?:[.][0-9]+)?"))
            return display(key, new JsonPrimitive(new BigDecimal(primitive.getAsString())));
        if (primitive.isNumber()) {
            String number =
                    primitive
                            .getAsBigDecimal()
                            .stripTrailingZeros()
                            .toPlainString()
                            .replace('.', ',');
            String unit = unit(key);
            return number + unit;
        }
        String text = primitive.getAsString();
        if (text.isBlank()) return MISSING;
        // Recognize only complete saved ISO dates/timestamps; never reformat codes or formula text.
        try {
            if (text.matches("\\d{4}-\\d{2}-\\d{2}")) return DATE.format(LocalDate.parse(text));
            if (text.matches("\\d{4}-\\d{2}-\\d{2}[ T]\\d{2}:\\d{2}:\\d{2}(\\.\\d+)?"))
                return TIME.format(LocalDateTime.parse(text.replace(' ', 'T')));
        } catch (java.time.DateTimeException ignored) {
        }
        return switch (text) {
            case "APPROVATA" -> "Approvata";
            case "BOZZA" -> "Bozza";
            case "RITIRATA" -> "Ritirata";
            case "PREPARATA" -> "Confermata";
            case "landscape" -> "Orizzontale";
            case "portrait" -> "Verticale";
            default -> text;
        };
    }

    private static String unit(String key) {
        String upper = key.toUpperCase(Locale.ROOT);
        if (upper.endsWith("_MM")
                || Set.of("diameter", "height", "width", "margin", "pressDiameter", "thickness")
                        .contains(key)) return " mm";
        if (upper.endsWith("_MPA")) return " MPa";
        if (upper.equals("PRESSIONE_KG_CM2") || key.equals("pressure")) return " kg/cm²";
        if (upper.equals("GRAMMI_PER_MM")) return " g/mm";
        if (upper.equals("CLASSE_ITTRIA_Y")) return "Y";
        if (upper.contains("PERCENTUALE") || key.equals("percentage")) return " %";
        if (upper.endsWith("_MINUTI")) return " min";
        if (upper.endsWith("_C") || key.equals("temperature")) return " °C";
        if (upper.equals("PPM_OBIETTIVO")) return " ppm";
        if (Set.of("grams", "needed", "prepared", "weight").contains(key)) return " g";
        return "";
    }

    public static String display(JsonObject row, String key) {
        return display(key, row.get(key));
    }

    public static String title(String key) {
        return switch (key) {
            case "NUMERO_VERSIONE" -> "Versione";
            case "NUMERO_REVISIONE" -> "Revisione";
            case "DIAMETRO_ARTICOLO_MM", "diameter" -> "Diametro articolo";
            case "DIAMETRO_MM" -> "Diametro";
            case "ALTEZZA_MM", "height" -> "Altezza";
            case "CLASSE_ITTRIA_Y" -> "Classe Y";
            case "RESISTENZA_MPA" -> "Resistenza";
            case "PRESSIONE_KG_CM2", "pressure" -> "Pressione";
            case "GRAMMI_PER_MM" -> "Peso per millimetro";
            case "PPM_OBIETTIVO" -> "Croma dello strato";
            case "PERCENTUALE_MASSA", "percentage" -> "Percentuale in massa";
            case "PERCENTUALE_ALTEZZA" -> "Percentuale di altezza";
            case "data_produzione", "date" -> "Data produzione";
            case "data_scadenza", "expiryDate" -> "Scadenza";
            case "productionDate" -> "Data produzione";
            case "articleCode" -> "Codice articolo";
            case "productCode" -> "Codice prodotto";
            case "productName" -> "Prodotto";
            case "lot" -> "Lotto";
            case "gtin" -> "GTIN";
            case "count", "discCount" -> "Dischi";
            case "needed" -> "Peso necessario";
            case "prepared" -> "Peso preparato";
            case "weight", "grams" -> "Peso";
            case "pressDiameter" -> "Diametro di pressatura";
            case "notes" -> "Note";
            case "article" -> "Articolo";
            case "product" -> "Prodotto";
            case "line" -> "Linea";
            case "furnace" -> "Forno";
            case "production" -> "Riferimento produzione";
            case "temperature" -> "Temperatura finale";
            case "articleRevision" -> "Revisione articolo";
            case "productionDateGs1" -> "Data produzione GS1";
            case "expiryDateGs1" -> "Scadenza GS1";
            case "width" -> "Larghezza";
            case "margin" -> "Margine";
            case "orientation" -> "Orientamento";
            case "format" -> "Formato";
            case "lineName" -> "Linea";
            case "lineCode" -> "Codice linea";
            case "color" -> "Colore";
            case "description" -> "Descrizione";
            case "specificationVersion" -> "Versione specifica";
            case "compositionVersion" -> "Versione composizione";
            case "modelVersion" -> "Versione modello disco";
            case "modelCode" -> "Codice modello disco";
            case "labelTemplateLabel" -> "Modello etichetta";
            case "name" -> "Nome";
            case "code" -> "Codice";
            case "number" -> "Numero";
            case "quantity" -> "Quantità";
            case "thickness" -> "Spessore";
            case "calculation" -> "Metodo di preparazione";
            case "CREATO_IL", "emessa_il" -> "Registrata il";
            case "TEMPERATURA_OBIETTIVO_C" -> "Temperatura obiettivo";
            default -> {
                String words =
                        key.replaceAll("([a-z])([A-Z])", "$1 $2")
                                .replace('_', ' ')
                                .toLowerCase(Locale.ITALIAN);
                yield words.isEmpty()
                        ? "Dato"
                        : Character.toUpperCase(words.charAt(0)) + words.substring(1);
            }
        };
    }
}
