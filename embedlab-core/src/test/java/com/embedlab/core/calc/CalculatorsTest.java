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
        assertTrue(Calculators.all().size() >= 10);
    }

    @Test void ledResistor() {
        var r = Calculators.byId("led").run(Map.of("vs", "3.3", "vf", "2.0", "if", "10m", "series", "E24"));
        assertEquals("130 Ω", out(r, "Exact R"));
        assertEquals("130 Ω", out(r, "Standard R (≥ exact)"));
        var r12 = Calculators.byId("led").runDefaults();
        assertEquals("150 Ω", out(r12, "Standard R (≥ exact)"));
    }

    @Test void manualValues() {
        var a = Calculators.byId("adc").runDefaults();             // 1.65 V of 3.3 V, 12 bit → 2048
        assertTrue(out(a, "Code").startsWith("2048"));
        assertEquals("74.90 %", out(Calculators.byId("ledc-duty").runDefaults(), "Duty"));      // Exp 1: 191/255
        var t = Calculators.byId("temp-sensor").runDefaults();     // TMP36 at 8 °C → 0.58 V
        assertEquals("580 mV", out(t, "Vout"));
        assertEquals("1 s", out(Calculators.byId("esp32-timer").runDefaults(), "Alarm period"));   // Exp 4: 1 MHz, 1000000
        assertEquals("yes", out(Calculators.byId("i2c-pullup").runDefaults(), "4.7 kΩ OK?"));     // Exp 5 pull-ups
    }

    @Test void badInputGivesAFriendlyMessage() {
        var e = assertThrows(IllegalArgumentException.class, () -> Calculators.byId("ohm").run(Map.of("v", "abc")));
        assertTrue(e.getMessage().contains("not a number"));
        assertThrows(IllegalArgumentException.class, () -> Calculators.byId("led").run(Map.of("vs", "1.5")));
    }
}
