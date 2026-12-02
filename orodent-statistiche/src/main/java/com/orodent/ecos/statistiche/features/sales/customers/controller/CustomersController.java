package com.orodent.ecos.statistiche.features.sales.customers.controller;

import com.orodent.ecos.statistiche.features.sales.analysis.model.CustomerAnalysisItem;
import com.orodent.ecos.statistiche.features.sales.analysis.service.SalesAnalysisService;
import com.orodent.ecos.statistiche.features.sales.customers.export.CustomerExports;
import com.orodent.ecos.statistiche.features.sales.customers.model.CustomerDetailData;
import com.orodent.ecos.statistiche.features.sales.customers.model.CustomerMonthlyValue;
import com.orodent.ecos.statistiche.features.sales.customers.model.CustomerOverviewData;
import com.orodent.ecos.statistiche.features.sales.customers.view.CustomersView;

import javafx.application.Platform;
import javafx.stage.FileChooser;

import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;

public final class CustomersController {
    private final CustomersView view;
    private final SalesAnalysisService service;
    private CompletableFuture<CustomerOverviewData> overviewLoad;
    private CompletableFuture<CustomerDetailData> detailLoad;
    private CompletableFuture<List<CustomerMonthlyValue>> monthlyLoad;
    private CustomerAnalysisItem selectedCustomer;
    private CustomerSelection rememberedSelection;
    private boolean disposed;
    private boolean exporting;
    private CustomerDetailData detailSnapshot;
    private int snapshotComparisonYears;

    public CustomersController(CustomersView view, SalesAnalysisService service) {
        this.view = view;
        this.service = service;
        view.onYearChanged(this::loadOverview);
        view.onCustomerSelected(this::loadDetail);
        view.onComparisonYearsChanged(
                () -> {
                    if (selectedCustomer != null) {
                        if (detailLoad != null) loadDetail(selectedCustomer, false);
                        else loadMonthlyHistory();
                    }
                });
        view.exportListButton().setOnAction(event -> exportList());
        view.exportDetailButton().setOnAction(event -> exportDetail());
    }

    private void loadMonthlyHistory() {
        view.showMonthlyLoading();
        view.detailExportReady(false);
        int comparisonYears = view.comparisonYears();
        CompletableFuture<List<CustomerMonthlyValue>> future =
                service.loadCustomerMonthlyHistory(
                        selectedCustomer.code(), view.yearBox().getValue(), comparisonYears);
        monthlyLoad = future;
        future.whenComplete(
                (data, error) ->
                        Platform.runLater(
                                () -> {
                                    if (monthlyLoad != future) return;
                                    monthlyLoad = null;
                                    if (disposed) return;
                                    if (error == null) {
                                        view.showMonthlyHistory(data);
                                        if (detailSnapshot != null) {
                                            detailSnapshot =
                                                    CustomerExports.withMonthly(
                                                            detailSnapshot, data);
                                            snapshotComparisonYears = comparisonYears;
                                            view.detailExportReady(true);
                                        }
                                    } else view.showMonthlyError(unwrap(error));
                                }));
    }

    public void loadInitialData() {
        loadOverview(null);
    }

    public void loadInitialData(String customerCode, int year) {
        rememberedSelection = new CustomerSelection(customerCode, customerCode);
        loadOverview(year);
    }

    private void loadOverview(Integer year) {
        if (disposed || overviewLoad != null) return;
        detailLoad = null;
        monthlyLoad = null;
        selectedCustomer = null;
        detailSnapshot = null;
        view.showLoading();
        CompletableFuture<CustomerOverviewData> future = service.loadCustomerOverview(year);
        overviewLoad = future;
        future.whenComplete(
                (data, error) ->
                        Platform.runLater(
                                () -> {
                                    if (overviewLoad != future) return;
                                    overviewLoad = null;
                                    if (disposed) return;
                                    if (error == null) {
                                        view.showOverview(data);
                                        restoreSelectedCustomer(data);
                                    } else {
                                        view.showError(unwrap(error));
                                    }
                                }));
    }

    private void restoreSelectedCustomer(CustomerOverviewData overview) {
        if (rememberedSelection == null) return;
        overview.customers().items().stream()
                .filter(customer -> customer.code().equals(rememberedSelection.code()))
                .findFirst()
                .ifPresentOrElse(
                        customer -> {
                            selectedCustomer = customer;
                            rememberedSelection =
                                    new CustomerSelection(customer.code(), customer.name());
                            view.selectCustomerSilently(customer);
                            loadDetail(customer, false);
                        },
                        () -> {
                            selectedCustomer = null;
                            view.clearCustomerSelection();
                            view.showCustomerUnavailable(
                                    rememberedSelection.name(),
                                    rememberedSelection.code(),
                                    overview.customers().selectedYear());
                        });
    }

    private void loadDetail(CustomerAnalysisItem customer) {
        loadDetail(customer, true);
    }

    private void loadDetail(CustomerAnalysisItem customer, boolean rememberSelection) {
        selectedCustomer = customer;
        if (rememberSelection) {
            rememberedSelection = new CustomerSelection(customer.code(), customer.name());
        }
        monthlyLoad = null;
        detailSnapshot = null;
        view.detailExportReady(false);
        view.showDetailLoading(customer);
        int comparisonYears = view.comparisonYears();
        CompletableFuture<CustomerDetailData> future =
                service.loadCustomerDetail(
                        customer.code(), view.yearBox().getValue(), comparisonYears);
        detailLoad = future;
        future.whenComplete(
                (data, error) ->
                        Platform.runLater(
                                () -> {
                                    if (detailLoad != future) return;
                                    detailLoad = null;
                                    if (disposed) return;
                                    if (error == null) {
                                        detailSnapshot = data;
                                        snapshotComparisonYears = comparisonYears;
                                        view.showDetail(data);
                                        view.detailExportReady(true);
                                    } else view.showDetailError(unwrap(error));
                                }));
    }

    private void exportList() {
        if (disposed || exporting || view.exportListButton().isDisabled()) return;
        var snapshot = view.exportListSnapshot();
        Path target =
                choose(
                        "Esporta elenco clienti",
                        "File CSV",
                        "*.csv",
                        "clienti_" + view.yearBox().getValue() + ".csv");
        if (target == null) return;
        export(
                () -> service.exportCustomers(target, snapshot),
                "Elenco clienti · " + snapshot.scope());
    }

    private void exportDetail() {
        if (disposed
                || exporting
                || detailSnapshot == null
                || view.exportDetailButton().isDisabled()) return;
        var snapshot = detailSnapshot;
        int comparisonYears = snapshotComparisonYears;
        String code = snapshot.detail().code();
        Path target =
                choose(
                        "Esporta scheda cliente",
                        "File Excel",
                        "*.xlsx",
                        "cliente_"
                                + CustomerExports.fileCode(code)
                                + "_"
                                + snapshot.projection().year()
                                + ".xlsx");
        if (target == null) return;
        export(
                () -> service.exportCustomer(target, snapshot, comparisonYears),
                "Scheda " + code + " · " + snapshot.projection().year());
    }

    private Path choose(String title, String type, String extension, String fileName) {
        FileChooser chooser = new FileChooser();
        chooser.setTitle(title);
        chooser.setInitialFileName(fileName);
        chooser.getExtensionFilters().add(new FileChooser.ExtensionFilter(type, extension));
        var chosen = chooser.showSaveDialog(view.getScene().getWindow());
        return chosen == null ? null : chosen.toPath();
    }

    private void export(
            java.util.function.Supplier<CompletableFuture<Path>> operation, String description) {
        exporting = true;
        view.exporting(true);
        view.exportMessage("Esportazione in corso… " + description);
        CompletableFuture<Path> future;
        try {
            future = operation.get();
        } catch (RuntimeException error) {
            future = CompletableFuture.failedFuture(error);
        }
        future.whenComplete(
                (path, error) ->
                        Platform.runLater(
                                () -> {
                                    if (disposed) return;
                                    exporting = false;
                                    view.exporting(false);
                                    view.exportMessage(
                                            error == null
                                                    ? description + " · Salvato in " + path
                                                    : "Esportazione non riuscita: "
                                                            + unwrap(error).getMessage());
                                }));
    }

    private Throwable unwrap(Throwable error) {
        return error instanceof CompletionException && error.getCause() != null
                ? error.getCause()
                : error;
    }

    public void dispose() {
        if (disposed) return;
        disposed = true;
        overviewLoad = null;
        detailLoad = null;
        monthlyLoad = null;
        detailSnapshot = null;
        view.exportListButton().setOnAction(null);
        view.exportDetailButton().setOnAction(null);
        view.dispose();
    }

    private record CustomerSelection(String code, String name) {}
}
