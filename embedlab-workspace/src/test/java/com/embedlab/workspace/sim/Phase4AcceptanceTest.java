package com.embedlab.workspace.sim;

import com.embedlab.circuit.api.PinDef;
import com.embedlab.circuit.erc.Erc;
import com.embedlab.circuit.model.Schematic;
import com.embedlab.circuit.model.Schematic.PlacedComponent;
import com.embedlab.circuit.model.Schematic.Pt;
import com.embedlab.circuit.netlist.Geometry;
import com.embedlab.circuit.netlist.NetlistBuilder;
import com.embedlab.circuit.parts.LedState;
import com.embedlab.circuit.registry.ComponentRegistry;
import com.embedlab.core.SimTime;
import com.embedlab.core.calc.Formulas;
import com.embedlab.instruments.decode.Decoders;
import com.embedlab.instruments.graph.GraphData;
import com.embedlab.instruments.graph.GraphExport;
import com.embedlab.instruments.signal.Measurements;
import com.embedlab.instruments.signal.SignalRecorder;
import com.embedlab.workspace.io.PracticalIO;
import com.embedlab.workspace.model.Practical;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Phase 4 acceptance: a VMCU board drives a 25 % PWM LED, reads an LM35 on A1 and prints it at 9600 baud. The
 * recorded PA6 waveform measures 25 % duty, the serial text is right, the UART decoder reads the same text from
 * the recorded TX pin, a sweep produces the LM35 characteristic, and the instrument setup and graphs survive
 * save + reload. The practical is kept in target/test-practicals for UI checks.
 */
@Timeout(value = 90, unit = TimeUnit.SECONDS)
class Phase4AcceptanceTest {

    private final ComponentRegistry reg = ComponentRegistry.loadDefault();

    static final String PROGRAM = """
            #include <Arduino.h>
            int duty = 64;             // 64 / 256 = 25 %
            int raw;
            void setup() {
                Serial.begin(9600);
                analogWrite(PA6, duty);
            }
            void loop() {
                raw = analogRead(A1);
                float t = raw * 5.0 / 4096 * 100;
                Serial.print("temp:");
                Serial.print(t, 1);
                Serial.print(" raw:");
                Serial.println(raw);
                delay(20);
            }
            """;

    private Pt pin(Schematic s, String id, String pin) {
        PlacedComponent c = s.component(id).orElseThrow();
        PinDef p = reg.get(c.type).pins(c).stream().filter(x -> x.name().equals(pin)).findFirst().orElseThrow();
        return Geometry.pinWorld(c, p);
    }

    private void wire(Schematic s, Pt... pts) {
        s.wires.add(new Schematic.Wire("wire-" + (s.wires.size() + 1), List.of(pts)));
    }

    private void route(Schematic s, String a, String pa, String b, String pb, int row) {
        Pt p1 = pin(s, a, pa), p2 = pin(s, b, pb);
        wire(s, p1, new Pt(p1.x, row), new Pt(p2.x, row), p2);
    }

    private static PlacedComponent comp(String id, String type, int x, int y, String... kv) {
        PlacedComponent c = new PlacedComponent(id, type, x, y);
        for (int i = 0; i + 1 < kv.length; i += 2) c.props.put(kv[i], kv[i + 1]);
        return c;
    }

    Practical build() {
        Practical p = new Practical();
        p.title = "PWM LED, LM35 and serial";
        p.sources.add(new Practical.SourceFile("main.c", "c", PROGRAM));
        Schematic s = p.schematic;
        s.components.add(comp("U1", "VMCU_BOARD", 0, 0, "program", "main.c", "io", "5 V"));
        s.components.add(comp("R1", "RESISTOR", -420, -30, "resistance", "220"));
        s.components.add(comp("D1", "LED", -500, 100));
        s.components.add(comp("G2", "GROUND", -460, 160));
        s.components.add(comp("P1", "PROBE", -300, 30));
        s.components.add(comp("T1", "LM35", 700, 0, "temperature", "30"));
        s.components.add(comp("GND1", "GROUND", 900, 400));
        // PA6 (-190,-30) → R1.2 (-380,-30); R1.1 (-460,-30) → D1.A (-540,100); D1.K (-460,100) → ground
        wire(s, pin(s, "U1", "PA6"), pin(s, "R1", "2"));
        wire(s, pin(s, "R1", "1"), new Pt(-460, 40), new Pt(-560, 40), new Pt(-560, 100), pin(s, "D1", "A"));
        wire(s, pin(s, "D1", "K"), new Pt(-460, 160));
        wire(s, pin(s, "U1", "PA9"), new Pt(-300, 30));                      // UART0 TX → probe
        route(s, "U1", "5V", "T1", "+VS", -240);
        route(s, "T1", "GND", "GND1", "GND", 320);
        route(s, "U1", "GND", "GND1", "GND", -260);
        Pt pa1 = pin(s, "U1", "PA1"), vout = pin(s, "T1", "VOUT");
        wire(s, pa1, new Pt(pa1.x - 40, pa1.y), new Pt(pa1.x - 40, 360), new Pt(vout.x, 360), vout);
        p.instruments.logicChannels = new java.util.ArrayList<>(List.of("U1.PA6", "U1.PA9"));
        p.instruments.scopeChannels = new java.util.ArrayList<>(List.of("U1.PA6", "T1.VOUT"));
        p.instruments.scopeTimePerDiv = 1e-3;
        p.instruments.scopeVoltsPerDiv = 1;
        p.instruments.serialBaud = 9600;
        p.instruments.extra.put("logic.decoder", "UART");
        p.instruments.extra.put("logic.decodeCh", "2");
        p.instruments.extra.put("logic.param", "9600");
        p.instruments.extra.put("logic.timeDiv", String.valueOf(2 * SimTime.MS));
        return p;
    }

    @Test void instrumentsOnARealProgram() throws Exception {
        Practical p = build();
        Schematic s = p.schematic;
        List<Erc.Issue> erc = Erc.check(s, reg, NetlistBuilder.build(s, reg));
        assertTrue(erc.stream().noneMatch(i -> i.severity() == Erc.Severity.ERROR), erc.toString());

        SimEnvironment env = new SimEnvironment(p);
        List<SimEnvironment.Report> reports = new CopyOnWriteArrayList<>();
        env.onReport(reports::add);
        StringBuilder serial = new StringBuilder();
        double[] senderBaud = new double[1];
        env.serial().addListener(c -> { synchronized (serial) { serial.append(c.text()); senderBaud[0] = c.baud(); } });
        SignalRecorder rec = new SignalRecorder();
        rec.setChannels(List.of("U1.PA6", "U1.PA9"), "V");
        SimulationRunner r = new SimulationRunner(s, reg, env, null);
        r.engine().addSolveListener(t -> rec.sample(t, k -> r.engine().pinVoltage(k.substring(0, k.indexOf('.')), k.substring(k.indexOf('.') + 1))));
        try {
            r.setSpeed(0);
            r.resume();
            long deadline = System.currentTimeMillis() + 60_000;
            while (r.simTime() < 150 * SimTime.MS && System.currentTimeMillis() < deadline) Thread.sleep(10);
            r.pause();
            Thread.sleep(50);
            assertTrue(reports.stream().noneMatch(SimEnvironment.Report::error), reports.toString());
            long now = r.simTime();

            Measurements.Result pwm = Measurements.measure(rec.get("U1.PA6"), 50 * SimTime.MS, now);
            assertEquals(0.25, pwm.duty(), 0.01, "analogWrite(64) = 25 % duty");
            assertTrue(pwm.frequency() > 500 && pwm.frequency() < 2000, "PWM ≈ 1 kHz, was " + pwm.frequency());
            assertTrue(pwm.vmax() > 4.0, "5 V I/O drives the LED branch high: " + pwm.vmax());
            double led = ((LedState) r.engine().model("D1")).averageCurrent(r.engine().now());
            assertTrue(led > 1e-3 && led < 6e-3, "25 % of ≈13 mA, was " + led);

            String text;
            synchronized (serial) { text = serial.toString(); }
            int code = Formulas.adcCode(0.30, 5.0, 12);
            assertTrue(text.contains("temp:29.9 raw:" + code), "serial: " + text);
            assertEquals(9600, senderBaud[0], 9600 * 0.01, "9600 baud is reachable within 1 %");

            String decoded = Decoders.uart(rec.get("U1.PA9"), 9600, 2.5, 0, now).stream()
                    .filter(a -> !a.error()).map(a -> a.label().length() >= 7 ? a.label().substring(6, 7) : "?").collect(Collectors.joining());
            assertTrue(decoded.contains("temp:29.9"), "decoded from the TX pin: " + decoded);
        } finally {
            r.stop();
        }

        // characteristic graph by sweeping the LM35
        GraphData sweep = SweepRunner.run(p, reg, new SweepRunner.Spec("T1", "temperature", 0, 100, 6, 2 * SimTime.MS,
                SweepRunner.MeasureKind.VOLTAGE, "T1.VOUT", "Temperature", "°C"), null, null);
        assertEquals(Formulas.lm35Voltage(100), sweep.series.get(0).y.get(5), 1e-3);
        assertTrue(GraphExport.csv(sweep).contains("Temperature (°C),T1.VOUT (V)"), GraphExport.csv(sweep));
        p.graphs.add(sweep);

        Path file = Path.of("target", "test-practicals", "phase4-instruments.embl");
        PracticalIO.save(p, file, null);
        Practical back = PracticalIO.load(file).practical();
        assertEquals(List.of("U1.PA6", "U1.PA9"), back.instruments.logicChannels);
        assertEquals("UART", back.instruments.extra.get("logic.decoder"));
        assertEquals(1, back.graphs.size());
        assertEquals(6, back.graphs.get(0).series.get(0).size());
    }
}
