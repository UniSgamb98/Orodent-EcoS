package com.orodent.ecos.costi.scenarios;

import com.orodent.ecos.costi.products.model.ProductCosts.Catalogue;
import com.orodent.ecos.costi.scenarios.Scenarios.Draft;
import com.orodent.ecos.database.PowderDisplayCatalogue;

import javafx.beans.property.BooleanProperty;
import javafx.scene.control.*;
import javafx.scene.layout.*;

import java.util.function.Consumer;

/** Coordinates independent buffered editors for one scenario draft. */
public final class ScenarioEditors extends BorderPane {
    private final ScenarioEditing state =
            new ScenarioEditing(() -> getScene() == null ? null : getScene().getWindow());
    public final BooleanProperty pending = state.pending;
    public final Label feedback = state.feedback;
    private final ScenarioPriceEditor prices = new ScenarioPriceEditor(state);
    private final ScenarioRecipeEditor recipes = new ScenarioRecipeEditor(state);
    private final ScenarioModelEditor models = new ScenarioModelEditor(state);
    private final ScenarioTransformEditor transforms = new ScenarioTransformEditor(state);

    public ScenarioEditors() {
        setId("scenarios-editors");
        feedback.setWrapText(true);
        feedback.setId("scenarios-editor-feedback");
        setTop(feedback);
        var tabs = new TabPane();
        tabs.setId("scenarios-editor-tabs");
        String[] names = {
            "Prezzi polveri", "Ricette multistrato", "Modelli disco", "Trasformazione"
        };
        VBox[] panes = {prices, recipes, models, transforms};
        for (int i = 0; i < names.length; i++) {
            panes[i].setStyle("-fx-padding: 14;");
            var scroll = new ScrollPane(panes[i]);
            scroll.setFitToWidth(true);
            var tab = new Tab(names[i], scroll);
            tab.setClosable(false);
            tabs.getTabs().add(tab);
        }
        setCenter(tabs);
        tabs.getSelectionModel()
                .selectedIndexProperty()
                .addListener(
                        (o, b, a) -> {
                            if (state.rendering || !pending.get()) return;
                            if (state.discard()) {
                                int target = a.intValue();
                                show(state.draft, state.valued);
                                tabs.getSelectionModel().select(target);
                            } else {
                                state.rendering = true;
                                tabs.getSelectionModel().select(b.intValue());
                                state.rendering = false;
                            }
                        });

        state.refreshRecipeTotals = recipes::refreshTotals;
    }

    public void powderMetadata(PowderDisplayCatalogue metadata) {
        state.powderMetadata = metadata;
    }

    public void onApplied(Consumer<Draft> action) {
        state.applied = action;
    }

    public boolean discard() {
        return state.discard();
    }

    public void show(Draft draft, Catalogue valued) {
        state.rendering = true;
        try {
            state.prepare(draft, valued);
            prices.show();
            recipes.show();
            models.show();
            transforms.show();
            pending.set(false);
            feedback.setText("Applica le modifiche della scheda per aggiornare l'anteprima.");
        } finally {
            state.rendering = false;
        }
    }
}
