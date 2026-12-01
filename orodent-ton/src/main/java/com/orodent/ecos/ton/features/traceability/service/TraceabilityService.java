package com.orodent.ecos.ton.features.traceability.service;

import com.orodent.ecos.core.ConnectionProvider;
import com.orodent.ecos.database.*;

import java.sql.Connection;
import java.util.*;
import java.util.concurrent.*;

public final class TraceabilityService {
    private final ConnectionProvider db;
    private final Executor workers;

    public TraceabilityService(ConnectionProvider db, Executor workers) {
        this.db = db;
        this.workers = workers;
    }

    public CompletableFuture<Optional<DiscTraceability.Lookup>> find(
            String article, String lot, String number) {
        String code = Objects.requireNonNullElse(article, "").strip(),
                batch = Objects.requireNonNullElse(lot, "").strip();
        if (code.isEmpty() || batch.isEmpty())
            throw new IllegalArgumentException("Inserisci codice articolo e lotto.");
        if (code.length() > 80 || batch.length() > 80)
            throw new IllegalArgumentException("Codice articolo e lotto: massimo 80 caratteri.");
        Integer disc = null;
        if (!number.isBlank())
            try {
                disc = Integer.valueOf(number.strip());
                if (disc <= 0) throw new NumberFormatException();
            } catch (NumberFormatException e) {
                throw new IllegalArgumentException(
                        "Il numero disco deve essere un intero positivo.");
            }
        Integer selected = disc;
        return CompletableFuture.supplyAsync(
                () ->
                        db.withTransaction(
                                c -> {
                                    c.setTransactionIsolation(
                                            Connection.TRANSACTION_REPEATABLE_READ);
                                    TechnicalApprovals.readLock(c);
                                    return DiscTraceability.lookup(c, code, batch, selected);
                                }),
                workers);
    }
}
