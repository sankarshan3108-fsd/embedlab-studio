package com.embedlab.circuit.parts;

import com.embedlab.circuit.api.ComponentModel;
import com.embedlab.circuit.api.Datasheet;
import com.embedlab.circuit.api.DrawContext;
import com.embedlab.circuit.api.PinDef;
import com.embedlab.circuit.api.PropertyDef;
import com.embedlab.circuit.api.SolutionView;
import com.embedlab.circuit.api.Stamper;
import com.embedlab.circuit.api.SymbolPainter;
import com.embedlab.circuit.api.SymbolPainter.Align;
import com.embedlab.circuit.model.Schematic.PlacedComponent;
import com.embedlab.core.SimTime;
import com.embedlab.core.Units;
import com.embedlab.core.calc.Formulas;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;

/**
 * Sensors: LDR, NTC thermistor, LM35, PIR, HC-SR04, IR obstacle, Hall-effect, reed switch, rotary encoder and an
 * analog voltage source. Their "physical" inputs (light, temperature, distance, motion...) are live properties
 * that can be changed with sliders while running or scripted on the Stimulus tab.
 */
public final class SensorParts {
    private SensorParts() {}

    public static List<BaseDef> all() {
        return List.of(new Lm35());
    }

    static double num(PlacedComponent pc, String k, double def) { return Units.parseOr(pc.props.get(k), def); }

    /** Module drawn as a box with labelled pins along the bottom edge (pins at y = 40). */
    static void module(SymbolPainter p, DrawContext dc, String title, String fill, List<PinDef> pins, String status) {
        p.fill(fill);
        p.fillRoundRect(-40, -30, 80, 56, 6);
        p.stroke(SymbolPainter.FG);
        p.lineWidth(1.4);
        p.roundRect(-40, -30, 80, 56, 6);
        for (PinDef pin : pins) {
            p.line(pin.x(), 26, pin.x(), 40);
            p.fill("#F8FAFC");
            p.text(pin.x(), 22, pin.name(), 7, Align.CENTER);
        }
        p.fill("#F8FAFC");
        p.text(0, -14, title, 10, Align.CENTER);
        if (status != null) {
            p.fill("#FDE68A");
            p.text(0, 2, status, 9, Align.CENTER);
        }
        p.fill(SymbolPainter.MUTED);
        p.text(0, -36, dc.id(), 10, Align.CENTER);
    }

    // ================================================================== LM35

    static final class Lm35 extends BaseDef {
        Lm35() {
            super("LM35", "LM35 temperature sensor", "Sensors", "U", "Analog output 10 mV/°C (basic circuit: 2–150 °C).");
            pin("+VS", -20, 40, PinDef.Kind.POWER_IN, "Supply 4–30 V");
            pin("VOUT", 0, 40, PinDef.Kind.ANALOG, "Output: 10 mV/°C");
            pin("GND", 20, 40, PinDef.Kind.GROUND, "Ground");
            bounds = new Bounds(-30, -36, 60, 76);
            props.add(PropertyDef.live("temperature", "Temperature", "25", "°C", -55, 150, "Ambient temperature."));
            datasheet = Datasheet.of("LM35DZ (TO-92)", "Precision centigrade sensor: VOUT = 10 mV/°C × T.",
                    List.of("+VS — supply 4–30 V", "VOUT — 10 mV/°C", "GND"),
                    List.of("±0.5 °C accuracy at 25 °C", "Basic circuit range 2–150 °C (negative °C needs a negative bias)",
                            "Output impedance 0.1 Ω at 1 mA", "Quiescent current < 60 µA"),
                    "Connect VOUT straight to an ADC input: T(°C) = Vout / 0.010.");
        }

        @Override public void draw(SymbolPainter p, DrawContext dc) {
            p.fill("#1F2328");
            p.fillRoundRect(-26, -30, 52, 46, 18);
            p.stroke(SymbolPainter.FG);
            p.lineWidth(1.4);
            p.line(-20, 16, -20, 40);
            p.line(0, 16, 0, 40);
            p.line(20, 16, 20, 40);
            p.fill("#F8FAFC");
            p.text(0, -10, "LM35", 10, Align.CENTER);
            p.text(0, 4, dc.num("temperature", 25) + " °C", 9, Align.CENTER);
            p.fill(SymbolPainter.MUTED);
            p.text(0, -36, dc.id(), 10, Align.CENTER);
            p.text(-20, 52, "+VS", 7, Align.CENTER);
            p.text(0, 52, "OUT", 7, Align.CENTER);
            p.text(20, 52, "GND", 7, Align.CENTER);
        }

        @Override public ComponentModel createModel(PlacedComponent pc) {
            return new ComponentModel() {
                double t = num(pc, "temperature", 25), vs = 0;
                boolean warned;
                final List<String> warn = new ArrayList<>();
                @Override public void stamp(Stamper s) {
                    int gnd = s.node("GND");
                    s.resistor(s.node("+VS"), gnd, 100e3);                           // ~50 µA quiescent at 5 V
                    double v = vs >= 4.0 ? Math.max(0, Math.min(vs - 1.5, Formulas.lm35Voltage(t))) : 0;
                    s.thevenin(s.node("VOUT"), gnd, v, 1.0);
                }
                @Override public boolean update(SolutionView sol) {
                    double nv = sol.v("+VS") - sol.v("GND");
                    boolean changed = (nv >= 4.0) != (vs >= 4.0);
                    vs = nv;
                    return changed;
                }
                @Override public void commit(SolutionView sol, long tNs) {
                    if (vs < 4.0 && !warned && sol.connected("+VS")) {
                        warned = true;
                        warn.add(pc.id + " (LM35) needs a 4–30 V supply on +VS; it has " + String.format("%.2f V", vs) + ", so VOUT stays at 0 V.");
                    }
                    if (t < 2 && !warned) {
                        warned = true;
                        warn.add(pc.id + ": in the basic LM35 circuit the output cannot go below 0 V, so temperatures under ≈2 °C read as 0.");
                    }
                }
                @Override public boolean setProperty(String k, String v) {
                    if (!k.equals("temperature")) return false;
                    t = Units.parseOr(v, t);
                    return true;
                }
                @Override public List<Readout> readouts(long now) {
                    return List.of(new Readout("VOUT", Units.format(vs >= 4 ? Math.max(0, Formulas.lm35Voltage(t)) : 0, "V")));
                }
                @Override public List<String> drainWarnings() { List<String> w = List.copyOf(warn); warn.clear(); return w; }
            };
        }
    }

    // ================================================================== modules with a digital output

    /** Base for 3-pin modules VCC / OUT / GND with a boolean physical input toggled by clicking. */
    abstract static class DigitalModule extends BaseDef {
        final String stateKey, stateLabel, fill, title;

        DigitalModule(String type, String name, String title, String summary, String stateKey, String stateLabel, String fill) {
            super(type, name, "Sensors", "U", summary);
            this.stateKey = stateKey; this.stateLabel = stateLabel; this.fill = fill; this.title = title;
            pin("VCC", -20, 40, PinDef.Kind.POWER_IN, "Supply");
            pin("OUT", 0, 40, PinDef.Kind.OUTPUT, "Digital output");
            pin("GND", 20, 40, PinDef.Kind.GROUND, "Ground");
            bounds = new Bounds(-40, -36, 80, 76);
            props.add(PropertyDef.liveBool(stateKey, stateLabel, false, "Click the module while running to change it."));
        }

        @Override public boolean interactive() { return true; }

        @Override public void draw(SymbolPainter p, DrawContext dc) {
            boolean on = dc.model() instanceof DigitalModel m ? m.active() : Boolean.parseBoolean(dc.prop(stateKey, "false"));
            module(p, dc, title, fill, pins, on ? stateLabel : (dc.running() ? "(click)" : null));
        }
    }

    abstract static class DigitalModel implements ComponentModel {
        boolean state;
        double vcc;
        final List<String> warn = new ArrayList<>();

        abstract boolean active();

        @Override public boolean update(SolutionView sol) {
            double nv = sol.v("VCC") - sol.v("GND");
            boolean changed = Math.abs(nv - vcc) > 0.05;
            vcc = nv;
            return changed;
        }

        @Override public boolean press(boolean down, long now) {
            if (!down) return false;
            state = !state;
            return true;
        }

        @Override public List<String> drainWarnings() { List<String> w = List.copyOf(warn); warn.clear(); return w; }
    }

    interface SwitchState extends ComponentModel { boolean closed(); }

}
