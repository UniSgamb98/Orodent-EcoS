package com.orodent.ecos.misurazioni.markings;

import com.orodent.ecos.core.ConnectionProvider;
import com.orodent.ecos.database.TechnicalApprovals;
import com.orodent.ecos.misurazioni.claricom.ClaricomDisc;
import com.orodent.ecos.misurazioni.jobs.model.MeasurementJobs.Key;
import com.orodent.ecos.misurazioni.jobs.repository.MeasurementJobsRepository;

import java.time.*;
import java.util.*;
import java.util.concurrent.*;

public final class MarkingSheetService {
    private final ConnectionProvider db;
    private final Executor workers;
    private final Clock clock;

    public MarkingSheetService(ConnectionProvider db, Executor workers) {
        this(db, workers, Clock.systemDefaultZone());
    }

    public MarkingSheetService(ConnectionProvider db, Executor workers, Clock clock) {
        this.db = db;
        this.workers = workers;
        this.clock = clock;
    }

    public CompletableFuture<MarkingSheet> load(Key key) {
        return CompletableFuture.supplyAsync(
                () ->
                        db.withTransaction(
                                c -> {
                                    TechnicalApprovals.lock(c);
                                    var job =
                                            new MeasurementJobsRepository(c)
                                                    .load(key, LocalDate.now(clock))
                                                    .job();
                                    var lines = new ArrayList<MarkingSheet.Line>();
                                    for (var reading : job.readings()) {
                                        String marking = ClaricomDisc.savedMarking(c, reading);
                                        if (marking == null || marking.isBlank()) continue;
                                        String code = ClaricomDisc.identifier(job, reading);
                                        lines.add(
                                                new MarkingSheet.Line(
                                                        reading.discId(),
                                                        reading.discNumber(),
                                                        code,
                                                        marking,
                                                        Code128Barcode.encode(code)));
                                    }
                                    lines.sort(
                                            Comparator.comparingInt(MarkingSheet.Line::discNumber));
                                    return new MarkingSheet(job, lines);
                                }),
                workers);
    }
}
