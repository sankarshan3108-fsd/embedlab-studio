package com.embedlab.workspace.sim;

import com.embedlab.circuit.api.PinDef;
import com.embedlab.circuit.model.Schematic;
import com.embedlab.circuit.model.Schematic.PlacedComponent;
import com.embedlab.circuit.model.Schematic.Pt;
import com.embedlab.circuit.netlist.Geometry;
import com.embedlab.circuit.parts.LedState;
import com.embedlab.circuit.registry.ComponentRegistry;
import com.embedlab.core.SimTime;
import com.embedlab.workspace.io.PracticalIO;
import com.embedlab.workspace.model.Practical;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Phase 2 acceptance: build an LED + resistor + switch circuit, save it, "close the app" (drop all objects),
 * reopen the file, and run it.
 */
class Phase2AcceptanceTest {

    private final ComponentRegistry reg = ComponentRegistry.loadDefault();

    private Pt pin(Schematic s, String id, String pin) {
        PlacedComponent c = s.component(id).orElseThrow();
        PinDef p = reg.get(c.type).pins(c).stream().filter(x -> x.name().equals(pin)).findFirst().orElseThrow();
        return Geometry.pinWorld(c, p);
    }

    private void wire(Schematic s, String a, String pa, String b, String pb) {
        Pt p1 = pin(s, a, pa), p2 = pin(s, b, pb);
        List<Pt> pts = p1.x == p2.x || p1.y == p2.y ? List.of(p1, p2) : List.of(p1, new Pt(p1.x, p2.y), p2);
        s.wires.add(new Schematic.Wire("wire-" + (s.wires.size() + 1), pts));
    }

    @Test void buildSaveReopenRun(@TempDir Path dir) throws Exception {
        Practical p = new Practical();
        p.title = "LED with switch";
        Schematic s = p.schematic;
        s.components.add(comp("V1", "DC_SUPPLY", 0, 0, "voltage", "5"));
        s.components.add(comp("SW1", "SWITCH", 100, -40));
        s.components.add(comp("R1", "RESISTOR", 220, -40, "resistance", "330"));
        s.components.add(comp("D1", "LED", 340, -40, "color", "green"));
        s.components.add(comp("GND1", "GROUND", 0, 80));
        wire(s, "V1", "+", "SW1", "1");
        wire(s, "SW1", "2", "R1", "1");
        wire(s, "R1", "2", "D1", "A");
        wire(s, "D1", "K", "GND1", "GND");
        wire(s, "V1", "-", "GND1", "GND");

        Path file = dir.resolve("led-switch.embl");
        PracticalIO.save(p, file, null);
        // keep a copy in the module's build folder for UI smoke checks (removed by mvn clean)
        PracticalIO.save(p, Path.of("target", "test-practicals", "led-switch.embl"), null);
        p = null;
        s = null;   // "close the app"

        Practical reopened = PracticalIO.load(file).practical();
        assertEquals("LED with switch", reopened.title);
        assertEquals(5, reopened.schematic.components.size());
        assertEquals(5, reopened.schematic.wires.size());

        SimulationRunner runner = new SimulationRunner(reopened.schematic, reg);
        try {
            runner.setSpeed(0);
            runner.step(10 * SimTime.MS);
            waitFor(runner, 10 * SimTime.MS);
            assertEquals(0.0, ((LedState) runner.engine().model("D1")).averageCurrent(runner.simTime()), 1e-6, "switch open: LED off");

            runner.post(e -> e.press("SW1", true));
            runner.post(e -> e.press("SW1", false));
            runner.step(200 * SimTime.MS);
            waitFor(runner, 210 * SimTime.MS);
            // green LED: Vth = 2.2 − 0.2 = 2.0 V, Rs = 10 Ω → I = (5 − 2.0)/(330 + 10 + 0.06) = 8.82 mA
            double expected = (5 - 2.0) / (330 + 10 + 0.01 + 0.05);
            double avg = ((LedState) runner.engine().model("D1")).averageCurrent(runner.simTime());
            assertEquals(expected, avg, 0.05e-3, "average LED current after 200 ms (τ = 20 ms, 10 time constants)");
        } finally {
            runner.stop();
        }
    }

    /** The circuit a student tested by hand: 5 V → push-button (default NO) → 220 Ω → red LED → GND = 13.9 mA. */
    @Test void pushButtonLedMatchesManualTest() throws Exception {
        Practical p = new Practical();
        p.title = "LED with push-button";
        Schematic s = p.schematic;
        s.components.add(comp("V1", "DC_SUPPLY", 0, 0, "voltage", "5"));
        s.components.add(comp("B1", "PUSH_BUTTON", 100, -40));          // no contact property: default applies
        s.components.add(comp("R1", "RESISTOR", 220, -40, "resistance", "220"));
        s.components.add(comp("D1", "LED", 340, -40, "color", "red"));
        s.components.add(comp("GND1", "GROUND", 0, 80));
        wire(s, "V1", "+", "B1", "1");
        wire(s, "B1", "2", "R1", "1");
        wire(s, "R1", "2", "D1", "A");
        wire(s, "D1", "K", "GND1", "GND");
        wire(s, "V1", "-", "GND1", "GND");
        PracticalIO.save(p, Path.of("target", "test-practicals", "led-button.embl"), null);

        var engine = new com.embedlab.circuit.sim.CircuitEngine(PracticalIO.load(Path.of("target", "test-practicals", "led-button.embl")).practical().schematic, reg);
        engine.advanceTo(SimTime.MS);
        assertEquals(0.0, ((LedState) engine.model("D1")).averageCurrent(engine.now()), 1e-6, "released: LED off");
        engine.press("B1", true);
        engine.advanceTo(300 * SimTime.MS);
        // (5 − 1.8) / (220 + 10 + 0.01 + 0.05) = 13.9 mA
        assertEquals(13.9e-3, ((LedState) engine.model("D1")).averageCurrent(engine.now()), 0.05e-3);
    }

    private static void waitFor(SimulationRunner r, long simNs) throws InterruptedException {
        long deadline = System.currentTimeMillis() + 5000;
        while (r.simTime() < simNs && System.currentTimeMillis() < deadline) Thread.sleep(5);
        Thread.sleep(20);
        assertTrue(r.simTime() >= simNs, "simulation did not reach " + simNs + " ns");
    }

    private static PlacedComponent comp(String id, String type, int x, int y, String... kv) {
        PlacedComponent c = new PlacedComponent(id, type, x, y);
        for (int i = 0; i + 1 < kv.length; i += 2) c.props.put(kv[i], kv[i + 1]);
        return c;
    }
}
