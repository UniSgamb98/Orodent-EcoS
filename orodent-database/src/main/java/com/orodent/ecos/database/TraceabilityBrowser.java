package com.orodent.ecos.database;

import java.math.BigDecimal;
import java.sql.*;
import java.time.*;
import java.util.*;

/**
 * Lightweight, read-only index of actual article/lot memberships, independent of today's catalogue.
 */
public final class TraceabilityBrowser {
    private TraceabilityBrowser() {}

    public record Scope(
            long id,
            String article,
            String lot,
            String lineCode,
            String lineName,
            String productCode,
            String productName,
            BigDecimal diameter,
            BigDecimal height,
            LocalDate producedOn,
            int count) {
        public String format() {
            return "Ø " + decimal(diameter) + " × " + decimal(height) + " mm";
        }

        private static String decimal(BigDecimal value) {
            return value == null ? "—" : value.stripTrailingZeros().toPlainString();
        }
    }

    public record Disc(long id, Integer number, String state, LocalDateTime measuredAt) {
        public String label() {
            return number == null ? "Numero non registrato" : "Disco " + number;
        }
    }

    public static List<Scope> catalogue(Connection c) throws SQLException {
        var result = new ArrayList<Scope>();
        try (var q = c.createStatement();
                var r =
                        q.executeQuery(
                                """
SELECT l.lotto_articolo_id,l.articolo_codice,l.lotto_codice,d.linea_codice,
       COALESCE(lh.nome,d.linea_codice) AS linea_nome,d.prodotto_codice,
       COALESCE(ph.descrizione,d.prodotto_codice) AS prodotto_nome,
       d.diametro_mm,d.altezza_mm,
       (SELECT MAX(e.data_produzione) FROM TON.ARTICOLO_LOTTO_DISCHI n2
         JOIN TON.DISCHI_PRODOTTI d2 ON d2.disco_id=n2.disco_id
         JOIN TON.ESECUZIONI_PIANO e ON e.esecuzione_id=d2.esecuzione_id
         WHERE n2.lotto_articolo_id=l.lotto_articolo_id) AS data_produzione,
       (SELECT COUNT(*) FROM TON.ARTICOLO_LOTTO_DISCHI n3
         WHERE n3.lotto_articolo_id=l.lotto_articolo_id) AS numero_dischi,pp.contenuto_piano AS piano_conservato,ph.descrizione AS nome_storico,lh.nome AS linea_storica
FROM TON.LOTTO_ARTICOLI l
JOIN TON.ARTICOLO_LOTTO_DISCHI n ON n.lotto_articolo_id=l.lotto_articolo_id
JOIN TON.DISCHI_PRODOTTI d ON d.disco_id=n.disco_id
LEFT JOIN TON.PIANI_PRODUZIONE pp ON pp.piano_id=d.piano_id
LEFT JOIN TON.CONFIGURAZIONI_PRODOTTO cp ON cp.configurazione_id=d.specifica_prodotto_id
LEFT JOIN TON.PRODOTTI_REVISIONI ph
  ON ph.prodotto_id=d.prodotto_id AND ph.numero_revisione=cp.prodotto_revisione
LEFT JOIN TON.LINEE_REVISIONI lh
  ON lh.linea_id=cp.linea_id AND lh.numero_revisione=cp.linea_revisione
WHERE NOT EXISTS (SELECT 1 FROM TON.ARTICOLO_LOTTO_DISCHI earlier
    WHERE earlier.lotto_articolo_id=l.lotto_articolo_id AND earlier.disco_id<n.disco_id)
ORDER BY data_produzione DESC,l.lotto_codice,l.articolo_codice
""")) {
            while (r.next()) {
                var date = r.getDate("data_produzione");
                String productName = r.getString(7), lineName = r.getString(5);
                if (r.getString("nome_storico") == null || r.getString("linea_storica") == null) {
                    var data =
                            com.google.gson.JsonParser.parseString(r.getString("piano_conservato"));
                    if (data.isJsonObject()
                            && data.getAsJsonObject().has("product")
                            && data.getAsJsonObject().get("product").isJsonObject()) {
                        var product = data.getAsJsonObject().getAsJsonObject("product");
                        if (r.getString("nome_storico") == null
                                && product.has("name")
                                && !product.get("name").isJsonNull())
                            productName = product.get("name").getAsString();
                        if (r.getString("linea_storica") == null
                                && product.has("lineName")
                                && !product.get("lineName").isJsonNull())
                            lineName = product.get("lineName").getAsString();
                    }
                }
                result.add(
                        new Scope(
                                r.getLong(1),
                                r.getString(2),
                                r.getString(3),
                                r.getString(4),
                                lineName,
                                r.getString(6),
                                productName,
                                r.getBigDecimal(8),
                                r.getBigDecimal(9),
                                date == null ? null : date.toLocalDate(),
                                r.getInt(11)));
            }
        }
        return List.copyOf(result);
    }

    public static List<Disc> discs(Connection c, long scopeId) throws SQLException {
        var result = new ArrayList<Disc>();
        try (var q =
                c.prepareStatement(
                        """
SELECT n.disco_id,n.numero_disco,m.micrometro,m.bilancia,m.registrato_il,
       cr.stato AS claricom_stato
FROM TON.ARTICOLO_LOTTO_DISCHI n
LEFT JOIN TON.DISCO_MISURE_REVISIONI m ON m.disco_id=n.disco_id
  AND NOT EXISTS (SELECT 1 FROM TON.DISCO_MISURE_REVISIONI newer
    WHERE newer.disco_id=m.disco_id AND newer.numero_revisione>m.numero_revisione)
LEFT JOIN TON.CLARICOM_RIGHE cr ON cr.disco_id=n.disco_id
  AND cr.misura_revisione=m.numero_revisione
WHERE n.lotto_articolo_id=? ORDER BY n.numero_disco ASC NULLS LAST,n.disco_id
""")) {
            q.setLong(1, scopeId);
            try (var r = q.executeQuery()) {
                while (r.next()) {
                    boolean micrometer = present(r.getString(3)), scale = present(r.getString(4));
                    String state =
                            !micrometer && !scale
                                    ? "Da iniziare"
                                    : !micrometer || !scale
                                            ? "In corso"
                                            : "MARCATO".equals(r.getString(6))
                                                    ? "Disco marcato"
                                                    : "Completato";
                    var date = r.getTimestamp(5);
                    result.add(
                            new Disc(
                                    r.getLong(1),
                                    (Integer) r.getObject(2),
                                    state,
                                    date == null ? null : date.toLocalDateTime()));
                }
            }
        }
        return List.copyOf(result);
    }

    private static boolean present(String value) {
        return value != null && !value.isBlank();
    }
}
