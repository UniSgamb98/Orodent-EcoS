package com.orodent.ecos.ton.features.traceability;

import static org.junit.jupiter.api.Assertions.*;

import com.orodent.ecos.database.TraceabilityBrowser.*;
import com.orodent.ecos.ton.features.traceability.model.TraceabilityCatalogue;
import com.orodent.ecos.ton.features.traceability.model.TraceabilityCatalogue.Selection;
import com.orodent.ecos.ton.features.traceability.service.TraceabilityService;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.*;

class TraceabilityServiceTest {
    @Test
    void browseFrozenProducedArticlesAndScopeDiscHistoryWithoutGuessingLegacyNumbers()
            throws Exception {
        try (var fixture = new TraceabilityFixture()) {
            var service = new TraceabilityService(fixture.db, Runnable::run);
            var catalogue = service.catalogue().join();
            assertEquals(6, catalogue.scopes().size());
            var byArticle = catalogue.matching("zr9814msta4", "");
            assertEquals(2, byArticle.size());
            assertEquals("Thor", byArticle.getFirst().lineName());
            assertEquals("Thor A4", byArticle.getFirst().productName());
            var lots = TraceabilityCatalogue.lots(byArticle, null);
            assertEquals(
                    List.of("A-NEW", "Z-OLD"),
                    lots.stream().map(TraceabilityCatalogue.Lot::code).toList());
            assertEquals(LocalDate.of(2026, 12, 1), lots.getFirst().producedOn());
            assertEquals(16, lots.getFirst().count());
            assertEquals(3, catalogue.matching("thor", "Z-OLD").size());
            assertEquals(2, catalogue.matching("98x18", "").size());
            var scope = catalogue.matching("ZR9814MSTA4", "Z-OLD").getFirst();
            var detail = service.detail(scope).join().orElseThrow();
            var readable =
                    new com.orodent.ecos.ton.features.traceability.model.LotFacts(detail.facts());
            assertEquals(1, readable.profiles().size());
            assertEquals("ZPEX4.M", readable.powderName("1"));
            assertFalse(readable.saved().toString().contains("Nome attuale diverso"));
            assertEquals(16, detail.discs().size());
            assertTrue(detail.facts().measurements().isEmpty());
            assertNull(detail.facts().discId());
            assertTrue(detail.facts().common().contains("produzioni"));
            var measured =
                    detail.discs().stream()
                            .filter(d -> d.id() == fixture.first)
                            .findFirst()
                            .orElseThrow();
            assertEquals("Completato", measured.state());
            assertNotNull(measured.measuredAt());
            var legacy = detail.discs().getLast();
            assertEquals(fixture.legacy, legacy.id());
            assertNull(legacy.number());
            assertEquals("Numero non registrato", legacy.label());
            var disc = service.disc(scope, fixture.first).join().orElseThrow();
            assertEquals(2, disc.measurements().size());
            assertTrue(disc.measurements().getFirst().contains("98.11"));
            var old = service.disc(scope, fixture.legacy).join().orElseThrow();
            assertNull(old.number());
            assertEquals(fixture.legacy, old.discId());
            assertTrue(
                    service.disc(
                                    catalogue.matching("ZR9814MSTA4", "A-NEW").getFirst(),
                                    fixture.first)
                            .join()
                            .isEmpty());
            assertEquals(16, service.detail(scope).join().orElseThrow().discs().size());
        }
    }

    @Test
    void lineAndProductFacetsKeepLotsAndCountsConsistentInBothDirections() {
        var date = LocalDate.of(2026, 12, 9);
        var catalogue =
                new TraceabilityCatalogue(
                        List.of(
                                scope(1, "A", "LOT1", "L1", "Linea uno", "P1", "Thor A1", date, 3),
                                scope(2, "B", "LOT1", "L1", "Linea uno", "P2", "Thor A2", date, 5),
                                scope(
                                        3,
                                        "C",
                                        "LOT1",
                                        "L2",
                                        "Linea due",
                                        "P3",
                                        "Disco nuovo",
                                        date,
                                        7),
                                scope(
                                        4,
                                        "A",
                                        "LOT2",
                                        "L1",
                                        "Linea uno",
                                        "P1",
                                        "Thor A1",
                                        date.minusDays(1),
                                        2)));
        var first = catalogue.scopes().getFirst();
        assertEquals(
                2, TraceabilityCatalogue.lots(catalogue.scopes(), Selection.line(first)).size());
        assertEquals(
                8,
                TraceabilityCatalogue.lots(catalogue.scopes(), Selection.line(first))
                        .getFirst()
                        .count());
        assertEquals(
                3,
                TraceabilityCatalogue.lots(catalogue.scopes(), Selection.product(first))
                        .getFirst()
                        .count());
        assertEquals(3, catalogue.matching("", "lot1").size());
        assertEquals(3, catalogue.matching("linea uno", "").size());
        assertTrue(catalogue.matching("inesistente", "").isEmpty());
    }

    static Scope scope(
            long id,
            String article,
            String lot,
            String line,
            String lineName,
            String product,
            String name,
            LocalDate date,
            int count) {
        return new Scope(
                id,
                article,
                lot,
                line,
                lineName,
                product,
                name,
                new BigDecimal("98"),
                new BigDecimal("18"),
                date,
                count);
    }
}
