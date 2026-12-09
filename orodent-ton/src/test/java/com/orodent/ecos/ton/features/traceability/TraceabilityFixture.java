package com.orodent.ecos.ton.features.traceability;

import com.orodent.ecos.core.ConnectionProvider;
import com.orodent.ecos.database.*;
import com.orodent.ecos.ton.features.production.model.Production.Request;
import com.orodent.ecos.ton.features.production.service.ProductionFixture;

import java.sql.*;
import java.time.LocalDate;
import java.util.*;

/** Real production snapshots, two dates/lots and several formats; no invented lookup profiles. */
public final class TraceabilityFixture implements AutoCloseable {
    private final String url =
            "jdbc:derby:memory:trace_" + UUID.randomUUID().toString().replace("-", "");
    public final ConnectionProvider db =
            () -> {
                try {
                    return DriverManager.getConnection(url + ";create=true", "APP", "pw");
                } catch (SQLException e) {
                    throw new IllegalStateException(e);
                }
            };
    public final long first, legacy;

    public TraceabilityFixture() {
        new DatabaseSchema(db).initialize();
        var production = new ProductionFixture(db, Runnable::run);
        var old =
                production
                        .service
                        .save(null, production.workspace(), production.request(false), true)
                        .join();
        var request = production.request(false);
        var newer =
                production
                        .service
                        .save(
                                null,
                                production.workspace(),
                                new Request(
                                        LocalDate.of(2026, 12, 1),
                                        request.productId(),
                                        request.diameter(),
                                        request.templateId(),
                                        request.notes(),
                                        request.quantities()),
                                true)
                        .join();
        db.withTransaction(
                c -> {
                    try (var q = c.createStatement()) {
                        q.executeUpdate("INSERT INTO TON.FORNI(codice,nome) VALUES ('F1','Forno')");
                        q.executeUpdate(
                                "INSERT INTO TON.PROGRAMMI_FAMIGLIE(codice) VALUES ('STD')");
                        q.executeUpdate(
                                "INSERT INTO"
                                    + " TON.PROGRAMMI_COTTURA(famiglia_id,codice,numero_versione,nome,stato,approvato_il)"
                                    + " VALUES"
                                    + " (1,'STD',1,'Standard','APPROVATA',CURRENT_TIMESTAMP)");
                        for (int i = 1; i <= 2; i++) {
                            q.executeUpdate(
                                    "INSERT INTO"
                                        + " TON.CICLI_COTTURA(numero,forno_id,programma_id,data_prevista,caricato_il,forno_codice,forno_nome,forno_revisione,temperatura_finale_c)"
                                        + " VALUES ('C"
                                            + i
                                            + "',1,1,DATE('2026-12-03'),CURRENT_TIMESTAMP,'F1','Forno',1,1450)");
                            q.executeUpdate(
                                    "INSERT INTO TON.LOTTI_COTTURA(codice,ciclo_id) VALUES ('"
                                            + (i == 1 ? "Z-OLD" : "A-NEW")
                                            + "',"
                                            + i
                                            + ")");
                            q.executeUpdate(
                                    "INSERT INTO TON.CARICO_DISCHI SELECT disco_id,"
                                            + i
                                            + ","
                                            + i
                                            + ",CURRENT_TIMESTAMP FROM TON.DISCHI_PRODOTTI WHERE"
                                            + " piano_id="
                                            + (i == 1 ? old.id() : newer.id()));
                            DiscTraceability.registerLoad(c, i);
                        }
                        q.executeUpdate(
                                "UPDATE TON.PRODOTTI SET descrizione='Nome attuale"
                                    + " diverso',attivo=false");
                        q.executeUpdate(
                                "UPDATE TON.LINEE SET nome='Linea attuale diversa',attivo=false");
                        q.executeUpdate("UPDATE TON.ARTICOLI SET attivo=false");
                    }
                    return null;
                });
        var ids =
                db.withConnection(
                        c -> {
                            try (var q = c.createStatement();
                                    var r =
                                            q.executeQuery(
                                                    "SELECT disco_id FROM TON.ARTICOLO_LOTTO_DISCHI"
                                                        + " WHERE lotto_articolo_id=(SELECT"
                                                        + " lotto_articolo_id FROM"
                                                        + " TON.LOTTO_ARTICOLI WHERE"
                                                        + " articolo_codice='ZR9814MSTA4' AND"
                                                        + " lotto_codice='Z-OLD') ORDER BY"
                                                        + " numero_disco")) {
                                r.next();
                                long a = r.getLong(1);
                                r.next();
                                return new long[] {a, r.getLong(1)};
                            }
                        });
        first = ids[0];
        legacy = ids[1];
        db.withTransaction(
                c -> {
                    try (var q = c.createStatement()) {
                        q.executeUpdate(
                                "UPDATE TON.ARTICOLO_LOTTO_DISCHI SET"
                                    + " numero_disco=NULL,origine='MIGRAZIONE' WHERE disco_id="
                                        + legacy);
                        q.executeUpdate(
                                "INSERT INTO"
                                    + " TON.DISCO_MISURE_REVISIONI(disco_id,numero_revisione,micrometro,bilancia)"
                                    + " VALUES ("
                                        + first
                                        + ",1,'98.10\t98.20\t14.3','330.5'),("
                                        + first
                                        + ",2,'98.11\t98.21\t14.4','331.5')");
                        for (int revision = 1; revision <= 2; revision++)
                            q.executeUpdate(
                                    "INSERT INTO"
                                        + " TON.DISCO_ELABORAZIONI(disco_id,misura_revisione,mappatura,ingressi,risultati,marcatura,stato)"
                                        + " VALUES ("
                                            + first
                                            + ","
                                            + revision
                                            + ",'{\"D\":1,\"Dmax\":2,\"Hmedia\":3}','{\"D\":98.11,\"Dmax\":98.21,\"Hmedia\":14.4,\"P\":331.5}','{\"ritiro\":1.23}','MARCATURA"
                                            + " SALVATA r"
                                            + revision
                                            + "','COMPLETA')");
                    }
                    return null;
                });
    }

    @Override
    public void close() throws Exception {
        try {
            DriverManager.getConnection(url + ";drop=true", "APP", "pw");
        } catch (SQLException e) {
            if (!"08006".equals(e.getSQLState())) throw e;
        }
    }
}
