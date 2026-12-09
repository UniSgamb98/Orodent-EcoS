package com.orodent.ecos.ton.features.traceability;

import static com.orodent.ecos.ton.features.traceability.model.LotFacts.*;

import static org.junit.jupiter.api.Assertions.*;

import com.google.gson.*;
import com.orodent.ecos.database.DiscTraceability.Lookup;
import com.orodent.ecos.ton.features.traceability.model.LotFacts;

import org.junit.jupiter.api.Test;

import java.util.List;

class LotFactsTest {
    @Test
    void formatsSavedValuesWithoutInferringRevisionOrLosingCodePrecision() {
        var document =
                JsonParser.parseString(
                                "{\"record\":{\"NUMERO_VERSIONE\":2,\"VERSIONE_MODIFICA\":9}}")
                        .getAsJsonObject();
        assertEquals("v2", version(document));
        assertEquals(
                "r5",
                version(
                        JsonParser.parseString("{\"record\":{\"NUMERO_REVISIONE\":5}}")
                                .getAsJsonObject()));
        assertEquals(MISSING, version(new JsonObject()));
        assertEquals("98,125 mm", display("DIAMETRO_MM", new JsonPrimitive(98.125)));
        assertEquals("14,2 mm", display("altezza_mm", new JsonPrimitive(14.2)));
        assertEquals("70 %", display("PERCENTUALE_MASSA", new JsonPrimitive(70)));
        assertEquals("4Y", display("CLASSE_ITTRIA_Y", new JsonPrimitive(4)));
        assertEquals("1450 °C", display("temperatura_finale_c", new JsonPrimitive(1450)));
        assertEquals("0051", display("code", new JsonPrimitive("0051")));
        assertEquals("08054154272228", display("gtin", new JsonPrimitive("08054154272228")));
        assertEquals("98 mm", display("diameter", new JsonPrimitive("98")));
        assertEquals("1450 °C", display("temperature", new JsonPrimitive("1450")));
        assertEquals("05/12/2026", display("data_produzione", new JsonPrimitive("2026-12-05")));
        assertEquals(
                "05/12/2026 10:03:04",
                display("emessa_il", new JsonPrimitive("2026-12-05 10:03:04.123")));
        assertEquals(MISSING, display("DATA", JsonNull.INSTANCE));
        assertEquals(
                "Temperatura finale del ciclo",
                display("TEMPERATURA_OBIETTIVO_C", JsonNull.INSTANCE));
        assertTrue(internal("ETICHETTA_MODELLO_ID"));
        assertTrue(internal("articolo_id"));
        assertFalse(internal("NUMERO_REVISIONE"));
    }

    @Test
    void separatesVariantsAndResolvesPowderNamesOnlyFromFrozenProductionMetadata() {
        String saved =
                """
{"varianti":[
  {"identita":{"data_produzione":"2026-11-01"},"caratteristiche":{"prodotto":{"record":{"NUMERO_VERSIONE":1,"NUMERO_REVISIONE":2}}}},
  {"identita":{"data_produzione":"2026-12-01"},"caratteristiche":{"prodotto":{"record":{"NUMERO_VERSIONE":2,"NUMERO_REVISIONE":1}}}}
],"produzioni":[{"piano_conservato":{"mixtures":[{"powders":[{"revisionId":7,"code":"POLVERE STORICA"}]}]}}],
"campo_futuro":{"testo":"dato conservato"},"etichette_emesse":[]}
""";
        var lookup = new Lookup("ART", "LOT", false, saved, 5, null, null, List.of());
        var model = new LotFacts(lookup);
        assertEquals(2, model.profiles().size());
        assertEquals("v1 · r2", version(component(model.profiles().getFirst(), "prodotto")));
        assertEquals("v2 · r1", version(component(model.profiles().getLast(), "prodotto")));
        assertEquals("POLVERE STORICA", model.powderName("7"));
        assertTrue(model.powderName("8").contains("riferimento storico 8"));
        assertEquals(JsonParser.parseString(saved), model.saved());
        assertEquals(saved, lookup.common());
    }
}
