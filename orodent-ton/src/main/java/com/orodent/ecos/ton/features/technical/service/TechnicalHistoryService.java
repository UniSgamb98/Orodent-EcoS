package com.orodent.ecos.ton.features.technical.service;

import com.orodent.ecos.core.ConnectionProvider;
import com.orodent.ecos.database.*;

import java.util.*;
import java.util.concurrent.*;

/** Shared worker-backed queries; histories never depend on a controller's unsaved fields. */
public final class TechnicalHistoryService {
    private final ConnectionProvider db;
    private final Executor workers;

    public TechnicalHistoryService(ConnectionProvider db, Executor workers) {
        this.db = Objects.requireNonNull(db);
        this.workers = Objects.requireNonNull(workers);
    }

    public CompletableFuture<List<TechnicalHistory.Entry>> list(
            TechnicalEntity type, String family) {
        return CompletableFuture.supplyAsync(
                () -> db.withConnection(c -> new TechnicalHistory(c).list(type, family)), workers);
    }

    public CompletableFuture<List<TechnicalHistory.Entry>> forSnapshot(
            TechnicalEntity type, long id) {
        return CompletableFuture.supplyAsync(
                () ->
                        db.withConnection(
                                c -> {
                                    var history = new TechnicalHistory(c);
                                    var row = history.row(type, id);
                                    return history.list(
                                            type,
                                            row.get(type.familyColumn.toUpperCase(Locale.ROOT))
                                                    .getAsString());
                                }),
                workers);
    }

    public CompletableFuture<TechnicalApprovals.Report> report(
            TechnicalEntity type, long sourceId) {
        return CompletableFuture.supplyAsync(
                () -> db.withConnection(c -> new TechnicalApprovals(c).report(type, sourceId)),
                workers);
    }
}
