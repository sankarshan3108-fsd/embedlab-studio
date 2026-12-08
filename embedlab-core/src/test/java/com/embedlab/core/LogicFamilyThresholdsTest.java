package com.embedlab.core;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Pins the datasheet threshold values so they cannot silently change.
 * Sources: TI SN7400 / SN74LS00 and SN74HC00 datasheets (recommended operating conditions and
 * electrical characteristics).
 */
class LogicFamilyThresholdsTest {

    private static void assertThresholds(LogicFamily f, double vil, double vih, double vol, double voh) {
        assertEquals(vil, f.vil(), 1e-9, f + " VIL(max)");
        assertEquals(vih, f.vih(), 1e-9, f + " VIH(min)");
        assertEquals(vol, f.vol(), 1e-9, f + " VOL(max)");
        assertEquals(voh, f.voh(), 1e-9, f + " VOH(min)");
    }

    @Test void standard74Ttl() {
        assertThresholds(LogicFamily.TTL_74, 0.8, 2.0, 0.4, 2.4);
        assertEquals(0.4, LogicFamily.TTL_74.noiseMarginHigh(), 1e-9);
        assertEquals(0.4, LogicFamily.TTL_74.noiseMarginLow(), 1e-9);
    }

    @Test void ttl74ls() {
        assertThresholds(LogicFamily.TTL_74LS, 0.8, 2.0, 0.5, 2.7);
        assertEquals(0.7, LogicFamily.TTL_74LS.noiseMarginHigh(), 1e-9);
        assertEquals(0.3, LogicFamily.TTL_74LS.noiseMarginLow(), 1e-9);
    }

    @Test void cmos74hcAt5V() {
        assertThresholds(LogicFamily.CMOS_5V, 1.5, 3.5, 0.1, 4.4);
    }

    @Test void cmos3v3TypicalMcu() {
        assertThresholds(LogicFamily.CMOS_3V3, 0.99, 2.31, 0.4, 2.9);
        assertEquals(0.3 * 3.3, LogicFamily.CMOS_3V3.vil(), 1e-9);
        assertEquals(0.7 * 3.3, LogicFamily.CMOS_3V3.vih(), 1e-9);
    }

    @Test void classification() {
        assertEquals(LogicLevel.LOW, LogicFamily.TTL_74LS.classify(0.5));
        assertEquals(LogicLevel.HIGH, LogicFamily.TTL_74LS.classify(2.4));
        assertEquals(LogicLevel.X, LogicFamily.TTL_74LS.classify(1.4));
        assertEquals(LogicLevel.HIGH, LogicFamily.CMOS_3V3.classify(3.0));
        assertEquals(LogicLevel.Z, LogicFamily.CMOS_3V3.classify(Double.NaN));
    }
}
