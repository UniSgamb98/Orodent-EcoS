package com.orodent.ecos.ton.features.traceability;

import com.orodent.ecos.database.*;
import com.orodent.ecos.ton.features.marking.model.MarkingTemplates;
import com.orodent.ecos.ton.features.marking.service.MarkingTemplateService;

import java.sql.*;
import java.util.*;

public final class LotConfigurationFixture implements AutoCloseable {
    public final TraceabilityFixture source;
    public final long scope, original;
    public final long rule, marking, replacement, program;

    public LotConfigurationFixture() {
        this(new TraceabilityFixture());
    }

    public LotConfigurationFixture(TraceabilityFixture source) {
        this.source = source;
        var pair =
                source.db.withConnection(
                        c -> {
                            try (var q = c.createStatement();
                                    var r =
                                            q.executeQuery(
                                                    "SELECT"
                                                        + " n.lotto_articolo_id,d.specifica_prodotto_id"
                                                        + " FROM TON.ARTICOLO_LOTTO_DISCHI n JOIN"
                                                        + " TON.DISCHI_PRODOTTI d ON"
                                                        + " d.disco_id=n.disco_id WHERE n.disco_id="
                                                            + source.first)) {
                                r.next();
                                return new long[] {r.getLong(1), r.getLong(2)};
                            }
                        });
        scope = pair[0];
        original = pair[1];
        rule =
                source.db.withTransaction(
                        c ->
                                CubatureRuleVersions.save(
                                                c,
                                                null,
                                                null,
                                                new CubatureRuleCatalogue.Draft(
                                                        "RETRO", "Ricalcolo", "", true),
                                                "D + Hmedia = risultato",
                                                true)
                                        .selected()
                                        .id());
        marking =
                new MarkingTemplateService(source.db, Runnable::run)
                        .save(
                                null,
                                null,
                                new MarkingTemplates.Draft(
                                        "RETRO",
                                        "Marcatura ricalcolata",
                                        "",
                                        true,
                                        "N {numero_batch} D {D} H {Hmedia} R {risultato}",
                                        rule,
                                        Map.of("D", 2, "Hmedia", 2, "risultato", 2),
                                        ","),
                                true)
                        .join()
                        .selected()
                        .id();
        replacement = specification(rule, marking, "", false);
        program =
                source.db.withTransaction(
                        c -> {
                            try (var q = c.createStatement()) {
                                q.executeUpdate(
                                        "INSERT INTO TON.PROGRAMMI_FAMIGLIE(codice) VALUES"
                                                + " ('ALT')");
                                q.executeUpdate(
                                        "INSERT INTO"
                                            + " TON.PROGRAMMI_COTTURA(famiglia_id,codice,numero_versione,nome,stato,approvato_il)"
                                            + " VALUES"
                                            + " (2,'ALT',1,'Alternativo','APPROVATA',CURRENT_TIMESTAMP)");
                                q.executeUpdate(
                                        "INSERT INTO TON.PROGRAMMA_PASSI VALUES"
                                                + " (2,1,500,60,30),(2,2,NULL,60,30)");
                            }
                            return 2L;
                        });
    }

    public long specification(long rule, Long marking, String note, boolean rename) {
        return source.db.withTransaction(
                c -> {
                    TechnicalApprovals.lock(c);
                    var before = ProductVersions.load(c, original);
                    var metadata = before.metadata();
                    if (rename)
                        metadata =
                                new ProductVersions.Metadata(
                                        metadata.code(),
                                        "Nome diverso",
                                        metadata.lineId(),
                                        metadata.color(),
                                        metadata.notes(),
                                        metadata.active());
                    var draft = ProductVersions.create(c, before.productId(), original, metadata);
                    try (var q =
                            c.prepareStatement(
                                    "UPDATE TON.CONFIGURAZIONI_PRODOTTO SET"
                                        + " stato='APPROVATA',approvato_il=CURRENT_TIMESTAMP,calcolo_versione_id=?,versione_calcolo=(SELECT"
                                        + " codice FROM TON.REGOLA_CUBATURA_VERSIONI WHERE"
                                        + " calcolo_versione_id=?),marcatura_versione_id=?,note=?"
                                        + " WHERE configurazione_id=?")) {
                        q.setLong(1, rule);
                        q.setLong(2, rule);
                        q.setObject(3, marking, Types.BIGINT);
                        q.setString(4, note);
                        q.setLong(5, draft.id());
                        q.executeUpdate();
                    }
                    new TechnicalApprovals(c).approve(TechnicalEntity.PRODUCT, draft.id());
                    return draft.id();
                });
    }

    public LotConfiguration.Selection selection() {
        return source.db.withConnection(c -> LotConfiguration.options(c, scope));
    }

    public LotConfiguration.Result apply(
            LotConfiguration.Selection before, Long spec, Long program) {
        return source.db.withTransaction(c -> LotConfiguration.apply(c, before, spec, program));
    }

    public long count(String table) {
        return source.db.withConnection(
                c -> {
                    try (var q = c.createStatement();
                            var r = q.executeQuery("SELECT COUNT(*) FROM TON." + table)) {
                        r.next();
                        return r.getLong(1);
                    }
                });
    }

    @Override
    public void close() throws Exception {
        source.close();
    }
}
