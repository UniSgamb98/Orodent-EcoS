package com.orodent.ecos.ton.features.equipment.view;

import com.orodent.ecos.database.MouldVersions.Version;
import com.orodent.ecos.ton.features.technical.view.*;

import javafx.scene.control.*;
import javafx.scene.layout.*;

import java.math.BigDecimal;
import java.util.List;

/** Technical diameter editor; the physical identity fields remain on the anagraphic sheet. */
public final class MouldDiameterPane extends VBox {
    public final ComboBox<Version> versions = new ComboBox<>();
    public final TextField diameter =
            TechnicalUi.input("ton-mould-diameter-value", "Diametro in millimetri");
    public final Button
            create = TechnicalUi.button("Crea nuova versione", "ton-mould-diameter-new", false),
            save = TechnicalUi.button("Salva bozza", "ton-mould-diameter-save", true),
            approve = TechnicalUi.button("Salva e approva", "ton-mould-diameter-approve", true);
    private final Label state =
            TechnicalUi.label("Salva prima l'anagrafica dello stampo.", "muted-label");
    private boolean updating;
    private Version displayed;

    public MouldDiameterPane() {
        super(12);
        setMinSize(0, 0);
        versions.setId("ton-mould-diameter-versions");
        versions.setMaxWidth(Double.MAX_VALUE);
        getChildren()
                .setAll(
                        TechnicalUi.label("Diametro di pressatura", "ton-technical-panel-title"),
                        TechnicalUi.label(
                                "Il diametro è versionato. Le modifiche diventano operative"
                                        + " all’approvazione e aggiornano gli utilizzi correnti.",
                                "muted-label"),
                        versions,
                        state,
                        TechnicalUi.field("Diametro · mm", diameter),
                        new FlowPane(8, 8, create, save, approve));
        versions.setOnAction(
                e -> {
                    if (updating) return;
                    if (dirty()
                            && !com.orodent.ecos.module.view.UnsavedChanges.confirmDiscard(
                                    getScene() == null ? null : getScene().getWindow())) {
                        updating = true;
                        try {
                            versions.setValue(displayed);
                        } finally {
                            updating = false;
                        }
                        return;
                    }
                    fill(versions.getValue());
                });
        reset();
    }

    public void reset() {
        updating = true;
        try {
            displayed = null;
            versions.getItems().clear();
            versions.setValue(null);
            diameter.clear();
            diameter.setDisable(true);
            create.setDisable(true);
            save.setDisable(true);
            approve.setDisable(true);
            state.setText("Salva prima l'anagrafica dello stampo.");
        } finally {
            updating = false;
        }
    }

    public void show(List<Version> rows) {
        updating = true;
        try {
            versions.getItems().setAll(rows);
            versions.setValue(rows.isEmpty() ? null : rows.getFirst());
            fill(versions.getValue());
            create.setDisable(rows.stream().anyMatch(Version::editable));
        } finally {
            updating = false;
        }
    }

    private void fill(Version selected) {
        displayed = selected;
        diameter.setText(selected == null ? "" : TechnicalUi.number(selected.diameter()));
        boolean editable = selected != null && selected.editable();
        diameter.setDisable(!editable);
        save.setDisable(!editable);
        approve.setDisable(!editable);
        state.setText(
                selected == null
                        ? "Nessuna versione del diametro. Crea la prima bozza."
                        : selected + " · " + (editable ? "modificabile" : "sola lettura"));
    }

    public BigDecimal diameter() {
        return TechnicalUi.decimal(diameter.getText(), "Diametro dello stampo");
    }

    public boolean dirty() {
        Version selected = displayed;
        if (selected == null || !selected.editable()) return false;
        try {
            return diameter().compareTo(selected.diameter()) != 0;
        } catch (IllegalArgumentException e) {
            return true;
        }
    }
}
