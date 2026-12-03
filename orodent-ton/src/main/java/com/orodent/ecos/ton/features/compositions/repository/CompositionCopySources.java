package com.orodent.ecos.ton.features.compositions.repository;

import com.orodent.ecos.ton.features.compositions.model.Compositions.CopySource;

import java.sql.*;
import java.util.*;

/** Never substitutes the latest recipe for the one actually selected by a product. */
public final class CompositionCopySources {
    private final Connection connection;
    private static final String SELECT =
            "SELECT"
                + " p.prodotto_id,p.codice,p.descrizione,l.linea_id,l.codice,l.nome,cp.configurazione_id,cp.numero_versione,cp.numero_revisione,c.composizione_id,c.numero_versione,c.numero_revisione"
                + " FROM TON.PRODOTTI p JOIN TON.LINEE l ON l.linea_id=p.linea_id JOIN"
                + " TON.CONFIGURAZIONI_PRODOTTO cp ON"
                + " cp.configurazione_id=p.configurazione_predefinita_id JOIN TON.COMPOSIZIONI c ON"
                + " c.composizione_id=cp.composizione_id AND c.prodotto_id=p.prodotto_id WHERE"
                + " p.attivo=TRUE AND l.attivo=TRUE AND cp.stato='APPROVATA' AND"
                + " c.stato='APPROVATA'";

    public CompositionCopySources(Connection connection) {
        this.connection = connection;
    }

    public List<CopySource> list(long excluded) throws SQLException {
        try (var q =
                connection.prepareStatement(
                        SELECT + " AND p.prodotto_id<>? ORDER BY l.codice,p.codice")) {
            q.setLong(1, excluded);
            return rows(q);
        }
    }

    public CopySource current(long product) throws SQLException {
        try (var q = connection.prepareStatement(SELECT + " AND p.prodotto_id=?")) {
            q.setLong(1, product);
            var values = rows(q);
            return values.isEmpty() ? null : values.getFirst();
        }
    }

    private static List<CopySource> rows(PreparedStatement q) throws SQLException {
        var result = new ArrayList<CopySource>();
        try (var r = q.executeQuery()) {
            while (r.next())
                result.add(
                        new CopySource(
                                r.getLong(1),
                                r.getString(2),
                                r.getString(3),
                                r.getLong(4),
                                r.getString(5),
                                r.getString(6),
                                r.getLong(7),
                                r.getInt(8),
                                r.getInt(9),
                                r.getLong(10),
                                r.getInt(11),
                                r.getInt(12)));
        }
        return List.copyOf(result);
    }
}
