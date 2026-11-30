package com.orodent.ecos.database;

import java.sql.*;

/** Binds a native article revision to the exact approved product state used at that moment. */
public final class TechnicalArticles {
    private TechnicalArticles() {}

    /** Called only after the catalogue has established that the article is unused. */
    public static void deleteUnused(Connection c, long article) throws SQLException {
        for (String sql :
                new String[] {
                    "DELETE FROM TON.CORRENTI_TECNICHE WHERE tipo='ARTICLE' AND famiglia=?",
                    "DELETE FROM TON.STORICO_TECNICO WHERE tipo='ARTICLE' AND entita_id IN (SELECT"
                            + " articolo_stato_id FROM TON.ARTICOLO_STATI WHERE articolo_id=?)",
                    "DELETE FROM TON.ARTICOLO_STATI WHERE articolo_id=?"
                }) {
            try (var q = c.prepareStatement(sql)) {
                if (sql.contains("famiglia=?")) q.setString(1, Long.toString(article));
                else q.setLong(1, article);
                q.executeUpdate();
            }
        }
    }

    public static TechnicalHistory.Entry capture(Connection c, long article) throws SQLException {
        long state = 0;
        try (var q =
                c.prepareStatement(
                        "SELECT s.articolo_stato_id FROM TON.ARTICOLO_STATI s JOIN TON.ARTICOLI a"
                            + " ON a.articolo_id=s.articolo_id AND"
                            + " a.versione_modifica=s.numero_revisione WHERE a.articolo_id=?")) {
            q.setLong(1, article);
            try (var r = q.executeQuery()) {
                if (r.next()) state = r.getLong(1);
            }
        }
        if (state == 0) {
            try (var q =
                    c.prepareStatement(
                            "INSERT INTO"
                                + " TON.ARTICOLO_STATI(articolo_id,numero_revisione,specifica_prodotto_id,creato_il)"
                                + " SELECT"
                                + " a.articolo_id,a.versione_modifica,p.configurazione_predefinita_id,h.registrato_il"
                                + " FROM TON.ARTICOLI a JOIN TON.PRODOTTI p ON"
                                + " p.prodotto_id=a.prodotto_id JOIN TON.ARTICOLI_REVISIONI h ON"
                                + " h.articolo_id=a.articolo_id AND"
                                + " h.numero_revisione=a.versione_modifica WHERE"
                                + " a.articolo_id=?")) {
                q.setLong(1, article);
                if (q.executeUpdate() != 1)
                    throw new IllegalStateException(
                            "Salva lo storico dell'articolo prima dei suoi riferimenti tecnici.");
            }
            try (var q =
                    c.prepareStatement(
                            "SELECT s.articolo_stato_id FROM TON.ARTICOLO_STATI s JOIN TON.ARTICOLI"
                                    + " a ON a.articolo_id=s.articolo_id AND"
                                    + " a.versione_modifica=s.numero_revisione WHERE"
                                    + " a.articolo_id=?")) {
                q.setLong(1, article);
                try (var r = q.executeQuery()) {
                    if (!r.next()) throw new SQLException("Stato articolo non disponibile.");
                    state = r.getLong(1);
                }
            }
        }
        var history = new TechnicalHistory(c);
        var old = history.find(TechnicalEntity.ARTICLE, state);
        if (old != null) return old;
        var entry =
                history.record(
                        TechnicalEntity.ARTICLE,
                        state,
                        history.begin(TechnicalEntity.ARTICLE, state),
                        false);
        history.activate(entry);
        return entry;
    }
}
