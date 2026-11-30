package com.orodent.ecos.ton.features.equipment.service;

import static com.orodent.ecos.ton.features.equipment.model.Equipment.*;

import com.orodent.ecos.core.ConnectionProvider;
import com.orodent.ecos.ton.features.equipment.repository.EquipmentRepository;

import java.sql.SQLException;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.Supplier;

public final class EquipmentService {
    public record MouldDetails(
            Entry identity,
            java.util.List<com.orodent.ecos.database.MouldVersions.Version> versions,
            java.util.List<com.orodent.ecos.database.TechnicalHistory.Entry> history) {}

    private final ConnectionProvider db;
    private final Executor workers;

    public EquipmentService(ConnectionProvider db, Executor workers) {
        this.db = Objects.requireNonNull(db);
        this.workers = Objects.requireNonNull(workers);
    }

    public CompletableFuture<List<Entry>> list(Kind kind, String query, boolean archived) {
        return async(
                () ->
                        db.withConnection(
                                c -> new EquipmentRepository(c).list(kind, query, archived)));
    }

    public CompletableFuture<Entry> load(Kind kind, long id) {
        return async(() -> db.withConnection(c -> new EquipmentRepository(c).load(kind, id)));
    }

    public CompletableFuture<MouldDetails> mouldDetails(long id) {
        return async(
                () ->
                        db.withConnection(
                                c ->
                                        new MouldDetails(
                                                new EquipmentRepository(c).load(Kind.MOULDS, id),
                                                com.orodent.ecos.database.MouldVersions.list(c, id),
                                                new com.orodent.ecos.database.TechnicalHistory(c)
                                                        .list(
                                                                com.orodent.ecos.database
                                                                        .TechnicalEntity.MOULD,
                                                                Long.toString(id)))));
    }

    public CompletableFuture<com.orodent.ecos.database.MouldVersions.Version> newDiameter(
            long mould, java.math.BigDecimal diameter) {
        return async(
                () ->
                        db.withTransaction(
                                c ->
                                        com.orodent.ecos.database.MouldVersions.create(
                                                c, mould, diameter)));
    }

    public CompletableFuture<com.orodent.ecos.database.MouldVersions.Version> saveDiameter(
            com.orodent.ecos.database.MouldVersions.Version expected,
            java.math.BigDecimal diameter) {
        return async(
                () ->
                        db.withTransaction(
                                c ->
                                        com.orodent.ecos.database.MouldVersions.save(
                                                c, expected, diameter)));
    }

    public CompletableFuture<com.orodent.ecos.database.TechnicalApprovals.Report> approveDiameter(
            com.orodent.ecos.database.MouldVersions.Version expected) {
        return async(
                () ->
                        db.withTransaction(
                                c -> com.orodent.ecos.database.MouldVersions.approve(c, expected)));
    }

    public CompletableFuture<com.orodent.ecos.database.TechnicalApprovals.Report>
            saveAndApproveDiameter(
                    com.orodent.ecos.database.MouldVersions.Version expected,
                    java.math.BigDecimal diameter) {
        return async(
                () ->
                        db.withTransaction(
                                c -> {
                                    var saved =
                                            com.orodent.ecos.database.MouldVersions.save(
                                                    c, expected, diameter);
                                    return com.orodent.ecos.database.MouldVersions.approve(
                                            c, saved);
                                }));
    }

    public CompletableFuture<Entry> save(Kind kind, Entry expected, Draft draft) {
        draft.validate(kind);
        return async(
                () ->
                        db.withTransaction(
                                c -> {
                                    if (kind == Kind.MOULDS)
                                        com.orodent.ecos.database.TechnicalApprovals.lock(c);
                                    var repo = new EquipmentRepository(c);
                                    if (expected == null) {
                                        var created = repo.create(kind, draft);
                                        if (kind == Kind.MOULDS)
                                            com.orodent.ecos.database.MouldVersions.create(
                                                    c, created.id(), draft.dimension());
                                        return created;
                                    }
                                    var current = repo.load(kind, expected.id());
                                    if (current.revision() != expected.revision())
                                        throw new Conflict();
                                    if (kind == Kind.MOULDS
                                            && current.dimension().compareTo(draft.dimension())
                                                    != 0)
                                        throw new IllegalArgumentException(
                                                "Modifica il diametro dalla scheda Diametro,"
                                                        + " creando una nuova versione tecnica.");
                                    if (current.draft().equals(draft)) return current;
                                    return repo.save(kind, expected, draft);
                                }));
    }

    private <T> CompletableFuture<T> async(Supplier<T> action) {
        return CompletableFuture.supplyAsync(
                () -> {
                    try {
                        return action.get();
                    } catch (RuntimeException error) {
                        for (Throwable cause = error; cause != null; cause = cause.getCause())
                            if (cause instanceof SQLException sql
                                    && "23505".equals(sql.getSQLState()))
                                throw new IllegalArgumentException(
                                        "Questo codice è già utilizzato. Scegli un codice"
                                                + " diverso.");
                        throw error;
                    }
                },
                workers);
    }
}
