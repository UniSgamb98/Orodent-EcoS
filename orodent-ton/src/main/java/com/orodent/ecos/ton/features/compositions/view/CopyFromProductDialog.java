package com.orodent.ecos.ton.features.compositions.view;

import com.orodent.ecos.ton.features.compositions.model.Compositions.CopySource;
import com.orodent.ecos.ton.features.compositions.service.CompositionService;
import com.orodent.ecos.ton.features.technical.view.TechnicalUi;

import javafx.application.Platform;
import javafx.scene.control.*;
import javafx.scene.layout.VBox;
import javafx.stage.Window;

import java.util.*;

/** Read-only source selection; the containing editor owns draft changes and saving. */
public final class CopyFromProductDialog {
    private CopyFromProductDialog() {}

    private record Line(long id, String code, String name) {
        @Override
        public String toString() {
            return code + " · " + name;
        }
    }

    public static Optional<CopySource> show(
            Window owner,
            CompositionService service,
            long target,
            Long preferredLine,
            boolean frozen) {
        var dialog = new Dialog<CopySource>();
        if (owner != null) dialog.initOwner(owner);
        dialog.setTitle("Copia da prodotto");
        dialog.setHeaderText("Scegli il prodotto di origine");
        dialog.getDialogPane().setId("ton-composition-copy-product-dialog");
        var copy = new ButtonType("Copia nella bozza", ButtonBar.ButtonData.OK_DONE);
        dialog.getDialogPane().getButtonTypes().setAll(copy, ButtonType.CANCEL);
        var copyButton = (Button) dialog.getDialogPane().lookupButton(copy);
        copyButton.setDisable(true);
        var lines = new ComboBox<Line>();
        lines.setId("ton-composition-copy-line");
        lines.setMaxWidth(Double.MAX_VALUE);
        var products = new ComboBox<CopySource>();
        products.setId("ton-composition-copy-source");
        products.setMaxWidth(Double.MAX_VALUE);
        products.setVisibleRowCount(12);
        products.setPromptText("Scegli prodotto e configurazione predefinita");
        var status = new Label("Caricamento dei prodotti disponibili…");
        status.setWrapText(true);
        var notice =
                new Label(
                        "Viene usata la composizione della versione/revisione predefinita del"
                            + " prodotto scelto. Ricetta, strati e note sostituiscono quelli"
                            + " correnti; il prodotto di destinazione rimane lo stesso."
                                + (frozen ? " Verrà creata una nuova bozza." : "")
                                + " Potrai controllare le modifiche prima di salvarle.");
        notice.setWrapText(true);
        dialog.getDialogPane()
                .setContent(
                        new VBox(
                                12,
                                notice,
                                TechnicalUi.field("Linea", lines),
                                TechnicalUi.field("Prodotto di origine", products),
                                status));
        dialog.getDialogPane().setPrefWidth(780);
        dialog.setResizable(true);
        List<CopySource> sources = new ArrayList<>();
        boolean[] closed = {false};
        lines.setOnAction(
                e -> {
                    products.getItems().clear();
                    if (lines.getValue() != null)
                        products.getItems()
                                .setAll(
                                        sources.stream()
                                                .filter(s -> s.lineId() == lines.getValue().id())
                                                .toList());
                });
        products.valueProperty()
                .addListener(
                        (o, a, b) -> {
                            copyButton.setDisable(b == null);
                            status.setText(b == null ? "Seleziona un prodotto." : b.toString());
                        });
        var load = service.copySources(target);
        load.whenComplete(
                (values, error) ->
                        Platform.runLater(
                                () -> {
                                    if (closed[0]) return;
                                    if (error != null) {
                                        Throwable cause = error;
                                        while (cause.getCause() != null) cause = cause.getCause();
                                        status.setText(cause.getMessage());
                                        return;
                                    }
                                    sources.addAll(values);
                                    var unique = new LinkedHashMap<Long, Line>();
                                    for (var s : values)
                                        unique.putIfAbsent(
                                                s.lineId(),
                                                new Line(s.lineId(), s.lineCode(), s.lineName()));
                                    lines.getItems().setAll(unique.values());
                                    if (values.isEmpty()) {
                                        status.setText(
                                                "Nessun altro prodotto ha una composizione"
                                                    + " approvata nella specifica predefinita.");
                                        return;
                                    }
                                    lines.setValue(
                                            lines.getItems().stream()
                                                    .filter(
                                                            l ->
                                                                    Objects.equals(
                                                                            l.id(), preferredLine))
                                                    .findFirst()
                                                    .orElse(lines.getItems().getFirst()));
                                    status.setText("Seleziona un prodotto.");
                                }));
        dialog.setResultConverter(button -> button == copy ? products.getValue() : null);
        dialog.setOnHidden(
                e -> {
                    closed[0] = true;
                    load.cancel(false);
                });
        return dialog.showAndWait();
    }
}
