package com.orodent.ecos.ton.features.catalog.service;

import static com.orodent.ecos.ton.features.catalog.model.CatalogModels.*;

import com.orodent.ecos.database.*;
import com.orodent.ecos.ton.features.catalog.model.CatalogKind;
import com.orodent.ecos.ton.features.catalog.repository.*;

import java.sql.*;
import java.util.Objects;

/** Shared path for metadata and production-specification edits of one product aggregate. */
final class ProductVersionSupport {
    private ProductVersionSupport() {}

    static Product editing(Connection c, Product effective) throws SQLException {
        var v = ProductVersions.editing(c, effective.id());
        var m = v != null && v.draft() ? v.metadata() : null;
        var meta = effective.meta();
        if (m != null)
            meta =
                    new Metadata(
                            meta.id(),
                            m.code(),
                            m.description(),
                            m.notes(),
                            m.active(),
                            meta.revision(),
                            meta.createdAt(),
                            meta.updatedAt());
        return new Product(
                meta,
                effective.line(),
                m == null ? effective.color() : m.color(),
                effective.articles(),
                effective.used(),
                effective.defaultSpecification(),
                effective.specificationConflict(),
                v);
    }

    static ProductVersions.Metadata metadata(Product p) {
        return new ProductVersions.Metadata(
                p.code(),
                p.name(),
                p.line() == null ? null : p.line().id(),
                p.color(),
                p.meta().notes(),
                p.active());
    }

    static ProductVersions.Metadata metadata(ProductDraft p) {
        return new ProductVersions.Metadata(
                p.code(), p.name(), p.lineId(), p.color(), p.notes(), p.active());
    }

    static void verify(Connection c, Product p) throws SQLException {
        if (p.version() == null && ProductVersions.editing(c, p.id()) != null)
            throw invalid("Ricarica la scheda del prodotto prima di modificare la versione.");
        ProductVersions.verify(c, p.version());
    }

    static ProductVersions.Version stage(Connection c, Product current, ProductDraft draft)
            throws SQLException {
        var v = ProductVersions.editing(c, current.id());
        if (v == null || !v.draft())
            v =
                    ProductVersions.create(
                            c, current.id(), current.defaultSpecification(), metadata(current));
        return ProductVersions.saveMetadata(c, v, metadata(draft));
    }

    static Product applyMetadata(Connection c, Product current, long version) throws SQLException {
        var v = ProductVersions.load(c, version);
        if (v.productId() != current.id() || !v.draft())
            throw invalid("Solo la bozza del prodotto è modificabile.");
        var m = v.metadata();
        if (m == null) throw invalid("Completa l'anagrafica della versione prodotto.");
        if (current.line() != null && !Objects.equals(current.line().id(), m.lineId()))
            throw invalid("La linea del prodotto non può essere cambiata.");
        var draft =
                new ProductDraft(
                        m.code(), m.description(), m.lineId(), m.color(), m.notes(), m.active());
        draft.requireComplete();
        var repo = new CatalogRepository(c);
        CatalogService.verifyCode(repo, CatalogKind.PRODUCTS, current.id(), draft.code());
        if (!draft(current).equals(draft)) {
            repo.update(current, draft);
            current = (Product) repo.load(CatalogKind.PRODUCTS, current.id());
            new CatalogHistoryRepository(c).record(current, "MODIFICA");
        }
        return current;
    }

    static TechnicalApprovals.Report approve(
            Connection c, Product current, Specification version, SpecificationDraft draft)
            throws SQLException {
        var repo = new SpecificationRepository(c);
        repo.validateTechnical(current, draft, true);
        current = applyMetadata(c, current, version.id());
        var line = (Line) new CatalogRepository(c).load(CatalogKind.LINES, current.line().id());
        var history = new CatalogHistoryRepository(c);
        history.verifyCurrent(current);
        history.verifyCurrent(line);
        repo.update(version, draft, true, line, current);
        return new TechnicalApprovals(c).approve(TechnicalEntity.PRODUCT, version.id());
    }

    static SpecificationDraft specification(Specification s) {
        if (s.compositionId() <= 0 || s.modelId() <= 0 || s.calculation() == null)
            throw invalid(
                    "Completa le specifiche di produzione nella stessa bozza prima di approvare il"
                            + " prodotto.");
        return new SpecificationDraft(
                s.compositionId(),
                s.modelId(),
                s.calculation(),
                s.notes(),
                s.calculationVersionId(),
                s.labelTemplateId(),
                s.markingVersionId());
    }
}
