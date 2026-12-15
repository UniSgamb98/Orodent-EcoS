package com.orodent.ecos.costi.scenarios;

import static com.orodent.ecos.costi.scenarios.ScenarioTables.*;

import com.orodent.ecos.core.PowderAppearance;
import com.orodent.ecos.costi.products.model.ProductCosts.*;
import com.orodent.ecos.costi.scenarios.Scenarios.*;
import com.orodent.ecos.database.PowderDisplayCatalogue;
import com.orodent.ecos.module.view.PowderCells;

import javafx.beans.property.*;
import javafx.collections.*;
import javafx.scene.control.*;
import javafx.scene.layout.*;

import java.util.*;
import java.util.function.Consumer;

/** Shared draft, notifications and choices for the four independent buffered editors. */
final class ScenarioEditing {
    Draft draft;
    Catalogue valued;
    boolean rendering;
    final BooleanProperty pending = new SimpleBooleanProperty();
    final Label feedback = new Label();
    final Map<Long, Powder> powders = new HashMap<>();
    PowderDisplayCatalogue powderMetadata = PowderDisplayCatalogue.empty();
    Consumer<Draft> applied = d -> {};
    Runnable refreshRecipeTotals = () -> {};
    final java.util.function.Supplier<javafx.stage.Window> owner;

    ScenarioEditing(java.util.function.Supplier<javafx.stage.Window> owner) {
        this.owner = owner;
    }

    void prepare(Draft draft, Catalogue valued) {
        this.draft = draft;
        this.valued = valued;
        powders.clear();
        draft.base().powders().forEach(p -> powders.put(p.id(), p));
        for (Recipe r : draft.base().catalogue().recipes().values())
            for (var layer : r.layers().values())
                for (Ingredient p : layer)
                    powders.putIfAbsent(
                            p.powderId(),
                            new Powder(
                                    p.powderId(),
                                    p.code(),
                                    "Scheda della fotografia",
                                    "ALTRE",
                                    p.technicalVersion()));
        draft.prices()
                .keySet()
                .forEach(
                        id ->
                                powders.putIfAbsent(
                                        id,
                                        new Powder(
                                                id,
                                                "#" + id,
                                                "Collegamento da verificare",
                                                "ALTRE",
                                                0)));
    }

    void changed() {
        if (rendering) return;
        pending.set(true);
        feedback.setText(
                "Modifiche non applicate: premi Applica nella scheda prima di salvare o"
                        + " confrontare.");
        refreshRecipeTotals.run();
    }

    PowderAppearance appearance(long id, int version, String code) {
        var found = powderMetadata.version(id, version, code);
        var original = powders.get(id);
        return powderMetadata.identities().containsKey(id) || original == null
                ? found
                : new PowderAppearance(id, original.code(), "", original.color(), null);
    }

    PowderAppearance appearance(EditRow row) {
        return appearance(row.id, row.version, row.get(0));
    }

    void powderColumn(TableView<EditRow> table) {
        var column = new TableColumn<EditRow, EditRow>(table.getColumns().getFirst().getText());
        column.setPrefWidth(table.getColumns().getFirst().getPrefWidth());
        column.setSortable(false);
        PowderCells.column(column, r -> r.get(0), r -> appearance(r).color());
        table.getColumns().set(0, column);
    }

    static Button button(String text, Runnable action) {
        Button button = new Button(text);
        button.setOnAction(e -> action.run());
        return button;
    }

    static VBox field(String text, TextField field) {
        return new VBox(5, new Label(text), field);
    }

    boolean discard() {
        if (!pending.get()) return true;
        if (!confirm(owner.get(), "Scartare le modifiche tecniche non ancora applicate?"))
            return false;
        pending.set(false);
        return true;
    }

    void change(Draft changed) {
        pending.set(false);
        feedback.setText("");
        applied.accept(changed);
    }

    void error(Runnable action) {
        try {
            action.run();
        } catch (RuntimeException e) {
            feedback.setText(e.getMessage());
        }
    }

    List<Specification> sourceSpecs() {
        return draft.base().catalogue().articles().stream()
                .filter(a -> draft.products().contains(a.productId()))
                .flatMap(
                        a ->
                                draft
                                        .base()
                                        .catalogue()
                                        .specifications()
                                        .getOrDefault(a.id(), List.of())
                                        .stream()
                                        .filter(s -> Objects.equals(a.preferredId(), s.id())))
                .toList();
    }

    String recipeLabel(Recipe r) {
        long p = draft.base().recipeProducts().getOrDefault(r.id(), 0L);
        String product =
                draft.base().catalogue().products().stream()
                        .filter(v -> v.id() == p)
                        .map(Product::code)
                        .findFirst()
                        .orElse("Prodotto #" + p);
        return product
                + " · composizione v"
                + r.version()
                + " · "
                + r.layers().size()
                + " strati · ID "
                + r.id();
    }

    <T> T choose(String title, List<T> values, java.util.function.Function<T, String> text) {
        Dialog<T> dialog = new Dialog<>();
        if (owner.get() != null) dialog.initOwner(owner.get());
        dialog.setTitle(title);
        TextField search = new TextField();
        search.setPromptText("Cerca per codice o nome");
        ListView<T> list = new ListView<>();
        list.setPrefSize(630, 300);
        list.setCellFactory(
                v ->
                        new ListCell<>() {
                            protected void updateItem(T item, boolean empty) {
                                super.updateItem(item, empty);
                                setGraphic(null);
                                setText(empty || item == null ? null : text.apply(item));
                                if (!empty && item instanceof Powder powder) {
                                    setText(null);
                                    setGraphic(
                                            PowderCells.badge(
                                                    text.apply(item),
                                                    appearance(
                                                                    powder.id(),
                                                                    powder.technicalVersion(),
                                                                    powder.code())
                                                            .color()));
                                }
                            }
                        });
        list.getItems().setAll(values);
        search.textProperty()
                .addListener(
                        (o, b, a) ->
                                list.getItems()
                                        .setAll(
                                                values.stream()
                                                        .filter(
                                                                v ->
                                                                        text.apply(v)
                                                                                .toLowerCase(
                                                                                        Locale.ROOT)
                                                                                .contains(
                                                                                        a
                                                                                                .toLowerCase(
                                                                                                        Locale
                                                                                                                .ROOT)))
                                                        .toList()));
        dialog.getDialogPane().setContent(new VBox(10, search, list));
        dialog.getDialogPane().getButtonTypes().addAll(ButtonType.OK, ButtonType.CANCEL);
        dialog.setResultConverter(
                b -> b == ButtonType.OK ? list.getSelectionModel().getSelectedItem() : null);
        return dialog.showAndWait().orElse(null);
    }

    String affectedText(boolean recipe, long id) {
        var specs =
                sourceSpecs().stream()
                        .filter(s -> recipe ? s.compositionId() == id : s.modelId() == id)
                        .toList();
        return specs.size()
                + " configurazioni predefinite coinvolte, nei prodotti selezionati. Le altre"
                + " configurazioni e i dati reali restano invariati.";
    }

    void affected(boolean recipe, Long id) {
        if (id == null) return;
        var articles = new HashMap<Long, Article>();
        draft.base().catalogue().articles().forEach(a -> articles.put(a.id(), a));
        String text =
                sourceSpecs().stream()
                        .filter(s -> recipe ? s.compositionId() == id : s.modelId() == id)
                        .map(
                                s ->
                                        articles.get(s.articleId()).code()
                                                + " · configurazione v"
                                                + s.version()
                                                + " · ID "
                                                + s.id())
                        .collect(java.util.stream.Collectors.joining("\n"));
        message(owner.get(), "Configurazioni coinvolte nello scenario", text);
    }
}
