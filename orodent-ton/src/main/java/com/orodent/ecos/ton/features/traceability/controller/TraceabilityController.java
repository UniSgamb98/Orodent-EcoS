package com.orodent.ecos.ton.features.traceability.controller;

import com.orodent.ecos.database.TraceabilityBrowser.*;
import com.orodent.ecos.ton.features.traceability.model.TraceabilityCatalogue;
import com.orodent.ecos.ton.features.traceability.model.TraceabilityCatalogue.Selection;
import com.orodent.ecos.ton.features.traceability.service.TraceabilityService;
import com.orodent.ecos.ton.features.traceability.view.TraceabilityView;
import com.orodent.ecos.ton.navigation.FeatureController;

import javafx.application.Platform;
import javafx.beans.property.*;

import java.util.*;

/** Each asynchronous response belongs to its original catalogue, lot and disc selection. */
public final class TraceabilityController implements FeatureController {
    private final TraceabilityView view;
    private final TraceabilityService service;
    private final ReadOnlyBooleanWrapper saving = new ReadOnlyBooleanWrapper(false);
    private TraceabilityCatalogue catalogue = new TraceabilityCatalogue(List.of());
    private Selection selected;
    private String selectedLot;
    private Scope scope;
    private boolean closed, updating;
    private long catalogueRequest, detailRequest, discRequest;

    public TraceabilityController(TraceabilityView view, TraceabilityService service) {
        this.view = view;
        this.service = service;
        view.refresh.setOnAction(e -> refresh());
        view.reset.setOnAction(e -> reset());
        view.article
                .textProperty()
                .addListener(
                        (o, b, a) -> {
                            if (updating) return;
                            selected = null;
                            update();
                        });
        view.lot
                .textProperty()
                .addListener(
                        (o, b, a) -> {
                            if (updating) return;
                            selectedLot = null;
                            update();
                        });
        view.products
                .getSelectionModel()
                .selectedItemProperty()
                .addListener(
                        (o, b, a) -> {
                            if (updating || a == null) return;
                            selected = a.getValue();
                            if (selectedLot != null
                                    && catalogue
                                            .matching(view.article.getText(), view.lot.getText())
                                            .stream()
                                            .noneMatch(
                                                    s ->
                                                            selected.matches(s)
                                                                    && selectedLot.equals(s.lot())))
                                selectedLot = null;
                            update();
                        });
        view.lots
                .getSelectionModel()
                .selectedItemProperty()
                .addListener(
                        (o, b, a) -> {
                            if (updating || a == null) return;
                            selectedLot = a.code();
                            update();
                        });
        view.discs
                .getSelectionModel()
                .selectedItemProperty()
                .addListener((o, b, a) -> selectDisc(a));
        refresh();
    }

    private void refresh() {
        long token = ++catalogueRequest;
        invalidate();
        view.busy(true);
        view.message("Caricamento dei lotti prodotti…");
        service.catalogue()
                .whenComplete(
                        (data, error) ->
                                Platform.runLater(
                                        () -> {
                                            if (closed || token != catalogueRequest) return;
                                            view.busy(false);
                                            if (error != null) {
                                                view.message(error(error));
                                                return;
                                            }
                                            catalogue = data;
                                            update();
                                        }));
    }

    private void reset() {
        updating = true;
        try {
            selected = null;
            selectedLot = null;
            view.article.clear();
            view.lot.clear();
        } finally {
            updating = false;
        }
        update();
    }

    private void update() {
        if (closed) return;
        var candidates = catalogue.matching(view.article.getText(), view.lot.getText());
        if (selected != null && candidates.stream().noneMatch(selected::matches)) selected = null;
        if (selectedLot != null && candidates.stream().noneMatch(s -> selectedLot.equals(s.lot())))
            selectedLot = null;
        var lots = TraceabilityCatalogue.lots(candidates, selected);
        // A unique remaining choice is unambiguous in either search direction.
        if (selected != null && selectedLot == null && lots.size() == 1)
            selectedLot = lots.getFirst().code();
        var matching =
                candidates.stream()
                        .filter(
                                s ->
                                        (selected == null || selected.matches(s))
                                                && (selectedLot == null
                                                        || selectedLot.equals(s.lot())))
                        .toList();
        if (selectedLot != null && matching.size() == 1)
            selected = Selection.article(matching.getFirst());
        lots = TraceabilityCatalogue.lots(candidates, selected);
        updating = true;
        try {
            view.catalogue(candidates, selected, selectedLot, lots);
        } finally {
            updating = false;
        }
        view.message(
                candidates.isEmpty()
                        ? "Nessun dato con questi filtri."
                        : selectedLot == null
                                ? "Seleziona un lotto dall'elenco, ordinato dal più recente."
                                : selected == null || selected.article() == null
                                        ? "Seleziona un articolo del lotto per consultarne i dati."
                                        : "Dati storici in sola lettura. Seleziona un disco per la"
                                              + " marcatura esatta.");
        Scope next =
                selected != null && selected.article() != null && selectedLot != null
                        ? matching.stream()
                                .filter(s -> selected.matches(s))
                                .findFirst()
                                .orElse(null)
                        : null;
        if (Objects.equals(scope, next)) return;
        invalidate();
        scope = next;
        if (next == null) return;
        long token = ++detailRequest;
        view.message("Caricamento del lotto " + next.lot() + "…");
        service.detail(next)
                .whenComplete(
                        (data, error) ->
                                Platform.runLater(
                                        () -> {
                                            if (closed || token != detailRequest) return;
                                            if (error != null) {
                                                scope = null;
                                                view.message(error(error));
                                                return;
                                            }
                                            if (data.isEmpty()) {
                                                scope = null;
                                                view.message(
                                                        "Il lotto non è più disponibile. Aggiorna i"
                                                            + " dati.");
                                                return;
                                            }
                                            view.message(
                                                    "Dati storici in sola lettura. Seleziona un"
                                                        + " disco per la marcatura esatta.");
                                            view.show(next, data.get());
                                        }));
    }

    private void invalidate() {
        scope = null;
        ++detailRequest;
        ++discRequest;
        view.clear();
    }

    private void selectDisc(Disc disc) {
        long token = ++discRequest;
        view.clearDisc();
        if (closed || disc == null || scope == null) return;
        view.discMessage("Caricamento delle misure…");
        service.disc(scope, disc.id())
                .whenComplete(
                        (data, error) ->
                                Platform.runLater(
                                        () -> {
                                            if (closed || token != discRequest) return;
                                            if (error != null) {
                                                view.discMessage(error(error));
                                                return;
                                            }
                                            if (data.isEmpty()) {
                                                view.discMessage(
                                                        "Disco non disponibile in questo articolo e"
                                                            + " lotto.");
                                                return;
                                            }
                                            view.showDisc(data.get());
                                        }));
    }

    private static String error(Throwable failure) {
        while (failure.getCause() != null) failure = failure.getCause();
        return "Impossibile leggere la tracciabilità: "
                + Objects.requireNonNullElse(failure.getMessage(), "errore di lettura");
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
        ++catalogueRequest;
        ++detailRequest;
        ++discRequest;
    }
}
