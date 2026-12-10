package com.embedlab.workspace.sim;

import com.embedlab.circuit.api.ComponentModel;
import com.embedlab.circuit.erc.Erc;
import com.embedlab.circuit.netlist.NetlistBuilder;
import com.embedlab.circuit.parts.DisplayParts;
import com.embedlab.circuit.registry.ComponentRegistry;
import com.embedlab.circuit.sim.CircuitEngine;
import com.embedlab.core.SimTime;
import com.embedlab.core.Units;
import com.embedlab.workspace.examples.Examples;
import com.embedlab.workspace.io.PracticalIO;
import com.embedlab.workspace.model.Practical;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.*;

/** Every example practical is ERC-clean, compiles, and does what its description promises. */
@Timeout(value = 300, unit = TimeUnit.SECONDS)
class ExamplesTest {

    private final ComponentRegistry reg = ComponentRegistry.loadDefault();

    /** Runs an example: checks ERC, collects serial output of all boards, hands the engine to {@code check}. */
    private void run(String id, Consumer<Run> check) throws Exception {
        Practical p = Examples.byId(id).create(reg);
        List<Erc.Issue> erc = Erc.check(p.schematic, reg, NetlistBuilder.build(p.schematic, reg));
        assertTrue(erc.isEmpty(), id + " should pass the ERC without errors or warnings: " + erc);
        SimEnvironment env = new SimEnvironment(p);
        List<SimEnvironment.Report> reports = new CopyOnWriteArrayList<>();
        env.onReport(reports::add);
        java.util.Map<String, StringBuilder> serial = new java.util.concurrent.ConcurrentHashMap<>();
        env.serial().addListener(c -> {
            StringBuilder sb = serial.computeIfAbsent(c.device(), d -> new StringBuilder());
            synchronized (sb) { sb.append(c.text()); }
        });
        CircuitEngine e = new CircuitEngine(p.schematic, reg, env);
        try {
            e.solve();
            check.accept(new Run(e, env, serial));
            assertTrue(reports.stream().noneMatch(SimEnvironment.Report::error), id + ": " + reports);
        } finally {
            e.dispose();
        }
        PracticalIO.save(p, Path.of("target", "test-practicals", "example-" + id + ".embl"), null);
    }

    record Run(CircuitEngine e, SimEnvironment env, java.util.Map<String, StringBuilder> serial) {
        void until(double seconds) { e.advanceTo((long) (seconds * SimTime.S)); }
        /** Everything board {@code device} has printed so far. */
        String out(String device) {
            StringBuilder sb = serial.get(device);
            if (sb == null) return "";
            synchronized (sb) { return sb.toString(); }
        }
        String out() { return out("U1"); }
        double ledMa(String id) {
            ComponentModel m = e.model(id);
            return Units.parse(m.readouts(0).get(0).value()) * 1e3;
        }
        boolean lit(String id) { return ledMa(id) > 1; }
        String readout(String id, String label) {
            return e.model(id).readouts(0).stream().filter(r -> r.label().equals(label)).findFirst().orElseThrow().value();
        }
    }

    @Test void catalogue() {
        assertTrue(Examples.all().size() >= 7);
        for (Examples.Example x : Examples.all()) {
            assertFalse(x.topics().isEmpty(), x.id());
            Practical p = x.create(reg);
            assertFalse(p.sources.isEmpty(), x.id());
            assertTrue(p.schematic.components.stream().anyMatch(c -> c.props.containsKey("program")), x.id());
        }
        StringBuilder issues = new StringBuilder();
        for (Examples.Example x : Examples.all()) {
            Practical p = x.create(reg);
            for (Erc.Issue i : Erc.check(p.schematic, reg, NetlistBuilder.build(p.schematic, reg)))
                issues.append(x.id()).append(": ").append(i).append('\n');
        }
        assertEquals("", issues.toString(), "examples must pass the ERC cleanly");
    }

    @Test void trafficLightCyclesAfterTheButton() throws Exception {
        run("traffic-light", r -> {
            r.until(0.3);
            assertTrue(r.lit("D3") && !r.lit("D1") && !r.lit("D4") && r.lit("D5"), "cars green, don't walk");
            r.e().press("SW1", true);
            r.until(0.4);
            r.e().press("SW1", false);
            r.until(1.5);
            assertTrue(r.lit("D3"), "green stays for the minimum time");
            r.until(2.5);
            assertTrue(r.lit("D2") && !r.lit("D3"), "amber after the minimum green");
            r.until(3.5);
            assertTrue(r.lit("D1") && r.lit("D4") && !r.lit("D5"), "cars red, walk");
            assertTrue(r.out().contains("state 2"), r.out());
        });
    }

    @Test void thermometerShowsTemperatureOnTheLcd() throws Exception {
        run("thermometer", r -> {
            r.until(1.2);
            var lcd = (DisplayParts.Lcd1602.M) r.e().model("LCD1");
            assertEquals("Thermometer     ", lcd.line(0));
            String l1 = lcd.line(1);
            assertTrue(l1.startsWith("T=") && l1.contains(" C OK"), l1);
            double t = Double.parseDouble(l1.substring(2, l1.indexOf(" C")));
            assertEquals(25.0, t, 0.3, l1);
            assertFalse(r.lit("D1"), "no alarm at 25 °C");
        });
    }

    @Test void parkingSensorMeasuresDistance() throws Exception {
        run("parking-sensor", r -> {
            r.until(0.5);
            String out = r.out();
            int i = out.lastIndexOf("cm:");
            assertTrue(i >= 0, out);
            int cm = Integer.parseInt(out.substring(i + 3).trim().split("\\s+")[0]);
            assertEquals(50, cm, 1, out);
            assertTrue(r.lit("D2") && !r.lit("D1") && !r.lit("D3"), "amber: 30–100 cm");
        });
    }

    @Test void dataLoggerStoresAndDumpsRecords() throws Exception {
        run("data-logger", r -> {
            r.until(1.3);
            String out = r.out();
            assertTrue(out.split("light:", -1).length - 1 >= 2, out);
            assertTrue(r.env().serial().send("U1", 0, "d"));
            r.until(1.6);
            String after = r.out();
            assertTrue(after.contains("record,light,temp"), after);
            // temperature 25 °C at 3.3 V: 0.25 V → code 310 → 310 × 330 / 4096 = 24
            assertTrue(after.contains("0,") && after.contains(",24"), after);
        });
    }

    @Test void motorTurnsAndReverses() throws Exception {
        run("motor-control", r -> {
            r.until(0.4);
            String speed = r.readout("M1", "Speed");
            double rpm = Double.parseDouble(speed.split(" ")[0]);
            assertTrue(rpm > 500, speed + " | M1 " + r.e().model("M1").readouts(0) + " | DRV " + r.e().model("DRV").readouts(0) + " | out " + r.out());
            boolean cw = speed.contains("(clockwise)");
            r.e().press("SW1", true);
            r.until(0.5);
            r.e().press("SW1", false);
            r.until(1.0);
            String speed2 = r.readout("M1", "Speed");
            assertNotEquals(cw, speed2.contains("(clockwise)"), speed + " → " + speed2);
        });
    }

    @Test void canNodesExchangeTheReading() throws Exception {
        run("can-nodes", r -> {
            r.until(0.06);
            assertTrue(r.out("U1").contains("sent "), r.out("U1"));
            assertTrue(r.out("U2").contains("0x100 value"), "U2: " + r.out("U2"));
        });
    }

    @Test void mcs51ChaserMovesTheLight() throws Exception {
        run("mcs51-chaser", r -> {
            r.until(0.025);
            assertTrue(r.lit("D1") && !r.lit("D2"), "first LED on");
            r.until(0.075);
            assertTrue(r.lit("D2") && !r.lit("D1"), "second LED after 50 ms");
        });
    }
}
