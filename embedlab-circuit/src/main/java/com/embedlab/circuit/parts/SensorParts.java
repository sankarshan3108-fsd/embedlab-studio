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
        return List.of(new Ldr(), new Ntc(), new Lm35(), new Pir(), new Ultrasonic(), new IrObstacle(), new Hall(), new Reed(),
                new Encoder(), new AnalogSource());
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

    // ================================================================== LDR

    static final class Ldr extends BaseDef {
        Ldr() {
            super("LDR", "LDR (light sensor)", "Sensors", "R", "Light-dependent resistor: resistance falls as light increases.");
            pin("1", -40, 0, PinDef.Kind.PASSIVE, "Terminal 1");
            pin("2", 40, 0, PinDef.Kind.PASSIVE, "Terminal 2");
            bounds = new Bounds(-40, -28, 80, 48);
            props.add(PropertyDef.live("lux", "Illuminance", "100", "lux", 0.1, 10000, "Light falling on the sensor (0.1 lux dark room … 10 000 lux daylight)."));
            props.add(PropertyDef.number("r10", "Resistance at 10 lux", "10k", "Ω", "From the datasheet (GL5528: 8–20 kΩ)."));
            props.add(PropertyDef.number("gamma", "Gamma", "0.7", "", "Slope of log R vs log lux (typ. 0.6–0.8)."));
            datasheet = Datasheet.of("GL5528-style CdS photoresistor", "R = R10 · (lux / 10)^(−γ).",
                    List.of("1, 2 — non-polarised"), List.of("R10 ≈ 10 kΩ, γ ≈ 0.7", "Dark resistance ≥ 1 MΩ", "Response time 20–30 ms"),
                    "Voltage divider with a fixed resistor into an ADC input: automatic street lights, light meters.");
        }

        @Override public void draw(SymbolPainter p, DrawContext dc) {
            Symbols.lead(p, -40, 0, -20, 0);
            Symbols.lead(p, 20, 0, 40, 0);
            p.stroke(SymbolPainter.FG);
            p.rect(-20, -8, 40, 16);
            Symbols.resistorBody(p, -16, 16);
            p.stroke("#D97706");
            Symbols.arrow(p, -18, -26, -8, -14);
            Symbols.arrow(p, -6, -26, 4, -14);
            Symbols.label(p, dc, Units.format(dc.num("lux", 100), "lx"), 18, -16);
            Symbols.readouts(p, dc, 0, 22);
        }

        @Override public ComponentModel createModel(PlacedComponent pc) {
            return new ComponentModel() {
                double lux = num(pc, "lux", 100), r10 = num(pc, "r10", 10e3), gamma = num(pc, "gamma", 0.7);
                double r() { return Formulas.ldrResistance(r10, gamma, lux); }
                @Override public void stamp(Stamper s) { s.resistor("1", "2", r()); }
                @Override public boolean setProperty(String k, String v) {
                    if (!k.equals("lux")) return false;
                    lux = Units.parseOr(v, lux);
                    return true;
                }
                @Override public List<Readout> readouts(long now) { return List.of(new Readout("R", Units.format(r(), "Ω"))); }
            };
        }
    }

    // ================================================================== NTC

    static final class Ntc extends BaseDef {
        Ntc() {
            super("NTC", "NTC thermistor", "Sensors", "RT", "Resistance falls as temperature rises (β model).");
            pin("1", -40, 0, PinDef.Kind.PASSIVE, "Terminal 1");
            pin("2", 40, 0, PinDef.Kind.PASSIVE, "Terminal 2");
            bounds = new Bounds(-40, -28, 80, 48);
            props.add(PropertyDef.live("temperature", "Temperature", "25", "°C", -40, 125, "Temperature of the thermistor."));
            props.add(PropertyDef.number("r25", "R at 25 °C", "10k", "Ω", "Nominal resistance R25."));
            props.add(PropertyDef.number("beta", "β", "3950", "K", "β constant (typ. 3435–3950 K)."));
            datasheet = Datasheet.of("10 kΩ NTC (β = 3950 K)", "R(T) = R25 · e^(β(1/T − 1/T25)), T in kelvin.",
                    List.of("1, 2 — non-polarised"), List.of("R25 = 10 kΩ ±1 %", "β(25/50) = 3950 K", "Range −40 … 125 °C"),
                    "Temperature measurement with a divider and the ADC; battery and motor over-temperature protection.");
        }

        @Override public void draw(SymbolPainter p, DrawContext dc) {
            Symbols.lead(p, -40, 0, -20, 0);
            Symbols.lead(p, 20, 0, 40, 0);
            p.stroke(SymbolPainter.FG);
            p.rect(-20, -8, 40, 16);
            p.line(-24, 12, 18, -14);
            p.line(18, -14, 26, -14);
            p.fill(SymbolPainter.FG);
            p.text(-26, 18, "−t°", 8, Align.CENTER);
            Symbols.label(p, dc, dc.num("temperature", 25) + " °C", 0, -18);
            Symbols.readouts(p, dc, 0, 24);
        }

        @Override public ComponentModel createModel(PlacedComponent pc) {
            return new ComponentModel() {
                double t = num(pc, "temperature", 25), r25 = num(pc, "r25", 10e3), beta = num(pc, "beta", 3950);
                double r() { return Formulas.ntcResistance(r25, beta, 25, t); }
                @Override public void stamp(Stamper s) { s.resistor("1", "2", r()); }
                @Override public boolean setProperty(String k, String v) {
                    if (!k.equals("temperature")) return false;
                    t = Units.parseOr(v, t);
                    return true;
                }
                @Override public List<Readout> readouts(long now) { return List.of(new Readout("R", Units.format(r(), "Ω"))); }
            };
        }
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

    /** HC-SR501 PIR: OUT goes HIGH (3.3 V) for the hold time after motion. */
    static final class Pir extends DigitalModule {
        Pir() {
            super("PIR", "PIR motion sensor", "PIR", "HC-SR501 style: 3.3 V HIGH output for the hold time after motion. Click = motion.",
                    "motion", "motion", "#E2E8F0");
            props.add(PropertyDef.number("hold", "Hold time", "3", "s", "How long OUT stays HIGH after motion (0.3 s … 300 s on the real module)."));
            datasheet = Datasheet.of("HC-SR501 PIR module", "Pyroelectric motion detector with a fixed 3.3 V logic output.",
                    List.of("VCC — 4.5–20 V", "OUT — 3.3 V HIGH when motion was detected", "GND"),
                    List.of("Hold time adjustable 0.3 s – ~5 min (re-trigger mode H)", "Detection range up to ~7 m", "Warm-up ~1 min (not simulated)"),
                    "Security systems, automatic lights. Works with 3.3 V and 5 V MCUs.");
        }

        @Override public void draw(SymbolPainter p, DrawContext dc) {
            super.draw(p, dc);
            p.fill("#FFFFFFAA");
            p.fillOval(-12, -26, 24, 12);
        }

        @Override public ComponentModel createModel(PlacedComponent pc) {
            double holdNs = num(pc, "hold", 3) * SimTime.S;
            return new DigitalModel() {
                long until = -1, now;
                @Override boolean active() { return until >= 0 && now < until; }
                @Override public void stamp(Stamper s) {
                    int gnd = s.node("GND");
                    s.resistor(s.node("VCC"), gnd, 50e3);
                    boolean powered = vcc >= 4.5;
                    s.thevenin(s.node("OUT"), gnd, powered && active() ? 3.3 : 0, 100);
                }
                @Override public void commit(SolutionView sol, long t) { now = t; }
                @Override public boolean press(boolean down, long t) {
                    if (!down) return false;
                    now = t;
                    until = t + (long) holdNs;
                    return true;
                }
                @Override public boolean setProperty(String k, String v) {
                    if (!k.equals("motion") || !Boolean.parseBoolean(v)) return false;
                    until = now + (long) holdNs;
                    return true;
                }
                @Override public long nextEvent(long t) { return until >= 0 && until > now ? until : Long.MAX_VALUE; }
                @Override public boolean onTime(long t) { now = t; return true; }
                @Override public List<Readout> readouts(long t) { return List.of(new Readout("OUT", active() ? "HIGH (motion)" : "LOW")); }
            };
        }
    }

    /** FC-51 IR obstacle sensor: OUT LOW when an obstacle is close (10 kΩ pull-up on the module). */
    static final class IrObstacle extends DigitalModule {
        IrObstacle() {
            super("IR_OBSTACLE", "IR obstacle sensor", "IR obstacle", "FC-51 style: OUT goes LOW when an obstacle is detected. Click = obstacle.",
                    "obstacle", "obstacle", "#1E3A5F");
            datasheet = Datasheet.of("FC-51 IR obstacle module", "IR LED + photodiode with an LM393 comparator; active-LOW output.",
                    List.of("VCC — 3.3–5 V", "OUT — LOW = obstacle (10 kΩ pull-up on board)", "GND"),
                    List.of("Range 2–30 cm (set by trimmer)", "Output follows VCC level"), "Line followers, obstacle-avoiding robots, counters.");
        }

        @Override public ComponentModel createModel(PlacedComponent pc) {
            return new DigitalModel() {
                { state = Boolean.parseBoolean(pc.prop("obstacle", "false")); }
                @Override boolean active() { return state; }
                @Override public void stamp(Stamper s) {
                    int gnd = s.node("GND"), out = s.node("OUT");
                    s.resistor(s.node("VCC"), gnd, 20e3);
                    s.resistor(out, s.node("VCC"), 10e3);
                    if (state && vcc > 2.5) s.resistor(out, gnd, 25);
                }
                @Override public boolean setProperty(String k, String v) {
                    if (!k.equals("obstacle")) return false;
                    state = Boolean.parseBoolean(v);
                    return true;
                }
                @Override public List<Readout> readouts(long t) { return List.of(new Readout("OUT", state ? "LOW (obstacle)" : "HIGH")); }
            };
        }
    }

    /** A3144 Hall switch: open-collector, LOW when a magnet is near; needs an external pull-up. */
    static final class Hall extends DigitalModule {
        Hall() {
            super("HALL", "Hall-effect sensor", "A3144", "Open-collector output pulls LOW near a magnet. Needs a pull-up resistor. Click = magnet.",
                    "magnet", "magnet", "#334155");
            datasheet = Datasheet.of("A3144 unipolar Hall switch", "Turns its open-collector output on (LOW) when a south pole is near.",
                    List.of("VCC — 4.5–24 V", "OUT — open collector (add a 10 kΩ pull-up or use INPUT_PULLUP)", "GND"),
                    List.of("Operate ≈ 35 mT, release ≈ 25 mT (hysteresis)", "Sink up to 25 mA"),
                    "RPM measurement, door sensors, brushless motor position.");
        }

        @Override public ComponentModel createModel(PlacedComponent pc) {
            return new DigitalModel() {
                { state = Boolean.parseBoolean(pc.prop("magnet", "false")); }
                @Override boolean active() { return state; }
                @Override public void stamp(Stamper s) {
                    int gnd = s.node("GND");
                    s.resistor(s.node("VCC"), gnd, 1e3);
                    if (state && vcc >= 4.5) s.resistor(s.node("OUT"), gnd, 25);
                }
                @Override public boolean setProperty(String k, String v) {
                    if (!k.equals("magnet")) return false;
                    state = Boolean.parseBoolean(v);
                    return true;
                }
                @Override public List<Readout> readouts(long t) { return List.of(new Readout("OUT", state ? "LOW (magnet)" : "off (open collector)")); }
            };
        }

        @Override public boolean requiresConnection(PinDef p) { return true; }
    }

    // ================================================================== reed switch

    static final class Reed extends BaseDef {
        Reed() {
            super("REED", "Reed switch", "Sensors", "SW", "Contacts close when a magnet is near. Click = magnet.");
            pin("1", -40, 0, PinDef.Kind.PASSIVE, "Contact 1");
            pin("2", 40, 0, PinDef.Kind.PASSIVE, "Contact 2");
            bounds = new Bounds(-40, -24, 80, 40);
            props.add(PropertyDef.liveBool("magnet", "Magnet near", false, "Click the switch while running."));
            datasheet = Datasheet.of("Glass reed switch (normally open)", "Two ferromagnetic reeds sealed in glass close in a magnetic field.",
                    List.of("1, 2 — contacts"), List.of("Contact resistance < 0.1 Ω", "Bounce ≈ 0.5 ms", "Switching 10 W max"),
                    "Door/window alarms, liquid-level floats, bicycle speedometers.");
        }

        @Override public boolean interactive() { return true; }

        @Override public void draw(SymbolPainter p, DrawContext dc) {
            boolean closed = dc.model() instanceof SwitchState m ? m.closed() : Boolean.parseBoolean(dc.prop("magnet", "false"));
            Symbols.lead(p, -40, 0, -22, 0);
            Symbols.lead(p, 22, 0, 40, 0);
            p.stroke(SymbolPainter.MUTED);
            p.roundRect(-26, -10, 52, 20, 10);
            p.stroke(SymbolPainter.FG);
            p.line(-22, 0, closed ? 2 : -2, closed ? 0 : -4);
            p.line(22, 0, -2, 0);
            p.fill(SymbolPainter.MUTED);
            p.text(0, 22, dc.id() + (closed ? " (magnet)" : ""), 10, Align.CENTER);
        }

        @Override public ComponentModel createModel(PlacedComponent pc) {
            return new SwitchState() {
                boolean closed = Boolean.parseBoolean(pc.prop("magnet", "false"));
                @Override public boolean closed() { return closed; }
                @Override public void stamp(Stamper s) { if (closed) s.resistor("1", "2", 0.1); }
                @Override public boolean press(boolean down, long now) { if (!down) return false; closed = !closed; return true; }
                @Override public boolean setProperty(String k, String v) {
                    if (!k.equals("magnet")) return false;
                    closed = Boolean.parseBoolean(v);
                    return true;
                }
            };
        }
    }

    interface SwitchState extends ComponentModel { boolean closed(); }

    // ================================================================== HC-SR04

    static final class Ultrasonic extends BaseDef {
        static final long ECHO_DELAY = 460 * SimTime.US;

        Ultrasonic() {
            super("HC_SR04", "HC-SR04 ultrasonic sensor", "Sensors", "U",
                    "10 µs TRIG pulse → ECHO HIGH for 2·d / 343 m/s (≈ 58 µs per cm).");
            pin("VCC", -30, 40, PinDef.Kind.POWER_IN, "5 V supply");
            pin("TRIG", -10, 40, PinDef.Kind.INPUT, "Trigger input (≥ 10 µs HIGH pulse)");
            pin("ECHO", 10, 40, PinDef.Kind.OUTPUT, "Echo output (5 V level!)");
            pin("GND", 30, 40, PinDef.Kind.GROUND, "Ground");
            bounds = new Bounds(-40, -36, 80, 76);
            props.add(PropertyDef.live("distance", "Distance", "50", "cm", 2, 450, "Distance to the object (range 2–400 cm)."));
            datasheet = Datasheet.of("HC-SR04", "Ultrasonic ranging module, 40 kHz.",
                    List.of("VCC — 5 V", "TRIG — HIGH for ≥ 10 µs starts a measurement", "ECHO — HIGH for the round-trip time (5 V!)", "GND"),
                    List.of("Range 2–400 cm, resolution ≈ 0.3 cm", "Echo width t = 2d / 343 m/s ≈ 58.3 µs/cm",
                            "No echo: ECHO HIGH ≈ 38 ms (timeout)", "Use a divider on ECHO for 3.3 V MCUs"),
                    "Distance measurement with pulseIn() or timer input capture; parking sensors, robots, level meters.");
        }

        @Override public double nominalVoltage(PlacedComponent pc, String pin) { return Double.NaN; }

        @Override public void draw(SymbolPainter p, DrawContext dc) {
            module(p, dc, "HC-SR04", "#1D4ED8", pins, null);
            p.stroke("#CBD5E1");
            p.fill("#94A3B8");
            p.fillCircle(-20, -2, 10);
            p.fillCircle(20, -2, 10);
            p.fill("#F8FAFC");
            p.text(0, 2, Math.round(dc.num("distance", 50)) + " cm", 8, Align.CENTER);
        }

        @Override public ComponentModel createModel(PlacedComponent pc) {
            return new ComponentModel() {
                double distCm = num(pc, "distance", 50), vcc;
                double trigV;
                long trigRise = -1, echoStart = -1, echoEnd = -1, now;
                boolean echoHigh, warnedPower;
                final List<String> warn = new ArrayList<>();

                @Override public void stamp(Stamper s) {
                    int gnd = s.node("GND");
                    s.resistor(s.node("VCC"), gnd, 330);                              // ~15 mA at 5 V
                    s.resistor(s.node("TRIG"), gnd, 10e3);
                    s.thevenin(s.node("ECHO"), gnd, echoHigh ? Math.max(0, vcc) : 0, 50);
                }

                @Override public boolean update(SolutionView sol) {
                    double nv = sol.v("VCC") - sol.v("GND");
                    boolean ch = echoHigh && Math.abs(nv - vcc) > 0.05;
                    vcc = nv;
                    return ch;
                }

                @Override public void commit(SolutionView sol, long t) {
                    now = t;
                    double tv = sol.v("TRIG") - sol.v("GND");
                    boolean was = trigV > 2.0, is = tv > 2.0;
                    trigV = tv;
                    if (!was && is) trigRise = t;
                    if (was && !is && trigRise >= 0 && echoStart < 0 && !echoHigh) {
                        long width = t - trigRise;
                        trigRise = -1;
                        if (vcc < 4.5) {
                            if (!warnedPower) { warnedPower = true; warn.add(pc.id + " (HC-SR04) needs 5 V on VCC to measure."); }
                            return;
                        }
                        if (width < 10 * SimTime.US) {
                            warn.add(pc.id + ": TRIG pulse was " + SimTime.format(width) + " — the HC-SR04 needs at least 10 µs.");
                            return;
                        }
                        double meters = distCm / 100.0;
                        long echo = meters > 4.0 ? 38 * SimTime.MS : SimTime.ofSeconds(Formulas.ultrasonicEchoTime(meters));
                        echoStart = t + ECHO_DELAY;
                        echoEnd = echoStart + echo;
                    }
                }

                @Override public long nextEvent(long t) {
                    if (echoStart >= 0) return echoStart;
                    if (echoHigh) return echoEnd;
                    return Long.MAX_VALUE;
                }

                @Override public boolean onTime(long t) {
                    if (echoStart >= 0 && t >= echoStart) { echoStart = -1; echoHigh = true; return true; }
                    if (echoHigh && t >= echoEnd) { echoHigh = false; return true; }
                    return false;
                }

                @Override public boolean setProperty(String k, String v) {
                    if (!k.equals("distance")) return false;
                    distCm = Units.parseOr(v, distCm);
                    return false;
                }

                @Override public List<Readout> readouts(long t) {
                    double w = Formulas.ultrasonicEchoTime(distCm / 100.0);
                    return List.of(new Readout("Echo width", distCm > 400 ? "38 ms (no echo)" : SimTime.format(SimTime.ofSeconds(w))),
                            new Readout("ECHO", echoHigh ? "HIGH" : "LOW"));
                }

                @Override public List<String> drainWarnings() { List<String> w = List.copyOf(warn); warn.clear(); return w; }
            };
        }
    }

    // ================================================================== rotary encoder

    static final class Encoder extends BaseDef {
        static final long STEP = 2 * SimTime.MS;

        Encoder() {
            super("ENCODER", "Rotary encoder", "Sensors", "ENC",
                    "KY-040 style: quadrature A/B (10 kΩ pull-ups on +) and a push switch. Change Position to turn it; click = push.");
            pin("CLK", -40, 40, PinDef.Kind.OUTPUT, "A (CLK) — pulled up to +, LOW when the contact closes");
            pin("DT", -20, 40, PinDef.Kind.OUTPUT, "B (DT)");
            pin("SW", 0, 40, PinDef.Kind.OUTPUT, "Push switch to GND (no pull-up: use INPUT_PULLUP)");
            pin("+", 20, 40, PinDef.Kind.POWER_IN, "Supply for the pull-ups (3.3 or 5 V)");
            pin("GND", 40, 40, PinDef.Kind.GROUND, "Ground");
            bounds = new Bounds(-50, -40, 100, 80);
            props.add(PropertyDef.live("position", "Position", "0", "detents", -100, 100,
                    "Turning by +1 detent (clockwise) produces one full quadrature cycle with A leading B."));
            datasheet = Datasheet.of("KY-040 rotary encoder", "Incremental mechanical encoder, 20 detents/turn, with push switch.",
                    List.of("CLK (A), DT (B) — open contacts to GND with 10 kΩ pull-ups to +", "SW — switch to GND", "+ — 3.3–5 V", "GND"),
                    List.of("Clockwise: A falls before B", "One quadrature cycle (4 edges) per detent", "Contact bounce not simulated"),
                    "Menus and volume knobs; decode A/B with an EXTI interrupt on A and read B.");
        }

        @Override public boolean interactive() { return true; }

        @Override public void draw(SymbolPainter p, DrawContext dc) {
            p.fill("#334155");
            p.fillRoundRect(-50, -30, 100, 56, 6);
            p.fill("#94A3B8");
            p.fillCircle(0, -2, 16);
            double pos = dc.model() instanceof EncoderModel m ? m.position : dc.num("position", 0);
            double ang = Math.toRadians(pos * 18 - 90);
            p.stroke("#0F172A");
            p.lineWidth(2.5);
            p.line(0, -2, 13 * Math.cos(ang), -2 + 13 * Math.sin(ang));
            p.stroke(SymbolPainter.FG);
            p.lineWidth(1.4);
            for (PinDef pin : pins) {
                p.line(pin.x(), 26, pin.x(), 40);
                p.fill(SymbolPainter.MUTED);
                p.text(pin.x(), 52, pin.name(), 7, Align.CENTER);
            }
            p.fill(SymbolPainter.MUTED);
            p.text(0, -36, dc.id() + "  pos " + Math.round(pos), 10, Align.CENTER);
        }

        @Override public ComponentModel createModel(PlacedComponent pc) { return new EncoderModel(num(pc, "position", 0)); }
    }

    static final class EncoderModel implements ComponentModel {
        /** Quadrature states (A, B), 1 = HIGH (contact open). Clockwise order: 11 → 01 → 00 → 10 → 11. */
        static final int[][] SEQ = {{1, 1}, {0, 1}, {0, 0}, {1, 0}};
        double position;
        int phase;          // index into SEQ
        boolean pressed;
        final Deque<long[]> queue = new ArrayDeque<>();   // {time, direction}
        long now, lastQueued;

        EncoderModel(double position) { this.position = position; }

        @Override public void stamp(Stamper s) {
            int gnd = s.node("GND"), vp = s.node("+");
            int a = s.node("CLK"), b = s.node("DT");
            s.resistor(a, vp, 10e3);
            s.resistor(b, vp, 10e3);
            if (SEQ[phase][0] == 0) s.resistor(a, gnd, 1);
            if (SEQ[phase][1] == 0) s.resistor(b, gnd, 1);
            if (pressed) s.resistor(s.node("SW"), gnd, 1);
        }

        @Override public void commit(SolutionView sol, long t) { now = t; }

        @Override public boolean setProperty(String k, String v) {
            if (!k.equals("position")) return false;
            long target = Math.round(Units.parseOr(v, position));
            long cur = Math.round(position) + queuedDetents();
            long steps = target - cur;
            long t = Math.max(now, lastQueued);
            for (int i = 0; i < Math.abs(steps) * 4; i++) {
                t += Encoder.STEP / 4;
                queue.add(new long[]{t, steps > 0 ? 1 : -1});
            }
            lastQueued = t;
            return false;
        }

        private long queuedDetents() {
            long s = 0;
            for (long[] q : queue) s += q[1];
            return s / 4;
        }

        @Override public long nextEvent(long t) { return queue.isEmpty() ? Long.MAX_VALUE : queue.peek()[0]; }

        @Override public boolean onTime(long t) {
            boolean changed = false;
            while (!queue.isEmpty() && queue.peek()[0] <= t) {
                long[] q = queue.poll();
                phase = (int) ((phase + q[1] + 4) % 4);
                position += q[1] / 4.0;
                changed = true;
            }
            return changed;
        }

        @Override public boolean press(boolean down, long t) { pressed = down; return true; }

        @Override public List<Readout> readouts(long t) {
            return List.of(new Readout("Position", String.valueOf(Math.round(position))),
                    new Readout("A B", SEQ[phase][0] + " " + SEQ[phase][1]), new Readout("SW", pressed ? "pressed" : "released"));
        }
    }

    // ================================================================== analog voltage source

    static final class AnalogSource extends BaseDef {
        AnalogSource() {
            super("ANALOG_SOURCE", "Analog voltage source", "Sensors", "VS", "Adjustable voltage for testing analog inputs (slider while running).");
            pin("+", 0, -40, PinDef.Kind.POWER_OUT, "Output");
            pin("-", 0, 40, PinDef.Kind.GROUND, "Reference (connect to GND)");
            bounds = new Bounds(-24, -40, 48, 80);
            props.add(PropertyDef.live("voltage", "Voltage", "1.5", "V", 0, 5, "Output voltage."));
            datasheet = Datasheet.of("Variable DC source", "Ideal adjustable source with 10 Ω output resistance.",
                    List.of("+ — output", "− — reference"), List.of("0–5 V", "Output resistance 10 Ω"),
                    "Stand-in for any analog sensor when testing ADC code and sweeps.");
        }

        @Override public double nominalVoltage(PlacedComponent pc, String pin) { return Double.NaN; }

        @Override public void draw(SymbolPainter p, DrawContext dc) {
            p.stroke(SymbolPainter.FG);
            p.lineWidth(1.5);
            p.line(0, -40, 0, -16);
            p.line(0, 16, 0, 40);
            p.circle(0, 0, 16);
            p.arc(-8, -6, 8, 12, 0, 180);
            p.arc(0, -6, 8, 12, 180, 180);
            p.fill(SymbolPainter.MUTED);
            p.text(22, -4, dc.id(), 10, Align.LEFT);
            p.text(22, 10, Units.format(dc.num("voltage", 1.5), "V"), 10, Align.LEFT);
        }

        @Override public ComponentModel createModel(PlacedComponent pc) {
            return new ComponentModel() {
                double v = num(pc, "voltage", 1.5);
                @Override public void stamp(Stamper s) { s.thevenin(s.node("+"), s.node("-"), v, 10); }
                @Override public boolean setProperty(String k, String val) {
                    if (!k.equals("voltage")) return false;
                    v = Units.parseOr(val, v);
                    return true;
                }
            };
        }
    }
}
