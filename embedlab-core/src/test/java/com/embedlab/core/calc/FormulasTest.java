package com.embedlab.core.calc;

import com.embedlab.core.Units;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** Accuracy tests for the core formulas (Section 13.3). Expected values are hand-calculated. */
class FormulasTest {

    @Test void ledResistor() {
        // (5 − 2) / 20 mA = 150 Ω
        assertEquals(150.0, Formulas.ledResistor(5, 2, 0.020), 1e-9);
        // (3.3 − 2.0) / 10 mA = 130 Ω
        assertEquals(130.0, Formulas.ledResistor(3.3, 2.0, 0.010), 1e-9);
        assertThrows(IllegalArgumentException.class, () -> Formulas.ledResistor(1.5, 2.0, 0.01));
    }

    @Test void divider() {
        assertEquals(2.5, Formulas.dividerVout(5, 10e3, 10e3), 1e-12);
        // 5 V → 3.3 V with 1k top: R2 = 1k·3.3/1.7 = 1941 Ω
        assertEquals(1941.18, Formulas.dividerR2(5, 3.3, 1000), 0.01);
        assertEquals(3.3, Formulas.dividerVout(5, 1000, Formulas.dividerR2(5, 3.3, 1000)), 1e-9);
    }

    @Test void adc() {
        // 10-bit at 5 V → 4.8828 mV; 12-bit at 3.3 V → 0.8057 mV
        assertEquals(4.8828e-3, Formulas.adcLsb(5, 10), 1e-7);
        assertEquals(0.8057e-3, Formulas.adcLsb(3.3, 12), 1e-7);
        assertEquals(512, Formulas.adcCode(2.5, 5, 10));
        assertEquals(1023, Formulas.adcCode(5.0, 5, 10));
        assertEquals(0, Formulas.adcCode(-0.2, 5, 10));
        assertEquals(2048, Formulas.adcCode(1.65, 3.3, 12));
    }

    @Test void standardValues() {
        assertEquals(130, Formulas.standardAtLeast(130, 24), 1e-9);
        assertEquals(150, Formulas.standardAtLeast(130, 12), 1e-9);
        assertEquals(220, Formulas.nearestStandard(210, 12), 1e-9);
        assertEquals(4700, Formulas.nearestStandard(4600, 24), 1e-9);
        assertEquals(1000, Formulas.standardAtLeast(910.5, 24), 1e-9);
        assertEquals(0.47, Formulas.nearestStandard(0.5, 12), 1e-9);
    }

    @Test void units() {
        assertEquals(4700, Units.parse("4.7k"), 1e-9);
        assertEquals(4700, Units.parse("4k7"), 1e-9);
        assertEquals(100e-9, Units.parse("100nF"), 1e-18);
        assertEquals(2.2e6, Units.parse("2M2"), 1e-6);
        assertEquals(470, Units.parse("470Ω"), 1e-9);
        assertEquals(10e-6, Units.parse("10u"), 1e-15);
        assertEquals("4.7 kΩ", Units.format(4700, "Ω"));
        assertEquals("100 nF", Units.format(100e-9, "F"));
        assertThrows(NumberFormatException.class, () -> Units.parse("abc"));
    }
}
