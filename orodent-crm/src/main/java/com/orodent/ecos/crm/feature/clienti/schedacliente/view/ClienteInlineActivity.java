package com.orodent.ecos.crm.feature.clienti.schedacliente.view;

import com.orodent.ecos.crm.core.database.model.CallOutcome;
import com.orodent.ecos.crm.feature.clienti.schedacliente.dto.SchedaClienteModels.InteractionEditInput;
import com.orodent.ecos.crm.feature.clienti.schedacliente.dto.SchedaClienteModels.InteractionPreview;

import javafx.scene.control.ChoiceBox;
import javafx.scene.control.DatePicker;
import javafx.scene.control.TextArea;
import javafx.scene.layout.VBox;

/** Editable values and lossless collection of imported activity text. */
final class ClienteInlineActivity {
    final InteractionPreview activity;
    final VBox card;
    final TextArea text;
    final DatePicker date, next;
    final ChoiceBox<CallOutcome> outcome;
    final String initialBody, original;
    java.util.UUID noteId;

    ClienteInlineActivity(
            InteractionPreview a,
            VBox c,
            TextArea t,
            DatePicker d,
            DatePicker n,
            ChoiceBox<CallOutcome> o,
            String body,
            String raw) {
        activity = a;
        card = c;
        text = t;
        date = d;
        next = n;
        outcome = o;
        initialBody = body;
        original = raw;
        noteId = a.notaId();
    }

    InteractionEditInput collect() {
        String value = text.getText();
        boolean sameBody = value.equals(initialBody);
        java.util.UUID savedNoteId = sameBody ? activity.notaId() : noteId;
        if (sameBody) value = original;
        else if (!original.equals(initialBody)) {
            String normalized = original.replace("\r\n", "\n");
            int offset =
                    initialBody.isEmpty()
                            ? normalized.length()
                            : normalized.lastIndexOf(initialBody);
            String prefix = offset < 0 ? "" : normalized.substring(0, offset);
            if (initialBody.isEmpty()) prefix = prefix.stripTrailing() + "\n\n";
            value = prefix + value;
        }
        return new InteractionEditInput(
                savedNoteId,
                activity.interazioneId(),
                date.getValue(),
                activity.createdAt(),
                activity.type(),
                next.getValue(),
                outcome.getValue(),
                value,
                activity.operatorName());
    }
}
