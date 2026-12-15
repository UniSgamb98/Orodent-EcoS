package com.orodent.ecos.ton.features.traceability.model;

import java.util.List;

/** Immutable, display-ready facts. JSON and historical schema names never reach the renderer. */
public record LotSheet(
        List<Profile> profiles,
        boolean mixed,
        int discCount,
        String raw,
        Content productions,
        Content documents) {
    public LotSheet {
        profiles = List.copyOf(profiles);
    }

    public record Summary(String produced, String expiry) {}

    public record Reference(
            String element, String name, String version, String section, boolean available) {}

    public record Profile(
            String choice,
            Summary summary,
            List<Reference> configuration,
            Content identity,
            Content composition,
            Content model,
            Content rules,
            Content firing) {
        public Profile {
            configuration = List.copyOf(configuration);
        }
    }

    public sealed interface Content permits Text, Group, Fields, Table, Fold {}

    public record Text(String value, String style) implements Content {}

    public record Group(List<Content> items, double spacing) implements Content {
        public Group(List<Content> items) {
            this(items, 14);
        }

        public Group {
            items = List.copyOf(items);
        }
    }

    public record Field(String name, String value, boolean multiline) {}

    public record Fields(List<Field> items) implements Content {
        public Fields {
            items = List.copyOf(items);
        }
    }

    public record Table(List<String> headers, List<List<Text>> rows, List<Double> widths)
            implements Content {
        public Table {
            headers = List.copyOf(headers);
            rows = rows.stream().map(List::copyOf).toList();
            widths = List.copyOf(widths);
        }
    }

    public record Fold(String title, Content content) implements Content {}
}
