package com.orodent.ecos.database;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

class DiscMeasurementsTest {
    @Test
    void confirmedInstrumentOrderKeepsMeanMaximumHeightAndWeightDistinct() {
        var mapping = DiscMeasurements.Mapping.standard();
        var values = mapping.inputs("98,10\t98,25\t14,2", "330,5");
        assertEquals(new BigDecimal("98.10"), values.get("D"));
        assertEquals(new BigDecimal("98.25"), values.get("Dmax"));
        assertEquals(new BigDecimal("14.2"), values.get("Hmedia"));
        assertEquals(new BigDecimal("330.5"), values.get("P"));
        assertTrue(mapping.json().contains("\"Dmax\":2"));
        assertThrows(IllegalArgumentException.class, () -> mapping.inputs("98\t14", "330"));
        assertThrows(IllegalArgumentException.class, () -> new DiscMeasurements.Mapping(1, 2, 2));
    }

    @Test
    void explicitLegacyMappingDoesNotInventAMaximumDiameter() {
        var values = new DiscMeasurements.Mapping(2, 1).inputs("14\t98", "330");
        assertFalse(values.containsKey("Dmax"));
        assertEquals(new BigDecimal("98"), values.get("D"));
    }
}
