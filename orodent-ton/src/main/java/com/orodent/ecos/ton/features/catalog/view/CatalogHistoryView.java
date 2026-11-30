package com.orodent.ecos.ton.features.catalog.view;

import com.google.gson.*;
import com.orodent.ecos.database.TechnicalHistory;
import com.orodent.ecos.ton.features.catalog.model.CatalogKind;
import com.orodent.ecos.ton.features.catalog.model.CatalogModels.*;
import com.orodent.ecos.ton.features.technical.view.*;

import javafx.scene.control.*;
import javafx.scene.layout.VBox;

import java.util.*;

/** Technical history for products/articles; ordinary audit remains available for lines. */
public final class CatalogHistoryView extends VBox {
    private final String base;
    private final TechnicalHistoryView technical;
    private final TechnicalRecordsView<Audit> anagraphic;
    private Dialog<Void> snapshot;

    public CatalogHistoryView(String base, CatalogKind kind) {
        this.base = base;
        setMinSize(0, 0);
        if (kind == CatalogKind.LINES) {
            technical = null;
            anagraphic =
                    new TechnicalRecordsView<>(
                            base + "-history",
                            "Storico",
                            "Anagrafica della linea conservata in sola lettura.");
            TechnicalHistoryView.columns(
                    anagraphic.table(),
                    a -> null,
                    Audit::number,
                    Audit::sourceLabel,
                    Audit::recordedAt);
            anagraphic.onOpen(
                    () -> {
                        var audit = anagraphic.table().getSelectionModel().getSelectedItem();
                        if (audit != null)
                            open(
                                    "Revisione " + audit.number() + " · " + audit.snapshot().code(),
                                    snapshotText(audit));
                    });
            getChildren().add(anagraphic);
            VBox.setVgrow(anagraphic, javafx.scene.layout.Priority.ALWAYS);
        } else {
            anagraphic = null;
            technical = new TechnicalHistoryView(base + "-history");
            technical.onOpen(this::openTechnical);
            getChildren().add(technical);
            VBox.setVgrow(technical, javafx.scene.layout.Priority.ALWAYS);
        }
    }

    private void openTechnical() {
        var entry = technical.table().getSelectionModel().getSelectedItem();
        if (entry == null) return;
        var text =
                new StringBuilder(entry.description())
                        .append("\n")
                        .append(entry.version() == null ? "" : "v" + entry.version() + " · ")
                        .append(entry.revision() == null ? "" : "r" + entry.revision())
                        .append("\nOrigine: ")
                        .append(entry.origin())
                        .append("\nStato: ")
                        .append(entry.state());
        var data = JsonParser.parseString(entry.data()).getAsJsonObject();
        var metadata = data.has("anagrafica") ? data.getAsJsonObject("anagrafica") : null;
        if (metadata == null) text.append("\nAnagrafica storica non disponibile per questo stato.");
        else {
            String[][] fields = {
                {"CODICE", "Codice"},
                {"DESCRIZIONE", "Descrizione"},
                {"PRODOTTO_CODICE", "Prodotto"},
                {"LINEA_CODICE", "Linea"},
                {"COLORE_COMMERCIALE", "Colore"},
                {"DIAMETRO_MM", "Diametro · mm"},
                {"ALTEZZA_MM", "Altezza · mm"},
                {"GTIN", "GTIN"},
                {"NOTE", "Note"}
            };
            for (var field : fields)
                if (metadata.has(field[0]) && !metadata.get(field[0]).isJsonNull())
                    text.append("\n")
                            .append(field[1])
                            .append(": ")
                            .append(metadata.get(field[0]).getAsString());
        }
        open("Storico · " + entry.description(), text.toString());
    }

    private void open(String title, String text) {
        if (snapshot != null) snapshot.close();
        var values = TechnicalUi.label(text, "muted-label");
        values.setId(base + "-history-snapshot");
        var content = TechnicalUi.scroll(values);
        content.setPrefViewportWidth(620);
        content.setPrefViewportHeight(420);
        snapshot = new Dialog<>();
        snapshot.setTitle(title);
        if (getScene() != null) snapshot.initOwner(getScene().getWindow());
        snapshot.getDialogPane().setContent(content);
        snapshot.getDialogPane().getButtonTypes().add(ButtonType.CLOSE);
        snapshot.show();
    }

    private String snapshotText(Audit audit) {
        Entry e = audit.snapshot();
        var text =
                new StringBuilder("Revisione ")
                        .append(audit.number())
                        .append("\nCodice: ")
                        .append(e.code())
                        .append("\nNome / descrizione: ")
                        .append(e.name())
                        .append("\nStato: ")
                        .append(e.active() ? "Attivo" : "Archiviato");
        switch (e) {
            case Line l -> {
                if (!l.technology().isBlank())
                    text.append("\nTecnologia (dato storico): ").append(l.technology());
                if (!l.material().isBlank())
                    text.append("\nMateria prima (dato storico): ").append(l.material());
            }
            case Product p ->
                    text.append("\nLinea: ")
                            .append(p.line() == null ? "Da specificare" : p.line().code())
                            .append("\nColore: ")
                            .append(p.colorLabel())
                            .append("\nConfigurazione predefinita: ")
                            .append(
                                    p.defaultSpecification() == null
                                            ? "Nessuna"
                                            : "ID " + p.defaultSpecification())
                            .append(p.specificationConflict() ? " · da verificare" : "");
            case Article a ->
                    text.append("\nProdotto: ")
                            .append(a.product().code())
                            .append("\nLinea: ")
                            .append(
                                    a.product().lineCode() == null
                                            ? "Da specificare"
                                            : a.product().lineCode())
                            .append("\nColore: ")
                            .append(
                                    com.orodent.ecos.ton.features.catalog.model.CatalogModels
                                            .colorLabelOf(a.product().color()))
                            .append("\nDiametro: ")
                            .append(CatalogUi.number(a.diameter()))
                            .append(" mm\nAltezza: ")
                            .append(CatalogUi.number(a.height()))
                            .append(" mm\nConfigurazione predefinita: ")
                            .append(a.specificationLabel())
                            .append("\nGTIN: ")
                            .append(a.gtin() == null ? "—" : a.gtin());
        }
        text.append("\nNote: ").append(e.meta().notes());
        return text.toString();
    }

    public Button refresh() {
        return technical == null ? anagraphic.refresh() : technical.refresh();
    }

    public void reset() {
        reset(false);
    }

    public void reset(boolean saved) {
        if (technical == null) anagraphic.reset(saved);
        else technical.reset(saved);
    }

    public void loading() {
        if (technical == null) anagraphic.loading();
        else technical.loading();
    }

    public void error(String message) {
        if (technical == null) anagraphic.error(message);
        else technical.error(message);
    }

    public void show(HistoryPage page) {
        anagraphic.show(page.rows());
    }

    public void showTechnical(List<TechnicalHistory.Entry> rows) {
        technical.show(rows);
    }

    public void dispose() {
        if (snapshot != null) snapshot.close();
        if (technical == null) anagraphic.dispose();
        else technical.dispose();
    }
}
