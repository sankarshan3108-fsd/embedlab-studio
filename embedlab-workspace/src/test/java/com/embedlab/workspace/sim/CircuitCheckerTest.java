package com.embedlab.workspace.sim;

import com.embedlab.workspace.boards.ArduinoBoard;
import com.embedlab.workspace.check.CircuitChecker;
import com.embedlab.workspace.check.CircuitChecker.Connection;
import com.embedlab.workspace.check.CircuitChecker.Part;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** Check my circuit on the Exp 1 reference (soil sensor, MOSFET low-side pump driver with flyback diode). */
class CircuitCheckerTest {

    static final List<Part> PARTS = List.of(new Part("ESP32_DEVKIT", 1, "ESP32 DevKit"), new Part("SOIL_MOISTURE", 1, "soil moisture sensor"),
            new Part("MOSFET_N", 1, "IRLZ44N MOSFET"), new Part("DIODE", 1, "1N4007 diode"), new Part("DC_PUMP", 1, "DC pump"),
            new Part("RESISTOR", 1, "220 Ω resistor"));

    static final List<Connection> REF = List.of(
            new Connection("SOIL_MOISTURE.AO", "ESP32.GPIO34", "", "Sensor AO → GPIO 34 (ADC)"),
            new Connection("SOIL_MOISTURE.VCC", "3V3", "", "Sensor VCC → 3.3 V"),
            new Connection("SOIL_MOISTURE.GND", "GND", "", "Sensor GND → GND"),
            new Connection("ESP32.GPIO25", "MOSFET_N.G", "R", "GPIO 25 → MOSFET gate through 220 Ω"),
            new Connection("MOSFET_N.S", "GND", "", "MOSFET source → GND"),
            new Connection("MOSFET_N.D", "DC_PUMP.-", "", "MOSFET drain → pump −"),
            new Connection("DC_PUMP.+", "VSUPPLY", "", "Pump + → supply +"),
            new Connection("DIODE.K", "DC_PUMP.+", "", "Diode cathode → pump +"),
            new Connection("DIODE.A", "DC_PUMP.-", "", "Diode anode → pump −"),
            new Connection("ESP32.GND", "GND", "", "ESP32 GND → common ground"));

    private Bench circuit(boolean diode, boolean gateResistor) {
        Bench b = new Bench().board("U1", ArduinoBoard.TYPE_ESP32, 0, 0, null, null, "static")
                .part("S1", "SOIL_MOISTURE", -300, 0).part("Q1", "MOSFET_N", 300, 100).part("M1", "DC_PUMP", 300, -100)
                .part("V1", "DC_SUPPLY", 500, 0, "voltage", "5").part("G", "GROUND", 300, 300)
                .net("AO", "S1.AO", "U1.GPIO34").net("V33", "S1.VCC", "U1.3V3").net("GND", "S1.GND", "U1.GND", "Q1.S", "V1.-", "G.GND")
                .net("DRAIN", "Q1.D", "M1.-").net("P5", "M1.+", "V1.+");
        if (gateResistor) b.part("R9", "RESISTOR", 150, 100, "resistance", "220").net("PWM", "U1.GPIO25", "R9.2").net("GATE", "R9.1", "Q1.G");
        else b.part("R9", "RESISTOR", 150, 200, "resistance", "220").net("PWM", "U1.GPIO25", "Q1.G");
        if (diode) b.part("D7", "DIODE", 450, -100).net("P5", "D7.K").net("DRAIN", "D7.A");
        return b;
    }

    @Test void correctCircuitPasses() {
        Bench b = circuit(true, true);
        CircuitChecker.Report r = new CircuitChecker(b.p.schematic, b.reg).check(PARTS, REF);
        assertTrue(r.passed(), r.findings().toString());
    }

    @Test void missingDiodeAndDirectGateAreExplained() {
        Bench b = circuit(false, false);
        CircuitChecker.Report r = new CircuitChecker(b.p.schematic, b.reg).check(PARTS, REF);
        assertFalse(r.passed());
        List<String> bad = r.findings().stream().filter(f -> !f.ok()).map(CircuitChecker.Finding::text).toList();
        assertTrue(bad.contains("Missing: 1N4007 diode — add it from the parts palette."), bad.toString());
        assertTrue(bad.stream().anyMatch(t -> t.startsWith("GPIO 25 → MOSFET gate through 220 Ω — connected directly")), bad.toString());
        assertTrue(bad.stream().anyMatch(t -> t.startsWith("Diode cathode → pump + — the diode is not in the circuit yet")), bad.toString());
        assertEquals(4, r.problems(), bad.toString());
    }

    @Test void unwiredSensorIsReported() {
        Bench b = circuit(true, true);
        b.p.schematic.labels.removeIf(l -> l.name.equals("AO"));
        CircuitChecker.Report r = new CircuitChecker(b.p.schematic, b.reg).check(PARTS, REF);
        assertTrue(r.findings().stream().anyMatch(f -> !f.ok() && f.text().equals(
                "Sensor AO → GPIO 34 (ADC) — not connected. Wire the soil sensor (AO) to the ESP32 (GPIO34).")), r.findings().toString());
    }
}
