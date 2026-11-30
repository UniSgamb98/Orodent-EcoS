package com.orodent.ecos.database;

import java.util.List;

/** Allowlisted physical snapshot tables. IDs always refer to a particular immutable state. */
public enum TechnicalEntity {
    POWDER(
            "Polvere",
            "POLVERI_REVISIONI",
            "polvere_revisione_id",
            "polvere_id",
            null,
            false,
            List.of(new Child("POLVERE_OSSIDI", "polvere_revisione_id"))),
    COMPOSITION(
            "Composizione",
            "COMPOSIZIONI",
            "composizione_id",
            "prodotto_id",
            "numero_revisione",
            true,
            List.of(
                    new Child("COMPOSIZIONE_STRATI", "composizione_id"),
                    new Child("COMPOSIZIONE_INGREDIENTI", "composizione_id"))),
    DISK_MODEL(
            "Modello disco",
            "MODELLI_DISCO",
            "modello_id",
            "codice",
            "numero_revisione",
            true,
            List.of(
                    new Child("MODELLO_STRATI", "modello_id"),
                            new Child("MODELLO_SOVRAMATERIALI", "modello_id"),
                    new Child("MODELLO_STAMPO_RIF", "modello_id"),
                            new Child("MODELLO_STAMPI_AMMESSI", "modello_id"),
                    new Child("MODELLO_DIAMETRI", "modello_id"),
                            new Child("MODELLO_DIAM_STAMPI", "modello_id"))),
    PRODUCT(
            "Prodotto",
            "CONFIGURAZIONI_PRODOTTO",
            "configurazione_id",
            "prodotto_id",
            "numero_revisione",
            true,
            List.of()),
    CALCULATION(
            "Regola di cubatura",
            "REGOLA_CUBATURA_VERSIONI",
            "calcolo_versione_id",
            "regola_id",
            "numero_revisione",
            false,
            List.of()),
    MARKING(
            "Marcatura",
            "MARCATURA_VERSIONI",
            "marcatura_versione_id",
            "modello_id",
            "numero_revisione",
            true,
            List.of()),
    FIRING_PROGRAM(
            "Programma di cottura",
            "PROGRAMMI_COTTURA",
            "programma_id",
            "famiglia_id",
            "numero_revisione",
            false,
            List.of(new Child("PROGRAMMA_PASSI", "programma_id"))),
    DOCUMENT(
            "Modello documento",
            "MODELLI_DOCUMENTO",
            "modello_documento_id",
            "codice",
            null,
            false,
            List.of()),
    MOULD("Stampo", "STAMPO_VERSIONI", "stampo_versione_id", "stampo_id", null, false, List.of()),
    ARTICLE(
            "Articolo",
            "ARTICOLO_STATI",
            "articolo_stato_id",
            "articolo_id",
            "numero_revisione",
            true,
            List.of());

    public record Child(String table, String parentKey) {}

    public final String label, table, key, familyColumn, revisionColumn;
    public final boolean hasRevisions;
    public final List<Child> children;

    TechnicalEntity(
            String label,
            String table,
            String key,
            String familyColumn,
            String revisionColumn,
            boolean hasRevisions,
            List<Child> children) {
        this.label = label;
        this.table = table;
        this.key = key;
        this.familyColumn = familyColumn;
        this.revisionColumn = revisionColumn;
        this.hasRevisions = hasRevisions;
        this.children = children;
    }
}
