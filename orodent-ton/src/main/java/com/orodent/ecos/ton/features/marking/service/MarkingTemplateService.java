package com.orodent.ecos.ton.features.marking.service;

import static com.orodent.ecos.ton.features.marking.model.MarkingTemplates.*;

import com.orodent.ecos.core.ConnectionProvider;
import com.orodent.ecos.database.CubatureRuleVersions.Version;
import com.orodent.ecos.database.TechnicalApprovals;
import com.orodent.ecos.database.TechnicalEntity;
import com.orodent.ecos.database.TechnicalHistory;
import com.orodent.ecos.ton.features.marking.repository.MarkingTemplateRepository;

import java.util.List;
import java.util.concurrent.*;

public final class MarkingTemplateService {
    private final ConnectionProvider db;
    private final Executor workers;

    public MarkingTemplateService(ConnectionProvider db, Executor workers) {
        this.db = db;
        this.workers = workers;
    }

    public CompletableFuture<List<Entry>> list(String query, boolean archived) {
        return CompletableFuture.supplyAsync(
                () ->
                        db.withConnection(
                                c -> new MarkingTemplateRepository(c).list(query, archived)),
                workers);
    }

    public CompletableFuture<List<Usage>> usages(long snapshotId) {
        return CompletableFuture.supplyAsync(
                () -> db.withConnection(c -> new MarkingTemplateRepository(c).usages(snapshotId)),
                workers);
    }

    public CompletableFuture<List<Version>> rules() {
        return CompletableFuture.supplyAsync(
                () -> db.withConnection(c -> new MarkingTemplateRepository(c).rules()), workers);
    }

    public CompletableFuture<Detail> load(long id, Long version) {
        return CompletableFuture.supplyAsync(
                () -> db.withConnection(c -> new MarkingTemplateRepository(c).load(id, version)),
                workers);
    }

    public CompletableFuture<Detail> save(
            Entry expected, Snapshot selected, Draft draft, boolean approve) {
        return CompletableFuture.supplyAsync(
                () ->
                        db.withTransaction(
                                c -> {
                                    TechnicalApprovals.lock(c);
                                    var detail =
                                            new MarkingTemplateRepository(c)
                                                    .save(expected, selected, draft, approve);
                                    if (expected != null
                                            && selected != null
                                            && !selected.editable()) return detail;
                                    var report =
                                            approve
                                                    ? new TechnicalApprovals(c)
                                                            .approve(
                                                                    TechnicalEntity.MARKING,
                                                                    detail.selected().id())
                                                    : null;
                                    if (!approve)
                                        new TechnicalHistory(c)
                                                .captureDraft(
                                                        TechnicalEntity.MARKING,
                                                        detail.selected().id());
                                    return new Detail(
                                            detail.entry(),
                                            detail.selected(),
                                            detail.versions(),
                                            detail.rules(),
                                            report);
                                }),
                workers);
    }

    public CompletableFuture<Detail> copy(Entry expected, Snapshot source) {
        return CompletableFuture.supplyAsync(
                () ->
                        db.withTransaction(
                                c -> {
                                    TechnicalApprovals.lock(c);
                                    var detail =
                                            new MarkingTemplateRepository(c).copy(expected, source);
                                    new TechnicalHistory(c)
                                            .captureDraft(
                                                    TechnicalEntity.MARKING,
                                                    detail.selected().id());
                                    return detail;
                                }),
                workers);
    }

    public CompletableFuture<List<TechnicalHistory.Entry>> history(long family) {
        return CompletableFuture.supplyAsync(
                () ->
                        db.withConnection(
                                c ->
                                        new TechnicalHistory(c)
                                                .list(
                                                        TechnicalEntity.MARKING,
                                                        Long.toString(family))),
                workers);
    }
}
