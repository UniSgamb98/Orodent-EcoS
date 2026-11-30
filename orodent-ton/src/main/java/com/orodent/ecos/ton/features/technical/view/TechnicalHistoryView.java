package com.orodent.ecos.ton.features.technical.view;

import com.orodent.ecos.database.TechnicalHistory.Entry;

import java.time.format.DateTimeFormatter;

/** One history sheet for every technical family, including revision-only articles. */
public final class TechnicalHistoryView extends TechnicalRecordsView<Entry> {
    private static final DateTimeFormatter DATE =
            DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm:ss");

    public TechnicalHistoryView(String id) {
        super(
                id,
                "Storico",
                "Versioni e revisioni conservate. Doppio clic per consultare lo stato storico in"
                        + " sola lettura.");
        columns(table(), Entry::version, Entry::revision, Entry::origin, Entry::created);
    }

    public static <T> void columns(
            javafx.scene.control.TableView<T> table,
            java.util.function.Function<T, Integer> version,
            java.util.function.Function<T, Integer> revision,
            java.util.function.Function<T, String> origin,
            java.util.function.Function<T, java.time.LocalDateTime> created) {
        TechnicalUi.column(
                table,
                "Versione",
                100,
                e -> version.apply(e) == null ? "—" : "v" + version.apply(e));
        TechnicalUi.column(
                table,
                "Revisione",
                100,
                e -> revision.apply(e) == null ? "—" : "r" + revision.apply(e));
        TechnicalUi.column(table, "Origine", 420, origin);
        TechnicalUi.column(table, "Data", 180, e -> created.apply(e).format(DATE));
    }
}
