package com.orodent.ecos.misurazioni.jobs.service;

import static com.orodent.ecos.misurazioni.jobs.model.MeasurementJobs.*;

import com.orodent.ecos.core.ConnectionProvider;
import com.orodent.ecos.core.DiagnosticLog;
import com.orodent.ecos.misurazioni.jobs.repository.MeasurementJobsRepository;
import com.orodent.ecos.misurazioni.model.MeasurementBatch.Measurement;

import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.Supplier;

public final class MeasurementJobsService {
    private final ConnectionProvider db;
    private final Executor workers;
    private final Clock clock;
    private final com.orodent.ecos.database.DiscMeasurements.Mapping mapping;

    private final com.orodent.ecos.misurazioni.claricom.ClaricomService claricom;

    public MeasurementJobsService(ConnectionProvider db, Executor workers) {
        this(db, workers, Clock.systemDefaultZone());
    }

    public MeasurementJobsService(ConnectionProvider db, Executor workers, Clock clock) {
        this(db, workers, clock, com.orodent.ecos.database.DiscMeasurements.Mapping.standard());
    }

    public MeasurementJobsService(
            ConnectionProvider db,
            Executor workers,
            Clock clock,
            com.orodent.ecos.database.DiscMeasurements.Mapping mapping) {
        this(db, workers, clock, mapping, null);
    }

    public MeasurementJobsService(
            ConnectionProvider db,
            Executor workers,
            Clock clock,
            com.orodent.ecos.database.DiscMeasurements.Mapping mapping,
            com.orodent.ecos.misurazioni.claricom.ClaricomService claricom) {
        this.claricom = claricom;
        this.mapping = mapping;
        this.db = db;
        this.workers = workers;
        this.clock = clock;
    }

    public CompletableFuture<List<Job>> list() {
        return async(
                "Misurazioni elenco lavori",
                null,
                () ->
                        db.withConnection(
                                c -> new MeasurementJobsRepository(c).list(LocalDate.now(clock))));
    }

    public CompletableFuture<Detail> load(Key key) {
        return async(
                "Misurazioni carica lavoro",
                String.valueOf(key),
                () ->
                        db.withConnection(
                                c ->
                                        new MeasurementJobsRepository(c)
                                                .load(key, LocalDate.now(clock))));
    }

    public CompletableFuture<Detail> save(
            Detail baseline, List<Measurement> values, Operator operator) {
        var snapshot = List.copyOf(values);
        return async(
                "Misurazioni salva lavoro",
                baseline == null || baseline.job() == null
                        ? null
                        : String.valueOf(baseline.job().key()),
                () ->
                        db.withTransaction(
                                c -> {
                                    com.orodent.ecos.database.TechnicalApprovals.lock(c);
                                    var detail =
                                            new MeasurementJobsRepository(c, mapping)
                                                    .save(
                                                            baseline,
                                                            snapshot,
                                                            operator,
                                                            LocalDate.now(clock));
                                    if (claricom != null) claricom.stage(c, detail, operator);
                                    return detail;
                                }));
    }

    private <T> CompletableFuture<T> async(String name, String reference, Supplier<T> work) {
        var operation = CompletableFuture.supplyAsync(work, workers);
        operation.whenComplete((value, error) -> DiagnosticLog.failure(name, reference, error));
        return operation;
    }
}
