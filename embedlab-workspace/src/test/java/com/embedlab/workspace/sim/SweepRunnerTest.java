package com.embedlab.workspace.sim;

import com.embedlab.circuit.model.Schematic;
import com.embedlab.circuit.model.Schematic.PlacedComponent;
import com.embedlab.circuit.model.Schematic.Pt;
import com.embedlab.circuit.registry.ComponentRegistry;
import com.embedlab.core.SimTime;
import com.embedlab.core.calc.Formulas;
import com.embedlab.instruments.graph.GraphData;
import com.embedlab.workspace.model.Practical;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.util.List;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;

@Timeout(value = 60, unit = TimeUnit.SECONDS)
class SweepRunnerTest {

    private final ComponentRegistry reg = ComponentRegistry.loadDefault();

    private static PlacedComponent comp(String id, String type, int x, int y, String... kv) {
        PlacedComponent c = new PlacedComponent(id, type, x, y);
        for (int i = 0; i + 1 < kv.length; i += 2) c.props.put(kv[i], kv[i + 1]);
        return c;
    }

    @Test void lm35TemperatureVersusVoltage() {
        Practical p = new Practical();
        Schematic s = p.schematic;
        s.components.add(comp("P1", "VCC", 0, 0, "voltage", "5"));
        s.components.add(comp("U1", "LM35", 200, 0));            // +VS (180,40), VOUT (200,40), GND (220,40)
        s.components.add(comp("G", "GROUND", 220, 120));
        s.wires.add(new Schematic.Wire("w1", List.of(new Pt(0, 0), new Pt(0, 80), new Pt(180, 80), new Pt(180, 40))));
        s.wires.add(new Schematic.Wire("w2", List.of(new Pt(220, 40), new Pt(220, 120))));
        GraphData g = SweepRunner.run(p, reg, new SweepRunner.Spec("U1", "temperature", 20, 80, 7, SimTime.MS,
                SweepRunner.MeasureKind.VOLTAGE, "U1.VOUT", "Temperature", "°C"), null, null);
        GraphData.Series ser = g.series.get(0);
        assertEquals(7, ser.size());
        for (int i = 0; i < ser.size(); i++) assertEquals(Formulas.lm35Voltage(ser.x.get(i)), ser.y.get(i), 1e-3);
        assertEquals("V", g.yUnit);
    }

    @Test void pwmDutyVersusAverageVoltageWithBoardProgram() {
        Practical p = new Practical();
        p.sources.add(new Practical.SourceFile("main.c", "c", """
                #include <Arduino.h>
                int duty = 128;
                void setup() { analogWrite(PA6, duty); }
                void loop() { }
                """));
        Schematic s = p.schematic;
        s.components.add(comp("U1", "VMCU_BOARD", 0, 0, "program", "main.c"));
        // measure the PWM pin directly (PA6 at (-190,-30))
        GraphData g = SweepRunner.run(p, reg, new SweepRunner.Spec("U1", "clock", 8, 16, 2, 20 * SimTime.MS,
                SweepRunner.MeasureKind.DUTY, "U1.PA6", "Clock", "MHz"), null, null);
        for (double d : g.series.get(0).y) assertEquals(50.0, d, 0.5);   // 128/256 = 50 % at any clock
    }
}
