package com.orodent.ecos.ton.features.technical.view;

import com.orodent.ecos.database.TechnicalApprovals.Report;
import com.orodent.ecos.database.TechnicalHistory.Entry;

import javafx.scene.control.*;
import javafx.scene.layout.VBox;
import javafx.stage.Window;

/** A report is shown only after the transaction has committed successfully. */
public final class TechnicalApprovalReport {
    private TechnicalApprovalReport() {}

    public static void show(Window owner, Report report) {
        if (report.revisions().isEmpty()) return;
        var dialog = new Dialog<Void>();
        if (owner != null) dialog.initOwner(owner);
        dialog.setTitle("Approvazione completata");
        dialog.getDialogPane().setId("ton-approval-report");
        dialog.setHeaderText(report.source().description() + " · " + number(report.source()));
        var count = new Label("Create e attivate " + report.revisions().size() + " revisioni.");
        var table = new TableView<Entry>();
        table.setId("ton-approval-revisions");
        table.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY_ALL_COLUMNS);
        TechnicalUi.column(table, "Elemento", 260, Entry::description);
        TechnicalUi.column(
                table,
                "Prima",
                110,
                e ->
                        (e.version() == null ? "" : "v" + e.version() + " · ")
                                + "r"
                                + (e.revision() - 1));
        TechnicalUi.column(table, "Dopo", 110, TechnicalApprovalReport::number);
        TechnicalUi.column(table, "Origine", 300, Entry::origin);
        table.getItems().setAll(report.revisions());
        table.setPrefHeight(Math.min(420, 90 + report.revisions().size() * 30));
        dialog.getDialogPane().setContent(new VBox(12, count, table));
        dialog.getDialogPane().setPrefWidth(850);
        dialog.getDialogPane().getButtonTypes().add(ButtonType.CLOSE);
        dialog.setResizable(true);
        dialog.showAndWait();
    }

    private static String number(Entry entry) {
        return (entry.version() == null ? "" : "v" + entry.version())
                + (entry.version() != null && entry.revision() != null ? " · " : "")
                + (entry.revision() == null ? "" : "r" + entry.revision());
    }
}
