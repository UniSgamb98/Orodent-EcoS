package com.orodent.ecos.ton.navigation;

import java.util.Arrays;
import java.util.List;

/** Planned work is descriptive; only implemented features get action buttons. */
public enum TonFeature {
    AVAILABILITY(
            TonSection.PRODUCTION,
            "Disponibilità",
            "Consulta giacenze, ordini da evadere e vendite degli articoli; prepara le nuove"
                    + " produzioni."),
    PRODUCTIONS(
            TonSection.PRODUCTION,
            "Produzioni e bozze",
            "Scegli i dischi da produrre, calcola le pesate e riprendi le bozze di lavorazione."),
    SCRAPS(
            TonSection.PRODUCTION,
            "Scarti e annullamenti",
            "Registra gli scarti dalla produzione e conserva il motivo delle variazioni."),
    PLANNING(
            TonSection.FIRING,
            "Pianificazione e carichi",
            "Consulta i dischi prodotti ancora da caricare e assegna forno e lotto ai pezzi"
                    + " selezionati."),
    FIRINGS(
            TonSection.FIRING,
            "Cotture ed esiti",
            "Segui i cicli effettivi: forno, inizio, conclusione, pezzi buoni e scarti."),
    CUBATURE_RULES(
            TonSection.CUBING,
            "Regole di cubatura",
            "Metodi di calcolo da applicare alle letture del micrometro e della bilancia."),
    PRESSES(
            TonSection.EQUIPMENT,
            "Presse",
            "Gestisci le presse e registra l’alesaggio del pistone idraulico."),
    MOULDS(
            TonSection.EQUIPMENT,
            "Stampi",
            "Gestisci gli stampi e registra il loro diametro di pressatura."),
    FURNACES(
            TonSection.EQUIPMENT,
            "Forni",
            "Gestisci l'anagrafica delle attrezzature e la loro disponibilità per nuove"
                    + " lavorazioni."),
    PROGRAMS(
            TonSection.FIRING,
            "Programmi di cottura",
            "Definisci temperature, rampe e mantenimenti. Un programma è la ricetta termica, non"
                    + " una cottura eseguita."),
    ARTICLES(
            TonSection.TECHNICAL,
            "Articoli",
            "Gestisci gli articoli per linea, colore e formato e consulta le loro revisioni."),
    COMPOSITIONS(
            TonSection.TECHNICAL,
            "Composizioni",
            "Prepara le ricette per strato, consulta lo storico e gestisci le versioni approvate."),
    PRODUCTS(
            TonSection.TECHNICAL,
            "Prodotti tecnici",
            "Consulta, modifica e archivia il catalogo dei prodotti tecnici del laboratorio."),
    MODELS(
            TonSection.TECHNICAL,
            "Modelli disco",
            "Definisci geometria, strati, pressione e sovramateriali dei modelli."),
    LINES(
            TonSection.TECHNICAL,
            "Linee",
            "Raggruppa i prodotti nelle linee utilizzate dal laboratorio e dalla produzione."),
    POWDERS(
            TonSection.TECHNICAL,
            "Polveri",
            "Organizza le polveri, le caratteristiche tecniche e le revisioni delle schede."),
    SUPPLIERS(
            TonSection.EQUIPMENT,
            "Fornitori",
            "Gestisci i codici e i nomi dei fornitori delle polveri."),
    LOTS(
            TonSection.TRACEABILITY,
            "Ricerca lotti e articoli",
            "Individua un lotto o un articolo e consulta la sua provenienza."),
    HISTORY(
            TonSection.TRACEABILITY,
            "Storia delle lavorazioni",
            "Collega produzioni, carichi e cotture alle specifiche effettivamente utilizzate."),
    LINKED_DOCUMENTS(
            TonSection.TRACEABILITY,
            "Documenti collegati",
            "Raggiungi i documenti emessi a partire dalla produzione o dal lotto che stai"
                    + " consultando."),
    ISSUED_DOCUMENTS(
            TonSection.DOCUMENTS,
            "Documenti emessi",
            "Consulta e riapri le schede di produzione e di cottura conservate nell'archivio."),
    DISK_MARKING(
            TonSection.DOCUMENTS,
            "Marcatura dischi",
            "Componi la scritta sul dorso con dati del disco e risultati di cubatura; scegli i"
                    + " decimali e conserva le versioni."),
    DOCUMENT_TEMPLATES(
            TonSection.DOCUMENTS,
            "Modelli documento",
            "Crea e modifica i modelli, controlla l'anteprima e conserva le versioni precedenti.");

    private final TonSection section;
    private final String title;
    private final String description;

    TonFeature(TonSection section, String title, String description) {
        this.section = section;
        this.title = title;
        this.description = description;
    }

    public TonSection section() {
        return section;
    }

    public String title() {
        return title;
    }

    public String description() {
        return description;
    }

    public boolean available() {
        return this == LOTS
                || this == AVAILABILITY
                || this == CUBATURE_RULES
                || this == SUPPLIERS
                || this == PRESSES
                || this == MOULDS
                || this == FURNACES
                || this == PRODUCTIONS
                || this == PRODUCTS
                || this == POWDERS
                || this == LINES
                || this == ARTICLES
                || this == MODELS
                || this == COMPOSITIONS
                || this == DOCUMENT_TEMPLATES
                || this == DISK_MARKING
                || this == PLANNING
                || this == PROGRAMS;
    }

    public static List<TonFeature> in(TonSection section) {
        return Arrays.stream(values()).filter(feature -> feature.section == section).toList();
    }
}
