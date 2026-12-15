package com.orodent.ecos.ton.features.traceability.model;

import static com.orodent.ecos.ton.features.traceability.model.LotFacts.*;
import static com.orodent.ecos.ton.features.traceability.model.LotSheet.*;

import com.google.gson.*;
import com.orodent.ecos.database.DiscTraceability.Lookup;

import java.util.*;
import java.util.function.Supplier;

/** Decodes saved snapshots once on the service worker, with no reads of today's catalogue. */
public final class LotSheetMapper {
    private final LotFacts facts;
    private final String article;

    private LotSheetMapper(Lookup lookup) {
        facts = new LotFacts(lookup);
        article = lookup.article();
    }

    public static LotSheet map(Lookup lookup) {
        var mapper = new LotSheetMapper(lookup);
        var profiles = new ArrayList<Profile>();
        for (int i = 0; i < mapper.facts.profiles().size(); i++)
            profiles.add(mapper.profile(mapper.facts.profiles().get(i), i + 1));
        return new LotSheet(
                profiles,
                !lookup.homogeneous() || profiles.size() > 1,
                lookup.count(),
                new GsonBuilder().setPrettyPrinting().create().toJson(mapper.facts.saved()),
                mapper.productions(),
                mapper.documents());
    }

    private Profile profile(JsonObject profile, int number) {
        var identity = child(profile, "identita");
        var references = new ArrayList<Reference>();
        for (String[] item :
                List.of(
                        new String[] {"prodotto", "Prodotto", "identity"},
                        new String[] {"articolo", "Articolo", "identity"},
                        new String[] {"composizione", "Composizione", "composition"},
                        new String[] {"modello_disco", "Modello disco", "model"},
                        new String[] {"calcolo", "Cubatura", "rules"},
                        new String[] {"marcatura", "Marcatura", "rules"},
                        new String[] {"etichetta", "Etichetta", "documents"},
                        new String[] {"programma_cottura", "Programma di cottura", "firing"})) {
            var snapshot = component(profile, item[0]);
            String fallback =
                    item[0].equals("composizione")
                            ? name(
                                    component(profile, "prodotto"),
                                    text(identity, "prodotto_codice"))
                            : item[0].equals("articolo")
                                    ? article
                                    : item[0].equals("prodotto")
                                            ? text(identity, "prodotto_codice")
                                            : "";
            references.add(
                    new Reference(
                            item[1],
                            snapshot.isEmpty() ? MISSING : name(snapshot, fallback),
                            version(snapshot),
                            item[2],
                            !snapshot.isEmpty()));
        }
        var identityDetails = box();
        identityDetails.addAll(label("Articolo e lotto", "trace-section-title"), fields(identity));
        for (String key : List.of("prodotto", "articolo"))
            identityDetails.addAll(
                    label(
                            key.equals("prodotto") ? "Prodotto utilizzato" : "Articolo utilizzato",
                            "trace-section-title"),
                    snapshotDetails(component(profile, key)));
        var rules = box();
        for (String key : List.of("calcolo", "marcatura"))
            rules.addAll(
                    label(
                            key.equals("calcolo") ? "Regola di cubatura" : "Modello di marcatura",
                            "trace-section-title"),
                    snapshotDetails(component(profile, key)));
        rules.add(
                label(
                        "Il testo effettivamente calcolato per ciascun disco è consultabile nella"
                                + " scheda Dischi.",
                        "muted-label"));
        var firing = box();
        var oven = new JsonObject();
        for (String key :
                List.of("forno_codice", "forno_nome", "forno_revisione", "temperatura_finale_c"))
            if (identity.has(key)) oven.add(key, identity.get(key));
        firing.add(fields(oven));
        for (String key : List.of("programma_cottura", "programma_precedente")) {
            var snapshot = component(profile, key);
            if (!snapshot.isEmpty())
                firing.addAll(
                        label(
                                key.equals("programma_cottura")
                                        ? "Programma utilizzato"
                                        : "Programma precedente",
                                "trace-section-title"),
                        snapshotDetails(snapshot));
        }
        return new Profile(
                "Configurazione "
                        + number
                        + " · "
                        + display(identity, "data_produzione")
                        + " · "
                        + version(component(profile, "prodotto")),
                new Summary(
                        display(identity, "data_produzione"), display(identity, "data_scadenza")),
                references,
                identityDetails.build(),
                composition(profile),
                model(profile),
                rules.build(),
                firing.build());
    }

    private Content composition(JsonObject profile) {
        var content = box();
        var composition = component(profile, "composizione");
        if (composition.size() == 0) return missing();
        content.add(fields(record(composition)));
        var powders = child(child(profile, "caratteristiche"), "polveri");
        var ingredients = ordered(composition.get("COMPOSIZIONE_INGREDIENTI"), "NUMERO_STRATO");
        var layers = ordered(composition.get("COMPOSIZIONE_STRATI"), "NUMERO_STRATO");
        // Historical snapshots may contain ingredients even if the layer metadata was not saved.
        var layerNumbers = new TreeSet<Integer>();
        for (var row : layers) addLayer(layerNumbers, row);
        for (var row : ingredients) addLayer(layerNumbers, row);
        for (int number : layerNumbers) {
            var layer =
                    layers.stream()
                            .filter(r -> text(r, "NUMERO_STRATO").equals("" + number))
                            .findFirst()
                            .orElse(new JsonObject());
            content.add(
                    label(
                            "Strato "
                                    + number
                                    + (text(layer, "NOME").isBlank()
                                            ? ""
                                            : " · " + text(layer, "NOME")),
                            "trace-section-title"));
            content.add(fieldsWithout(layer, Set.of("NUMERO_STRATO", "NOME")));
            var rows = new ArrayList<List<Text>>();
            for (var ingredient : ingredients)
                if (text(ingredient, "NUMERO_STRATO").equals("" + number)) {
                    String id = text(ingredient, "POLVERE_REVISIONE_ID");
                    rows.add(
                            List.of(
                                    label(facts.powderName(id), ""),
                                    label(version(child(powders, id)), "muted-label"),
                                    label(display(ingredient, "PERCENTUALE_MASSA"), "")));
                }
            content.add(
                    table(
                            List.of("Polvere", "Versione", "Percentuale in massa"),
                            rows,
                            47,
                            20,
                            33));
        }
        content.add(label("Schede delle polveri utilizzate", "trace-section-title"));
        if (powders.size() == 0) content.add(missing());
        for (var entry : powders.entrySet()) {
            var snapshot = object(entry.getValue());
            content.add(
                    fold(
                            facts.powderName(entry.getKey()) + " · " + version(snapshot),
                            () -> snapshotDetails(snapshot)));
        }
        return content.build();
    }

    private static void addLayer(Set<Integer> numbers, JsonObject row) {
        try {
            numbers.add(Integer.parseInt(text(row, "NUMERO_STRATO")));
        } catch (NumberFormatException ignored) {
        }
    }

    private Content model(JsonObject profile) {
        var content = box();
        var model = component(profile, "modello_disco");
        if (model.size() == 0) return missing();
        content.add(fields(record(model)));
        var moulds = child(child(profile, "caratteristiche"), "diametri_stampi");
        for (String key :
                List.of(
                        "MODELLO_STRATI",
                        "MODELLO_SOVRAMATERIALI",
                        "MODELLO_DIAMETRI",
                        "MODELLO_DIAM_STAMPI",
                        "MODELLO_STAMPO_RIF",
                        "MODELLO_STAMPI_AMMESSI")) {
            var records = objects(model.get(key));
            if (records.isEmpty()) continue;
            var rows = new JsonArray();
            records.stream()
                    .sorted(
                            Comparator.comparing(
                                    r ->
                                            numeric(
                                                    r,
                                                    key.equals("MODELLO_STRATI")
                                                            ? "NUMERO_STRATO"
                                                            : "DIAMETRO_ARTICOLO_MM")))
                    .forEach(
                            row -> {
                                var copy = row.deepCopy();
                                String id = text(row, "STAMPO_VERSIONE_ID");
                                if (!id.isBlank())
                                    copy.addProperty(
                                            "Versione diametro stampo", version(child(moulds, id)));
                                rows.add(copy);
                            });
            content.addAll(label(collectionTitle(key), "trace-section-title"), rows(rows));
        }
        if (moulds.size() > 0)
            content.add(
                    fold(
                            "Schede dei diametri degli stampi",
                            () -> {
                                var details = box();
                                for (var entry : moulds.entrySet())
                                    details.add(snapshotDetails(object(entry.getValue())));
                                return details.build();
                            }));
        return content.build();
    }

    private static java.math.BigDecimal numeric(JsonObject row, String key) {
        try {
            return new java.math.BigDecimal(text(row, key));
        } catch (NumberFormatException e) {
            return java.math.BigDecimal.ZERO;
        }
    }

    private Content productions() {
        var content = box();
        var plans = objects(facts.saved().get("produzioni"));
        if (plans.isEmpty()) return missing();
        content.add(
                label(
                        "Piani associati all’articolo e al lotto. Quantità e pesi restano"
                                + " quelli registrati nel piano. Le quantità dei piani possono"
                                + " comprendere altri articoli o dischi assegnati ad altri"
                                + " lotti.",
                        "muted-label"));
        var rows = new ArrayList<List<Text>>();
        for (var entry : plans) {
            var plan = child(entry, "piano_conservato");
            rows.add(
                    List.of(
                            label(first(text(entry, "riferimento")), ""),
                            label(display(plan, "date"), ""),
                            label(planArticleQuantity(plan), ""),
                            label(display(plan, "count"), "")));
        }
        content.add(
                table(
                        List.of("Produzione", "Data", "Articolo nel piano", "Dischi nel piano"),
                        rows,
                        27,
                        25,
                        24,
                        24));
        for (var entry : plans)
            content.add(fold(first(text(entry, "riferimento")), () -> production(entry)));
        return content.build();
    }

    private String planArticleQuantity(JsonObject plan) {
        var formats = objects(plan.get("formats"));
        var matches =
                formats.stream()
                        .filter(f -> article.equals(text(child(f, "article"), "code")))
                        .toList();
        if (matches.isEmpty()) return MISSING;
        int total = 0;
        for (var format : matches) {
            try {
                total += Integer.parseInt(text(format, "quantity"));
            } catch (NumberFormatException e) {
                return MISSING;
            }
        }
        return Integer.toString(total);
    }

    private Content production(JsonObject entry) {
        var plan = child(entry, "piano_conservato");
        var content = box();
        if (plan.isEmpty()) return fields(entry);
        content.addAll(
                fields(plan),
                label("Prodotto nel piano", "trace-section-title"),
                fields(child(plan, "product")));
        for (var format : objects(plan.get("formats"))) {
            var article = child(format, "article");
            content.add(
                    fold(
                            "Articolo "
                                    + first(text(article, "code"))
                                    + " · "
                                    + display(format, "quantity")
                                    + " dischi",
                            () -> {
                                var details = box();
                                details.add(fields(article));
                                for (var dose : ordered(article.get("doses"), "number")) {
                                    details.addAll(
                                            label(
                                                    "Strato " + first(text(dose, "number")),
                                                    "trace-section-title"),
                                            fields(dose),
                                            rows(dose.get("powders")));
                                }
                                return details.build();
                            }));
        }
        for (var mixture : ordered(plan.get("mixtures"), "number"))
            content.add(
                    fold(
                            "Miscela " + first(text(mixture, "number")),
                            () -> group(fields(mixture), rows(mixture.get("powders")))));
        var template = child(plan, "template");
        if (!template.isEmpty())
            content.addAll(
                    label("Modello documento utilizzato", "trace-section-title"),
                    fields(template),
                    documentPage(text(template, "content")));
        return content.build();
    }

    private Content documents() {
        var content = box();
        if (facts.profiles().size() > 1)
            content.add(
                    label(
                            "Modelli conservati per ciascuna configurazione storica.",
                            "muted-label"));
        for (int i = 0; i < facts.profiles().size(); i++) {
            var template = component(facts.profiles().get(i), "etichetta");
            if (template.size() > 0) {
                content.addAll(
                        label(
                                (facts.profiles().size() > 1
                                                ? "Configurazione " + (i + 1) + " · "
                                                : "")
                                        + name(template, "")
                                        + " · "
                                        + version(template),
                                "trace-section-title"),
                        snapshotDetails(template));
                content.add(documentPage(text(record(template), "CONTENUTO_MODELLO")));
            }
        }
        var emitted = objects(facts.saved().get("etichette_emesse"));
        content.add(label("Etichette emesse", "trace-section-title"));
        if (emitted.isEmpty())
            content.add(label("Nessuna etichetta emessa registrata.", "muted-label"));
        for (var entry : emitted)
            content.add(
                    fold(
                            "Etichetta · " + display(entry, "emessa_il"),
                            () -> group(fields(entry), fields(child(entry, "dati_conservati")))));
        return content.build();
    }

    private static Content documentPage(String raw) {
        if (raw.isBlank()) return label("Contenuto del modello non registrato.", "muted-label");
        try {
            var data = object(JsonParser.parseString(raw));
            return group(
                    label("Impostazioni del documento conservato", "trace-section-title"),
                    fields(child(data, "page")));
        } catch (JsonParseException e) {
            return label(
                    "Il contenuto originale è disponibile nei dettagli tecnici.", "muted-label");
        }
    }

    private static Content snapshotDetails(JsonObject snapshot) {
        if (snapshot.size() == 0) return missing();
        var content = box();
        var meta = child(snapshot, "anagrafica");
        if (meta.size() > 0) content.add(fields(meta));
        content.add(fields(record(snapshot)));
        for (var entry : snapshot.entrySet())
            if (entry.getValue().isJsonArray() && entry.getValue().getAsJsonArray().size() > 0)
                content.addAll(
                        label(collectionTitle(entry.getKey()), "trace-section-title"),
                        rows(entry.getValue()));
        return content.build();
    }

    private static Content fields(JsonObject object) {
        return fieldsWithout(object, Set.of());
    }

    private static Content fieldsWithout(JsonObject object, Set<String> excluded) {
        var result = new ArrayList<Field>();
        for (var entry : object.entrySet()) {
            String key = entry.getKey();
            var value = entry.getValue();
            if (excluded.contains(key)
                    || internal(key)
                    || Set.of(
                                    "NUMERO_VERSIONE",
                                    "NUMERO_REVISIONE",
                                    "CREATO_IL",
                                    "APPROVATO_IL",
                                    "STATO")
                            .contains(key)
                    || Set.of("NOTE", "notes", "DESCRIZIONE", "description", "reason").contains(key)
                            && text(object, key).isBlank()
                    || (!value.isJsonNull() && !value.isJsonPrimitive())) continue;
            result.add(
                    new Field(
                            title(key),
                            display(key, value),
                            key.equals("FORMULE") || key.equals("TESTO")));
        }
        return result.isEmpty() && object.isEmpty() ? missing() : new Fields(result);
    }

    private static Content rows(JsonElement value) {
        var records = objects(value);
        if (records.isEmpty()) return missing();
        if (records.getFirst().has("NUMERO_PASSO")) records = ordered(value, "NUMERO_PASSO");
        var columns = new LinkedHashSet<String>();
        for (var row : records)
            for (var entry : row.entrySet())
                if (!internal(entry.getKey())
                        && (entry.getValue().isJsonPrimitive() || entry.getValue().isJsonNull()))
                    columns.add(entry.getKey());
        if (columns.isEmpty()) return missing();
        if (columns.size() > 6) {
            var cards = box();
            for (var row : records) cards.add(fields(row));
            return cards.build();
        }
        var rows = new ArrayList<List<Text>>();
        for (var row : records)
            rows.add(columns.stream().map(k -> label(display(row, k), "")).toList());
        return table(columns.stream().map(LotFacts::title).toList(), rows);
    }

    private static Table table(List<String> headers, List<List<Text>> rows, double... widths) {
        return new Table(headers, rows, Arrays.stream(widths).boxed().toList());
    }

    private static Fold fold(String title, Supplier<Content> content) {
        return new Fold(title, content.get());
    }

    private static Text label(String text, String style) {
        return new Text(text, style);
    }

    private static Content missing() {
        return label(MISSING, "muted-label");
    }

    private static Group group(Content... values) {
        return new Group(List.of(values), 10);
    }

    private static ContentBuilder box() {
        return new ContentBuilder();
    }

    private static final class ContentBuilder {
        private final List<Content> values = new ArrayList<>();

        void add(Content value) {
            values.add(value);
        }

        void addAll(Content... items) {
            values.addAll(List.of(items));
        }

        Group build() {
            return new Group(values);
        }
    }

    private static String collectionTitle(String key) {
        return switch (key) {
            case "POLVERE_OSSIDI" -> "Composizione degli ossidi";
            case "MODELLO_STRATI" -> "Altezza degli strati";
            case "MODELLO_SOVRAMATERIALI" -> "Sovramateriali per fascia di altezza";
            case "MODELLO_DIAMETRI" -> "Diametri articolo e stampi di riferimento";
            case "MODELLO_DIAM_STAMPI", "MODELLO_STAMPI_AMMESSI" -> "Stampi ammessi";
            case "MODELLO_STAMPO_RIF" -> "Stampo di riferimento";
            case "PROGRAMMA_PASSI" -> "Passi del programma di cottura";
            default -> title(key);
        };
    }
}
