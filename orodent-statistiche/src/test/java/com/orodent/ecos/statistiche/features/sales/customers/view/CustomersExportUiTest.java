package com.orodent.ecos.statistiche.features.sales.customers.view;

import static org.junit.jupiter.api.Assertions.*;

import com.orodent.ecos.statistiche.features.sales.customers.export.CustomerExportFixture;

import javafx.application.Platform;
import javafx.scene.Scene;
import javafx.scene.control.*;
import javafx.stage.Stage;

import org.junit.jupiter.api.*;

import java.util.concurrent.*;

@Tag("javafx")
class CustomersExportUiTest {
    @Test
    void exportsOnlyVisibleFilteredRowsAndDisablesExportsDuringLoading() throws Exception {
        var result = new CompletableFuture<Void>();
        Platform.startup(
                () -> {
                    Stage stage = new Stage();
                    try {
                        var view = new CustomersView();
                        stage.setScene(new Scene(view, 1500, 900));
                        stage.show();
                        assertTrue(view.exportListButton().isDisabled());
                        assertTrue(view.exportDetailButton().isDisabled());
                        view.showOverview(CustomerExportFixture.overview());
                        assertFalse(view.exportListButton().isDisabled());
                        assertEquals(2, view.exportListSnapshot().rows().size());
                        ((TextField) view.lookup("#stats-customers-search")).setText("Alfa");
                        assertEquals(1, view.exportListSnapshot().rows().size());
                        assertEquals(
                                "0007", view.exportListSnapshot().rows().getFirst().getFirst());
                        ((TextField) view.lookup("#stats-customers-search")).clear();
                        ((ToggleButton) view.lookup("#stats-customers-follow-up")).fire();
                        assertEquals(1, view.exportListSnapshot().rows().size());
                        assertTrue(
                                view.exportListSnapshot().headers().contains("Ritardo (giorni)"));
                        ((TextField) view.lookup("#stats-customers-search")).setText("nessuno");
                        assertTrue(view.exportListSnapshot().rows().isEmpty());
                        assertTrue(view.exportListButton().isDisabled());
                        view.showDetail(CustomerExportFixture.detail());
                        view.detailExportReady(true);
                        assertFalse(view.exportDetailButton().isDisabled());
                        view.exporting(true);
                        assertTrue(view.exportDetailButton().isDisabled());
                        view.exporting(false);
                        view.showLoading();
                        assertTrue(view.exportListButton().isDisabled());
                        assertTrue(view.exportDetailButton().isDisabled());
                        view.dispose();
                        result.complete(null);
                    } catch (Throwable error) {
                        result.completeExceptionally(error);
                    } finally {
                        stage.close();
                        Platform.exit();
                    }
                });
        result.get(20, TimeUnit.SECONDS);
    }
}
