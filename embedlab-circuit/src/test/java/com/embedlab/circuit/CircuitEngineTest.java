package com.embedlab.circuit;

import com.embedlab.circuit.erc.Erc;
import com.embedlab.circuit.model.Schematic;
import com.embedlab.circuit.model.Schematic.Pt;
import com.embedlab.circuit.netlist.Netlist;
import com.embedlab.circuit.netlist.NetlistBuilder;
import com.embedlab.circuit.render.SchematicRenderer;
import com.embedlab.circuit.sim.CircuitEngine;
import com.embedlab.circuit.sim.NetState;
import com.embedlab.core.SimTime;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class CircuitEngineTest {

    /** 5 V supply → switch → 220 Ω → red LED → GND. */
    static TestCircuit ledSwitchCircuit(boolean closed) {
        TestCircuit t = new TestCircuit()
                .add("DC_SUPPLY", "V1", 0, 0, "voltage", "5")
                .add("SWITCH", "SW1", 100, -40, "closed", Boolean.toString(closed))
                .add("RESISTOR", "R1", 220, -40, "resistance", "220")
                .add("LED", "D1", 340, -40, "color", "red")
                .add("GROUND", "GND1", 0, 80);
        t.wire("V1", "+", "SW1", "1").wire("SW1", "2", "R1", "1").wire("R1", "2", "D1", "A")
                .wire("D1", "K", "GND1", "GND").wire("V1", "-", "GND1", "GND");
        return t;
    }

    @Test void netlistRules() {
        TestCircuit t = ledSwitchCircuit(false);
        Netlist nl = NetlistBuilder.build(t.s, t.reg);
        assertTrue(nl.hasGround());
        assertEquals(0, nl.netOf("GND1", "GND"));
        assertEquals(0, nl.netOf("V1", "-"));
        assertEquals(0, nl.netOf("D1", "K"));
        assertEquals(nl.netOf("V1", "+"), nl.netOf("SW1", "1"));
        assertNotEquals(nl.netOf("SW1", "1"), nl.netOf("SW1", "2"));
        assertEquals("GND", nl.netName(0));
    }

    @Test void crossingWiresDoNotConnectButTJunctionsDo() {
        TestCircuit t = new TestCircuit();
        t.rawWire(new Pt(0, 0), new Pt(100, 0));      // horizontal
        t.rawWire(new Pt(50, -50), new Pt(50, 50));   // crosses in the middle: no connection
        t.rawWire(new Pt(80, 0), new Pt(80, 60));     // T-junction at (80,0): connects
        Netlist nl = NetlistBuilder.build(t.s, t.reg);
        assertNotEquals(nl.netOfWire("W1"), nl.netOfWire("W2"));
        assertEquals(nl.netOfWire("W1"), nl.netOfWire("W3"));
        assertTrue(nl.junctions().containsKey(new Pt(80, 0)));
        assertFalse(nl.junctions().containsKey(new Pt(50, 0)));
    }

    @Test void netLabelsAndRailsConnectWithoutWires() {
        TestCircuit t = new TestCircuit()
                .add("VCC", "P1", 0, 0, "voltage", "5")
                .add("VCC", "P2", 200, 0, "voltage", "5")
                .add("RESISTOR", "R1", 100, 100);
        t.s.labels.add(new Schematic.NetLabel("L1", "SIG", 60, 100));
        t.s.labels.add(new Schematic.NetLabel("L2", "SIG", 300, 300));
        t.rawWire(new Pt(300, 300), new Pt(400, 300));
        t.rawWire(t.pin("R1", "1"), new Pt(40, 100));   // ends on the label's segment? label at (60,100) lies on it
        Netlist nl = NetlistBuilder.build(t.s, t.reg);
        assertEquals(nl.netOf("P1", "V"), nl.netOf("P2", "V"));
        assertEquals("+5V", nl.netName(nl.netOf("P1", "V")));
        assertEquals(nl.netOfWire("W1"), nl.netOfWire("W2"));
    }

    @Test void ledCurrentMatchesHandCalculation() {
        TestCircuit t = ledSwitchCircuit(true);
        CircuitEngine e = new CircuitEngine(t.s, t.reg);
        e.solve();
        // LED model: Vth = 2.0 − 0.020·10 = 1.8 V, Rs = 10 Ω; supply 10 mΩ; switch 50 mΩ
        double expected = (5 - 1.8) / (220 + 10 + 0.01 + 0.05);
        double vR = e.pinVoltage("R1", "1") - e.pinVoltage("R1", "2");
        assertEquals(expected, vR / 220, 1e-6);
        assertEquals(13.9e-3, expected, 0.05e-3);
        // LED forward voltage ≈ 1.8 + 0.0139·10 = 1.94 V
        assertEquals(1.94, e.pinVoltage("D1", "A") - e.pinVoltage("D1", "K"), 0.01);
    }

    @Test void switchTurnsLedOnAndOff() {
        TestCircuit t = ledSwitchCircuit(false);
        CircuitEngine e = new CircuitEngine(t.s, t.reg);
        e.advanceTo(SimTime.MS);
        assertEquals(0, (e.pinVoltage("R1", "1") - e.pinVoltage("R1", "2")) / 220, 1e-6);
        e.press("SW1", true);
        e.press("SW1", false);
        e.advanceTo(30 * SimTime.MS);
        assertTrue((e.pinVoltage("R1", "1") - e.pinVoltage("R1", "2")) / 220 > 0.013);
        // the open switch output is floating before the switch closes? After closing it is driven:
        assertFalse(e.pinState("R1", "1").floating());
    }

    @Test void floatingNetIsZ() {
        TestCircuit t = ledSwitchCircuit(false);
        t.add("PROBE", "P1", 160, -100);
        t.wire("SW1", "2", "P1", "P");
        CircuitEngine e = new CircuitEngine(t.s, t.reg);
        e.solve();
        // SW1.2 connects only through R1 and the LED (off) — the LED off-leakage is below the anchoring threshold
        NetState st = e.pinState("P1", "P");
        assertTrue(st.floating(), "open switch output should be floating, got " + st);
    }

    @Test void dividerAndPotentiometer() {
        TestCircuit t = new TestCircuit()
                .add("VCC", "P1", 0, 0, "voltage", "5")
                .add("POTENTIOMETER", "RV1", 100, 100, "resistance", "10k", "position", "30")
                .add("GROUND", "G", 200, 200);
        t.wire("P1", "V", "RV1", "A").wire("RV1", "B", "G", "GND");
        CircuitEngine e = new CircuitEngine(t.s, t.reg);
        e.solve();
        // wiper at 30 % from A: Vw = 5 · (1 − 0.3) = 3.5 V (unloaded)
        assertEquals(3.5, e.pinVoltage("RV1", "W"), 1e-3);
        e.setProperty("RV1", "position", "80");
        e.solve();
        assertEquals(1.0, e.pinVoltage("RV1", "W"), 1e-3);
    }

    @Test void capacitorChargesWithRcTimeConstant() {
        TestCircuit t = new TestCircuit()
                .add("VCC", "P1", 0, 0, "voltage", "5")
                .add("RESISTOR", "R1", 100, 100, "resistance", "10k")
                .add("CAPACITOR", "C1", 300, 100, "capacitance", "10u")
                .add("GROUND", "G", 400, 200);
        t.wire("P1", "V", "R1", "1").wire("R1", "2", "C1", "1").wire("C1", "2", "G", "GND");
        CircuitEngine e = new CircuitEngine(t.s, t.reg);
        e.setAnalogStep(20 * SimTime.US);
        e.solve();
        assertEquals(0, e.pinVoltage("C1", "1"), 0.05);
        e.advanceTo(100 * SimTime.MS);   // τ = 10 kΩ · 10 µF = 100 ms → 63.2 %
        assertEquals(5 * 0.632, e.pinVoltage("C1", "1"), 0.03);
        e.advanceTo(500 * SimTime.MS);   // 5τ → 99.3 %
        assertEquals(5 * 0.993, e.pinVoltage("C1", "1"), 0.03);
    }

    @Test void buttonBounceProducesTransitionsThenSettles() {
        TestCircuit t = new TestCircuit()
                .add("VCC", "P1", 0, 0, "voltage", "5")
                .add("RESISTOR", "R1", 100, 100, "resistance", "10k")
                .add("PUSH_BUTTON", "B1", 300, 100, "bounce", "true", "bounceMs", "5")
                .add("GROUND", "G", 400, 200);
        t.wire("P1", "V", "R1", "1").wire("R1", "2", "B1", "1").wire("B1", "2", "G", "GND");
        CircuitEngine e = new CircuitEngine(t.s, t.reg);
        int[] edges = {0};
        double[] last = {Double.NaN};
        e.addSolveListener(time -> {
            double v = e.pinVoltage("B1", "1");
            if (!Double.isNaN(last[0]) && (v > 2.5) != (last[0] > 2.5)) edges[0]++;
            last[0] = v;
        });
        e.advanceTo(SimTime.MS);
        assertEquals(5, e.pinVoltage("B1", "1"), 0.01);   // pulled up, button open
        e.press("B1", true);
        e.advanceTo(20 * SimTime.MS);
        assertTrue(edges[0] >= 5, "expected bounce edges, got " + edges[0]);
        assertEquals(0, e.pinVoltage("B1", "1"), 0.01);   // settled pressed
    }

    @Test void supplyCurrentLimitOnShort() {
        TestCircuit t = new TestCircuit()
                .add("DC_SUPPLY", "V1", 0, 0, "voltage", "5", "ilimit", "0.5")
                .add("RESISTOR", "R1", 100, 0, "resistance", "1")
                .add("GROUND", "G", 0, 100);
        t.wire("V1", "+", "R1", "1").wire("R1", "2", "G", "GND").wire("V1", "-", "G", "GND");
        CircuitEngine e = new CircuitEngine(t.s, t.reg);
        e.solve();
        // 5 V across 1 Ω would be 5 A → limited to 0.5 A → 0.5 V
        assertEquals(0.5, e.pinVoltage("R1", "1"), 1e-3);
        // a short keeps limiting: after 0.2 s it is reported as a possible short circuit (brief inrush is not)
        e.advanceTo(300 * com.embedlab.core.SimTime.MS);
        assertTrue(e.drainWarnings().stream().anyMatch(w -> w.contains("current-limiting") && w.contains("possible short circuit")));
    }

    @Test void ledWithoutResistorBurnsAndErcWarns() {
        TestCircuit t = new TestCircuit()
                .add("DC_SUPPLY", "V1", 0, 0, "voltage", "5")
                .add("SWITCH", "SW1", 100, -40, "closed", "true")
                .add("LED", "D1", 220, -40)
                .add("GROUND", "G", 0, 80);
        t.wire("V1", "+", "SW1", "1").wire("SW1", "2", "D1", "A").wire("D1", "K", "G", "GND").wire("V1", "-", "G", "GND");
        Netlist nl = NetlistBuilder.build(t.s, t.reg);
        List<Erc.Issue> issues = Erc.check(t.s, t.reg, nl);
        assertTrue(issues.stream().anyMatch(i -> i.message().contains("no current-limiting resistor")), issues.toString());
        CircuitEngine e = new CircuitEngine(t.s, t.reg);
        e.solve();
        assertTrue(e.drainWarnings().stream().anyMatch(w -> w.contains("burnt out")));
    }

    @Test void ercFindsCommonMistakes() {
        TestCircuit t = new TestCircuit()
                .add("DC_SUPPLY", "V1", 0, 0, "voltage", "5")
                .add("RESISTOR", "R1", 200, 0);
        t.wire("V1", "+", "R1", "1");
        List<Erc.Issue> issues = Erc.check(t.s, t.reg, NetlistBuilder.build(t.s, t.reg));
        assertTrue(issues.stream().anyMatch(i -> i.message().contains("R1.2") && i.message().contains("not connected")), issues.toString());

        // a supply output wired straight to ground
        TestCircuit s = new TestCircuit().add("VCC", "P1", 0, 0).add("GROUND", "G", 0, 100);
        s.wire("P1", "V", "G", "GND");
        assertTrue(Erc.check(s.s, s.reg, NetlistBuilder.build(s.s, s.reg)).stream()
                .anyMatch(i -> i.severity() == Erc.Severity.ERROR && i.message().contains("Short circuit")));

        // the good LED circuit has no LED warning and no errors
        TestCircuit ok = ledSwitchCircuit(true);
        List<Erc.Issue> okIssues = Erc.check(ok.s, ok.reg, NetlistBuilder.build(ok.s, ok.reg));
        assertTrue(okIssues.stream().noneMatch(i -> i.severity() == Erc.Severity.ERROR), okIssues.toString());
        assertTrue(okIssues.stream().noneMatch(i -> i.message().contains("current-limiting")), okIssues.toString());
    }

    @Test void multimeterModes() {
        TestCircuit t = new TestCircuit()
                .add("RESISTOR", "R1", 100, 0, "resistance", "4.7k")
                .add("MULTIMETER", "M1", 100, 200, "mode", "Ω")
                .add("GROUND", "G", 0, 300);
        t.wire("R1", "2", "M1", "IN").wire("R1", "1", "M1", "COM").wire("M1", "COM", "G", "GND");
        CircuitEngine e = new CircuitEngine(t.s, t.reg);
        e.solve();
        var r = e.model("M1").readouts(0).get(0).value();
        assertEquals("4.7 kΩ", r);
    }

    @Test void svgExport() {
        String svg = SchematicRenderer.toSvg(ledSwitchCircuit(false).s, new TestCircuit().reg,
                NetlistBuilder.build(ledSwitchCircuit(false).s, new TestCircuit().reg));
        assertTrue(svg.startsWith("<?xml"));
        assertTrue(svg.contains("<svg") && svg.contains("D1") && svg.contains("R1"));
    }
}
