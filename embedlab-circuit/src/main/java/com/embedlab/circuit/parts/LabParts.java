package com.embedlab.circuit.parts;

import com.embedlab.circuit.api.ComponentDefinition;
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
import com.embedlab.core.bus.I2cSlave;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/**
 * Parts used by the 25CS211 experiments: soil-moisture sensor, TMP36, IRLZ44N MOSFET, NPN transistor, DC pump,
 * 4-key switch array, 4-LED bank, battery, vibration sensor, pulse generator, BMP280 and SHT31.
 */
public final class LabParts {
    private LabParts() {}

    public static List<ComponentDefinition> all() {
        return List.of(new SoilMoisture(), new Tmp36(), new Mosfet(), new Npn(), new Pump(), new SwitchArray4(), new LedBank4(),
                new Battery(), new Vibration(), new PulseGen(), new Bmp280(), new Sht31());
    }

    static double num(PlacedComponent pc, String k, double def) { return Units.parseOr(pc.props.get(k), def); }

    /** Module drawn as a small PCB with its pins along the bottom. */
    static void module(SymbolPainter p, DrawContext dc, String title, String line2, List<PinDef> pins, String fill) {
        double minX = -60, maxX = 60;
        for (PinDef d : pins) { minX = Math.min(minX, d.x() - 16); maxX = Math.max(maxX, d.x() + 16); }
        p.fill(fill);
        p.fillRoundRect(minX, -34, maxX - minX, 54, 4);
        p.stroke(SymbolPainter.FG);
        p.lineWidth(1.2);
        p.roundRect(minX, -34, maxX - minX, 54, 4);
        for (PinDef d : pins) {
            p.line(d.x(), 20, d.x(), d.y());
            p.fill("#E8E6E1");
            p.text(d.x(), 16, d.name(), 7, Align.CENTER);
        }
        p.fill("#F4F2EC");
        p.text((minX + maxX) / 2, -18, title, 9, Align.CENTER);
        if (line2 != null) p.text((minX + maxX) / 2, -4, line2, 8, Align.CENTER);
        p.fill(SymbolPainter.MUTED);
        p.text((minX + maxX) / 2, -40, dc.id(), 10, Align.CENTER);
    }

    // ================================================================== soil moisture sensor (capacitive, analog)

    static final class SoilMoisture extends BaseDef {
        SoilMoisture() {
            super("SOIL_MOISTURE", "Soil moisture sensor", "Sensors", "U", "Capacitive soil moisture probe with an analog output: dry soil = high voltage.");
            pin("VCC", -20, 40, PinDef.Kind.POWER_IN, "Supply 3.3–5 V");
            pin("AO", 0, 40, PinDef.Kind.ANALOG, "Analog output (dry = high)");
            pin("GND", 20, 40, PinDef.Kind.GROUND, "Ground");
            bounds = new Bounds(-60, -46, 120, 90);
            props.add(PropertyDef.live("moisture", "Moisture", "60", "%", 0, 100, "Soil moisture: 0 % bone dry … 100 % in water."));
            datasheet = Datasheet.of("Capacitive soil moisture sensor v1.2 (analog)",
                    "The probe's capacitance rises with water content; the module converts it to a voltage that FALLS as the soil gets wetter.",
                    List.of("VCC — 3.3–5 V", "AO — analog output", "GND"),
                    List.of("EmbedLab model: AO = VCC × (0.85 − 0.55 × moisture), 1 kΩ output resistance",
                            "At 3.3 V: dry (0 %) ≈ 2.8 V → ADC ≈ 3480; wet (100 %) ≈ 1.0 V → ADC ≈ 1240",
                            "Exp 1 threshold ADC 2600 (≈ 2.1 V) ↔ about 39 % moisture"),
                    "Exp 1: read with analogRead() on an ADC1 pin (GPIO34) and switch the pump when the soil is dry.");
        }

        @Override public void draw(SymbolPainter p, DrawContext dc) {
            module(p, dc, "SOIL", String.format("%.0f %%", dc.num("moisture", 60)), pins, "#1F4E3D");
            p.fill("#C8A86A");
            p.fillRect(-56, -30, 10, 46);
        }

        @Override public ComponentModel createModel(PlacedComponent pc) {
            return new ComponentModel() {
                double m = num(pc, "moisture", 60) / 100, vcc;
                @Override public void stamp(Stamper s) {
                    int g = s.node("GND");
                    s.resistor(s.node("VCC"), g, 1000.0 / 0.005);                // ≈ 5 mA module current
                    s.thevenin(s.node("AO"), g, Math.max(0, vcc) * (0.85 - 0.55 * m), 1000);
                }
                @Override public boolean update(SolutionView sol) {
                    double v = sol.v("VCC") - sol.v("GND");
                    boolean ch = Math.abs(v - vcc) > 1e-4;
                    vcc = v;
                    return ch;
                }
                @Override public boolean setProperty(String k, String v) {
                    if (!k.equals("moisture")) return false;
                    m = Math.max(0, Math.min(100, Units.parseOr(v, m * 100))) / 100;
                    return true;
                }
                @Override public List<Readout> readouts(long now) {
                    return List.of(new Readout("Moisture", String.format("%.0f %%", m * 100)), new Readout("AO", Units.format(vcc * (0.85 - 0.55 * m), "V")));
                }
            };
        }
    }

    // ================================================================== TMP36

    static final class Tmp36 extends BaseDef {
        Tmp36() {
            super("TMP36", "TMP36 temperature sensor", "Sensors", "U", "Analog output 0.5 V + 10 mV/°C (−40 … 125 °C), runs from 2.7 V.");
            pin("+VS", -20, 40, PinDef.Kind.POWER_IN, "Supply 2.7–5.5 V");
            pin("VOUT", 0, 40, PinDef.Kind.ANALOG, "Output: 0.5 V + 10 mV/°C");
            pin("GND", 20, 40, PinDef.Kind.GROUND, "Ground");
            bounds = new Bounds(-30, -36, 60, 76);
            props.add(PropertyDef.live("temperature", "Temperature", "25", "°C", -40, 125, "Ambient temperature."));
            datasheet = Datasheet.of("TMP36 (TO-92)", "Low-voltage centigrade sensor: VOUT = 0.5 V + 10 mV/°C × T (750 mV at 25 °C).",
                    List.of("+VS — 2.7–5.5 V", "VOUT", "GND"),
                    List.of("±2 °C accuracy", "−40 … 125 °C (0.1 … 1.75 V)", "Works from the ESP32's 3.3 V (the LM35 needs ≥ 4 V)"),
                    "Exp 4: T = (V − 0.5) × 100. That formula is for the TMP36; with an LM35 use T = V × 100.");
        }

        @Override public void draw(SymbolPainter p, DrawContext dc) {
            p.fill("#1F2328");
            p.fillRoundRect(-26, -30, 52, 46, 18);
            p.stroke(SymbolPainter.FG);
            p.lineWidth(1.4);
            for (int x : new int[]{-20, 0, 20}) p.line(x, 16, x, 40);
            p.fill("#F8FAFC");
            p.text(0, -10, "TMP36", 10, Align.CENTER);
            p.text(0, 4, dc.num("temperature", 25) + " °C", 9, Align.CENTER);
            p.fill(SymbolPainter.MUTED);
            p.text(0, -36, dc.id(), 10, Align.CENTER);
            p.text(-20, 52, "+VS", 7, Align.CENTER);
            p.text(0, 52, "OUT", 7, Align.CENTER);
            p.text(20, 52, "GND", 7, Align.CENTER);
        }

        @Override public ComponentModel createModel(PlacedComponent pc) {
            return new ComponentModel() {
                double t = num(pc, "temperature", 25), vs;
                final List<String> warn = new ArrayList<>();
                boolean warned;
                double vout() { return vs >= 2.7 ? Math.max(0.1, Math.min(vs - 0.1, 0.5 + 0.01 * t)) : 0; }
                @Override public void stamp(Stamper s) {
                    int g = s.node("GND");
                    s.resistor(s.node("+VS"), g, 3.3 / 50e-6);
                    s.thevenin(s.node("VOUT"), g, vout(), 10);
                }
                @Override public boolean update(SolutionView sol) {
                    double nv = sol.v("+VS") - sol.v("GND");
                    boolean ch = (nv >= 2.7) != (vs >= 2.7) || Math.abs(nv - vs) > 0.01;
                    vs = nv;
                    return ch;
                }
                @Override public void commit(SolutionView sol, long tNs) {
                    if (vs < 2.7 && !warned && sol.connected("+VS")) {
                        warned = true;
                        warn.add(pc.id + " (TMP36) needs 2.7–5.5 V on +VS; it has " + String.format("%.2f V", vs) + ".");
                    }
                }
                @Override public boolean setProperty(String k, String v) {
                    if (!k.equals("temperature")) return false;
                    t = Units.parseOr(v, t);
                    return true;
                }
                @Override public List<Readout> readouts(long now) { return List.of(new Readout("VOUT", Units.format(vout(), "V"))); }
                @Override public List<String> drainWarnings() { List<String> w = List.copyOf(warn); warn.clear(); return w; }
            };
        }
    }

    // ================================================================== IRLZ44N logic-level N-MOSFET

    static final class Mosfet extends BaseDef {
        Mosfet() {
            super("MOSFET_N", "N-MOSFET (IRLZ44N)", "Semiconductors", "Q", "Logic-level N-channel MOSFET: a 3.3 V gate switches tens of amps (low-side switch).");
            pin("G", -40, 0, PinDef.Kind.INPUT, "Gate");
            pin("D", 20, -40, PinDef.Kind.PASSIVE, "Drain (to the load)");
            pin("S", 20, 40, PinDef.Kind.PASSIVE, "Source (to ground)");
            bounds = new Bounds(-40, -40, 80, 80);
            props.add(PropertyDef.choice("part", "Part", "IRLZ44N", List.of("IRLZ44N", "2N7000"), "IRLZ44N: power, logic level. 2N7000: small signal (200 mA)."));
            datasheet = Datasheet.of("IRLZ44N (TO-220) / 2N7000",
                    "Logic-level N-channel MOSFET. EmbedLab model: switch with R_DS(on) falling as V_GS rises above V_GS(th), plus the body diode.",
                    List.of("G — gate (insulated: no DC current; add 100–220 Ω in series and a 10 kΩ pull-down)",
                            "D — drain: connect the load (pump/motor) between +V and D", "S — source: to ground"),
                    List.of("IRLZ44N: V_DS 55 V, I_D 47 A, V_GS(th) 1–2 V", "R_DS(on) 0.022 Ω @ 10 V, 0.025 Ω @ 5 V, ≈ 0.035 Ω @ 3.3 V (model)",
                            "2N7000: 60 V, 200 mA, R_DS(on) ≈ 5 Ω", "Inductive loads need a flyback diode (1N4007) across the load"),
                    "Exp 1: GPIO25 → 220 Ω → gate; the pump between +5 V and drain; 1N4007 across the pump.");
        }

        @Override public void draw(SymbolPainter p, DrawContext dc) {
            p.stroke(SymbolPainter.FG);
            p.lineWidth(1.5);
            p.line(-40, 0, -14, 0);
            p.line(-14, -18, -14, 18);
            p.line(-8, -20, -8, -10);
            p.line(-8, -5, -8, 5);
            p.line(-8, 10, -8, 20);
            p.line(-8, -15, 20, -15);
            p.line(20, -15, 20, -40);
            p.line(-8, 15, 20, 15);
            p.line(20, 15, 20, 40);
            p.line(-8, 0, 20, 0);
            p.line(20, 0, 20, 15);
            Symbols.arrow(p, 8, 0, -6, 0);
            p.circle(4, 0, 30);
            p.fill(SymbolPainter.FG);
            p.text(30, -24, "D", 8, Align.LEFT);
            p.text(30, 34, "S", 8, Align.LEFT);
            p.text(-40, -8, "G", 8, Align.LEFT);
            Symbols.label(p, dc, dc.id() + " " + dc.prop("part", "IRLZ44N"), 4, -46);
            Symbols.readouts(p, dc, 40, 4);
        }

        @Override public ComponentModel createModel(PlacedComponent pc) {
            boolean small = pc.prop("part", "IRLZ44N").startsWith("2N7000");
            double vth = small ? 2.1 : 1.2, rmin = small ? 1.8 : 0.022, k = small ? 9.0 : 0.06;
            PwlDiode body = new PwlDiode("S", "D", 0.7, 0.05);
            return new ComponentModel() {
                double vgs, ron = 1e9, id;
                double rds(double v) { return v <= vth ? 1e9 : rmin + k / ((v - vth) * (v - vth)); }
                @Override public void stamp(Stamper s) {
                    s.resistor(s.node("G"), s.node("S"), 1e9);
                    s.resistor(s.node("D"), s.node("S"), ron);
                    body.stamp(s);
                }
                @Override public boolean update(SolutionView sol) {
                    vgs = sol.v("G") - sol.v("S");
                    double r = rds(vgs);
                    boolean ch = Math.abs(Math.log(r) - Math.log(ron)) > 0.02;
                    ron = r;
                    return body.update(sol) | ch;
                }
                @Override public void commit(SolutionView sol, long t) { id = (sol.v("D") - sol.v("S")) / ron; }
                @Override public List<Readout> readouts(long now) {
                    return List.of(new Readout("I_D", Units.format(id, "A")), new Readout("V_GS", String.format("%.2f V", vgs)),
                            new Readout("State", ron > 1e6 ? "off" : ron < 0.1 ? "on (R_DS " + Units.format(ron, "Ω") + ")" : "partly on"));
                }
            };
        }
    }

    // ================================================================== NPN transistor (BC547 / 2N2222)

    static final class Npn extends BaseDef {
        Npn() {
            super("NPN", "NPN transistor (BC547)", "Semiconductors", "Q", "Bipolar NPN transistor: a small base current switches a larger collector current.");
            pin("B", -40, 0, PinDef.Kind.INPUT, "Base");
            pin("C", 20, -40, PinDef.Kind.PASSIVE, "Collector");
            pin("E", 20, 40, PinDef.Kind.PASSIVE, "Emitter");
            bounds = new Bounds(-40, -40, 80, 80);
            props.add(PropertyDef.choice("part", "Part", "BC547", List.of("BC547", "2N2222"), "Sets β and the current rating."));
            datasheet = Datasheet.of("BC547 / 2N2222", "Model: B–E diode (0.65 V); collector current = β × I_B until it saturates (V_CE(sat) 0.2 V).",
                    List.of("B — base (always use a base resistor)", "C — collector", "E — emitter"),
                    List.of("BC547: β ≈ 200, I_C max 100 mA", "2N2222: β ≈ 150, I_C max 600 mA", "V_BE ≈ 0.65 V, V_CE(sat) ≈ 0.2 V"),
                    "Switching relays, buzzers and LEDs from a GPIO (base resistor: (V_GPIO − 0.65) / (I_C / 10)).");
        }

        @Override public void draw(SymbolPainter p, DrawContext dc) {
            p.stroke(SymbolPainter.FG);
            p.lineWidth(1.5);
            p.line(-40, 0, -10, 0);
            p.line(-10, -16, -10, 16);
            p.line(-10, -6, 20, -26);
            p.line(20, -26, 20, -40);
            p.line(-10, 6, 20, 26);
            p.line(20, 26, 20, 40);
            Symbols.arrow(p, 6, 17, 18, 25);
            p.circle(4, 0, 28);
            Symbols.label(p, dc, dc.id() + " " + dc.prop("part", "BC547"), 4, -46);
            Symbols.readouts(p, dc, 40, 4);
        }

        @Override public ComponentModel createModel(PlacedComponent pc) {
            double beta = pc.prop("part", "BC547").startsWith("2N2222") ? 150 : 200;
            PwlDiode be = new PwlDiode("B", "E", 0.65, 20);
            return new ComponentModel() {
                double ib, ic;
                boolean sat;
                @Override public void stamp(Stamper s) {
                    be.stamp(s);
                    if (sat) s.thevenin(s.node("C"), s.node("E"), 0.2, 2);
                    else if (ib > 0) s.currentSource(s.node("C"), s.node("E"), beta * ib);
                    else s.resistor(s.node("C"), s.node("E"), 1e9);
                }
                @Override public boolean update(SolutionView sol) {
                    boolean ch = be.update(sol);
                    double nib = Math.max(0, be.current(sol));
                    double vce = sol.v("C") - sol.v("E");
                    if (!sat && nib > 0 && vce < 0.2) { sat = true; ch = true; }
                    else if (sat) {
                        double icSat = (vce - 0.2) / 2;
                        if (icSat > beta * nib * 1.02 || nib == 0) { sat = false; ch = true; }
                    }
                    if (Math.abs(nib - ib) > Math.max(1e-9, 0.01 * ib)) { ib = nib; ch = true; }
                    return ch;
                }
                @Override public void commit(SolutionView sol, long t) {
                    double vce = sol.v("C") - sol.v("E");
                    ic = sat ? (vce - 0.2) / 2 : beta * ib;
                }
                @Override public List<Readout> readouts(long now) {
                    return List.of(new Readout("I_C", Units.format(ic, "A")), new Readout("I_B", Units.format(ib, "A")),
                            new Readout("State", ib <= 0 ? "cut-off" : sat ? "saturated (on)" : "active"));
                }
            };
        }
    }

    // ================================================================== DC pump

    static final class Pump extends BaseDef {
        Pump() {
            super("DC_PUMP", "DC water pump", "Actuators", "M", "Small submersible DC pump (motor model with a flow readout). Drive it through a MOSFET.");
            pin("+", -20, 40, PinDef.Kind.PASSIVE, "Terminal + (red)");
            pin("-", 20, 40, PinDef.Kind.PASSIVE, "Terminal − (black)");
            bounds = new Bounds(-40, -44, 80, 84);
            props.add(PropertyDef.number("rated", "Rated voltage", "5", "V", "Supply voltage for the rated flow."));
            props.add(PropertyDef.number("flow", "Rated flow", "120", "L/h", "Flow at the rated voltage."));
            props.add(PropertyDef.number("noload", "Running current", "180m", "A", "Current when pumping at the rated voltage."));
            datasheet = Datasheet.of("Mini submersible pump (3–6 V)", "DC motor with an impeller. EmbedLab: DC-motor model (back-EMF, inertia), "
                            + "flow proportional to speed above the head the impeller must overcome (≈ 25 % speed).",
                    List.of("+ (red) — to the supply", "− (black) — to the MOSFET drain (low-side switch)"),
                    List.of("3–6 V, ≈ 0.18 A running, ≈ 0.6 A at start-up", "≈ 120 L/h at 5 V", "Inductive: fit a 1N4007 flyback diode across it"),
                    "Exp 1: PWM on the MOSFET gate sets the average voltage and so the flow.");
        }

        @Override public ComponentModel createModel(PlacedComponent pc) {
            double rated = num(pc, "rated", 5), flowRated = num(pc, "flow", 120), inl = num(pc, "noload", 0.18);
            DcMotorPhysics m = DcMotorPhysics.of(rated, 3000, inl * 0.4, rated / (inl * 3.4), 0.0006, 0.08);
            double wRated = m.steadySpeed(rated);
            return new ComponentModel() {
                double v, i, vAvgDisplay;
                long lastT;
                @Override public void stamp(Stamper s) { s.thevenin(s.node("+"), s.node("-"), m.ke * m.w, m.ra); }
                @Override public void commit(SolutionView sol, long t) {
                    integrate(t);
                    v = sol.v("+") - sol.v("-");
                    i = m.current(v);
                }
                void integrate(long t) {
                    double dt = (t - lastT) / 1e9;
                    lastT = t;
                    if (dt <= 0) return;
                    m.advance(v, Math.min(dt, 1.0));
                    i = m.current(v);
                    vAvgDisplay += (v - vAvgDisplay) * Math.min(1, dt / 0.05);
                }
                double flow() {
                    double frac = wRated <= 0 ? 0 : Math.max(0, m.w) / wRated;
                    return frac < 0.25 ? 0 : flowRated * (frac - 0.25) / 0.75;
                }
                @Override public long nextEvent(long now) { return m.settled(v) ? Long.MAX_VALUE : now + SimTime.MS; }
                @Override public boolean onTime(long now) { integrate(now); return true; }
                @Override public List<Readout> readouts(long t) {
                    return List.of(new Readout("Flow", String.format("%.0f L/h", flow())), new Readout("Speed", String.format("%.0f rpm", Math.abs(m.rpm()))),
                            new Readout("Current", Units.format(i, "A")), new Readout("Voltage", String.format("%.2f V", v)));
                }
                @Override public List<Quantity> quantities(long t) {
                    return List.of(new Quantity("Flow", "L/h", flow()), new Quantity("Speed", "rpm", m.rpm()), new Quantity("Current", "A", i));
                }
            };
        }

        @Override public void draw(SymbolPainter p, DrawContext dc) {
            p.fill("#2F5D9E");
            p.fillRoundRect(-30, -38, 60, 52, 8);
            p.stroke(SymbolPainter.FG);
            p.lineWidth(1.4);
            p.roundRect(-30, -38, 60, 52, 8);
            p.fill("#F4F2EC");
            p.text(0, -18, "PUMP", 10, Align.CENTER);
            String flow = "";
            if (dc.model() != null) for (var r : dc.model().readouts(0)) if (r.label().equals("Flow")) flow = r.value();
            p.text(0, -2, flow, 9, Align.CENTER);
            p.stroke(SymbolPainter.FG);
            p.line(-20, 14, -20, 40);
            p.line(20, 14, 20, 40);
            p.fill(SymbolPainter.MUTED);
            p.text(0, -44, dc.id(), 10, Align.CENTER);
        }
    }

    // ================================================================== 4-key switch array

    static final class SwitchArray4 extends BaseDef {
        SwitchArray4() {
            super("SWITCH_ARRAY4", "4-key switch array", "Inputs", "SW", "Four tactile switches with a common terminal (active-low keypad in Exp 11).");
            for (int i = 0; i < 4; i++) pin("K" + (i + 1), -60 + 40 * i, 40, PinDef.Kind.PASSIVE, "Switch " + (i + 1));
            pin("COM", 100, 40, PinDef.Kind.PASSIVE, "Common terminal (to GND for active-low keys)");
            bounds = new Bounds(-80, -36, 200, 76);
            for (int i = 0; i < 4; i++) props.add(PropertyDef.liveBool("k" + (i + 1), "Key " + (i + 1) + " pressed", false, "Tick to hold the key down."));
            datasheet = Datasheet.of("4 × 6 mm tactile switches", "Each key connects its pin K1…K4 to COM while pressed (contact ≈ 0.1 Ω).",
                    List.of("K1…K4 — one side of each key", "COM — the other side of all keys"),
                    List.of("Use a 10 kΩ pull-up per key with COM to GND: pressed = LOW (active-low)"),
                    "Exp 11: keys on P0.0–P0.3 of the LPC2148, read through IOPIN0.");
        }

        @Override public boolean interactive() { return true; }

        @Override public void draw(SymbolPainter p, DrawContext dc) {
            p.fill("#2A2D31");
            p.fillRoundRect(-80, -30, 200, 50, 4);
            p.stroke(SymbolPainter.FG);
            p.lineWidth(1.2);
            p.roundRect(-80, -30, 200, 50, 4);
            for (int i = 0; i < 4; i++) {
                double x = -60 + 40 * i;
                boolean on = dc.running() ? state(dc, i) : Boolean.parseBoolean(dc.prop("k" + (i + 1), "false"));
                p.fill(on ? "#B8620F" : "#8F8B80");
                p.fillCircle(x, -8, 10);
                p.stroke(SymbolPainter.FG);
                p.line(x, 20, x, 40);
                p.fill("#E8E6E1");
                p.text(x, 14, "K" + (i + 1), 7, Align.CENTER);
            }
            p.line(100, 20, 100, 40);
            p.fill("#E8E6E1");
            p.text(100, 14, "COM", 7, Align.CENTER);
            p.fill(SymbolPainter.MUTED);
            p.text(20, -36, dc.id(), 10, Align.CENTER);
        }

        private static boolean state(DrawContext dc, int i) {
            for (var r : dc.model().readouts(0)) if (r.label().equals("K" + (i + 1))) return r.value().startsWith("pressed");
            return false;
        }

        @Override public ComponentModel createModel(PlacedComponent pc) {
            boolean[] on = new boolean[4];
            for (int i = 0; i < 4; i++) on[i] = Boolean.parseBoolean(pc.prop("k" + (i + 1), "false"));
            return new ComponentModel() {
                int next;
                @Override public void stamp(Stamper s) {
                    for (int i = 0; i < 4; i++) s.resistor(s.node("K" + (i + 1)), s.node("COM"), on[i] ? 0.1 : 1e9);
                }
                @Override public boolean setProperty(String k, String v) {
                    if (!k.matches("k[1-4]")) return false;
                    on[k.charAt(1) - '1'] = Boolean.parseBoolean(v);
                    return true;
                }
                /** Clicking the array presses the keys one after another (K1, K2, K3, K4) while held. */
                @Override public boolean press(boolean down, long now) {
                    if (down) { on[next] = true; return true; }
                    on[next] = false;
                    next = (next + 1) % 4;
                    return true;
                }
                @Override public List<Readout> readouts(long now) {
                    List<Readout> r = new ArrayList<>();
                    for (int i = 0; i < 4; i++) r.add(new Readout("K" + (i + 1), on[i] ? "pressed" : "released"));
                    return r;
                }
            };
        }
    }

    // ================================================================== 4-LED bank

    static final class LedBank4 extends BaseDef {
        LedBank4() {
            super("LED_BANK4", "4-LED bank", "Outputs", "D", "Four LEDs with a common cathode (status bank in Exp 11).");
            for (int i = 0; i < 4; i++) pin("A" + (i + 1), -60 + 40 * i, 40, PinDef.Kind.PASSIVE, "Anode of LED " + (i + 1));
            pin("K", 100, 40, PinDef.Kind.PASSIVE, "Common cathode (to GND)");
            bounds = new Bounds(-80, -36, 200, 76);
            props.add(PropertyDef.choice("color", "Colour", "red", List.of("red", "green", "yellow", "blue"), "LED colour (sets Vf)."));
            datasheet = Datasheet.of("4 × 5 mm LEDs, common cathode", "Each LED needs its own series resistor (e.g. 220 Ω) on its anode.",
                    List.of("A1…A4 — anodes", "K — common cathode"), List.of("Vf ≈ 2.0 V (red/yellow), 2.1 V (green), 3.0 V (blue) at 10 mA", "Max 30 mA each"),
                    "Exp 11: LEDs on P0.8–P0.11 through 4 × 220 Ω.");
        }

        static double vf(String color) {
            return switch (color) { case "green" -> 2.1; case "blue" -> 3.0; default -> 2.0; };
        }

        @Override public void draw(SymbolPainter p, DrawContext dc) {
            p.fill("#2A2D31");
            p.fillRoundRect(-80, -30, 200, 50, 4);
            p.stroke(SymbolPainter.FG);
            p.lineWidth(1.2);
            p.roundRect(-80, -30, 200, 50, 4);
            String col = dc.prop("color", "red");
            String lit = switch (col) { case "green" -> "#4CC26A"; case "yellow" -> "#F2C230"; case "blue" -> "#4FA3FF"; default -> "#F0503A"; };
            for (int i = 0; i < 4; i++) {
                double x = -60 + 40 * i;
                double c = 0;
                if (dc.model() != null) for (var r : dc.model().readouts(0)) if (r.label().equals("LED" + (i + 1))) c = Units.parseOr(r.value().replace(" A", "").replace("A", ""), 0);
                p.fill(c > 0.5e-3 ? lit : "#4A4F55");
                p.fillCircle(x, -8, 9);
                p.stroke(SymbolPainter.FG);
                p.line(x, 20, x, 40);
                p.fill("#E8E6E1");
                p.text(x, 14, "A" + (i + 1), 7, Align.CENTER);
            }
            p.line(100, 20, 100, 40);
            p.fill("#E8E6E1");
            p.text(100, 14, "K", 7, Align.CENTER);
            p.fill(SymbolPainter.MUTED);
            p.text(20, -36, dc.id(), 10, Align.CENTER);
        }

        @Override public ComponentModel createModel(PlacedComponent pc) {
            double vf = vf(pc.prop("color", "red"));
            PwlDiode[] d = new PwlDiode[4];
            for (int i = 0; i < 4; i++) d[i] = new PwlDiode("A" + (i + 1), "K", vf - 0.1, 10);
            double[] cur = new double[4];
            return new ComponentModel() {
                @Override public void stamp(Stamper s) { for (PwlDiode x : d) x.stamp(s); }
                @Override public boolean update(SolutionView sol) {
                    boolean ch = false;
                    for (PwlDiode x : d) ch |= x.update(sol);
                    return ch;
                }
                @Override public void commit(SolutionView sol, long t) { for (int i = 0; i < 4; i++) cur[i] = d[i].current(sol); }
                @Override public List<Readout> readouts(long now) {
                    List<Readout> r = new ArrayList<>();
                    for (int i = 0; i < 4; i++) r.add(new Readout("LED" + (i + 1), String.format(java.util.Locale.ROOT, "%.6f A", cur[i])));
                    return r;
                }
            };
        }
    }

    // ================================================================== battery

    static final class Battery extends BaseDef {
        Battery() {
            super("BATTERY", "Battery", "Power", "BT", "Battery with a state-of-charge slider (Li-ion 1S, 2 × AA or 9 V).");
            pin("+", 0, -40, PinDef.Kind.POWER_OUT, "Positive terminal");
            pin("-", 0, 40, PinDef.Kind.GROUND, "Negative terminal");
            bounds = new Bounds(-30, -40, 80, 80);
            props.add(PropertyDef.choice("type", "Type", "Li-ion 1S (3.0–4.2 V)", List.of("Li-ion 1S (3.0–4.2 V)", "2 × AA (2.0–3.2 V)", "9 V (6.0–9.6 V)"),
                    "Chemistry and cell count."));
            props.add(PropertyDef.live("charge", "State of charge", "80", "%", 0, 100, "Remaining charge."));
            datasheet = Datasheet.of("Battery (open-circuit voltage vs. charge)",
                    "Terminal voltage follows a typical discharge curve; internal resistance 0.15 Ω (Li-ion) / 0.3 Ω (AA) / 1.5 Ω (9 V).",
                    List.of("+ — positive", "− — negative"),
                    List.of("Li-ion 1S: 4.2 V full, 3.7 V nominal, 3.0 V empty", "Measure it with an ADC through a divider (e.g. 100 kΩ / 100 kΩ) — "
                            + "4.2 V is above the ESP32's 3.3 V input range"),
                    "Exp 6: battery voltage divider on GPIO34 reported as bat_adc.");
        }

        static double ocv(String type, double soc) {
            double[] s = {0, 0.1, 0.2, 0.5, 0.8, 0.9, 1.0};
            double[] li = {3.0, 3.45, 3.6, 3.75, 3.95, 4.05, 4.2};
            double[] v = li.clone();
            double scale = type.startsWith("2 × AA") ? 1.0 : type.startsWith("9 V") ? 1.0 : 1.0;
            if (type.startsWith("2 × AA")) v = new double[]{2.0, 2.3, 2.4, 2.5, 2.7, 2.9, 3.2};
            if (type.startsWith("9 V")) v = new double[]{6.0, 7.0, 7.6, 8.1, 8.6, 9.0, 9.6};
            soc = Math.max(0, Math.min(1, soc));
            for (int i = 1; i < s.length; i++)
                if (soc <= s[i]) return scale * (v[i - 1] + (v[i] - v[i - 1]) * (soc - s[i - 1]) / (s[i] - s[i - 1]));
            return v[v.length - 1];
        }

        @Override public void draw(SymbolPainter p, DrawContext dc) {
            p.stroke(SymbolPainter.FG);
            p.lineWidth(1.5);
            p.line(0, -40, 0, -8);
            p.line(-16, -8, 16, -8);
            p.lineWidth(3);
            p.line(-8, 0, 8, 0);
            p.lineWidth(1.5);
            p.line(0, 0, 0, 40);
            p.fill(SymbolPainter.FG);
            p.text(20, -14, "+", 10, Align.LEFT);
            Symbols.label(p, dc, dc.id() + " " + String.format("%.0f %%", dc.num("charge", 80)), 22, 6);
            Symbols.readouts(p, dc, 22, 20);
        }

        @Override public double nominalVoltage(PlacedComponent pc, String pin) {
            return pin.equals("+") ? ocv(pc.prop("type", "Li-ion"), num(pc, "charge", 80) / 100) : Double.NaN;
        }

        @Override public ComponentModel createModel(PlacedComponent pc) {
            String type = pc.prop("type", "Li-ion 1S (3.0–4.2 V)");
            double r = type.startsWith("2 × AA") ? 0.3 : type.startsWith("9 V") ? 1.5 : 0.15;
            return new ComponentModel() {
                double soc = num(pc, "charge", 80) / 100, i;
                int br;
                @Override public void stamp(Stamper s) { s.thevenin(s.node("+"), s.node("-"), ocv(type, soc), r); }
                @Override public void commit(SolutionView sol, long t) { i = (ocv(type, soc) - (sol.v("+") - sol.v("-"))) / r; }
                @Override public boolean setProperty(String k, String v) {
                    if (!k.equals("charge")) return false;
                    soc = Math.max(0, Math.min(100, Units.parseOr(v, soc * 100))) / 100;
                    return true;
                }
                @Override public List<Readout> readouts(long now) {
                    return List.of(new Readout("Voltage", String.format("%.2f V", ocv(type, soc) - i * r)), new Readout("Current", Units.format(i, "A")));
                }
            };
        }
    }

    // ================================================================== vibration sensor / analog accelerometer

    static final class Vibration extends BaseDef {
        Vibration() {
            super("VIBRATION", "Vibration sensor (analog)", "Sensors", "U", "Analog accelerometer axis: VCC/2 at rest, swings with vibration. Click it to shake.");
            pin("VCC", -20, 40, PinDef.Kind.POWER_IN, "Supply 3.3 V");
            pin("AO", 0, 40, PinDef.Kind.ANALOG, "Analog output (VCC/2 = 0 g)");
            pin("GND", 20, 40, PinDef.Kind.GROUND, "Ground");
            bounds = new Bounds(-60, -46, 120, 90);
            props.add(PropertyDef.live("amplitude", "Vibration amplitude", "10", "%", 0, 100, "Peak swing as a share of full scale (100 % = rail to rail)."));
            props.add(PropertyDef.live("frequency", "Vibration frequency", "25", "Hz", 0.1, 200, "Frequency of the machine vibration."));
            props.add(PropertyDef.live("noise", "Noise", "2", "%", 0, 50, "Random noise added to every sample."));
            datasheet = Datasheet.of("Analog accelerometer axis (ADXL335-type)",
                    "Output = VCC/2 + amplitude × sin(2π f t) + noise; clicking the part adds a 1.5 s 'shake' burst (strong, decaying).",
                    List.of("VCC — 3.3 V", "AO — analog output", "GND"),
                    List.of("At rest AO ≈ 1.65 V → ADC ≈ 2048 → normalised 0", "Full scale ±1 = 0 … 3.3 V",
                            "Sample it faster than 2 × the vibration frequency (Exp 13 uses 100 Hz)"),
                    "Exp 13 and 15: windowing, RMS feature and anomaly alarm.");
        }

        @Override public boolean interactive() { return true; }

        @Override public void draw(SymbolPainter p, DrawContext dc) {
            module(p, dc, "VIBRATION", String.format("%.0f %% · %.0f Hz", dc.num("amplitude", 10), dc.num("frequency", 25)), pins, "#3D2F4F");
        }

        @Override public ComponentModel createModel(PlacedComponent pc) {
            Random rnd = new Random(pc.id.hashCode());
            return new ComponentModel() {
                double amp = num(pc, "amplitude", 10) / 100, f = num(pc, "frequency", 25), noise = num(pc, "noise", 2) / 100, vcc;
                long shakeStart = -1, t;
                double out = 0.5;
                double value(long tNs) {
                    double s = tNs / 1e9;
                    double a = amp * Math.sin(2 * Math.PI * f * s);
                    if (shakeStart >= 0) {
                        double el = (tNs - shakeStart) / 1e9;
                        if (el < 1.5) a += 0.8 * Math.exp(-el / 0.6) * Math.sin(2 * Math.PI * 37 * el);
                        else shakeStart = -1;
                    }
                    a += noise * (rnd.nextDouble() * 2 - 1);
                    return Math.max(0, Math.min(1, 0.5 + a / 2));
                }
                @Override public void stamp(Stamper s) {
                    int g = s.node("GND");
                    s.resistor(s.node("VCC"), g, 3.3 / 350e-6);
                    s.thevenin(s.node("AO"), g, vcc * out, 100);
                }
                @Override public boolean update(SolutionView sol) {
                    double v = sol.v("VCC") - sol.v("GND");
                    boolean ch = Math.abs(v - vcc) > 1e-4;
                    vcc = v;
                    return ch;
                }
                boolean moving() { return amp > 0 || noise > 0 || shakeStart >= 0; }
                @Override public long nextEvent(long now) { return moving() ? Math.max(now, t + 500 * SimTime.US) : Long.MAX_VALUE; }
                @Override public boolean onTime(long now) {
                    t = now;
                    out = value(now);
                    return true;
                }
                @Override public boolean press(boolean down, long now) {
                    if (down) { shakeStart = now; t = now - 500 * SimTime.US; }
                    return down;
                }
                @Override public boolean setProperty(String k, String v) {
                    switch (k) {
                        case "amplitude" -> amp = Units.parseOr(v, amp * 100) / 100;
                        case "frequency" -> f = Units.parseOr(v, f);
                        case "noise" -> noise = Units.parseOr(v, noise * 100) / 100;
                        default -> { return false; }
                    }
                    return true;
                }
                @Override public List<Readout> readouts(long now) {
                    return List.of(new Readout("AO", Units.format(vcc * out, "V")), new Readout("Shake", shakeStart >= 0 ? "shaking" : "—"));
                }
            };
        }
    }

    // ================================================================== pulse / encoder square-wave generator

    static final class PulseGen extends BaseDef {
        PulseGen() {
            super("PULSE_GEN", "Pulse generator", "Instruments", "G", "Square-wave / pulse source (encoder simulator): frequency, pulse count, or one pulse per click.");
            pin("OUT", 40, 0, PinDef.Kind.OUTPUT, "Pulse output");
            pin("GND", 0, 40, PinDef.Kind.GROUND, "Ground");
            bounds = new Bounds(-40, -30, 80, 70);
            props.add(PropertyDef.live("frequency", "Frequency", "10", "Hz", 0.1, 100000, "Pulse rate while running."));
            props.add(PropertyDef.live("count", "Pulse count", "0", "", 0, 100000, "Number of pulses to send, then stop (0 = continuous)."));
            props.add(PropertyDef.number("level", "High level", "3.3", "V", "Output voltage when HIGH (3.3 V for the ESP32 / FPGA)."));
            props.add(PropertyDef.liveBool("enabled", "Running", true, "Off: the output stays LOW (click the part for single pulses)."));
            datasheet = Datasheet.of("Pulse / encoder generator", "Ideal square-wave source with 50 Ω output resistance and 50 % duty.",
                    List.of("OUT — pulses", "GND"), List.of("0.1 Hz … 100 kHz", "Click: one 1 ms pulse"),
                    "Exp 12: drives pulse_in of the FPGA counter.");
        }

        @Override public boolean interactive() { return true; }

        @Override public void draw(SymbolPainter p, DrawContext dc) {
            p.stroke(SymbolPainter.FG);
            p.lineWidth(1.4);
            p.roundRect(-30, -26, 60, 46, 4);
            p.line(30, 0, 40, 0);
            p.line(0, 20, 0, 40);
            p.polyline(new double[]{-20, -12, -12, 0, 0, 12, 12, 20}, new double[]{0, 0, -12, -12, 0, 0, -12, -12});
            p.fill(SymbolPainter.FG);
            p.text(0, 14, Units.format(dc.num("frequency", 10), "Hz"), 8, Align.CENTER);
            p.fill(SymbolPainter.MUTED);
            p.text(0, -32, dc.id(), 10, Align.CENTER);
        }

        @Override public ComponentModel createModel(PlacedComponent pc) {
            double level = num(pc, "level", 3.3);
            return new ComponentModel() {
                double f = num(pc, "frequency", 10);
                long count = (long) num(pc, "count", 0), sent, start = 0, manualUntil = -1, next;
                boolean enabled = Boolean.parseBoolean(pc.prop("enabled", "true")), high, manual;
                long half() { return Math.max(1, (long) (SimTime.S / f / 2)); }
                @Override public void stamp(Stamper s) { s.thevenin(s.node("OUT"), s.node("GND"), high || manual ? level : 0, 50); }
                @Override public long nextEvent(long now) {
                    long e = Long.MAX_VALUE;
                    if (manual) e = manualUntil;
                    if (enabled && (count == 0 || sent < count)) e = Math.min(e, Math.max(now, next));
                    return e;
                }
                @Override public boolean onTime(long now) {
                    boolean ch = false;
                    if (manual && now >= manualUntil) { manual = false; ch = true; }
                    if (enabled && (count == 0 || sent < count) && now >= next) {
                        high = !high;
                        if (!high) sent++;
                        next = now + half();
                        ch = true;
                    }
                    return ch;
                }
                @Override public boolean press(boolean down, long now) {
                    if (!down) return false;
                    manual = true;
                    manualUntil = now + SimTime.MS;
                    return true;
                }
                @Override public boolean setProperty(String k, String v) {
                    switch (k) {
                        case "frequency" -> f = Math.max(0.1, Units.parseOr(v, f));
                        case "count" -> { count = (long) Units.parseOr(v, count); sent = 0; }
                        case "enabled" -> { enabled = Boolean.parseBoolean(v); if (!enabled) high = false; }
                        default -> { return false; }
                    }
                    return true;
                }
                @Override public List<Readout> readouts(long now) {
                    return List.of(new Readout("Output", high || manual ? "HIGH" : "LOW"), new Readout("Pulses sent", String.valueOf(sent)));
                }
            };
        }
    }

    // ================================================================== I2C sensor modules

    /** Bit-level I2C device on a 4-pin module (VCC, GND, SCL, SDA + an address pin). */
    abstract static class I2cModule extends DigitalModel {
        final I2cSlave slave;

        I2cModule(String id, List<String> inputs, I2cSlave slave) {
            super(id, "VCC", inputs);
            this.slave = slave;
            output("SDA", true, Out.RELEASED);
        }

        @Override protected void inputsChanged(long t) {
            boolean low = slave.step(in("SCL"), in("SDA"), rose("SCL"), fell("SCL"), rose("SDA"), fell("SDA"));
            set("SDA", low ? Out.LOW : Out.RELEASED);
        }
    }

    static abstract class I2cSensorDef extends BaseDef {
        I2cSensorDef(String type, String name, String summary, String addrPin) {
            super(type, name, "Sensors", "U", summary);
            pin("VCC", -60, 40, PinDef.Kind.POWER_IN, "Supply 3.3 V");
            pin("GND", -20, 40, PinDef.Kind.GROUND, "Ground");
            pin("SCL", 20, 40, PinDef.Kind.INPUT, "I2C clock");
            pin("SDA", 60, 40, PinDef.Kind.BIDIR, "I2C data (open drain)");
            pin(addrPin, 100, 40, PinDef.Kind.INPUT, "Address select (LOW / HIGH)");
            bounds = new Bounds(-76, -46, 192, 90);
        }

        @Override public boolean requiresConnection(PinDef p) { return !p.name().equals(pins.get(4).name()); }
    }

    /** BMP280: temperature + pressure, chip id 0x58, address 0x76 (SDO low) / 0x77. Bosch datasheet compensation. */
    static final class Bmp280 extends I2cSensorDef {
        static final int T1 = 27504, T2 = 26435, T3 = -1000, P1 = 36477, P2 = -10685, P3 = 3024, P4 = 2855, P5 = 140, P6 = -7,
                P7 = 15500, P8 = -14600, P9 = 6000;

        Bmp280() {
            super("BMP280", "BMP280 pressure/temperature (I2C)", "Bosch barometric sensor on I2C (0x76 / 0x77).", "SDO");
            props.add(PropertyDef.live("temperature", "Temperature", "4.5", "°C", -40, 85, "Air temperature."));
            props.add(PropertyDef.live("pressure", "Pressure", "1013.25", "hPa", 300, 1100, "Air pressure."));
            datasheet = Datasheet.of("BMP280 module (GY-BMP280)",
                    "Registers: chip id 0xD0 = 0x58, reset 0xE0 (write 0xB6), ctrl_meas 0xF4, config 0xF5, press 0xF7–0xF9, temp 0xFA–0xFC, "
                            + "calibration 0x88–0x9F. Data reads 0x80000 until ctrl_meas selects forced or normal mode.",
                    List.of("VCC 3.3 V", "GND", "SCL", "SDA (needs pull-ups)", "SDO — address bit 0: GND → 0x76, VCC → 0x77"),
                    List.of("Temperature ±1 °C, pressure ±1 hPa", "Register pointer write, then read with auto-increment",
                            "EmbedLab computes the raw ADC values from the Bosch compensation formula with fixed calibration constants"),
                    "Exp 4: digital sensor on GPIO21 (SDA) / GPIO22 (SCL) next to the analog TMP36.");
        }

        static double tempFromRaw(long adcT) {
            double v1 = (adcT / 16384.0 - T1 / 1024.0) * T2;
            double v2 = Math.pow(adcT / 131072.0 - T1 / 8192.0, 2) * T3;
            return (v1 + v2) / 5120.0;
        }

        static double tFine(long adcT) {
            double v1 = (adcT / 16384.0 - T1 / 1024.0) * T2;
            double v2 = Math.pow(adcT / 131072.0 - T1 / 8192.0, 2) * T3;
            return v1 + v2;
        }

        static double pressFromRaw(long adcP, double tFine) {
            double v1 = tFine / 2.0 - 64000.0;
            double v2 = v1 * v1 * P6 / 32768.0;
            v2 = v2 + v1 * P5 * 2.0;
            v2 = v2 / 4.0 + P4 * 65536.0;
            v1 = (P3 * v1 * v1 / 524288.0 + P2 * v1) / 524288.0;
            v1 = (1.0 + v1 / 32768.0) * P1;
            if (v1 == 0) return 0;
            double p = 1048576.0 - adcP;
            p = (p - v2 / 4096.0) * 6250.0 / v1;
            v1 = P9 * p * p / 2147483648.0;
            v2 = p * P8 / 32768.0;
            return p + (v1 + v2 + P7) / 16.0;
        }

        static long rawTemp(double t) {
            long lo = 0, hi = (1 << 20) - 1;
            while (lo < hi) { long mid = (lo + hi) >>> 1; if (tempFromRaw(mid) < t) lo = mid + 1; else hi = mid; }
            return lo;
        }

        static long rawPress(double pa, double tFine) {
            long lo = 0, hi = (1 << 20) - 1;          // pressure falls as the raw value rises
            while (lo < hi) { long mid = (lo + hi) >>> 1; if (pressFromRaw(mid, tFine) > pa) lo = mid + 1; else hi = mid; }
            return lo;
        }

        @Override public void draw(SymbolPainter p, DrawContext dc) {
            module(p, dc, "BMP280", String.format("%.1f °C · %.0f hPa", dc.num("temperature", 4.5), dc.num("pressure", 1013.25)), pins, "#5A2F6B");
        }

        @Override public ComponentModel createModel(PlacedComponent pc) {
            int[] regs = new int[256];
            double[] tp = {num(pc, "temperature", 4.5), num(pc, "pressure", 1013.25)};
            int[] cal = {T1, T2, T3, P1, P2, P3, P4, P5, P6, P7, P8, P9};
            for (int i = 0; i < 12; i++) { regs[0x88 + 2 * i] = cal[i] & 0xFF; regs[0x89 + 2 * i] = (cal[i] >> 8) & 0xFF; }
            regs[0xD0] = 0x58;
            int[] ptr = {0};
            boolean[] first = {true};
            Runnable refresh = () -> {
                boolean on = (regs[0xF4] & 3) != 0;
                long rt = on ? rawTemp(tp[0]) : 0x80000, rp = on ? rawPress(tp[1] * 100, tFine(rawTemp(tp[0]))) : 0x80000;
                regs[0xFA] = (int) (rt >> 12) & 0xFF; regs[0xFB] = (int) (rt >> 4) & 0xFF; regs[0xFC] = (int) (rt << 4) & 0xF0;
                regs[0xF7] = (int) (rp >> 12) & 0xFF; regs[0xF8] = (int) (rp >> 4) & 0xFF; regs[0xF9] = (int) (rp << 4) & 0xF0;
            };
            refresh.run();
            I2cModule[] self = new I2cModule[1];
            I2cSlave slave = new I2cSlave() {
                @Override protected boolean address(int a) { return a == (self[0].in("SDO") ? 0x77 : 0x76); }
                @Override protected void started() { first[0] = true; }
                @Override protected boolean writeByte(int b) {
                    if (first[0]) { ptr[0] = b; first[0] = false; return true; }
                    if (ptr[0] == 0xE0 && b == 0xB6) { regs[0xF4] = 0; regs[0xF5] = 0; }
                    else if (ptr[0] == 0xF4 || ptr[0] == 0xF5) regs[ptr[0]] = b;
                    if (ptr[0] == 0xF4) refresh.run();
                    ptr[0] = (ptr[0] + 1) & 0xFF;
                    return true;
                }
                @Override protected int readByte() {
                    if ((regs[0xF4] & 3) == 1) refresh.run();          // forced mode: a measurement for this read
                    int v = regs[ptr[0]];
                    ptr[0] = (ptr[0] + 1) & 0xFF;
                    return v;
                }
            };
            self[0] = new I2cModule(pc.id, List.of("SCL", "SDA", "SDO"), slave) {
                @Override public boolean setProperty(String k, String v) {
                    if (k.equals("temperature")) tp[0] = Units.parseOr(v, tp[0]);
                    else if (k.equals("pressure")) tp[1] = Units.parseOr(v, tp[1]);
                    else return false;
                    refresh.run();
                    return false;
                }
                @Override public List<Readout> readouts(long now) {
                    return List.of(new Readout("Address", String.format("0x%02X", in("SDO") ? 0x77 : 0x76)),
                            new Readout("Mode", switch (regs[0xF4] & 3) { case 0 -> "sleep (data 0x80000)"; case 3 -> "normal"; default -> "forced"; }));
                }
            };
            return self[0];
        }
    }

    /** SHT31: temperature + humidity, commands 0x2400 / 0x2C06, CRC-8 (0x31), address 0x44 (ADDR low) / 0x45. */
    static final class Sht31 extends I2cSensorDef {
        Sht31() {
            super("SHT31", "SHT31 humidity/temperature (I2C)", "Sensirion digital humidity sensor on I2C (0x44 / 0x45).", "ADDR");
            props.add(PropertyDef.live("temperature", "Temperature", "4.5", "°C", -40, 125, "Air temperature."));
            props.add(PropertyDef.live("humidity", "Humidity", "82", "%RH", 0, 100, "Relative humidity."));
            datasheet = Datasheet.of("SHT31-D module",
                    "Send a 16-bit command (0x2400 single shot, high repeatability), wait 15 ms, read 6 bytes: T msb, T lsb, CRC, RH msb, RH lsb, CRC.",
                    List.of("VCC 2.4–5.5 V", "GND", "SCL", "SDA (needs pull-ups)", "ADDR — GND → 0x44, VCC → 0x45"),
                    List.of("T = −45 + 175 × raw / 65535 °C", "RH = 100 × raw / 65535 %", "CRC-8: polynomial 0x31, init 0xFF",
                            "While measuring, the sensor NACKs a read (as the real chip does)"),
                    "Exp 4: humidity of the cold-storage room.");
        }

        static int crc8(int a, int b) {
            int crc = 0xFF;
            for (int x : new int[]{a, b}) {
                crc ^= x;
                for (int i = 0; i < 8; i++) crc = (crc & 0x80) != 0 ? ((crc << 1) ^ 0x31) & 0xFF : (crc << 1) & 0xFF;
            }
            return crc;
        }

        @Override public void draw(SymbolPainter p, DrawContext dc) {
            module(p, dc, "SHT31", String.format("%.1f °C · %.0f %%RH", dc.num("temperature", 4.5), dc.num("humidity", 82)), pins, "#1F4A5A");
        }

        @Override public ComponentModel createModel(PlacedComponent pc) {
            double[] th = {num(pc, "temperature", 4.5), num(pc, "humidity", 82)};
            int[] out = new int[6];
            int[] idx = {0};
            long[] readyAt = {Long.MAX_VALUE};
            List<Integer> cmd = new ArrayList<>();
            I2cModule[] self = new I2cModule[1];
            I2cSlave slave = new I2cSlave() {
                @Override protected boolean address(int a) { return a == (self[0].in("ADDR") ? 0x45 : 0x44); }
                @Override protected boolean acceptAddress(boolean read) { return !read || self[0].nowNs() >= readyAt[0]; }
                @Override protected void started() { cmd.clear(); }
                @Override protected boolean writeByte(int b) {
                    cmd.add(b);
                    if (cmd.size() == 2) {
                        int c = cmd.get(0) << 8 | cmd.get(1);
                        if (c == 0x2400 || c == 0x2C06 || c == 0x2400 + 0x0B || c == 0x2416) {
                            int rt = (int) Math.round((th[0] + 45) / 175.0 * 65535), rh = (int) Math.round(th[1] / 100.0 * 65535);
                            rt = Math.max(0, Math.min(65535, rt));
                            rh = Math.max(0, Math.min(65535, rh));
                            out[0] = rt >> 8; out[1] = rt & 0xFF; out[2] = crc8(out[0], out[1]);
                            out[3] = rh >> 8; out[4] = rh & 0xFF; out[5] = crc8(out[3], out[4]);
                            idx[0] = 0;
                            readyAt[0] = self[0].nowNs() + 15 * SimTime.MS;
                        }
                    }
                    return true;
                }
                @Override protected int readByte() { return idx[0] < 6 ? out[idx[0]++] : 0xFF; }
            };
            self[0] = new I2cModule(pc.id, List.of("SCL", "SDA", "ADDR"), slave) {
                @Override public boolean setProperty(String k, String v) {
                    if (k.equals("temperature")) th[0] = Units.parseOr(v, th[0]);
                    else if (k.equals("humidity")) th[1] = Units.parseOr(v, th[1]);
                    else return false;
                    return false;
                }
                @Override public List<Readout> readouts(long now) {
                    return List.of(new Readout("Address", String.format("0x%02X", in("ADDR") ? 0x45 : 0x44)));
                }
            };
            return self[0];
        }
    }
}
