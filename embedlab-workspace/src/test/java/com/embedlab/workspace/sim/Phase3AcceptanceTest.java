package com.embedlab.workspace.sim;

import com.embedlab.circuit.api.PinDef;
import com.embedlab.circuit.model.Schematic;
import com.embedlab.circuit.model.Schematic.PlacedComponent;
import com.embedlab.circuit.model.Schematic.Pt;
import com.embedlab.circuit.netlist.Geometry;
import com.embedlab.circuit.registry.ComponentRegistry;
import com.embedlab.clang.ast.Ast;
import com.embedlab.core.SimTime;
import com.embedlab.workspace.boards.VmcuBoardModel;
import com.embedlab.workspace.io.PracticalIO;
import com.embedlab.workspace.model.Practical;
import com.embedlab.workspace.model.StimulusScript;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Phase 3 acceptance: a student-built practical blinks an LED and reads a button with an interrupt
 * (the record export is checked in RecordPdfTest).
 */
@Timeout(value = 60, unit = TimeUnit.SECONDS)
class Phase3AcceptanceTest {

    static final String PROGRAM = """
            #include <Arduino.h>

            volatile int presses = 0;

            void onPress(void) {
                presses++;
                digitalWrite(PB4, !digitalRead(PB4));
            }

            void setup() {
                pinMode(PB3, OUTPUT);
                pinMode(PB4, OUTPUT);
                pinMode(PC13, INPUT_PULLUP);
                attachInterrupt(digitalPinToInterrupt(PC13), onPress, FALLING);
            }

            void loop() {
                digitalWrite(PB3, HIGH);
                delay(100);
                digitalWrite(PB3, LOW);
                delay(100);
            }
            """;

    private final ComponentRegistry reg = ComponentRegistry.loadDefault();

    private Pt pin(Schematic s, String id, String pin) {
        PlacedComponent c = s.component(id).orElseThrow();
        PinDef p = reg.get(c.type).pins(c).stream().filter(x -> x.name().equals(pin)).findFirst().orElseThrow();
        return Geometry.pinWorld(c, p);
    }

    private void wire(Schematic s, String a, String pa, String b, String pb, boolean horizontalFirst) {
        Pt p1 = pin(s, a, pa), p2 = pin(s, b, pb);
        List<Pt> pts = p1.x == p2.x || p1.y == p2.y ? List.of(p1, p2)
                : horizontalFirst ? List.of(p1, new Pt(p2.x, p1.y), p2) : List.of(p1, new Pt(p1.x, p2.y), p2);
        s.wires.add(new Schematic.Wire("wire-" + (s.wires.size() + 1), pts));
    }

    private static PlacedComponent comp(String id, String type, int x, int y, String... kv) {
        PlacedComponent c = new PlacedComponent(id, type, x, y);
        for (int i = 0; i + 1 < kv.length; i += 2) c.props.put(kv[i], kv[i + 1]);
        return c;
    }

    Practical buildPractical() {
        Practical p = new Practical();
        p.title = "Blink and button interrupt";
        p.sources.add(new Practical.SourceFile("main.c", "c", PROGRAM));
        Schematic s = p.schematic;
        s.components.add(comp("U1", "VMCU_BOARD", 0, 0, "program", "main.c", "clock", "16"));
        s.components.add(comp("R1", "RESISTOR", 300, -90, "resistance", "330"));   // PB3 at (190,-90)
        s.components.add(comp("D1", "LED", 420, -90, "color", "red"));
        s.components.add(comp("SW1", "PUSH_BUTTON", 160, 300));                     // PC13 at (110,190)
        s.components.add(comp("GND1", "GROUND", 560, 380));
        wire(s, "U1", "PB3", "R1", "1", true);
        wire(s, "R1", "2", "D1", "A", true);
        wire(s, "D1", "K", "GND1", "GND", false);
        wire(s, "U1", "PC13", "SW1", "1", false);
        wire(s, "SW1", "2", "GND1", "GND", true);
        // board GND (20,-190) up and over to the ground rail
        Pt g = pin(s, "U1", "GND");
        s.wires.add(new Schematic.Wire("wire-g", List.of(g, new Pt(g.x, -260), new Pt(600, -260), new Pt(600, 380), pin(s, "GND1", "GND"))));
        p.stimulus.useScript = true;
        p.stimulus.script = """
                # two button presses, 50 ms each
                t=300ms press SW1 for 50ms
                t=700ms press SW1 for 50ms
                """;
        return p;
    }

    @Test void blinkAndButtonInterruptInStudentPractical() throws Exception {
        Practical p = buildPractical();
        // the practical is saved and reopened like a student's file
        Path f = Path.of("target", "test-practicals", "blink-button.embl");
        PracticalIO.save(p, f, null);
        p = PracticalIO.load(f).practical();

        SimEnvironment env = new SimEnvironment(p);
        List<SimEnvironment.Report> reports = new CopyOnWriteArrayList<>();
        env.onReport(reports::add);
        StimulusPlayer stim = StimulusPlayer.of(p.stimulus, env.serial());
        assertEquals(4, stim.events().size(), "2 presses + 2 releases");
        SimulationRunner r = new SimulationRunner(p.schematic, reg, env, stim);
        List<long[]> edges = new CopyOnWriteArrayList<>();
        try {
            r.post(e -> e.addSolveListener(t -> {
                double v = e.pinVoltage("R1", "1");
                boolean high = v > 1.65;
                if (edges.isEmpty() || (edges.get(edges.size() - 1)[1] == 1) != high) edges.add(new long[]{t, high ? 1 : 0});
            }));
            r.setSpeed(0);
            r.resume();
            long deadline = System.currentTimeMillis() + 40_000;
            while (r.simTime() < 1_200 * SimTime.MS && System.currentTimeMillis() < deadline) Thread.sleep(10);
            r.pause();
            Thread.sleep(50);
            assertTrue(r.simTime() >= 1_200 * SimTime.MS, "simulation too slow: reached " + SimTime.format(r.simTime()));
            assertTrue(reports.stream().noneMatch(SimEnvironment.Report::error), reports.toString());

            // LED on PB3: HIGH 100 ms / LOW 100 ms → rising edges at ≈0, 200, 400 ... ms
            List<Long> rising = new ArrayList<>();
            for (long[] e : edges) if (e[1] == 1) rising.add(e[0]);
            assertTrue(rising.size() >= 6, "expected ≥6 rising edges in 1.2 s, got " + rising.size() + " " + rising);
            for (int i = 1; i < rising.size(); i++) {
                double periodMs = (rising.get(i) - rising.get(i - 1)) / 1e6;
                assertEquals(200.0, periodMs, 0.5, "blink period (approximate timing: delay + instruction cycles)");
            }

            // two button presses → two interrupts → presses == 2, PB4 toggled twice
            VmcuBoardModel board = (VmcuBoardModel) r.engine().model("U1");
            Ast.Var presses = board.program().globals().stream().filter(v -> v.name.equals("presses")).findFirst().orElseThrow();
            assertEquals(2, board.mcu().read(presses.address, 4));
            assertTrue(board.mcu().interruptCount() >= 2);
            // LED current while on: (3.3 − 1.8) / (330 + 25 + 10) ≈ 4.1 mA
            assertTrue(board.mcu().log().snapshot().stream().anyMatch(ev -> ev.message().contains("EXTI line 13")));
        } finally {
            r.stop();
        }
    }

    @Test void stimulusScriptParsing() {
        List<StimulusPlayer.ParseError> errs = new ArrayList<>();
        var steps = StimulusPlayer.parse("""
                t=2s press BTN1 for 200ms
                t=0..10s sweep U2.temperature 20 -> 80
                t=5s set U3.distance = 35
                UART U1 send "ON\\n" at 3s
                t=1s fly away
                """, errs);
        assertEquals(4, steps.size());
        assertEquals(1, errs.size());
        assertEquals(5, errs.get(0).line());
        assertEquals(0.2, steps.get(0).duration, 1e-9);
        assertEquals("SWEEP", steps.get(1).action);
        assertEquals("80", steps.get(1).endValue);
        assertEquals("35", steps.get(2).value);
        assertEquals("ON\n", steps.get(3).value);
        assertEquals(3.0, steps.get(3).time, 1e-9);
    }
}
