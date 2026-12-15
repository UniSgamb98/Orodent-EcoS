package com.orodent.ecos.crm.feature.clienti.schedacliente.view;

import static com.orodent.ecos.crm.feature.clienti.schedacliente.view.ClienteActivitySupport.*;

import com.orodent.ecos.crm.core.database.model.CallOutcome;
import com.orodent.ecos.crm.feature.clienti.schedacliente.dto.SchedaClienteModels.InteractionPreview;
import com.orodent.ecos.crm.feature.clienti.schedacliente.dto.SchedaClienteModels.InteractionType;

import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.TitledPane;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.VBox;

import java.time.LocalDate;

/** Read-only activity with preview, expansion and imported-source details. */
final class ClienteActivityCard extends VBox {
    ClienteActivityCard(
            InteractionPreview interaction,
            java.util.Set<java.util.UUID> expandedActivities,
            java.util.Map<java.util.UUID, Runnable> activityRefresh,
            Runnable onExpansion) {
        super(0);
        String original = interaction.testo() == null ? "" : interaction.testo();
        CallText parsed = callText(interaction.type(), original);
        VBox card = this;
        card.getStyleClass()
                .addAll(
                        "crm-activity",
                        interaction.type() == InteractionType.NOTA
                                ? "crm-activity-note"
                                : "crm-activity-call");
        FlowPane heading =
                createTimelineHeader(
                        interaction.data(),
                        interaction.createdAt(),
                        interaction.type(),
                        false,
                        interaction.esito(),
                        interaction.operatorName());
        if (interaction.type() == InteractionType.CHIAMATA) heading.getChildren().removeFirst();
        else {
            var type = heading.getChildren().removeFirst();
            heading.getChildren().add(1, type);
        }
        if (interaction.esito() == CallOutcome.NON_TROVATO)
            heading.getStyleClass().add("crm-activity-unanswered");
        Label arrow = new Label("⌄");
        arrow.getStyleClass().add("crm-activity-arrow");
        HBox trailing = new HBox(12);
        trailing.setAlignment(javafx.geometry.Pos.CENTER_RIGHT);
        if (interaction.prossimoContatto() != null) {
            Label recall =
                    new Label("Richiamo " + DATE_FORMATTER.format(interaction.prossimoContatto()));
            recall.getStyleClass().add("crm-activity-recall");
            if (interaction.prossimoContatto().isBefore(LocalDate.now()))
                recall.getStyleClass().add("crm-activity-recall-overdue");
            trailing.getChildren().add(recall);
        }
        trailing.getChildren().add(arrow);
        BorderPane graphic = new BorderPane();
        graphic.setCenter(heading);
        graphic.setRight(trailing);
        BorderPane.setMargin(trailing, new javafx.geometry.Insets(0, 0, 0, 12));
        Button toggle = new Button();
        toggle.setGraphic(graphic);
        toggle.setMaxWidth(Double.MAX_VALUE);
        toggle.setMinWidth(0);
        toggle.setMinHeight(54);
        toggle.setPrefHeight(54);
        toggle.setMaxHeight(54);
        toggle.getStyleClass().add("crm-activity-toggle");
        toggle.setAccessibleText(
                interaction.type().label()
                        + " · "
                        + (interaction.data() == null
                                ? "Data non indicata"
                                : DATE_FORMATTER.format(interaction.data()))
                        + (interaction.esito() == null ? "" : " · " + interaction.esito().label())
                        + (interaction.operatorName() == null
                                        || interaction.operatorName().isBlank()
                                ? ""
                                : " · Operatore: " + interaction.operatorName()));
        graphic.prefWidthProperty().bind(toggle.widthProperty().subtract(24));
        Label preview = createInfoLabel(previewText(parsed.body()));
        preview.getStyleClass().add("crm-activity-preview");
        preview.setMaxHeight(48);
        preview.setOnMouseClicked(e -> toggle.fire());
        VBox details = new VBox(10);
        details.getStyleClass().add("crm-activity-details");
        Label full =
                createInfoLabel(
                        parsed.body().isBlank()
                                ? "Nessun testo di conversazione registrato."
                                : parsed.body());
        full.getStyleClass().add("client-profile-conversation");
        details.getChildren().add(full);
        if (parsed.legacy()) {
            TitledPane source =
                    new TitledPane("Dettagli originali CRM2", createInfoLabel(original));
            source.setExpanded(parsed.body().isBlank());
            source.setAnimated(false);
            ClienteProfileFormControls.styleDisclosure(source);
            details.getChildren().add(source);
        }
        java.util.UUID key =
                interaction.interazioneId() != null
                        ? interaction.interazioneId()
                        : interaction.notaId();
        Runnable refresh =
                () -> {
                    boolean expanded = key != null && expandedActivities.contains(key);
                    details.setVisible(expanded);
                    details.setManaged(expanded);
                    boolean showPreview = !expanded && !parsed.body().isBlank();
                    preview.setVisible(showPreview);
                    preview.setManaged(showPreview);
                    arrow.setText(expanded ? "Chiudi" : "Apri");
                    VBox.setMargin(
                            card,
                            expanded
                                    ? new javafx.geometry.Insets(7, 0, 7, 0)
                                    : javafx.geometry.Insets.EMPTY);
                    toggle.setAccessibleHelp(expanded ? "Comprimi attività" : "Espandi attività");
                    card.pseudoClassStateChanged(
                            javafx.css.PseudoClass.getPseudoClass("expanded"), expanded);
                    onExpansion.run();
                };
        toggle.setOnAction(
                e -> {
                    if (key != null && !expandedActivities.add(key)) expandedActivities.remove(key);
                    refresh.run();
                });
        card.getChildren().addAll(toggle, preview, details);
        if (key != null) activityRefresh.put(key, refresh);
        refresh.run();
    }
}
