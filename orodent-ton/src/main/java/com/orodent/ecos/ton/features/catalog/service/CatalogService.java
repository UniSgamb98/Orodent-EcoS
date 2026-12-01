package com.orodent.ecos.ton.features.catalog.service;

import static com.orodent.ecos.ton.features.catalog.model.CatalogModels.*;

import com.orodent.ecos.core.ConnectionProvider;
import com.orodent.ecos.ton.features.catalog.model.CatalogKind;
import com.orodent.ecos.ton.features.catalog.model.CatalogModels.*;
import com.orodent.ecos.ton.features.catalog.repository.*;

import java.sql.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.Supplier;

/** One transaction per catalogue command. Workers and connections are borrowed from EcoS. */
public final class CatalogService {
    public static final int PAGE_SIZE = 50;
    private final ConnectionProvider connections;
    private final Executor workers;

    public CatalogService(ConnectionProvider connections, Executor workers) {
        this.connections = Objects.requireNonNull(connections);
        this.workers = Objects.requireNonNull(workers);
    }

    public CompletableFuture<Page> page(CatalogKind kind, Filter filter, int offset) {
        return read(
                () ->
                        connections.withConnection(
                                c ->
                                        new CatalogRepository(c)
                                                .page(
                                                        kind,
                                                        filter,
                                                        Math.max(0, offset),
                                                        PAGE_SIZE)));
    }

    /** Complete related catalogue for views without page controls. */
    public CompletableFuture<Page> catalogue(CatalogKind kind, Filter filter) {
        return read(
                () ->
                        connections.withConnection(
                                c ->
                                        new CatalogRepository(c)
                                                .page(kind, filter, 0, Integer.MAX_VALUE)));
    }

    public CompletableFuture<Detail> load(CatalogKind kind, long id) {
        return read(
                () ->
                        connections.withTransaction(
                                c -> {
                                    c.setTransactionIsolation(
                                            Connection.TRANSACTION_REPEATABLE_READ);
                                    com.orodent.ecos.database.TechnicalApprovals.readLock(c);
                                    return detail(c, new CatalogRepository(c).load(kind, id));
                                }));
    }

    public CompletableFuture<List<com.orodent.ecos.database.TechnicalHistory.Entry>>
            technicalHistory(CatalogKind kind, long id) {
        if (kind == CatalogKind.LINES) throw invalid("La linea dispone dello storico anagrafico.");
        return read(
                () ->
                        connections.withConnection(
                                c ->
                                        new com.orodent.ecos.database.TechnicalHistory(c)
                                                .list(
                                                        kind == CatalogKind.PRODUCTS
                                                                ? com.orodent.ecos.database
                                                                        .TechnicalEntity.PRODUCT
                                                                : com.orodent.ecos.database
                                                                        .TechnicalEntity.ARTICLE,
                                                        Long.toString(id))));
    }

    public CompletableFuture<HistoryPage> allHistory(CatalogKind kind, long id) {
        return read(
                () ->
                        connections.withConnection(
                                c ->
                                        new CatalogHistoryRepository(c)
                                                .page(kind, id, 0, Integer.MAX_VALUE)));
    }

    public CompletableFuture<HistoryPage> history(CatalogKind kind, long id, int offset) {
        return read(
                () ->
                        connections.withConnection(
                                c ->
                                        new CatalogHistoryRepository(c)
                                                .page(kind, id, Math.max(0, offset), PAGE_SIZE)));
    }

    public CompletableFuture<List<Choice>> choices(CatalogKind kind, String query, Long selected) {
        return read(
                () ->
                        connections.withConnection(
                                c -> new CatalogRepository(c).choices(kind, query, selected)));
    }

    public CompletableFuture<Detail> create(Draft draft) {
        requireComplete(draft);
        return command(
                () ->
                        connections.withTransaction(
                                c -> {
                                    com.orodent.ecos.database.TechnicalApprovals.lock(c);
                                    var repo = new CatalogRepository(c);
                                    lockParents(repo, null, draft);
                                    validateParents(repo, null, draft);
                                    Draft resolved = resolveProduct(repo, null, draft);
                                    verifyCode(repo, resolved.kind(), 0, resolved.code());
                                    long id = repo.insert(resolved);
                                    Entry result = repo.load(draft.kind(), id);
                                    new CatalogHistoryRepository(c).record(result, "CREAZIONE");
                                    return detail(c, result);
                                }));
    }

    public CompletableFuture<Detail> save(Entry expected, Draft draft) {
        return save(expected, draft, false);
    }

    public CompletableFuture<Detail> save(Entry expected, Draft draft, boolean approve) {
        if (expected.kind() != draft.kind()) throw invalid("Tipo di anagrafica non coerente.");
        requireComplete(draft);
        return command(
                () ->
                        connections.withTransaction(
                                c -> {
                                    com.orodent.ecos.database.TechnicalApprovals.lock(c);
                                    var repo = new CatalogRepository(c);
                                    lockParents(repo, expected, draft);
                                    repo.lock(expected.kind(), expected.id());
                                    Entry current = repo.load(expected.kind(), expected.id());
                                    verifyExpected(current, expected);
                                    if (expected instanceof Product p)
                                        ProductVersionSupport.verify(c, p);
                                    new CatalogHistoryRepository(c).verifyCurrent(current);
                                    validateParents(repo, current, draft);
                                    Draft resolved =
                                            resolveProduct(
                                                    repo,
                                                    expected instanceof Product
                                                            ? expected
                                                            : current,
                                                    draft);
                                    validateStructure(current, resolved);
                                    verifyCode(
                                            repo, resolved.kind(), expected.id(), resolved.code());
                                    if (current instanceof Product product
                                            && resolved instanceof ProductDraft changes) {
                                        if (draft(expected).equals(resolved)
                                                && (!approve
                                                        || expected instanceof Product p
                                                                && p.version() != null
                                                                && !p.version().draft()))
                                            return detail(c, current);
                                        var v = ProductVersionSupport.stage(c, product, changes);
                                        com.orodent.ecos.database.TechnicalApprovals.Report report =
                                                null;
                                        if (approve) {
                                            var spec = new SpecificationRepository(c).load(v.id());
                                            report =
                                                    ProductVersionSupport.approve(
                                                            c,
                                                            product,
                                                            spec,
                                                            ProductVersionSupport.specification(
                                                                    spec));
                                        } else if (!com.orodent.ecos.database.ProductVersions
                                                .hasPublished(c, product.id())) {
                                            // No effective technical version exists yet. Bootstrap
                                            // the identity
                                            // so compositions and articles can be prepared for this
                                            // same draft.
                                            ProductVersionSupport.applyMetadata(c, product, v.id());
                                        }
                                        var result =
                                                detail(
                                                        c,
                                                        repo.load(
                                                                CatalogKind.PRODUCTS,
                                                                product.id()));
                                        return new Detail(
                                                result.entry(),
                                                result.deletable(),
                                                result.previousLines(),
                                                report);
                                    }
                                    if (draft(current).equals(resolved)) return detail(c, current);
                                    repo.update(current, resolved);
                                    Entry result = repo.load(current.kind(), current.id());
                                    new CatalogHistoryRepository(c).record(result, "MODIFICA");
                                    return detail(c, result);
                                }));
    }

    public CompletableFuture<Detail> setActive(Entry expected, boolean active) {
        if (expected instanceof Product p && !p.complete())
            return changeIncompleteProductState(p, active);
        if (expected instanceof Product p)
            return save(
                    expected,
                    new ProductDraft(
                            p.code(),
                            p.name(),
                            p.line() == null ? null : p.line().id(),
                            p.color(),
                            p.meta().notes(),
                            active));
        return command(
                () ->
                        connections.withTransaction(
                                c -> {
                                    com.orodent.ecos.database.TechnicalApprovals.lock(c);
                                    var repo = new CatalogRepository(c);
                                    Draft draft = draft(expected);
                                    lockParents(repo, expected, draft);
                                    repo.lock(expected.kind(), expected.id());
                                    Entry current = repo.load(expected.kind(), expected.id());
                                    verifyExpected(current, expected);
                                    var history = new CatalogHistoryRepository(c);
                                    history.verifyCurrent(current);
                                    if (current.active() == active) return detail(c, current);
                                    repo.active(current, active);
                                    Entry result = repo.load(current.kind(), current.id());
                                    history.record(
                                            result, active ? "RIATTIVAZIONE" : "ARCHIVIAZIONE");
                                    return detail(c, result);
                                }));
    }

    /** Legacy identities can be archived without inventing their missing line or colour. */
    private CompletableFuture<Detail> changeIncompleteProductState(
            Product expected, boolean active) {
        return command(
                () ->
                        connections.withTransaction(
                                c -> {
                                    com.orodent.ecos.database.TechnicalApprovals.lock(c);
                                    var repo = new CatalogRepository(c);
                                    lockParents(repo, expected, draft(expected));
                                    repo.lock(CatalogKind.PRODUCTS, expected.id());
                                    Product current =
                                            (Product)
                                                    repo.load(CatalogKind.PRODUCTS, expected.id());
                                    verifyExpected(current, expected);
                                    ProductVersionSupport.verify(c, expected);
                                    var history = new CatalogHistoryRepository(c);
                                    history.verifyCurrent(current);
                                    ProductVersionSupport.stage(
                                            c,
                                            current,
                                            new ProductDraft(
                                                    expected.code(),
                                                    expected.name(),
                                                    expected.line() == null
                                                            ? null
                                                            : expected.line().id(),
                                                    expected.color(),
                                                    expected.meta().notes(),
                                                    active));
                                    if (!com.orodent.ecos.database.ProductVersions.hasPublished(
                                                    c, current.id())
                                            && current.active() != active) {
                                        repo.active(current, active);
                                        current =
                                                (Product)
                                                        repo.load(
                                                                CatalogKind.PRODUCTS, current.id());
                                        history.record(
                                                current,
                                                active ? "RIATTIVAZIONE" : "ARCHIVIAZIONE");
                                    }
                                    return detail(c, current);
                                }));
    }

    public CompletableFuture<Void> delete(Entry expected) {
        return command(
                () ->
                        connections.withTransaction(
                                c -> {
                                    com.orodent.ecos.database.TechnicalApprovals.lock(c);
                                    var repo = new CatalogRepository(c);
                                    lockParents(repo, expected, draft(expected));
                                    repo.lock(expected.kind(), expected.id());
                                    Entry current = repo.load(expected.kind(), expected.id());
                                    verifyExpected(current, expected);
                                    new CatalogHistoryRepository(c).verifyCurrent(current);
                                    if (!deletable(c, current))
                                        throw invalid(
                                                "L'anagrafica è utilizzata o ha uno storico da"
                                                        + " conservare. Puoi archiviarla.");
                                    repo.delete(current);
                                    return null;
                                }));
    }

    static Detail detail(Connection c, Entry entry) throws SQLException {
        var previous =
                entry instanceof Product p && !p.complete()
                        ? new CatalogRepository(c).previousLines(p.id())
                        : List.<Choice>of();
        boolean deletable = deletable(c, entry);
        if (entry instanceof Product p) entry = ProductVersionSupport.editing(c, p);
        return new Detail(entry, deletable, previous);
    }

    static boolean deletable(Connection c, Entry entry) throws SQLException {
        return !entry.used()
                && entry.revision() == 1
                && new CatalogRepository(c)
                                .count(
                                        "SELECT COUNT(*) FROM "
                                                + entry.kind().historyTable()
                                                + " WHERE "
                                                + entry.kind().key()
                                                + "=?",
                                        List.of(entry.id()))
                        == 1;
    }

    static void verifyExpected(Entry current, Entry expected) {
        if (current.revision() != expected.revision()) throw new Conflict();
    }

    /** Global order: sorted lines, sorted products, then the article itself. */
    static void lockParents(CatalogRepository repo, Entry expected, Draft draft)
            throws SQLException {
        var lineIds = new TreeSet<Long>();
        var productIds = new TreeSet<Long>();
        var observedLines = new HashMap<Long, Long>();
        if (expected instanceof Product p && p.line() != null) lineIds.add(p.line().id());
        if (draft instanceof ProductDraft p && p.lineId() != null) lineIds.add(p.lineId());
        if (expected instanceof Article a) productIds.add(a.product().id());
        if (draft instanceof ArticleDraft a) productIds.add(a.productId());
        for (long id : productIds) {
            Long line = repo.productLine(id);
            observedLines.put(id, line);
            if (line != null) lineIds.add(line);
        }
        for (long id : lineIds) repo.lock(CatalogKind.LINES, id);
        for (long id : productIds) repo.lock(CatalogKind.PRODUCTS, id);
        for (long id : productIds) {
            if (!Objects.equals(observedLines.get(id), repo.productLine(id))) throw new Conflict();
        }
    }

    private static Draft resolveProduct(CatalogRepository repo, Entry current, Draft submitted)
            throws SQLException {
        if (!(submitted instanceof ProductDraft requested) || !requested.code().isEmpty())
            return submitted;
        // Unchanged selections preserve existing product identifiers and descriptions.
        // A new selection is resolved from authoritative, locked DB data, never UI previews.
        if (current instanceof Product existing
                && existing.line() != null
                && Objects.equals(existing.line().id(), requested.lineId())
                && Objects.equals(existing.color(), requested.color()))
            return new ProductDraft(
                    existing.code(),
                    existing.name(),
                    requested.lineId(),
                    requested.color(),
                    requested.notes(),
                    requested.active());
        Line line = (Line) repo.load(CatalogKind.LINES, requested.lineId());
        return new ProductDraft(
                productCode(line.code(), requested.color()),
                productDescription(line.name(), requested.color()),
                requested.lineId(),
                requested.color(),
                requested.notes(),
                requested.active());
    }

    private static void requireComplete(Draft draft) {
        Objects.requireNonNull(draft);
        if (draft instanceof ProductDraft p) p.requireComplete();
    }

    private static void validateParents(CatalogRepository repo, Entry current, Draft draft)
            throws SQLException {
        if (draft instanceof ProductDraft p) {
            Line line = (Line) repo.load(CatalogKind.LINES, p.lineId());
            boolean same =
                    current instanceof Product before
                            && before.line() != null
                            && before.line().id() == line.id();
            if (!line.available() && !same)
                throw invalid("La linea è archiviata. Riattivala prima di aggiungere un prodotto.");
        }
        if (draft instanceof ArticleDraft a) {
            Product product = (Product) repo.load(CatalogKind.PRODUCTS, a.productId());
            boolean same =
                    current instanceof Article before && before.product().id() == product.id();
            if (!product.available() && !same)
                throw invalid(
                        "Il prodotto o la sua linea sono archiviati, oppure il prodotto è da"
                                + " completare.");
        }
    }

    private static void validateStructure(Entry current, Draft draft) {
        if (current instanceof Article a
                && draft instanceof ArticleDraft d
                && a.product().id() != d.productId())
            throw invalid(
                    "Il prodotto di appartenenza di un articolo salvato non può essere cambiato."
                            + " Crea un nuovo articolo nel prodotto corretto.");
        if (current instanceof Product p
                && draft instanceof ProductDraft d
                && p.line() != null
                && !Objects.equals(p.line().id(), d.lineId()))
            throw invalid("La linea di un prodotto salvato non può essere cambiata.");
        if (!current.used()) return;
        if (current instanceof Line l
                && draft instanceof LineDraft d
                && (!l.technology().isBlank() && !l.technology().equals(d.technology())
                        || !l.material().isBlank() && !l.material().equals(d.material())))
            throw invalid(
                    "La linea è già utilizzata. Per cambiare tecnologia o materia prima crea una"
                            + " nuova linea.");
        if (current instanceof Article a
                && draft instanceof ArticleDraft d
                && (a.diameter().compareTo(d.diameter()) != 0
                        || a.height().compareTo(d.height()) != 0))
            throw invalid(
                    "L'articolo è già utilizzato. Per cambiare formato crea un nuovo"
                            + " articolo.");
    }

    static void verifyCode(CatalogRepository repo, CatalogKind kind, long id, String code)
            throws SQLException {
        if (repo.count(
                        "SELECT COUNT(*) FROM "
                                + kind.historyTable()
                                + " WHERE codice=? AND "
                                + kind.key()
                                + "<>?",
                        List.of(code, id))
                > 0)
            throw invalid(
                    "Questo codice è già stato utilizzato da un'altra anagrafica. Scegli un codice"
                            + " diverso per conservare i riferimenti storici.");
    }

    private <T> CompletableFuture<T> read(Supplier<T> query) {
        return CompletableFuture.supplyAsync(query, workers);
    }

    private <T> CompletableFuture<T> command(Supplier<T> command) {
        return CompletableFuture.supplyAsync(
                () -> {
                    try {
                        return command.get();
                    } catch (RuntimeException failure) {
                        for (Throwable cause = failure; cause != null; cause = cause.getCause()) {
                            if (cause instanceof SQLException sql) {
                                if ("23505".equals(sql.getSQLState()))
                                    throw new IllegalArgumentException(
                                            "Esiste già un codice o una combinazione con questi"
                                                    + " dati. Nessuna modifica è stata salvata.",
                                            failure);
                                if ("23503".equals(sql.getSQLState()))
                                    throw new IllegalArgumentException(
                                            "Esistono collegamenti da conservare. Nessuna modifica"
                                                    + " è stata salvata; ricarica la scheda.",
                                            failure);
                            }
                        }
                        throw failure;
                    }
                },
                workers);
    }
}
