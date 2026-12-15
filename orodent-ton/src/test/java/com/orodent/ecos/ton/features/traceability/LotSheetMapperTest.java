package com.orodent.ecos.ton.features.traceability;

import static org.junit.jupiter.api.Assertions.*;

import com.google.gson.JsonParser;
import com.orodent.ecos.database.DiscTraceability.Lookup;
import com.orodent.ecos.ton.features.traceability.model.LotSheet.*;
import com.orodent.ecos.ton.features.traceability.model.LotSheetMapper;

import org.junit.jupiter.api.Test;

import java.util.*;

class LotSheetMapperTest {
    @Test
    void separatesHistoricalVariantsAndNeverInventsMissingVersionNumbers() {
        String saved =
                """
{"varianti":[
  {"identita":{"data_produzione":"2026-11-01"},"caratteristiche":{"prodotto":{"record":{"CODICE":"OLD","NUMERO_VERSIONE":1,"NUMERO_REVISIONE":2}}}},
  {"identita":{"data_produzione":"2026-12-01"},"caratteristiche":{"prodotto":{"record":{"CODICE":"NEW","VERSIONE_MODIFICA":99}}}}
],"campo_futuro":{"testo":"conservato"}}
""";
        var sheet = LotSheetMapper.map(lookup(saved, false));
        assertTrue(sheet.mixed());
        assertEquals(2, sheet.profiles().size());
        assertEquals("01/11/2026", sheet.profiles().getFirst().summary().produced());
        assertEquals("v1 · r2", sheet.profiles().getFirst().configuration().getFirst().version());
        assertEquals(
                "Non registrato", sheet.profiles().getLast().configuration().getFirst().version());
        assertFalse(sheet.profiles().getFirst().configuration().get(2).available());
        assertEquals(JsonParser.parseString(saved), JsonParser.parseString(sheet.raw()));
        assertThrows(UnsupportedOperationException.class, () -> sheet.profiles().clear());
    }

    @Test
    void preparesLegacyLayersPowderReferencesAndPageSettingsWithoutChangingSavedData() {
        String saved =
                """
{"identita":{"data_produzione":"2026-12-05","data_scadenza":"2031-12-05"},
 "caratteristiche":{
   "composizione":{"record":{"NUMERO_VERSIONE":2},
     "COMPOSIZIONE_INGREDIENTI":[{"NUMERO_STRATO":3,"POLVERE_REVISIONE_ID":7,"PERCENTUALE_MASSA":100}]},
   "polveri":{"7":{"record":{"NUMERO_VERSIONE":4}}},
   "etichetta":{"record":{"CODICE":"ET","CONTENUTO_MODELLO":"{\\"page\\":{\\"orientation\\":\\"landscape\\",\\"width\\":102}}"}}},
 "produzioni":[{"piano_conservato":{"mixtures":[{"powders":[{"revisionId":7,"code":"POLVERE STORICA"}]}]}}]}
""";
        var lookup = lookup(saved, true);
        var sheet = LotSheetMapper.map(lookup);
        var composition = texts(sheet.profiles().getFirst().composition());
        assertTrue(composition.contains("Strato 3"));
        assertTrue(composition.contains("POLVERE STORICA"));
        assertTrue(composition.contains("v4"));
        assertTrue(composition.contains("100 %"));
        assertTrue(texts(sheet.documents()).contains("Orizzontale"));
        assertTrue(texts(sheet.documents()).contains("102 mm"));
        assertEquals(saved, lookup.common());
        assertEquals(JsonParser.parseString(saved), JsonParser.parseString(sheet.raw()));
    }

    @Test
    void keepsUnknownPowderIdentityAndInvalidDocumentContentReadable() {
        String saved =
                """
{"identita":{},"caratteristiche":{
  "composizione":{"COMPOSIZIONE_INGREDIENTI":[{"NUMERO_STRATO":1,"POLVERE_REVISIONE_ID":88,"PERCENTUALE_MASSA":100}]},
  "etichetta":{"record":{"CONTENUTO_MODELLO":"contenuto precedente"}}}}
""";
        var sheet = LotSheetMapper.map(lookup(saved, true));
        assertTrue(
                texts(sheet.profiles().getFirst().composition())
                        .contains("Polvere · riferimento storico 88"));
        assertTrue(
                texts(sheet.documents())
                        .contains("Il contenuto originale è disponibile nei dettagli tecnici."));
    }

    private static Lookup lookup(String saved, boolean homogeneous) {
        return new Lookup("ART", "LOT", homogeneous, saved, 5, null, null, List.of());
    }

    private static List<String> texts(Content content) {
        return switch (content) {
            case Text text -> List.of(text.value());
            case Group group -> group.items().stream().flatMap(c -> texts(c).stream()).toList();
            case Fold fold -> texts(fold.content());
            case Fields fields ->
                    fields.items().stream()
                            .flatMap(f -> java.util.stream.Stream.of(f.name(), f.value()))
                            .toList();
            case Table table ->
                    table.rows().stream().flatMap(List::stream).map(Text::value).toList();
        };
    }
}
