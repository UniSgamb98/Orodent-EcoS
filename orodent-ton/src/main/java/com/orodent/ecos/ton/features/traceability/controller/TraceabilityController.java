package com.orodent.ecos.ton.features.traceability.controller;

import com.orodent.ecos.ton.features.traceability.service.TraceabilityService;
import com.orodent.ecos.ton.features.traceability.view.TraceabilityView;
import com.orodent.ecos.ton.navigation.FeatureController;

import javafx.application.Platform;
import javafx.beans.property.*;

public final class TraceabilityController implements FeatureController {
    private final TraceabilityView view;
    private final TraceabilityService service;
    private final ReadOnlyBooleanWrapper saving = new ReadOnlyBooleanWrapper(false);
    private boolean closed;
    private long request;

    public TraceabilityController(TraceabilityView view, TraceabilityService service) {
        this.view = view;
        this.service = service;
        view.search.setOnAction(e -> find());
        view.article.setOnAction(e -> find());
        view.lot.setOnAction(e -> find());
        view.number.setOnAction(e -> find());
    }

    private void find() {
        long token = ++request;
        try {
            var future =
                    service.find(view.article.getText(), view.lot.getText(), view.number.getText());
            view.busy(true);
            future.whenComplete(
                    (result, error) ->
                            Platform.runLater(
                                    () -> {
                                        if (closed || token != request) return;
                                        view.busy(false);
                                        if (error != null) {
                                            view.clear();
                                            Throwable cause = error;
                                            while (cause.getCause() != null)
                                                cause = cause.getCause();
                                            view.message(cause.getMessage());
                                        } else if (result.isEmpty()) {
                                            view.clear();
                                            view.message(
                                                    "Nessun dato con questi riferimenti. I numeri"
                                                        + " disco precedenti alla registrazione non"
                                                        + " vengono ricostruiti.");
                                        } else view.show(result.get());
                                    }));
        } catch (IllegalArgumentException invalid) {
            view.busy(false);
            view.clear();
            view.message(invalid.getMessage());
        }
    }

    @Override
    public ReadOnlyBooleanProperty savingProperty() {
        return saving.getReadOnlyProperty();
    }

    @Override
    public boolean canLeave() {
        return true;
    }

    @Override
    public void dispose() {
        closed = true;
        request++;
    }
}
