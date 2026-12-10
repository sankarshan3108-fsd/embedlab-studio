package com.embedlab.core.calc;

import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class CalculatorsTest {

    private static String out(Calculators.Result r, String label) {
        return r.outputs().stream().filter(o -> o.label().equals(label)).findFirst().orElseThrow(() -> new AssertionError(label)).value();
    }

    @Test void everyCalculatorWorksWithItsDefaults() {
        Set<String> ids = new HashSet<>();
        for (Calculators.Calculator c : Calculators.all()) {
            assertTrue(ids.add(c.id()), "duplicate id " + c.id());
            Calculators.Result r = assertDoesNotThrow(c::runDefaults, c.id());
            assertFalse(r.outputs().isEmpty(), c.id());
            assertFalse(r.working().isBlank(), c.id() + " shows no working");
            for (Calculators.Input i : c.inputs())
                if (i.isChoice()) assertTrue(i.options().contains(i.defaultValue()), c.id() + "/" + i.key());
        }
        assertTrue(Calculators.all().size() >= 15);
    }

    @Test void ledResistor() {
        var r = Calculators.byId("led").run(Map.of("vs", "3.3", "vf", "2.0", "if", "10m", "series", "E24"));
        assertEquals("130 Ω", out(r, "Exact R"));
        assertEquals("130 Ω", out(r, "Standard R (≥ exact)"));
        var r12 = Calculators.byId("led").runDefaults();
        assertEquals("150 Ω", out(r12, "Standard R (≥ exact)"));
    }

    @Test void timerAndBaudValues() {
        var t = Calculators.byId("vmcu-timer").runDefaults();     // 16 MHz, 1 ms → PSC 0, ARR 15999
        assertEquals("0", out(t, "TIMn_PSC"));
        assertEquals("15999", out(t, "TIMn_ARR"));
        assertTrue(out(t, "TIMn_CCR1 for duty").startsWith("4000"));
        assertEquals("103", out(Calculators.byId("vmcu-uart").runDefaults(), "UARTn_BAUD"));
        var m = Calculators.byId("mcs51-timer").runDefaults();     // 12 MHz, 1 ms, mode 1 → FC18H
        assertEquals("FC18H", out(m, "Reload (16-bit)"));
        assertEquals("FCH, 18H", out(m, "TH, TL"));
        assertTrue(out(Calculators.byId("mcs51-baud").runDefaults(), "TH1").startsWith("FDH"));
        var a = Calculators.byId("adc").runDefaults();             // 1.65 V of 3.3 V, 12 bit → 2048
        assertTrue(out(a, "Code").startsWith("2048"));
    }

    @Test void colourCodeGivesBands() {
        var r = Calculators.byId("colour").runDefaults();
        assertEquals("Yellow – Violet – Red – Gold", out(r, "4-band (±5 %)"));
        assertEquals(4, r.outputs().get(0).colours().size());
    }

    @Test void badInputGivesAFriendlyMessage() {
        var e = assertThrows(IllegalArgumentException.class, () -> Calculators.byId("ohm").run(Map.of("v", "abc")));
        assertTrue(e.getMessage().contains("not a number"));
        assertThrows(IllegalArgumentException.class, () -> Calculators.byId("led").run(Map.of("vs", "1.5")));
    }
}
