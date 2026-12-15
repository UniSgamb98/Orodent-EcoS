package com.orodent.ecos.ton.features.traceability.service;

import com.orodent.ecos.core.ConnectionProvider;
import com.orodent.ecos.database.*;
import com.orodent.ecos.ton.features.traceability.model.LotSheet;
import com.orodent.ecos.ton.features.traceability.model.LotSheetMapper;
import com.orodent.ecos.ton.features.traceability.model.TraceabilityCatalogue;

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

    public record Detail(
            DiscTraceability.Lookup facts, List<TraceabilityBrowser.Disc> discs, LotSheet sheet) {
        public Detail {
            discs = List.copyOf(discs);
        }
    }

    public CompletableFuture<TraceabilityCatalogue> catalogue() {
        return read(c -> new TraceabilityCatalogue(TraceabilityBrowser.catalogue(c)));
    }

    public CompletableFuture<Optional<Detail>> detail(TraceabilityBrowser.Scope scope) {
        return read(
                c -> {
                    var facts = DiscTraceability.lookup(c, scope.article(), scope.lot(), null);
                    if (facts.isEmpty()) return Optional.empty();
                    return Optional.of(
                            new Detail(
                                    facts.get(),
                                    TraceabilityBrowser.discs(c, scope.id()),
                                    LotSheetMapper.map(facts.get())));
                });
    }

    public CompletableFuture<Optional<DiscTraceability.Lookup>> disc(
            TraceabilityBrowser.Scope scope, long discId) {
        return read(c -> DiscTraceability.lookupDisc(c, scope.article(), scope.lot(), discId));
    }

    public CompletableFuture<LotConfiguration.Selection> configuration(
            TraceabilityBrowser.Scope scope) {
        return read(c -> LotConfiguration.options(c, scope.id()));
    }

    public CompletableFuture<LotConfiguration.Result> replace(
            LotConfiguration.Selection expected, Long specification, Long program) {
        return CompletableFuture.supplyAsync(
                () ->
                        db.withTransaction(
                                c -> LotConfiguration.apply(c, expected, specification, program)),
                workers);
    }

    private <T> CompletableFuture<T> read(ConnectionProvider.ConnectionWork<T> work) {
        return CompletableFuture.supplyAsync(
                () ->
                        db.withTransaction(
                                c -> {
                                    c.setTransactionIsolation(
                                            Connection.TRANSACTION_REPEATABLE_READ);
                                    TechnicalApprovals.readLock(c);
                                    return work.execute(c);
                                }),
                workers);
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
        if (number != null && !number.isBlank())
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
