package com.embedlab.circuit;

import com.embedlab.circuit.sim.CircuitEngine;
import com.embedlab.core.SimTime;
import com.embedlab.core.calc.Formulas;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class SensorTest {

    /** 5 V → 10 kΩ → node → sensor → GND. */
    private static double dividerWith(String type, String... kv) {
        TestCircuit t = new TestCircuit()
                .add("VCC", "P1", 0, 0, "voltage", "5")
                .add("RESISTOR", "R1", 100, 100, "resistance", "10k")
                .add(type, "S1", 300, 100, kv)
                .add("GROUND", "G", 400, 200);
        t.wire("P1", "V", "R1", "1").wire("R1", "2", "S1", "1").wire("S1", "2", "G", "GND");
        CircuitEngine e = new CircuitEngine(t.s, t.reg);
        e.solve();
        return e.pinVoltage("S1", "1");
    }

    @Test void ldrDivider() {
        // at 10 lux the LDR equals R10 = 10 kΩ → half the supply
        assertEquals(2.5, dividerWith("LDR", "lux", "10"), 1e-3);
        double r = Formulas.ldrResistance(10e3, 0.7, 1000);
        assertEquals(Formulas.dividerVout(5, 10e3, r), dividerWith("LDR", "lux", "1000"), 1e-3);
        assertTrue(dividerWith("LDR", "lux", "1000") < dividerWith("LDR", "lux", "1"), "brighter light → lower resistance → lower voltage");
    }

    @Test void ntcDivider() {
        assertEquals(2.5, dividerWith("NTC", "temperature", "25"), 1e-3);
        double r50 = Formulas.ntcResistance(10e3, 3950, 25, 50);
        assertEquals(Formulas.dividerVout(5, 10e3, r50), dividerWith("NTC", "temperature", "50"), 1e-3);
    }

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

    @Test void encoderQuadratureClockwise() {
        TestCircuit t = new TestCircuit()
                .add("VCC", "P1", 0, 0, "voltage", "3.3")
                .add("ENCODER", "ENC1", 200, 0)
                .add("GROUND", "G", 300, 200);
        t.rawWire(t.pin("P1", "V"), new com.embedlab.circuit.model.Schematic.Pt(220, 0), t.pin("ENC1", "+"));
        t.wire("ENC1", "GND", "G", "GND");
        CircuitEngine e = new CircuitEngine(t.s, t.reg);
        List<String> states = new ArrayList<>();
        e.addSolveListener(time -> {
            String s = (e.pinVoltage("ENC1", "CLK") > 1.6 ? "1" : "0") + (e.pinVoltage("ENC1", "DT") > 1.6 ? "1" : "0");
            if (states.isEmpty() || !states.get(states.size() - 1).equals(s)) states.add(s);
        });
        e.solve();
        e.setProperty("ENC1", "position", "1");
        e.advanceTo(20 * SimTime.MS);
        assertEquals(List.of("11", "01", "00", "10", "11"), states, "A leads B for clockwise rotation");
    }
}
