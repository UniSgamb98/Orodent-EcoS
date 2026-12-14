package com.orodent.ecos.ton.features.traceability.view;

import com.orodent.ecos.database.LotConfiguration.*;
import com.orodent.ecos.ton.features.technical.view.TechnicalUi;

import javafx.geometry.Insets;
import javafx.scene.control.*;
import javafx.scene.layout.*;
import javafx.stage.*;

import java.util.*;
import java.util.function.BiConsumer;

/**
 * Selects stored approved states; editing individual references cannot create an unsaved recipe.
 */
public final class LotConfigurationDialog extends Dialog<Void> {
    private static final Choice KEEP = new Choice(0, "Mantieni configurazione attuale", List.of());
    private final ComboBox<Choice> specification = new ComboBox<>(), program = new ComboBox<>();
    private final Label preview = TechnicalUi.label("", "muted-label");
    private final Label warnings = TechnicalUi.label("", "trace-lot-warning"),
            feedback = TechnicalUi.label("", "ton-error-feedback");
    private final Button apply;
    private boolean busy;

    public LotConfigurationDialog(Window owner, Selection selection, BiConsumer<Long, Long> save) {
        initOwner(owner);
        initModality(Modality.WINDOW_MODAL);
        setTitle("Cambia configurazione · " + selection.article() + " · Lotto " + selection.lot());
        setResizable(true);
        getDialogPane().setId("ton-trace-change-dialog");
        getDialogPane().getStyleClass().addAll("ton-technical-detail", "traceability");
        for (String css : List.of("technical-editor.css", "traceability.css"))
            getDialogPane()
                    .getStylesheets()
                    .add(
                            Objects.requireNonNull(getClass().getResource("/ton/css/" + css))
                                    .toExternalForm());
        preview.setId("ton-trace-change-preview");
        warnings.setId("ton-trace-change-warnings");
        specification.setId("ton-trace-change-specification");
        program.setId("ton-trace-change-program");
        specification.getItems().add(KEEP);
        specification.getItems().addAll(selection.specifications());
        program.getItems().add(new Choice(0, "Mantieni programma attuale", List.of()));
        program.getItems().addAll(selection.programs());
        specification.getSelectionModel().selectFirst();
        program.getSelectionModel().selectFirst();
        specification.setMaxWidth(Double.MAX_VALUE);
        program.setMaxWidth(Double.MAX_VALUE);
        var body =
                new VBox(
                        14,
                        TechnicalUi.label(
                                selection.discs().size()
                                        + " dischi dell’articolo "
                                        + selection.article()
                                        + " · Lotto "
                                        + selection.lot(),
                                "trace-section-title"),
                        TechnicalUi.label(
                                "Scegli una specifica approvata dello stesso prodotto. Anagrafica,"
                                        + " note, articolo, lotto, quantità e numeri dei dischi"
                                        + " rimangono invariati.",
                                "muted-label"),
                        TechnicalUi.field(
                                "Specifica di produzione · versione e revisione", specification),
                        TechnicalUi.label(
                                selection.specifications().isEmpty()
                                        ? "Nessuna specifica approvata compatibile con i dati"
                                                + " bloccati."
                                        : "Le specifiche elencate mantengono invariati anagrafica e"
                                                + " note.",
                                "muted-label"),
                        preview,
                        TechnicalUi.field(
                                "Programma di sinterizzazione · selezione separata", program),
                        TechnicalUi.label(
                                "Il programma scelto si applica ai soli dischi di questo articolo e"
                                        + " lotto. Gli altri articoli dello stesso ciclo restano"
                                        + " invariati.",
                                "muted-label"),
                        TechnicalUi.label(
                                "Quando cambiano cubatura o marcatura dorso, i risultati e le"
                                    + " marcature saranno ricalcolati dalle letture salvate, usando"
                                    + " la mappatura storica degli strumenti.",
                                "muted-label"));
        body.setPadding(new Insets(10));
        body.setMinWidth(0);
        var scroll = new ScrollPane(body);
        scroll.setFitToWidth(true);
        scroll.setPrefViewportWidth(580);
        scroll.setPrefViewportHeight(450);
        scroll.setMinHeight(140);
        var content = new VBox(10, scroll, warnings, feedback);
        VBox.setVgrow(scroll, Priority.ALWAYS);
        content.setMinSize(0, 0);
        getDialogPane().setContent(content);
        getDialogPane().setPrefSize(650, 620);
        getDialogPane().setMinSize(420, 350);
        var saveType = new ButtonType("Applica", ButtonBar.ButtonData.OK_DONE);
        getDialogPane().getButtonTypes().addAll(saveType, ButtonType.CANCEL);
        apply = (Button) getDialogPane().lookupButton(saveType);
        apply.setId("ton-trace-change-apply");
        apply.addEventFilter(
                javafx.event.ActionEvent.ACTION,
                e -> {
                    e.consume();
                    if (busy) return;
                    Choice spec = specification.getValue(), prog = program.getValue();
                    save.accept(
                            spec == null || spec.id() == 0 ? null : spec.id(),
                            prog == null || prog.id() == 0 ? null : prog.id());
                });
        specification.valueProperty().addListener((o, b, a) -> update());
        program.valueProperty().addListener((o, b, a) -> update());
        setOnCloseRequest(
                e -> {
                    if (busy) e.consume();
                });
        update();
    }

    private void update() {
        preview.setText(specification.getValue().details());
        preview.setVisible(!preview.getText().isBlank());
        preview.setManaged(!preview.getText().isBlank());
        var messages = new LinkedHashSet<String>();
        if (specification.getValue() != null) messages.addAll(specification.getValue().warnings());
        if (program.getValue() != null) messages.addAll(program.getValue().warnings());
        warnings.setText(messages.isEmpty() ? "" : "Attenzione:\n" + String.join("\n", messages));
        warnings.setVisible(!messages.isEmpty());
        warnings.setManaged(!messages.isEmpty());
        apply.setDisable(
                busy || (specification.getValue().id() == 0 && program.getValue().id() == 0));
    }

    public void busy(boolean value) {
        busy = value;
        specification.setDisable(value);
        program.setDisable(value);
        getDialogPane().lookupButton(ButtonType.CANCEL).setDisable(value);
        update();
        feedback.setText(value ? "Applicazione della configurazione e ricalcolo in corso…" : "");
    }

    public void failure(String text) {
        busy(false);
        feedback.setText(text);
    }
}
