package com.orodent.ecos.crm.feature.clienti.schedacliente.view;

import static com.orodent.ecos.crm.feature.clienti.schedacliente.view.ClienteActivitySupport.*;

import com.orodent.ecos.crm.core.database.model.CallOutcome;
import com.orodent.ecos.crm.feature.clienti.schedacliente.dto.SchedaClienteModels.InteractionEditInput;
import com.orodent.ecos.crm.feature.clienti.schedacliente.dto.SchedaClienteModels.InteractionPreview;
import com.orodent.ecos.crm.feature.clienti.schedacliente.dto.SchedaClienteModels.InteractionType;
import com.orodent.ecos.crm.feature.clienti.schedacliente.dto.SchedaClienteModels.TimelineFilter;

import javafx.scene.control.Button;
import javafx.scene.control.ChoiceBox;
import javafx.scene.control.DatePicker;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.TextArea;
import javafx.scene.control.TitledPane;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

final class ClienteTimelineSection extends VBox {

    private final Button newNoteButton;
    private final Button newCallButton;
    private final Button allFilterButton;
    private final Button notesFilterButton;
    private final Button callsFilterButton;
    private final Button closeAllButton = new Button("Chiudi tutte");
    private final java.util.Map<java.util.UUID, Runnable> activityRefresh =
            new java.util.LinkedHashMap<>();
    private final VBox timelineList;
    private final ScrollPane historyScroll;
    private final VBox scrollContent;
    private final Label activityCount = new Label();
    private final java.util.Set<java.util.UUID> expandedActivities = new java.util.HashSet<>();
    private final VBox importedNotes = new VBox(10);
    private final TitledPane importedDisclosure =
            new TitledPane("Informazioni importate CRM2", importedNotes);
    private final VBox noteEditor;
    private final DatePicker nextCallDatePicker;
    private final ChoiceBox<CallOutcome> callOutcomeChoiceBox;
    private final TextArea noteTextArea;
    private final Button saveNoteButton;
    private final Button cancelNoteButton;
    private final ClienteTimelineEditor fullEditor;
    private final List<ClienteInlineActivity> inlineFields = new ArrayList<>();
    private ClienteInlineActivity activeInline;
    private boolean inlineEnabled;
    private TimelineFilter inlineFilter = TimelineFilter.ALL;

    ClienteTimelineSection() {
        super(12);
        getStyleClass().add("new-client-section");
        Label title = new Label("Attività e conversazioni");
        title.getStyleClass().add("new-client-section-title");

        newNoteButton = new Button("+ Scrivi nota");
        newNoteButton.getStyleClass().add("clients-filter-button");
        newCallButton = new Button("+ Registra chiamata");
        newCallButton.getStyleClass().add("clients-primary-button");
        allFilterButton = createTimelineFilterButton("Tutti");
        notesFilterButton = createTimelineFilterButton("Solo note");
        callsFilterButton = createTimelineFilterButton("Solo chiamate");
        closeAllButton.setId("crm-close-all-activities");
        closeAllButton.getStyleClass().add("crm-close-all");
        closeAllButton.setVisible(false);
        closeAllButton.setManaged(false);
        closeAllButton.setOnAction(
                e -> {
                    expandedActivities.clear();
                    activityRefresh.values().forEach(Runnable::run);
                    updateCloseAll();
                });
        timelineList = new VBox(0);
        fullEditor = new ClienteTimelineEditor(timelineList);
        timelineList.getStyleClass().add("crm-activity-list");
        importedDisclosure.setExpanded(false);
        importedDisclosure.setAnimated(false);
        ClienteProfileFormControls.styleDisclosure(importedDisclosure);
        noteEditor = createNoteEditor();
        nextCallDatePicker = new DatePicker();
        nextCallDatePicker.setPromptText("Prossima chiamata");
        nextCallDatePicker.getStyleClass().add("client-profile-call-date-picker");
        callOutcomeChoiceBox = createCallOutcomeChoiceBox(null);
        noteTextArea = new TextArea();
        noteTextArea.setWrapText(true);
        noteTextArea.setPromptText("Scrivi una nota sulla comunicazione con il cliente...");
        noteTextArea.getStyleClass().add("client-profile-note-area");
        saveNoteButton = new Button("Salva");
        saveNoteButton.getStyleClass().add("clients-primary-button");
        cancelNoteButton = new Button("Annulla");
        cancelNoteButton.getStyleClass().add("clients-filter-button");
        HBox callDetails = new HBox(10, callOutcomeChoiceBox, nextCallDatePicker);
        callDetails.getStyleClass().add("client-profile-call-details");
        noteEditor.getChildren().addAll(callDetails, noteTextArea, createNoteActions());
        setActiveTimelineFilter(TimelineFilter.ALL);
        hideNoteEditor();

        activityCount.getStyleClass().add("crm-activity-count");
        BorderPane toolbar = new BorderPane();
        toolbar.setCenter(new VBox(3, title, activityCount));
        toolbar.setRight(createActions());
        toolbar.getStyleClass().add("crm-activity-toolbar");
        scrollContent = new VBox(10, noteEditor, timelineList, importedDisclosure);
        historyScroll = new ScrollPane(scrollContent);
        historyScroll.setId("crm-history-scroll");
        historyScroll.setFitToWidth(true);
        historyScroll.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
        historyScroll.setMinHeight(0);
        historyScroll.getStyleClass().add("client-profile-timeline-scroll");
        VBox.setVgrow(historyScroll, Priority.ALWAYS);
        getChildren().addAll(toolbar, createFilters(), historyScroll);
        setMinHeight(0);
        getStyleClass().add("crm-activity-panel");
    }

    /** In a narrow window the outer page owns scrolling, so this panel uses its natural height. */
    void setPageScrolling(boolean pageScrolling) {
        getChildren().removeAll(historyScroll, scrollContent);
        historyScroll.setContent(null);
        if (pageScrolling) {
            getChildren().add(scrollContent);
            setMinHeight(Region.USE_PREF_SIZE);
            setMaxHeight(Region.USE_PREF_SIZE);
        } else {
            historyScroll.setContent(scrollContent);
            getChildren().add(historyScroll);
            setMinHeight(0);
            setMaxHeight(Double.MAX_VALUE);
        }
    }

    void render(List<InteractionPreview> interactions) {
        activityRefresh.clear();
        updateCloseAll();
        timelineList.getChildren().clear();
        importedNotes.getChildren().clear();
        long count = interactions.stream().filter(i -> !isImportedSummary(i)).count();
        long calls =
                interactions.stream().filter(i -> i.type() == InteractionType.CHIAMATA).count();
        activityCount.setText(count + " attività · " + calls + " chiamate");
        for (InteractionPreview interaction : interactions) {
            if (isImportedSummary(interaction)) {
                VBox source =
                        new VBox(
                                8,
                                createTimelineHeader(
                                        interaction.data(),
                                        interaction.createdAt(),
                                        interaction.type(),
                                        false,
                                        interaction.esito(),
                                        interaction.operatorName()),
                                createInfoLabel(interaction.testo()));
                importedNotes.getChildren().add(source);
            } else timelineList.getChildren().add(createActivity(interaction));
        }
        if (count == 0)
            timelineList.getChildren().add(createInfoLabel("Nessuna attività in questa vista."));
        boolean hasImported = !importedNotes.getChildren().isEmpty();
        importedDisclosure.setText(
                "Informazioni importate CRM2 · " + importedNotes.getChildren().size());
        importedDisclosure.setVisible(hasImported);
        importedDisclosure.setManaged(hasImported);
    }

    private boolean isImportedSummary(InteractionPreview interaction) {
        return interaction.type() == InteractionType.NOTA
                && interaction.testo() != null
                && interaction
                        .testo()
                        .replace("\r\n", "\n")
                        .startsWith("Riepilogo originale CRM2\n");
    }

    private VBox createActivity(InteractionPreview interaction) {
        return new ClienteActivityCard(
                interaction, expandedActivities, activityRefresh, this::updateCloseAll);
    }

    private void updateCloseAll() {
        boolean any = activityRefresh.keySet().stream().anyMatch(expandedActivities::contains);
        closeAllButton.setVisible(any);
        closeAllButton.setManaged(any);
    }

    void renderInline(List<InteractionPreview> interactions) {
        inlineEnabled = true;
        activityRefresh.clear();
        updateCloseAll();
        inlineFields.clear();
        timelineList.getChildren().clear();
        importedNotes.getChildren().clear();
        for (var activity : interactions) addInline(activity, false);
        filterInline(TimelineFilter.ALL);
    }

    void addInlineActivity(InteractionType type) {
        var now = LocalDateTime.now();
        var activity =
                new InteractionPreview(
                        java.util.UUID.randomUUID(),
                        type == InteractionType.CHIAMATA ? java.util.UUID.randomUUID() : null,
                        now.toLocalDate(),
                        now,
                        type,
                        null,
                        null,
                        "");
        ClienteInlineActivity field = addInline(activity, true);
        java.util.UUID key =
                activity.interazioneId() != null ? activity.interazioneId() : activity.notaId();
        expandedActivities.add(key);
        // The same toggle handles keyboard and pointer expansion.
        var toggle = (Button) ((HBox) field.card.getChildren().getFirst()).getChildren().getFirst();
        expandedActivities.remove(key);
        toggle.fire();
        inlineFilter = TimelineFilter.ALL;
        filterInline(inlineFilter);
        historyScroll.setVvalue(0);
        activeInline = field;
        field.text.requestFocus();
    }

    private ClienteInlineActivity addInline(InteractionPreview activity, boolean first) {
        VBox card = createActivity(activity);
        String original = activity.testo() == null ? "" : activity.testo();
        CallText parsed = callText(activity.type(), original);
        TextArea text = new TextArea(parsed.body());
        text.setWrapText(true);
        text.setPrefRowCount(3);
        text.setPromptText("Scrivi la conversazione o la nota…");
        text.getStyleClass().add("crm-inline-conversation");
        DatePicker date = new DatePicker(activity.data());
        date.setPromptText("Data contatto");
        DatePicker next = new DatePicker(activity.prossimoContatto());
        next.setPromptText("Prossimo richiamo");
        ChoiceBox<CallOutcome> outcome = createCallOutcomeChoiceBox(activity.esito());
        var field =
                new ClienteInlineActivity(
                        activity, card, text, date, next, outcome, parsed.body(), original);
        text.textProperty()
                .addListener(
                        (o, a, b) -> {
                            if (field.noteId == null && !b.isBlank())
                                field.noteId = java.util.UUID.randomUUID();
                        });
        VBox details = (VBox) card.getChildren().get(2);
        FlowPane fields = new FlowPane(10, 8);
        fields.getChildren().add(new VBox(4, new Label("Data contatto"), date));
        if (activity.type() == InteractionType.CHIAMATA)
            fields.getChildren()
                    .addAll(
                            new VBox(4, new Label("Esito"), outcome),
                            new VBox(4, new Label("Prossimo richiamo"), next));
        details.getChildren().set(0, new VBox(10, fields, text));
        var toggle = (Button) card.getChildren().removeFirst();
        var menu =
                ClienteProfileFormControls.actionMenu(
                        "Azioni " + activity.type().label().toLowerCase());
        var delete =
                new javafx.scene.control.MenuItem(
                        activity.type() == InteractionType.CHIAMATA
                                ? "Elimina chiamata"
                                : "Elimina nota");
        delete.setOnAction(
                e -> {
                    inlineFields.remove(field);
                    java.util.UUID removed =
                            activity.interazioneId() != null
                                    ? activity.interazioneId()
                                    : activity.notaId();
                    expandedActivities.remove(removed);
                    activityRefresh.remove(removed);
                    updateCloseAll();
                    timelineList.getChildren().remove(card);
                    importedNotes.getChildren().remove(card);
                    updateInlineCount();
                });
        menu.getItems().add(delete);
        HBox row = new HBox(toggle, menu);
        row.getStyleClass().add("crm-activity-heading");
        row.setAlignment(javafx.geometry.Pos.CENTER_LEFT);
        HBox.setHgrow(toggle, Priority.ALWAYS);
        card.getChildren().addFirst(row);
        Label preview = (Label) card.getChildren().get(1);
        text.textProperty().addListener((o, a, b) -> preview.setText(previewText(b)));
        java.util.function.Consumer<Object> refresh =
                v -> {
                    var graphic = (BorderPane) toggle.getGraphic();
                    FlowPane heading =
                            createTimelineHeader(
                                    date.getValue(),
                                    activity.createdAt(),
                                    activity.type(),
                                    false,
                                    outcome.getValue(),
                                    activity.operatorName());
                    if (activity.type() == InteractionType.CHIAMATA)
                        heading.getChildren().removeFirst();
                    if (outcome.getValue() == CallOutcome.NON_TROVATO)
                        heading.getStyleClass().add("crm-activity-unanswered");
                    graphic.setCenter(heading);
                    HBox trailing = (HBox) graphic.getRight();
                    while (trailing.getChildren().size() > 1) trailing.getChildren().removeFirst();
                    if (activity.type() == InteractionType.CHIAMATA && next.getValue() != null) {
                        Label recall =
                                new Label("Richiamo " + DATE_FORMATTER.format(next.getValue()));
                        recall.getStyleClass().add("crm-activity-recall");
                        trailing.getChildren().addFirst(recall);
                    }
                };
        date.valueProperty().addListener((o, a, b) -> refresh.accept(b));
        next.valueProperty().addListener((o, a, b) -> refresh.accept(b));
        outcome.valueProperty().addListener((o, a, b) -> refresh.accept(b));
        if (first) inlineFields.addFirst(field);
        else inlineFields.add(field);
        VBox target = isImportedSummary(activity) ? importedNotes : timelineList;
        if (first) target.getChildren().addFirst(card);
        else target.getChildren().add(card);
        return field;
    }

    void filterInline(TimelineFilter filter) {
        inlineFilter = filter;
        setActiveTimelineFilter(filter);
        for (var f : inlineFields) {
            boolean visible = filter.matches(f.activity.type());
            f.card.setVisible(visible);
            f.card.setManaged(visible);
        }
        updateInlineCount();
    }

    private void updateInlineCount() {
        long count =
                inlineFields.stream()
                        .filter(
                                f ->
                                        !isImportedSummary(f.activity)
                                                && inlineFilter.matches(f.activity.type()))
                        .count();
        long calls =
                inlineFields.stream()
                        .filter(
                                f ->
                                        f.activity.type() == InteractionType.CHIAMATA
                                                && inlineFilter.matches(f.activity.type()))
                        .count();
        activityCount.setText(count + " attività · " + calls + " chiamate");
        boolean imported =
                !importedNotes.getChildren().isEmpty() && inlineFilter != TimelineFilter.CALLS;
        importedDisclosure.setManaged(imported);
        importedDisclosure.setVisible(imported);
    }

    List<InteractionEditInput> collectInline() {
        return inlineFields.stream().map(ClienteInlineActivity::collect).toList();
    }

    void renderEditor(List<InteractionEditInput> interactions) {
        activityRefresh.clear();
        updateCloseAll();
        importedDisclosure.setVisible(false);
        importedDisclosure.setManaged(false);
        fullEditor.renderEditor(interactions);
    }

    List<InteractionEditInput> collectInteractions() {
        return fullEditor.collectInteractions();
    }

    void setEditMode(boolean editMode) {
        newNoteButton.setDisable(editMode);
        newCallButton.setDisable(editMode);
        allFilterButton.setDisable(editMode);
        notesFilterButton.setDisable(editMode);
        callsFilterButton.setDisable(editMode);
    }

    void showNoteEditor() {
        saveNoteButton.setText("Salva nota");
        nextCallDatePicker.setVisible(false);
        nextCallDatePicker.setManaged(false);
        callOutcomeChoiceBox.setVisible(false);
        callOutcomeChoiceBox.setManaged(false);
        showEditor();
    }

    void showCallEditor() {
        saveNoteButton.setText("Salva chiamata");
        nextCallDatePicker.setVisible(true);
        nextCallDatePicker.setManaged(true);
        callOutcomeChoiceBox.setVisible(true);
        callOutcomeChoiceBox.setManaged(true);
        showEditor();
    }

    void hideNoteEditor() {
        noteEditor.setVisible(false);
        noteEditor.setManaged(false);
        noteTextArea.clear();
        nextCallDatePicker.setValue(null);
        callOutcomeChoiceBox.setValue(null);
    }

    void setActiveTimelineFilter(TimelineFilter filter) {
        allFilterButton.getStyleClass().remove("client-profile-small-filter-active");
        notesFilterButton.getStyleClass().remove("client-profile-small-filter-active");
        callsFilterButton.getStyleClass().remove("client-profile-small-filter-active");

        Button activeButton =
                switch (filter) {
                    case NOTES -> notesFilterButton;
                    case CALLS -> callsFilterButton;
                    case ALL -> allFilterButton;
                };
        activeButton.getStyleClass().add("client-profile-small-filter-active");
    }

    Button getNewNoteButton() {
        return newNoteButton;
    }

    Button getNewCallButton() {
        return newCallButton;
    }

    Button getAllFilterButton() {
        return allFilterButton;
    }

    Button getNotesFilterButton() {
        return notesFilterButton;
    }

    Button getCallsFilterButton() {
        return callsFilterButton;
    }

    DatePicker getNextCallDatePicker() {
        return inlineEnabled && activeInline != null ? activeInline.next : nextCallDatePicker;
    }

    ChoiceBox<CallOutcome> getCallOutcomeChoiceBox() {
        return inlineEnabled && activeInline != null ? activeInline.outcome : callOutcomeChoiceBox;
    }

    TextArea getNoteTextArea() {
        return inlineEnabled && activeInline != null ? activeInline.text : noteTextArea;
    }

    Button getSaveNoteButton() {
        return saveNoteButton;
    }

    Button getCancelNoteButton() {
        return cancelNoteButton;
    }

    private void showEditor() {
        historyScroll.setVvalue(0);
        noteEditor.setVisible(true);
        noteEditor.setManaged(true);
        noteTextArea.requestFocus();
    }

    private VBox createNoteEditor() {
        VBox editor = new VBox(10);
        editor.getStyleClass().add("client-profile-note-editor");
        return editor;
    }

    private HBox createNoteActions() {
        HBox actions = new HBox(10);
        actions.getChildren().addAll(saveNoteButton, cancelNoteButton);
        return actions;
    }

    private FlowPane createActions() {
        FlowPane actions = new FlowPane(8, 6);
        actions.setPrefWrapLength(290);
        actions.getStyleClass().add("client-profile-timeline-actions");
        actions.getChildren().addAll(newNoteButton, newCallButton);
        return actions;
    }

    private HBox createFilters() {
        HBox filters = new HBox(6);
        filters.getStyleClass().add("client-profile-timeline-filter-bar");
        Region gap = new Region();
        HBox.setHgrow(gap, Priority.ALWAYS);
        filters.getChildren()
                .addAll(allFilterButton, notesFilterButton, callsFilterButton, gap, closeAllButton);
        return filters;
    }

    private Button createTimelineFilterButton(String text) {
        Button button = new Button(text);
        button.getStyleClass().add("client-profile-small-filter-button");
        return button;
    }
}
