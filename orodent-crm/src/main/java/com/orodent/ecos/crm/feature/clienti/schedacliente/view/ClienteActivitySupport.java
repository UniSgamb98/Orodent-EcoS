package com.orodent.ecos.crm.feature.clienti.schedacliente.view;

import com.orodent.ecos.crm.core.database.model.CallOutcome;
import com.orodent.ecos.crm.feature.clienti.schedacliente.dto.SchedaClienteModels.InteractionType;

import javafx.scene.control.Button;
import javafx.scene.control.ChoiceBox;
import javafx.scene.control.DatePicker;
import javafx.scene.control.Label;
import javafx.scene.control.TextArea;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;

/** Consistent activity widgets and interpretation of imported CRM2 text. */
final class ClienteActivitySupport {
    private ClienteActivitySupport() {}

    static final DateTimeFormatter DATE_FORMATTER = DateTimeFormatter.ofPattern("dd/MM/yyyy");
    private static final DateTimeFormatter TIME_FORMATTER = DateTimeFormatter.ofPattern("HH:mm");
    private static final double EDIT_NEXT_CALL_PICKER_PREF_WIDTH = 170;
    private static final double EDIT_NEXT_CALL_PICKER_MAX_WIDTH = 190;
    private static final double DELETE_INTERACTION_BUTTON_WIDTH = 36;
    private static final double EDIT_INTERACTION_TEXT_AREA_MAX_WIDTH = 760;
    private static final double EDIT_INTERACTION_TEXT_AREA_MIN_HEIGHT = 160;
    private static final int EDIT_INTERACTION_TEXT_AREA_PREF_ROWS = 5;

    static String previewText(String text) {
        String oneLine = text.replaceAll("\\s+", " ").strip();
        return oneLine.length() <= 230 ? oneLine : oneLine.substring(0, 230) + "…";
    }

    /** Interpret only the recognizable CRM2 prefix; the complete original remains available. */
    static CallText callText(InteractionType type, String original) {
        String text = original.replace("\r\n", "\n");
        if (type != InteractionType.CHIAMATA
                || !(text.startsWith("[Chiamata #")
                        || text.startsWith("Data originale non valida:")
                        || text.startsWith("Operatore originale CRM2:")))
            return new CallText(original, false);
        int offset = 0;
        for (String line : text.split("\n", -1)) {
            if (line.isBlank()) break;
            boolean metadata =
                    line.matches("\\[Chiamata #[^\\]]+\\]")
                            || java.util.stream.Stream.of(
                                            "Data originale non valida:",
                                            "Operatore originale CRM2:",
                                            "Stato precedente:",
                                            "Nuovo stato:",
                                            "Checkpoint:",
                                            "Durata:",
                                            "Messaggio:")
                                    .anyMatch(line::startsWith);
            if (!metadata) break;
            offset += line.length() + 1;
        }
        return new CallText(text.substring(Math.min(offset, text.length())).stripLeading(), true);
    }

    record CallText(String body, boolean legacy) {}

    static FlowPane createTimelineHeader(
            LocalDate date,
            LocalDateTime createdAt,
            InteractionType type,
            boolean hasNextContact,
            CallOutcome outcome,
            String operatorName) {
        FlowPane header = new FlowPane(8, 6);
        header.getStyleClass().add("client-profile-timeline-card-header");
        Label typeBadge = new Label(type.label());
        typeBadge
                .getStyleClass()
                .addAll(
                        "client-profile-timeline-type-badge",
                        type == InteractionType.CHIAMATA
                                ? "client-profile-timeline-call-badge"
                                : "client-profile-timeline-note-badge");
        String dateAndTime = date == null ? "Data non indicata" : DATE_FORMATTER.format(date);
        if (createdAt != null
                && createdAt.toLocalDate().equals(date)
                && (createdAt.getHour() != 0 || createdAt.getMinute() != 0)) {
            dateAndTime += " " + TIME_FORMATTER.format(createdAt);
        }
        Label title = createInfoLabel(dateAndTime);
        title.getStyleClass().add("client-profile-timeline-title");
        header.getChildren().addAll(typeBadge, title);
        if (operatorName != null && !operatorName.isBlank()) {
            Label author = new Label("Operatore: " + operatorName);
            author.getStyleClass().add("crm-activity-author");
            author.setMaxWidth(240);
            author.setTooltip(new Tooltip(author.getText()));
            header.getChildren().add(author);
        }
        if (outcome != null) {
            Label outcomeBadge = new Label(outcome.label());
            outcomeBadge.getStyleClass().add("client-profile-timeline-outcome-badge");
            header.getChildren().add(outcomeBadge);
        }
        if (hasNextContact) {
            Label nextBadge = new Label("Follow-up");
            nextBadge.getStyleClass().add("client-profile-timeline-next-badge");
            header.getChildren().add(nextBadge);
        }
        return header;
    }

    static HBox createEditableInteractionActions(
            ChoiceBox<CallOutcome> outcomeChoiceBox,
            DatePicker nextCallPicker,
            Button deleteButton) {
        HBox actions = new HBox(8);
        actions.setMaxWidth(Double.MAX_VALUE);
        actions.getStyleClass().add("client-profile-edit-interaction-actions");
        if (outcomeChoiceBox != null) {
            actions.getChildren().add(outcomeChoiceBox);
        }
        if (nextCallPicker != null) {
            nextCallPicker.setPrefWidth(EDIT_NEXT_CALL_PICKER_PREF_WIDTH);
            nextCallPicker.setMaxWidth(EDIT_NEXT_CALL_PICKER_MAX_WIDTH);
            HBox.setHgrow(nextCallPicker, Priority.NEVER);
            actions.getChildren().add(nextCallPicker);
        }
        actions.getChildren().add(deleteButton);
        return actions;
    }

    static ChoiceBox<CallOutcome> createCallOutcomeChoiceBox(CallOutcome selected) {
        ChoiceBox<CallOutcome> choiceBox = new ChoiceBox<>();
        choiceBox.getItems().setAll(CallOutcome.values());
        choiceBox.setValue(selected);
        choiceBox.setPrefWidth(170);
        choiceBox.setMaxWidth(190);
        choiceBox.getStyleClass().add("client-profile-call-outcome-choice");
        return choiceBox;
    }

    static void addDeleteActionToHeader(FlowPane header, Button deleteButton) {
        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);
        header.getChildren().addAll(spacer, deleteButton);
    }

    static Button createDeleteInteractionButton(Runnable deleteAction) {
        Button deleteButton = new Button("🗑");
        deleteButton.setAccessibleText("Elimina interazione");
        deleteButton.setMinWidth(DELETE_INTERACTION_BUTTON_WIDTH);
        deleteButton.setPrefWidth(DELETE_INTERACTION_BUTTON_WIDTH);
        deleteButton.getStyleClass().add("client-profile-delete-interaction-button");
        deleteButton.setOnAction(event -> deleteAction.run());
        return deleteButton;
    }

    static void configureEditableInteractionTextArea(TextArea textArea) {
        textArea.getStyleClass().add("client-profile-note-area");
        textArea.setWrapText(true);
        textArea.setMaxWidth(EDIT_INTERACTION_TEXT_AREA_MAX_WIDTH);
        textArea.setMaxHeight(Double.MAX_VALUE);
        textArea.setMinHeight(EDIT_INTERACTION_TEXT_AREA_MIN_HEIGHT);
        textArea.setPrefRowCount(EDIT_INTERACTION_TEXT_AREA_PREF_ROWS);
        VBox.setVgrow(textArea, Priority.ALWAYS);
    }

    static Label createInfoLabel(String text) {
        Label label = new Label(text);
        label.getStyleClass().add("client-profile-info-label");
        label.setWrapText(true);
        label.setMaxWidth(Double.MAX_VALUE);
        return label;
    }
}
