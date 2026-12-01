package com.orodent.ecos.ton.features.marking.model;

import com.orodent.ecos.database.CubatureRuleVersions.Version;

import java.time.LocalDateTime;
import java.util.*;

/** Plain marking text and explicit numeric formatting; no executable template language. */
public final class MarkingTemplates {
    private MarkingTemplates() {}

    public record Field(String name, String label, boolean numeric) {
        @Override
        public String toString() {
            return "{" + name + "} · " + label;
        }
    }

    public record Usage(
            long productId,
            String productCode,
            long specificationId,
            int specificationVersion,
            String state,
            boolean preferred) {}

    public record Entry(long id, String code, int token, Snapshot latest) {}

    public record Snapshot(
            long id,
            long modelId,
            int number,
            int revision,
            String state,
            String name,
            String description,
            boolean active,
            String text,
            Long ruleId,
            Map<String, Integer> decimals,
            String separator,
            LocalDateTime savedAt,
            boolean current) {
        public Snapshot {
            decimals = Map.copyOf(decimals);
        }

        public boolean editable() {
            return current && state.equals("BOZZA");
        }

        public String label() {
            return "v" + number + " · r" + revision;
        }

        public String stateLabel() {
            return state.equals("APPROVATA") ? "Approvata" : "Bozza";
        }
    }

    public record Detail(
            Entry entry,
            Snapshot selected,
            List<Snapshot> versions,
            List<Version> rules,
            com.orodent.ecos.database.TechnicalApprovals.Report approval) {
        public Detail(
                Entry entry, Snapshot selected, List<Snapshot> versions, List<Version> rules) {
            this(entry, selected, versions, rules, null);
        }

        public Detail {
            versions = List.copyOf(versions);
            rules = List.copyOf(rules);
        }
    }

    public record Draft(
            String code,
            String name,
            String description,
            boolean active,
            String text,
            Long ruleId,
            Map<String, Integer> decimals,
            String separator) {
        public Draft {
            code = required(code, "Codice", 50);
            name = required(name, "Nome", 150);
            description = limited(description, "Descrizione", 1000);
            text = limited(text, "Scritta", 2000).replace("\r\n", "\n").replace('\r', '\n');
            decimals = Map.copyOf(decimals);
            if (decimals.size() > 205)
                throw new IllegalArgumentException("Troppi formati numerici.");
            decimals.forEach(
                    (field, places) -> {
                        if (!field.matches("[A-Za-z][A-Za-z0-9_]{0,31}")
                                || places < 0
                                || places > 8)
                            throw new IllegalArgumentException(
                                    "Decimali: scegli un numero da 0 a 8.");
                    });
            if (!Set.of(".", ",").contains(separator))
                throw new IllegalArgumentException("Separatore decimale non valido.");
            if (formatsJson(decimals).length() > 4000)
                throw new IllegalArgumentException("Troppi formati numerici.");
        }
    }

    private static String required(String text, String label, int max) {
        String value = limited(text, label, max).strip();
        if (value.isEmpty()) throw new IllegalArgumentException(label + ": inserisci un valore.");
        return value;
    }

    private static String limited(String text, String label, int max) {
        String value = Objects.requireNonNullElse(text, "");
        if (value.length() > max)
            throw new IllegalArgumentException(label + ": massimo " + max + " caratteri.");
        return value;
    }

    private static com.orodent.ecos.database.MarkingText.Template template(Draft draft) {
        return new com.orodent.ecos.database.MarkingText.Template(
                draft.text(), draft.ruleId(), draft.decimals(), draft.separator());
    }

    public static List<Field> fields(Version rule) {
        return com.orodent.ecos.database.MarkingText.fields(rule).stream()
                .map(f -> new Field(f.name(), f.label(), f.numeric()))
                .toList();
    }

    public static List<String> references(String text) {
        return com.orodent.ecos.database.MarkingText.references(text);
    }

    public static void validate(Draft draft, Version rule) {
        if (rule != null && !rule.state().equals("APPROVATA"))
            throw new IllegalArgumentException("Seleziona una regola di cubatura approvata.");
        com.orodent.ecos.database.MarkingText.validate(template(draft), rule);
    }

    public static String render(Draft draft, Version rule, Map<String, ?> values) {
        return com.orodent.ecos.database.MarkingText.render(template(draft), rule, values);
    }

    public static String formatsJson(Map<String, Integer> formats) {
        return com.orodent.ecos.database.MarkingText.formatsJson(formats);
    }

    public static Map<String, Integer> formats(String json) {
        return com.orodent.ecos.database.MarkingText.formats(json);
    }
}
