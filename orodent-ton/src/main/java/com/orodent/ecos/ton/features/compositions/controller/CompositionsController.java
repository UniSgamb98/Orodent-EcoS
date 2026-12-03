package com.orodent.ecos.ton.features.compositions.controller;

import static com.orodent.ecos.ton.features.compositions.model.Compositions.*;

import com.orodent.ecos.ton.features.compositions.service.CompositionService;
import com.orodent.ecos.ton.features.compositions.view.*;
import com.orodent.ecos.ton.features.compositions.view.CompositionEditorView.Sheet;
import com.orodent.ecos.ton.navigation.FeatureController;

import javafx.animation.PauseTransition;
import javafx.application.Platform;
import javafx.beans.property.*;
import javafx.beans.value.*;
import javafx.scene.control.*;
import javafx.scene.input.KeyCode;
import javafx.util.Duration;

import java.util.*;
import java.util.concurrent.*;
import java.util.function.*;

/** Owns search, read cancellation and dirty-buffer guards; no write is interrupted or replayed. */
public final class CompositionsController implements FeatureController {
    private final CompositionsView view;
    private final CompositionService service;
    private final LongConsumer openProduct, openModel;
    private final SimpleBooleanProperty saving = new SimpleBooleanProperty();
    private final Map<String, CompletableFuture<?>> reads = new HashMap<>();
    private final List<Runnable> cleanups = new ArrayList<>();
    private final PauseTransition listDelay = delay(), productDelay = delay(), modelDelay = delay();
    private Detail original;
    private List<String> baseline = List.of();
    private int modelsOffset;
    private long selectedId;
    private boolean editing;
    private volatile boolean disposed;

    public CompositionsController(
            CompositionsView view,
            CompositionService service,
            LongConsumer openProduct,
            LongConsumer openModel) {
        this.view = view;
        this.service = service;
        this.openProduct = openProduct;
        this.openModel = openModel;
        var list = view.list();
        var e = view.editor();
        listen(
                list.search().textProperty(),
                (o, a, b) -> {
                    drop("list");
                    listDelay.playFromStart();
                });
        listDelay.setOnFinished(event -> loadList());
        list.search().setOnAction(event -> loadList());
        list.filter().setOnAction(event -> loadList());
        list.archived().setOnAction(event -> loadList());
        on(list.create(), this::create);
        on(list.refresh(), () -> loadList());
        list.onOpen(this::openSelected);
        listen(
                e.product().query().textProperty(),
                (o, a, b) -> {
                    if (!e.updating() && !e.product().updating()) {
                        drop("products");
                        productDelay.playFromStart();
                    }
                });
        productDelay.setOnFinished(event -> loadProducts());
        e.product().query().setOnAction(event -> loadProducts());
        listen(
                e.modelSearch().textProperty(),
                (o, a, b) -> {
                    if (!e.updating()) {
                        drop("models");
                        modelDelay.playFromStart();
                    }
                });
        modelDelay.setOnFinished(event -> loadModels(0));
        e.modelSearch().setOnAction(event -> loadModels(0));
        e.matching().setOnAction(event -> loadModels(0));
        on(
                e.back(),
                () -> {
                    if (canLeave()) {
                        cancelReads();
                        editing = false;
                        view.showList();
                        loadList();
                    }
                });
        on(
                e.reload(),
                () -> {
                    if (original != null && canLeave()) load(original.revision().id(), e.sheet());
                });
        on(
                e.cancel(),
                () -> {
                    if (canLeave()) {
                        if (original == null) {
                            cancelReads();
                            editing = false;
                            view.showList();
                            loadList();
                        } else render(original, e.sheet());
                    }
                });
        on(e.save(), () -> save(false));
        on(e.approve(), () -> save(true));
        on(
                e.copy(),
                () -> {
                    if (original != null && canLeave())
                        write(
                                () -> service.copy(original.revision()),
                                "Nuova bozza creata. Le revisioni delle polveri e le specifiche"
                                        + " precedenti rimangono conservate.",
                                Sheet.RECIPE);
                });
        on(
                e.retire(),
                () -> {
                    if (original != null
                            && canLeave()
                            && confirm(
                                    "Ritira composizione",
                                    "La versione sarà esclusa dalle nuove selezioni. Le specifiche"
                                            + " già collegate rimangono conservate."))
                        write(
                                () -> service.retire(original.revision()),
                                "Versione ritirata.",
                                e.sheet());
                });
        on(
                e.delete(),
                () -> {
                    if (original != null
                            && canLeave()
                            && confirm(
                                    "Elimina bozza",
                                    "Eliminare definitivamente questa bozza mai utilizzata? I"
                                            + " riferimenti vengono ricontrollati nel database."))
                        write(
                                () ->
                                        service.delete(original.revision())
                                                .thenApply(ignored -> null),
                                "Bozza eliminata.",
                                Sheet.DATA);
                });
        on(
                e.recipe().remove(),
                () -> {
                    if (confirm(
                            "Rimuovi strato",
                            "Rimuovere lo strato selezionato e tutti i suoi ingredienti? Le quote"
                                    + " degli altri strati non vengono redistribuite.")) {
                        e.state().removeLayer(e.recipe().selected());
                        e.recipe().removed();
                    }
                });
        on(e.recipe().copy(), this::copyLayer);
        on(e.recipe().copyProduct(), this::copyFromProduct);
        e.versions()
                .setOnAction(
                        event -> {
                            if (e.updating()
                                    || !editing
                                    || original == null
                                    || e.versions().getValue() == null) return;
                            Version next = e.versions().getValue();
                            if (next.id() == original.revision().id()) return;
                            if (canLeave()) load(next.id(), e.sheet());
                            else
                                e.selectVersion(
                                        new Version(
                                                original.revision().id(),
                                                original.revision().number(),
                                                original.revision().state(),
                                                original.revision().updated()));
                        });
        listen(
                e.tabs().getSelectionModel().selectedItemProperty(),
                (o, a, b) -> {
                    if (!e.updating() && editing) loadSheet();
                });
        on(e.models().refresh(), () -> loadModels(modelsOffset));
        on(
                e.models().previous(),
                () -> loadModels(Math.max(0, modelsOffset - CompositionService.PAGE_SIZE)));
        on(e.models().next(), () -> loadModels(modelsOffset + CompositionService.PAGE_SIZE));
        on(e.models().open(), this::openModel);
        tableAction(e.models().table(), this::openModel);
        on(e.history().refresh(), this::loadVersions);
        e.history().onOpen(this::openVersion);
        on(e.usages().refresh(), this::loadUsages);
        e.usages().onOpen(this::openUsage);
    }

    private static PauseTransition delay() {
        return new PauseTransition(Duration.millis(250));
    }

    public void start() {
        loadList();
    }

    @Override
    public ReadOnlyBooleanProperty savingProperty() {
        return saving;
    }

    @Override
    public boolean canLeave() {
        return !saving.get()
                && (!editing
                        || baseline.equals(view.editor().fingerprint())
                        || confirm(
                                "Modifiche alla composizione",
                                "Ci sono modifiche non salvate. Vuoi scartarle?"));
    }

    private boolean confirm(String title, String message) {
        var alert = new Alert(Alert.AlertType.CONFIRMATION, message, ButtonType.YES, ButtonType.NO);
        alert.setTitle(title);
        alert.setHeaderText(title);
        if (view.getScene() != null) alert.initOwner(view.getScene().getWindow());
        return alert.showAndWait().orElse(ButtonType.NO) == ButtonType.YES;
    }

    private record Imported(Detail target, Detail source) {}

    private void copyFromProduct() {
        if (disposed || saving.get()) return;
        var e = view.editor();
        var target = e.product().value();
        if (target == null) {
            e.feedback("Seleziona prima il prodotto di destinazione.", true);
            return;
        }
        boolean frozen = original != null && original.revision().frozen();
        var chosen =
                CopyFromProductDialog.show(
                        view.getScene() == null ? null : view.getScene().getWindow(),
                        service,
                        target.id(),
                        target.lineId(),
                        frozen);
        if (chosen.isEmpty()) return;
        var expected = original;
        saving.set(true);
        view.setDisable(true);
        e.feedback("Copia della composizione in corso…", false);
        service.recipeFromProduct(chosen.get())
                .thenCompose(
                        source ->
                                frozen
                                        ? service.copy(expected.revision())
                                                .thenApply(draft -> new Imported(draft, source))
                                        : CompletableFuture.completedFuture(
                                                new Imported(expected, source)))
                .whenComplete(
                        (imported, error) ->
                                Platform.runLater(
                                        () -> {
                                            if (disposed) return;
                                            saving.set(false);
                                            view.setDisable(false);
                                            if (error != null) {
                                                e.feedback(message(error), true);
                                                return;
                                            }
                                            if (frozen) render(imported.target(), Sheet.RECIPE);
                                            e.importRecipe(imported.source());
                                            e.feedback(
                                                    "Ricetta copiata da "
                                                            + chosen.get().code()
                                                            + " · composizione v"
                                                            + chosen.get().compositionVersion()
                                                            + " r"
                                                            + chosen.get().compositionRevision()
                                                            + ". Controlla la bozza e salva le"
                                                            + " modifiche.",
                                                    false);
                                        }));
    }

    private void copyLayer() {
        var e = view.editor();
        int target = e.recipe().selected();
        var candidates = new ArrayList<RecipeState.Stratum>(e.state().layers());
        candidates.remove(target);
        if (candidates.isEmpty()) return;
        var dialog = new ChoiceDialog<>(candidates.getFirst(), candidates);
        dialog.setTitle("Copia ricetta da strato");
        dialog.setHeaderText("Scegli lo strato di origine");
        if (view.getScene() != null) dialog.initOwner(view.getScene().getWindow());
        dialog.showAndWait()
                .ifPresent(
                        source -> {
                            if (confirm(
                                    "Sostituisci ingredienti",
                                    "Copiare polveri e quote dello strato scelto, sostituendo gli"
                                            + " ingredienti correnti?")) {
                                e.state().copy(e.state().layers().indexOf(source), target);
                                e.recipe().copied();
                            }
                        });
    }

    private void create() {
        if (!canLeave()) return;
        cancelReads();
        original = null;
        editing = true;
        modelsOffset = 0;
        view.editor().show(null);
        view.editor().sheet(Sheet.DATA);
        baseline = view.editor().fingerprint();
        view.showEditor();
        loadProducts();
        loadPowders();
    }

    private void openSelected() {
        Summary row = view.list().table().getSelectionModel().getSelectedItem();
        if (row != null && !saving.get()) load(row.id(), Sheet.DATA);
    }

    private void loadList() {
        if (disposed || editing || saving.get()) return;
        listDelay.stop();
        var list = view.list();
        list.loading();
        read(
                "list",
                () ->
                        service.catalogue(
                                list.search().getText(),
                                list.filter().getValue(),
                                list.archived().isSelected()),
                page -> {
                    if (editing) return;
                    list.showRows(page.rows());
                    page.rows().stream()
                            .filter(r -> r.id() == selectedId)
                            .findFirst()
                            .ifPresent(r -> list.table().getSelectionModel().select(r));
                },
                list::error);
    }

    private void loadProducts() {
        if (!editing || original != null || saving.get()) return;
        productDelay.stop();
        var lookup = view.editor().product();
        read(
                "products",
                () -> service.products(lookup.query().getText(), lookup.id()),
                lookup::results,
                error -> view.editor().feedback(error, true));
    }

    private void loadPowders() {
        if (!editing || saving.get()) return;
        read(
                "powders",
                service::allPowders,
                values -> view.editor().recipe().choices(values),
                error -> view.editor().feedback(error, true));
    }

    private void load(long id, Sheet sheet) {
        cancelReads();
        editing = false;
        view.loading();
        read(
                "detail",
                () -> service.load(id),
                detail -> render(detail, sheet),
                error -> {
                    view.showList();
                    view.list().error(error);
                });
    }

    private void render(Detail detail, Sheet sheet) {
        cancelReads();
        original = detail;
        selectedId = detail.revision().id();
        editing = true;
        modelsOffset = 0;
        view.editor().show(detail);
        view.editor().sheet(sheet);
        baseline = view.editor().fingerprint();
        view.showEditor();
        if (!detail.revision().frozen()) loadPowders();
        loadSheet();
    }

    private void loadSheet() {
        if (saving.get()) return;
        switch (view.editor().sheet()) {
            case MODELS -> loadModels(modelsOffset);
            case USAGES -> {
                if (original != null) loadUsages();
            }
            case VERSIONS -> {
                if (original != null) loadVersions();
            }
            default -> {}
        }
    }

    private void loadModels(int next) {
        if (!editing || saving.get()) return;
        modelDelay.stop();
        modelsOffset = next;
        var e = view.editor();
        e.models().loading();
        List<Integer> numbers =
                e.state().layers().stream().map(RecipeState.Stratum::number).toList();
        read(
                "models",
                () ->
                        service.models(
                                numbers,
                                e.modelSearch().getText(),
                                e.matching().isSelected(),
                                next),
                e.models()::show,
                e.models()::error);
    }

    private void loadVersions() {
        if (original == null || saving.get()) return;
        var page = view.editor().history();
        page.loading();
        read("versions", () -> service.history(original.product().id()), page::show, page::error);
    }

    private void loadUsages() {
        if (original == null || saving.get()) return;
        var page = view.editor().usages();
        page.loading();
        read("usages", () -> service.allUsages(original.revision().id()), page::show, page::error);
    }

    private void openVersion() {
        var selected = view.editor().history().table().getSelectionModel().getSelectedItem();
        if (selected != null && canLeave()) load(selected.entityId(), Sheet.DATA);
    }

    private void openUsage() {
        var selected = view.editor().usages().table().getSelectionModel().getSelectedItem();
        if (selected != null && !saving.get()) openProduct.accept(selected.productId());
    }

    private void openModel() {
        var selected = view.editor().models().table().getSelectionModel().getSelectedItem();
        if (selected != null && !saving.get()) openModel.accept(selected.id());
    }

    private void save(boolean approve) {
        if (saving.get()) return;
        try {
            Draft draft = view.editor().draft();
            if (approve) {
                draft.requireApprovable();
                if (!confirm(
                        "Approva composizione",
                        "La ricetta e le revisioni delle polveri diventeranno di sola lettura. Le"
                                + " specifiche correnti riceveranno una nuova revisione"
                                + " automaticamente.")) return;
            }
            write(
                    () ->
                            original == null
                                    ? service.create(draft, approve)
                                    : service.save(original.revision(), draft, approve),
                    approve
                            ? "Composizione approvata. La ricetta è ora in sola lettura."
                            : "Bozza salvata.",
                    view.editor().sheet());
        } catch (RuntimeException invalid) {
            view.editor().feedback(message(invalid), true);
        }
    }

    private void write(Supplier<CompletableFuture<Detail>> operation, String success, Sheet sheet) {
        if (disposed || saving.get()) return;
        cancelReads();
        saving.set(true);
        view.setDisable(true);
        view.editor().feedback("Salvataggio…", false);
        CompletableFuture<Detail> command;
        try {
            command = operation.get();
        } catch (RuntimeException failure) {
            saving.set(false);
            view.setDisable(false);
            view.editor().feedback(message(failure), true);
            return;
        }
        command.whenComplete(
                (detail, failure) -> {
                    if (disposed) {
                        if (failure != null)
                            System.getLogger(getClass().getName())
                                    .log(
                                            System.Logger.Level.WARNING,
                                            "Scrittura composizione terminata con errore dopo la"
                                                    + " chiusura della pagina",
                                            failure);
                        return;
                    }
                    Platform.runLater(
                            () -> {
                                if (disposed) return;
                                saving.set(false);
                                view.setDisable(false);
                                if (failure != null) {
                                    view.editor().feedback(message(failure), true);
                                    return;
                                }
                                if (detail == null) {
                                    editing = false;
                                    original = null;
                                    view.showList();
                                    loadList();
                                } else {
                                    render(detail, sheet);
                                    view.editor().feedback(success, false);
                                    if (detail.approval() != null)
                                        com.orodent.ecos.ton.features.technical.view
                                                .TechnicalApprovalReport.show(
                                                view.getScene() == null
                                                        ? null
                                                        : view.getScene().getWindow(),
                                                detail.approval());
                                }
                            });
                });
    }

    private void drop(String slot) {
        var old = reads.remove(slot);
        if (old != null) old.cancel(false);
    }

    private <T> void read(
            String slot,
            Supplier<CompletableFuture<T>> operation,
            Consumer<T> success,
            Consumer<String> failure) {
        drop(slot);
        CompletableFuture<T> future;
        try {
            future = operation.get();
        } catch (RuntimeException error) {
            failure.accept(message(error));
            return;
        }
        reads.put(slot, future);
        future.whenComplete(
                (result, error) -> {
                    if (disposed) return;
                    Platform.runLater(
                            () -> {
                                if (disposed || reads.get(slot) != future) return;
                                reads.remove(slot);
                                if (error != null) failure.accept(message(error));
                                else success.accept(result);
                            });
                });
    }

    private void cancelReads() {
        for (var timer : List.of(listDelay, productDelay, modelDelay)) timer.stop();
        for (var future : reads.values()) future.cancel(false);
        reads.clear();
    }

    private <T> void listen(ObservableValue<T> property, ChangeListener<T> listener) {
        property.addListener(listener);
        cleanups.add(() -> property.removeListener(listener));
    }

    private void on(Button button, Runnable action) {
        button.setOnAction(event -> action.run());
        cleanups.add(() -> button.setOnAction(null));
    }

    private <T> void tableAction(TableView<T> table, Runnable action) {
        table.setOnMouseClicked(
                event -> {
                    if (event.getClickCount() == 2) action.run();
                });
        table.setOnKeyPressed(
                event -> {
                    if (event.getCode() == KeyCode.ENTER) {
                        action.run();
                        event.consume();
                    }
                });
        cleanups.add(
                () -> {
                    table.setOnMouseClicked(null);
                    table.setOnKeyPressed(null);
                });
    }

    private static String message(Throwable error) {
        while (error instanceof CompletionException && error.getCause() != null)
            error = error.getCause();
        return error.getMessage() == null
                ? "Operazione non riuscita. Verifica la connessione e riprova."
                : error.getMessage();
    }

    @Override
    public void dispose() {
        disposed = true;
        cancelReads();
        for (var timer : List.of(listDelay, productDelay, modelDelay)) timer.setOnFinished(null);
        cleanups.forEach(Runnable::run);
        cleanups.clear();
        view.list().search().setOnAction(null);
        view.list().filter().setOnAction(null);
        view.list().archived().setOnAction(null);
        var e = view.editor();
        e.product().query().setOnAction(null);
        e.modelSearch().setOnAction(null);
        e.matching().setOnAction(null);
        e.versions().setOnAction(null);
        view.dispose();
    }
}
