package com.orodent.ecos.crm.feature.clienti.schedacliente.view;

import static com.orodent.ecos.crm.feature.clienti.schedacliente.view.ClienteActivitySupport.*;

import com.orodent.ecos.crm.core.database.model.CallOutcome;
import com.orodent.ecos.crm.feature.clienti.schedacliente.dto.SchedaClienteModels.InteractionEditInput;
import com.orodent.ecos.crm.feature.clienti.schedacliente.dto.SchedaClienteModels.InteractionType;

import javafx.scene.control.Button;
import javafx.scene.control.ChoiceBox;
import javafx.scene.control.DatePicker;
import javafx.scene.control.TextArea;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.VBox;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

/** Full activity forms and their collected edit inputs. */
final class ClienteTimelineEditor {
    private final VBox timelineList;
    private final List<TimelineEditField> timelineEditFields = new ArrayList<>();

    ClienteTimelineEditor(VBox timelineList) {
        this.timelineList = timelineList;
    }

    void renderEditor(List<InteractionEditInput> interactions) {
        timelineList.getChildren().clear();
        timelineEditFields.clear();
        if (interactions.isEmpty()) {
            timelineList.getChildren().add(createInfoLabel("Nessuna interazione registrata"));
            return;
        }
        for (InteractionEditInput interaction : interactions) {
            VBox card = new VBox(8);
            card.setMaxWidth(Double.MAX_VALUE);
            card.getStyleClass().add("client-profile-timeline-card");
            FlowPane header =
                    createTimelineHeader(
                            interaction.data(),
                            interaction.createdAt(),
                            interaction.type(),
                            interaction.prossimoContatto() != null,
                            interaction.esito(),
                            interaction.operatorName());
            DatePicker nextCallPicker = null;
            ChoiceBox<CallOutcome> outcomeChoiceBox = null;
            if (interaction.type() == InteractionType.CHIAMATA) {
                nextCallPicker = new DatePicker(interaction.prossimoContatto());
                nextCallPicker.setPromptText("Prossima chiamata");
                nextCallPicker.getStyleClass().add("client-profile-call-date-picker");
                outcomeChoiceBox = createCallOutcomeChoiceBox(interaction.esito());
            }
            TextArea textArea = new TextArea(interaction.testo());
            configureEditableInteractionTextArea(textArea);
            TimelineEditField editField =
                    new TimelineEditField(
                            interaction.notaId(),
                            interaction.interazioneId(),
                            interaction.data(),
                            interaction.createdAt(),
                            interaction.type(),
                            interaction.prossimoContatto(),
                            interaction.esito(),
                            outcomeChoiceBox,
                            nextCallPicker,
                            textArea,
                            interaction.operatorName());
            Button deleteButton =
                    createDeleteInteractionButton(
                            () -> {
                                timelineEditFields.remove(editField);
                                timelineList.getChildren().remove(card);
                            });
            if (interaction.type() == InteractionType.CHIAMATA) {
                card.getChildren()
                        .addAll(
                                header,
                                createEditableInteractionActions(
                                        outcomeChoiceBox, nextCallPicker, deleteButton));
            } else {
                addDeleteActionToHeader(header, deleteButton);
                card.getChildren().add(header);
            }
            card.getChildren().add(textArea);
            timelineList.getChildren().add(card);
            timelineEditFields.add(editField);
        }
    }

    List<InteractionEditInput> collectInteractions() {
        return timelineEditFields.stream()
                .map(
                        field ->
                                new InteractionEditInput(
                                        field.notaId(),
                                        field.interazioneId(),
                                        field.data(),
                                        field.createdAt(),
                                        field.type(),
                                        field.nextCallPicker() == null
                                                ? field.prossimoContatto()
                                                : field.nextCallPicker().getValue(),
                                        field.outcomeChoiceBox() == null
                                                ? field.esito()
                                                : field.outcomeChoiceBox().getValue(),
                                        field.textArea().getText(),
                                        field.operatorName()))
                .toList();
    }

    private record TimelineEditField(
            java.util.UUID notaId,
            java.util.UUID interazioneId,
            LocalDate data,
            LocalDateTime createdAt,
            InteractionType type,
            LocalDate prossimoContatto,
            CallOutcome esito,
            ChoiceBox<CallOutcome> outcomeChoiceBox,
            DatePicker nextCallPicker,
            TextArea textArea,
            String operatorName) {}
}
