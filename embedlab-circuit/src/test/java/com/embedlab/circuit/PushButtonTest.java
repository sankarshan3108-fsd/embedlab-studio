package com.embedlab.circuit;

import com.embedlab.circuit.api.PropertyDef;
import com.embedlab.circuit.registry.ComponentRegistry;
import com.embedlab.circuit.sim.CircuitEngine;
import com.embedlab.core.SimTime;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class PushButtonTest {

    @Test void defaultContactTypeIsNormallyOpen() {
        PropertyDef contact = ComponentRegistry.loadDefault().get("PUSH_BUTTON").properties().stream()
                .filter(p -> p.key().equals("contact")).findFirst().orElseThrow();
        assertEquals("Normally open", contact.defaultValue());
        assertEquals("Normally open", contact.choices().get(0));
    }

    /** Pull-up to 5 V, button to ground: reads HIGH released, LOW pressed (NO); inverted for NC. */
    private static double buttonNode(String contact, boolean pressed) {
        TestCircuit t = new TestCircuit()
                .add("VCC", "P1", 0, 0, "voltage", "5")
                .add("RESISTOR", "R1", 100, 100, "resistance", "10k")
                .add("GROUND", "G", 400, 200);
        if (contact == null) t.add("PUSH_BUTTON", "B1", 300, 100);          // no property at all → default
        else t.add("PUSH_BUTTON", "B1", 300, 100, "contact", contact);
        t.wire("P1", "V", "R1", "1").wire("R1", "2", "B1", "1").wire("B1", "2", "G", "GND");
        CircuitEngine e = new CircuitEngine(t.s, t.reg);
        if (pressed) e.press("B1", true);
        e.advanceTo(SimTime.MS);
        return e.pinVoltage("B1", "1");
    }

    @Test void normallyOpenAndNormallyClosedBehave() {
        assertEquals(5.0, buttonNode(null, false), 0.01, "default (NO) released → open → pulled HIGH");
        assertEquals(0.0, buttonNode(null, true), 0.01, "default (NO) pressed → closed → LOW");
        assertEquals(5.0, buttonNode("Normally open", false), 0.01);
        assertEquals(0.0, buttonNode("Normally closed", false), 0.01, "NC released → closed → LOW");
        assertEquals(5.0, buttonNode("Normally closed", true), 0.01, "NC pressed → open → HIGH");
    }
}
