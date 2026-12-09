package com.embedlab.workspace.sim;

import com.embedlab.circuit.api.PinDef;
import com.embedlab.circuit.model.Schematic;
import com.embedlab.circuit.model.Schematic.PlacedComponent;
import com.embedlab.circuit.model.Schematic.Pt;
import com.embedlab.circuit.netlist.Geometry;
import com.embedlab.circuit.registry.ComponentRegistry;
import com.embedlab.clang.ast.Ast;
import com.embedlab.core.SimTime;
import com.embedlab.core.calc.Formulas;
import com.embedlab.workspace.boards.VmcuBoardModel;
import com.embedlab.workspace.model.Practical;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;

/** Sample practicals: ultrasonic distance with pulseIn, LM35 via the ADC, and serial output through the hub. */
@Timeout(value = 60, unit = TimeUnit.SECONDS)
class SensorBoardTest {

    private final ComponentRegistry reg = ComponentRegistry.loadDefault();

    private Pt pin(Schematic s, String id, String pin) {
        PlacedComponent c = s.component(id).orElseThrow();
        PinDef p = reg.get(c.type).pins(c).stream().filter(x -> x.name().equals(pin)).findFirst().orElseThrow();
        return Geometry.pinWorld(c, p);
    }

    /** Wires go down to a private routing row first so they never touch other pins. */
    private void wire(Schematic s, String a, String pa, String b, String pb, int row) {
        Pt p1 = pin(s, a, pa), p2 = pin(s, b, pb);
        s.wires.add(new Schematic.Wire("wire-" + (s.wires.size() + 1),
                List.of(p1, new Pt(p1.x, row), new Pt(p2.x, row), p2)));
    }

    private static PlacedComponent comp(String id, String type, int x, int y, String... kv) {
        PlacedComponent c = new PlacedComponent(id, type, x, y);
        for (int i = 0; i + 1 < kv.length; i += 2) c.props.put(kv[i], kv[i + 1]);
        return c;
    }

    static final String PROGRAM = """
            #include <Arduino.h>
            unsigned long echoUs;
            float distanceCm;
            int lm35raw;
            float tempC;
            void setup() {
                Serial.begin(115200);
                pinMode(PC8, OUTPUT);
                pinMode(PC9, INPUT);
            }
            void loop() {
                digitalWrite(PC8, HIGH);
                delayMicroseconds(10);
                digitalWrite(PC8, LOW);
                echoUs = pulseIn(PC9, HIGH, 30000);
                distanceCm = echoUs / 58.3;
                lm35raw = analogRead(A1);
                tempC = lm35raw * 5.0 / 4096 * 100;
                Serial.print(distanceCm, 1);
                Serial.print(",");
                Serial.println(tempC, 1);
                delay(60);
            }
            """;

    @Test void ultrasonicAndLm35OnVmcu() throws Exception {
        Practical p = new Practical();
        p.title = "Distance and temperature";
        p.sources.add(new Practical.SourceFile("main.c", "c", PROGRAM));
        Schematic s = p.schematic;
        s.components.add(comp("U1", "VMCU_BOARD", 0, 0, "program", "main.c", "io", "5 V"));
        s.components.add(comp("US1", "HC_SR04", 500, 0, "distance", "35"));
        s.components.add(comp("T1", "LM35", 700, 0, "temperature", "30"));
        s.components.add(comp("GND1", "GROUND", 900, 400));
        // PC8 = (10,190), PC9 = (30,190); 5V pin (-60,-190); GND pin (20,-190); PA1 = (-190,-130)
        wire(s, "U1", "PC8", "US1", "TRIG", 260);
        wire(s, "U1", "PC9", "US1", "ECHO", 280);
        wire(s, "U1", "5V", "US1", "VCC", -240);
        wire(s, "U1", "5V", "T1", "+VS", -240);
        wire(s, "US1", "GND", "GND1", "GND", 320);
        wire(s, "T1", "GND", "GND1", "GND", 320);
        wire(s, "U1", "GND", "GND1", "GND", -260);
        Pt pa1 = pin(s, "U1", "PA1"), vout = pin(s, "T1", "VOUT");
        s.wires.add(new Schematic.Wire("wire-pa1", List.of(pa1, new Pt(pa1.x - 40, pa1.y), new Pt(pa1.x - 40, 360), new Pt(vout.x, 360), vout)));

        SimEnvironment env = new SimEnvironment(p);
        List<SimEnvironment.Report> reports = new CopyOnWriteArrayList<>();
        env.onReport(reports::add);
        StringBuilder serial = new StringBuilder();
        env.serial().addListener(c -> { synchronized (serial) { serial.append(c.text()); } });
        SimulationRunner r = new SimulationRunner(s, reg, env, null);
        try {
            r.setSpeed(0);
            r.resume();
            long deadline = System.currentTimeMillis() + 40_000;
            while (r.simTime() < 300 * SimTime.MS && System.currentTimeMillis() < deadline) Thread.sleep(10);
            r.pause();
            Thread.sleep(50);
            assertTrue(reports.stream().noneMatch(SimEnvironment.Report::error), reports.toString());
            VmcuBoardModel b = (VmcuBoardModel) r.engine().model("U1");
            long echo = global(b, "echoUs");
            long expected = Math.round(Formulas.ultrasonicEchoTime(0.35) * 1e6);   // 2041 µs
            assertEquals(expected, echo, 3, "pulseIn resolution is 1 µs plus loop overhead");
            String text;
            synchronized (serial) { text = serial.toString(); }
            assertTrue(text.contains("35.0,29.9"), "serial output: " + text);   // ADC code 245 → 29.9 °C (12-bit quantisation)
            int raw = (int) global(b, "lm35raw");
            assertEquals(Formulas.adcCode(0.30, 5.0, 12), raw, 1);                // 0.30 V on a 5 V reference
        } finally {
            r.stop();
        }
    }

    private static long global(VmcuBoardModel b, String name) {
        Ast.Var v = b.program().globals().stream().filter(x -> x.name.equals(name)).findFirst().orElseThrow();
        return b.mcu().read(v.address, v.type.size());
    }
}
