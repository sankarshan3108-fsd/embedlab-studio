package com.embedlab.circuit;

import com.embedlab.circuit.erc.Erc;
import com.embedlab.circuit.netlist.NetlistBuilder;
import com.embedlab.circuit.sim.CircuitEngine;
import com.embedlab.core.SimTime;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** The 25CS211 parts behave as their datasheets say, and the lab ERC rules fire where they should. */
class LabPartsTest {

    private static CircuitEngine run(TestCircuit t) {
        CircuitEngine e = new CircuitEngine(t.s, t.reg);
        e.solve();
        return e;
    }

    private static TestCircuit supplied(double v) {
        return new TestCircuit().add("DC_SUPPLY", "V1", 0, 0, "voltage", String.valueOf(v)).add("GROUND", "G", 0, 300);
    }

    @Test void soilMoistureDryIsHighVoltage() {
        TestCircuit t = supplied(3.3).add("SOIL_MOISTURE", "S1", 200, 0, "moisture", "0")
                .net("VCC", "V1.+", "S1.VCC").net("GND", "V1.-", "S1.GND", "G.GND");
        CircuitEngine e = run(t);
        assertEquals(3.3 * 0.85, e.pinVoltage("S1", "AO"), 0.01, "dry soil: 2.8 V");
        e.setProperty("S1", "moisture", "100");
        e.solve();
        assertEquals(3.3 * 0.30, e.pinVoltage("S1", "AO"), 0.01, "wet soil: 1.0 V");
    }

    @Test void tmp36OffsetAndSlope() {
        TestCircuit t = supplied(3.3).add("TMP36", "U1", 200, 0, "temperature", "25")
                .net("VCC", "V1.+", "U1.+VS").net("GND", "V1.-", "U1.GND", "G.GND");
        CircuitEngine e = run(t);
        assertEquals(0.750, e.pinVoltage("U1", "VOUT"), 1e-3);
        e.setProperty("U1", "temperature", "8");
        e.solve();
        assertEquals(0.580, e.pinVoltage("U1", "VOUT"), 1e-3);
    }

    @Test void irlz44nSwitchesALowSideLoadFrom3V3() {
        TestCircuit t = supplied(5).add("DC_SUPPLY", "V2", 400, 0, "voltage", "3.3").add("RESISTOR", "RL", 200, -100, "resistance", "10")
                .add("MOSFET_N", "Q1", 200, 100)
                .net("P5", "V1.+", "RL.1").net("DRAIN", "RL.2", "Q1.D").net("GATE", "V2.+", "Q1.G")
                .net("GND", "V1.-", "V2.-", "Q1.S", "G.GND");
        CircuitEngine e = run(t);
        assertTrue(e.pinVoltage("Q1", "D") < 0.05, "on: V_DS = " + e.pinVoltage("Q1", "D"));
        e.setProperty("V2", "voltage", "0");
        e.solve();
        assertTrue(e.pinVoltage("Q1", "D") > 4.9, "off");
    }

    @Test void npnSaturatesWithEnoughBaseCurrent() {
        TestCircuit t = supplied(5).add("RESISTOR", "RC", 200, -100, "resistance", "1k").add("RESISTOR", "RB", 100, 100, "resistance", "4.7k")
                .add("DC_SUPPLY", "V2", 400, 0, "voltage", "3.3").add("NPN", "Q1", 200, 100)
                .net("P5", "V1.+", "RC.1").net("COL", "RC.2", "Q1.C").net("IN", "V2.+", "RB.1").net("BASE", "RB.2", "Q1.B")
                .net("GND", "V1.-", "V2.-", "Q1.E", "G.GND");
        CircuitEngine e = run(t);
        assertEquals(0.2, e.pinVoltage("Q1", "C"), 0.05, "saturated");
        e.setProperty("V2", "voltage", "0");
        e.solve();
        assertTrue(e.pinVoltage("Q1", "C") > 4.9, "cut off");
    }

    @Test void batteryVoltageFollowsCharge() {
        TestCircuit t = new TestCircuit().add("BATTERY", "B1", 0, 0, "charge", "100").add("RESISTOR", "R1", 200, 0, "resistance", "100k")
                .add("RESISTOR", "R2", 200, 200, "resistance", "100k").add("GROUND", "G", 0, 300)
                .net("BAT", "B1.+", "R1.1").net("MID", "R1.2", "R2.1").net("GND", "B1.-", "R2.2", "G.GND");
        CircuitEngine e = run(t);
        assertEquals(2.1, e.pinVoltage("R1", "2"), 0.01, "4.2 V halved by the divider");
        e.setProperty("B1", "charge", "0");
        e.solve();
        assertEquals(1.5, e.pinVoltage("R1", "2"), 0.01);
    }

    @Test void pulseGeneratorSendsTheRequestedCount() {
        TestCircuit t = new TestCircuit().add("PULSE_GEN", "P1", 0, 0, "frequency", "100", "count", "3").add("GROUND", "G", 0, 200)
                .net("GND", "P1.GND", "G.GND");
        CircuitEngine e = run(t);
        List<Boolean> levels = new ArrayList<>();
        e.addSolveListener(time -> {
            boolean h = e.pinVoltage("P1", "OUT") > 1.6;
            if (levels.isEmpty() || levels.get(levels.size() - 1) != h) levels.add(h);
        });
        e.advanceTo(200 * SimTime.MS);
        assertEquals(3, levels.stream().filter(b -> b).count(), "3 pulses then stop: " + levels);
    }

    @Test void vibrationSensorRestsAtHalfSupplyAndShakes() {
        TestCircuit t = supplied(3.3).add("VIBRATION", "S1", 200, 0, "amplitude", "0", "noise", "0")
                .net("VCC", "V1.+", "S1.VCC").net("GND", "V1.-", "S1.GND", "G.GND");
        CircuitEngine e = run(t);
        e.advanceTo(10 * SimTime.MS);
        assertEquals(1.65, e.pinVoltage("S1", "AO"), 0.01);
        e.press("S1", true);
        e.press("S1", false);
        double max = 0;
        for (int i = 0; i < 100; i++) {
            e.advanceTo(e.now() + SimTime.MS);
            max = Math.max(max, Math.abs(e.pinVoltage("S1", "AO") - 1.65));
        }
        assertTrue(max > 0.8, "shake burst: " + max);
    }

    @Test void bmp280CompensationRoundTrips() {
        for (double tc : new double[]{-10, 4.5, 25, 60}) {
            long raw = com.embedlab.circuit.parts.LabPartsAccess.bmpRawTemp(tc);
            assertEquals(tc, com.embedlab.circuit.parts.LabPartsAccess.bmpTemp(raw), 0.01);
        }
        long rt = com.embedlab.circuit.parts.LabPartsAccess.bmpRawTemp(25);
        long rp = com.embedlab.circuit.parts.LabPartsAccess.bmpRawPress(101325, rt);
        assertEquals(101325, com.embedlab.circuit.parts.LabPartsAccess.bmpPress(rp, rt), 2.0);
    }

    // ------------------------------------------------------------------ ERC

    private static List<Erc.Issue> erc(TestCircuit t) { return Erc.check(t.s, t.reg, NetlistBuilder.build(t.s, t.reg)); }

    @Test void ercMissingI2cPullUps() {
        TestCircuit t = new TestCircuit().add("BMP280", "S1", 0, 0).add("DC_SUPPLY", "V1", 300, 0, "voltage", "3.3").add("GROUND", "G", 0, 300)
                .net("SDA", "S1.SDA").net("SCL", "S1.SCL").net("VCC", "V1.+", "S1.VCC").net("GND", "V1.-", "S1.GND", "G.GND");
        assertTrue(erc(t).stream().anyMatch(i -> i.message().contains("no pull-up")), erc(t).toString());
        t.add("RESISTOR", "R1", 200, -200, "resistance", "4.7k").add("RESISTOR", "R2", 200, -300, "resistance", "4.7k")
                .net("SDA", "R1.1").net("SCL", "R2.1").net("VCC", "R1.2", "R2.2");
        assertTrue(erc(t).stream().noneMatch(i -> i.message().contains("no pull-up")), erc(t).toString());
    }

    @Test void ercPumpWithoutFlybackDiode() {
        TestCircuit t = supplied(5).add("DC_PUMP", "M1", 200, 0).add("MOSFET_N", "Q1", 200, 200)
                .net("P5", "V1.+", "M1.+").net("DRAIN", "M1.-", "Q1.D").net("GND", "V1.-", "Q1.S", "G.GND");
        assertTrue(erc(t).stream().anyMatch(i -> i.message().contains("flyback")), erc(t).toString());
        t.add("DIODE", "D1", 400, 0).net("P5", "D1.K").net("DRAIN", "D1.A");
        assertTrue(erc(t).stream().noneMatch(i -> i.message().contains("flyback")), erc(t).toString());
    }
}
