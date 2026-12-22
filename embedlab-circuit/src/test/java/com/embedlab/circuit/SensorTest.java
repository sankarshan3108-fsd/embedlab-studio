package com.embedlab.circuit;

import com.embedlab.circuit.sim.CircuitEngine;
import com.embedlab.core.SimTime;
import com.embedlab.core.calc.Formulas;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class SensorTest {

    @Test void lm35Output() {
        TestCircuit t = new TestCircuit()
                .add("VCC", "P1", 0, 0, "voltage", "5")
                .add("LM35", "U1", 200, 0, "temperature", "37")
                .add("GROUND", "G", 300, 200);
        t.wire("P1", "V", "U1", "+VS").wire("U1", "GND", "G", "GND");
        CircuitEngine e = new CircuitEngine(t.s, t.reg);
        e.solve();
        assertEquals(0.37, e.pinVoltage("U1", "VOUT"), 1e-3);       // 10 mV/°C
        e.setProperty("U1", "temperature", "80");
        e.solve();
        assertEquals(0.80, e.pinVoltage("U1", "VOUT"), 1e-3);
        // 3.3 V is below the 4 V minimum supply
        TestCircuit low = new TestCircuit().add("VCC", "P1", 0, 0, "voltage", "3.3").add("LM35", "U1", 200, 0).add("GROUND", "G", 300, 200);
        low.wire("P1", "V", "U1", "+VS").wire("U1", "GND", "G", "GND");
        CircuitEngine e2 = new CircuitEngine(low.s, low.reg);
        e2.solve();
        assertEquals(0, e2.pinVoltage("U1", "VOUT"), 1e-3);
        assertTrue(e2.drainWarnings().stream().anyMatch(w -> w.contains("4–30 V")));
    }

}
