package com.embedlab.circuit.parts;

import com.embedlab.circuit.api.ComponentDefinition;
import com.embedlab.circuit.api.ComponentModel;
import com.embedlab.circuit.api.Datasheet;
import com.embedlab.circuit.api.DrawContext;
import com.embedlab.circuit.api.ModelContext;
import com.embedlab.circuit.api.PinDef;
import com.embedlab.circuit.api.PropertyDef;
import com.embedlab.circuit.api.SolutionView;
import com.embedlab.circuit.api.Stamper;
import com.embedlab.circuit.api.SymbolPainter;
import com.embedlab.circuit.api.SymbolPainter.Align;
import com.embedlab.circuit.model.Schematic.PlacedComponent;
import com.embedlab.core.SimTime;
import com.embedlab.core.Units;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;

/**
 * Actuators and input/communication modules: hobby servo, DC motor, L293D H-bridge, 28BYJ-48 stepper with its
 * ULN2003 driver, relay, 4×4 keypad and a transparent serial radio pair.
 */
public final class ActuatorParts {
    private ActuatorParts() {}

    public static List<ComponentDefinition> all() {
        return List.of(new ServoMotor(), new DcMotor(), new L293d(), new Stepper28byj(), new Uln2003(), new Relay(), new Keypad(), new Radio());
    }

    static String angleText(double a) { return String.format("%.0f°", a); }

    // ================================================================== servo

    static final class ServoMotor extends BaseDef {
        ServoMotor() {
            super("SERVO", "Servo motor (SG90)", "Motors & actuators", "M", "Hobby servo: the pulse width every 20 ms sets the angle (≈ 0.5–2.4 ms → 0–180°).");
            pin("GND", -20, 40, PinDef.Kind.GROUND, "Brown: ground");
            pin("V+", 0, 40, PinDef.Kind.POWER_IN, "Red: 4.8–6 V");
            pin("SIG", 20, 40, PinDef.Kind.INPUT, "Orange: control pulses");
            bounds = new Bounds(-50, -50, 100, 90);
            datasheet = Datasheet.of("SG90 micro servo", "Position-controlled motor with a built-in controller.",
                    List.of("GND (brown), V+ (red, 5 V), SIG (orange)"),
                    List.of("Pulse 544 µs = 0°, 2400 µs = 180° (Arduino Servo defaults), period 20 ms", "Speed ≈ 0.1 s per 60°",
                            "Draws up to ≈ 0.5 A when moving: power it from 5 V, not from a pin"),
                    "Servo s; s.attach(PA6); s.write(90);");
        }

        @Override public ComponentModel createModel(PlacedComponent pc) {
            return new ComponentModel() {
                double angle = 90, target = 90, vplus;
                long rise = -1, lastPulse = -1, lastT;
                boolean high;
                String status = "no signal";
                @Override public void stamp(Stamper s) {
                    int g = s.node("GND");
                    s.resistor(s.node("V+"), g, 50);
                    s.resistor(s.node("SIG"), g, 50_000);
                }
                @Override public void commit(SolutionView sol, long t) {
                    move(t);
                    vplus = sol.v("V+") - sol.v("GND");
                    boolean h = sol.v("SIG") - sol.v("GND") > 1.5;
                    if (h && !high) rise = t;
                    if (!h && high && rise >= 0) {
                        double us = (t - rise) / 1e3;
                        lastPulse = t;
                        if (us >= 400 && us <= 2600) { target = Math.max(0, Math.min(180, (us - 544) * 180 / (2400 - 544))); status = String.format("%.0f µs", us); }
                        else status = String.format("%.0f µs (out of range)", us);
                    }
                    high = h;
                }
                void move(long t) {
                    double dt = (t - lastT) / 1e9;
                    lastT = t;
                    if (vplus < 4.0) return;
                    double step = 600 * dt;                       // 60° per 0.1 s
                    angle += Math.max(-step, Math.min(step, target - angle));
                }
                @Override public long nextEvent(long now) { return Math.abs(angle - target) > 0.5 ? now + SimTime.MS : Long.MAX_VALUE; }
                @Override public boolean onTime(long now) { move(now); return false; }
                @Override public List<Readout> readouts(long t) {
                    return List.of(new Readout("Angle", angleText(angle)), new Readout("Target", angleText(target)),
                            new Readout("Pulse", lastPulse < 0 || t - lastPulse > 60 * SimTime.MS ? "no signal" : status),
                            new Readout("Supply", vplus < 4.0 ? String.format("%.1f V — too low to move", vplus) : String.format("%.1f V", vplus)));
                }
            };
        }

        @Override public void draw(SymbolPainter p, DrawContext dc) {
            double a = 90;
            if (dc.model() != null) a = Units.parseOr(dc.model().readouts(0).get(0).value().replace("°", ""), 90);
            p.fill("#1E40AF");
            p.fillRoundRect(-40, -30, 80, 50, 6);
            p.fill("#E5E7EB");
            p.fillCircle(-10, -10, 9);
            double r = Math.toRadians(180 - a);
            p.stroke("#F8FAFC");
            p.lineWidth(5);
            p.line(-10, -10, -10 + 30 * Math.cos(r), -10 - 30 * Math.sin(r));
            p.lineWidth(1.2);
            p.stroke(SymbolPainter.FG);
            for (PinDef pin : pins) { p.line(pin.x(), 20, pin.x(), 40); p.fill(SymbolPainter.MUTED); p.text(pin.x(), 50, pin.name(), 6, Align.CENTER); }
            p.fill("#F8FAFC");
            p.text(20, 12, angleText(a), 9, Align.CENTER);
        }
    }

    // ================================================================== DC motor

    static final class DcMotor extends BaseDef {
        DcMotor() {
            super("DC_MOTOR", "DC motor", "Motors & actuators", "M", "Brushed DC motor: speed ∝ average voltage, direction = polarity. Never drive it straight from a pin.");
            pin("+", -20, 40, PinDef.Kind.PASSIVE, "Terminal +");
            pin("-", 20, 40, PinDef.Kind.PASSIVE, "Terminal −");
            props.add(PropertyDef.number("rated", "Rated voltage", "6", "V", "Voltage at which it turns at its no-load speed."));
            props.add(PropertyDef.number("rpm", "No-load speed", "6000", "rpm", "Speed at the rated voltage with nothing attached."));
            props.add(PropertyDef.number("noload", "No-load current", "60m", "A", "Current at the rated voltage with no load (friction losses), typically tens of mA."));
            props.add(PropertyDef.number("resistance", "Armature resistance", "10", "Ω", "Start-up (stall) current = V / Ra."));
            props.add(PropertyDef.number("load", "Load torque", "0", "N·m", "Extra torque from what the motor drives (e.g. 1m = 1 mN·m). Slows it and raises the current."));
            props.add(PropertyDef.number("tau", "Mechanical time constant", "50m", "s", "How quickly it spins up: ≈ 63 % of the final speed after this time."));
            bounds = new Bounds(-36, -40, 72, 80);
            datasheet = Datasheet.of("Small brushed DC motor (e.g. 130 size)",
                    "V = Ra·i + Ke·ω (back-EMF);  torque Kt·i = friction + load + J·dω/dt;  Kt = Ke (SI units).",
                    List.of("+ and − terminals: swap them to reverse the rotation"),
                    List.of("Start-up (stall) current = V / Ra ≈ 0.6 A at 6 V — far above a GPIO's 20 mA",
                            "Running current with no load ≈ the no-load current (tens of mA); a load torque raises it",
                            "Speed rises linearly with voltage above a small starting voltage (friction)",
                            "Use an H-bridge (L293D) or a transistor + flyback diode; PWM on the enable pin controls the speed"),
                    "Fans, wheels, pumps.");
        }

        @Override public ComponentModel createModel(PlacedComponent pc) {
            DcMotorPhysics m = DcMotorPhysics.of(SensorParts.num(pc, "rated", 6), SensorParts.num(pc, "rpm", 6000),
                    SensorParts.num(pc, "noload", 0.06), SensorParts.num(pc, "resistance", 10), SensorParts.num(pc, "load", 0),
                    SensorParts.num(pc, "tau", 0.05));
            return new ComponentModel() {
                double v, i, angle;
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
                    double before = m.w;
                    m.advance(v, Math.min(dt, 1.0));
                    angle += (before + m.w) / 2 * Math.min(dt, 1.0);
                    i = m.current(v);
                }
                @Override public long nextEvent(long now) { return m.settled(v) ? Long.MAX_VALUE : now + SimTime.MS; }
                @Override public boolean onTime(long now) { integrate(now); return true; }
                @Override public List<Readout> readouts(long t) {
                    double rpm = m.rpm();
                    double shown = angle + m.w * Math.max(0, (t - lastT) / 1e9);     // keeps the shaft turning between events
                    return List.of(new Readout("Speed", String.format("%.0f rpm %s", Math.abs(rpm), rpm > 1 ? "(clockwise)" : rpm < -1 ? "(anticlockwise)" : "")),
                            new Readout("Current", Units.format(i, "A")), new Readout("Voltage", String.format("%.2f V", v)),
                            new Readout("angle", String.valueOf(shown)));
                }
                @Override public List<Quantity> quantities(long t) {
                    return List.of(new Quantity("Speed", "rpm", m.rpm()), new Quantity("Current", "A", i), new Quantity("Voltage", "V", v),
                            new Quantity("Torque", "N·m", m.kt * i));
                }
            };
        }

        @Override public void draw(SymbolPainter p, DrawContext dc) {
            double a = 0;
            if (dc.model() != null) for (var r : dc.model().readouts(0)) if (r.label().equals("angle")) a = Units.parseOr(r.value(), 0);
            p.fill("#9CA3AF");
            p.fillCircle(0, -6, 26);
            p.stroke(SymbolPainter.FG);
            p.lineWidth(1.4);
            p.circle(0, -6, 26);
            p.fill("#374151");
            p.text(0, -2, "M", 14, Align.CENTER);
            p.stroke("#DC2626");
            p.lineWidth(3);
            p.line(0, -6, 18 * Math.cos(a), -6 + 18 * Math.sin(a));
            p.lineWidth(1.2);
            p.stroke(SymbolPainter.FG);
            p.line(-20, 14, -20, 40);
            p.line(20, 14, 20, 40);
        }
    }

    // ================================================================== L293D

    static final class L293d extends BusParts.Chip {
        L293d() {
            super("L293D", "L293D motor driver (dual H-bridge)", "U", "Four half-bridges with clamp diodes: drives two DC motors in both directions.",
                    new String[]{"EN1", "1A", "1Y", "GND", "GND2", "2Y", "2A", "VCC2"}, new String[]{"VCC1", "4A", "4Y", "GND3", "GND4", "3Y", "3A", "EN2"},
                    new PinDef.Kind[]{PinDef.Kind.INPUT, PinDef.Kind.INPUT, PinDef.Kind.OUTPUT, PinDef.Kind.GROUND, PinDef.Kind.GROUND, PinDef.Kind.OUTPUT, PinDef.Kind.INPUT, PinDef.Kind.POWER_IN},
                    new PinDef.Kind[]{PinDef.Kind.POWER_IN, PinDef.Kind.INPUT, PinDef.Kind.OUTPUT, PinDef.Kind.GROUND, PinDef.Kind.GROUND, PinDef.Kind.OUTPUT, PinDef.Kind.INPUT, PinDef.Kind.INPUT});
            datasheet = Datasheet.of("L293D", "Quadruple half-H driver, 600 mA per channel, with output clamp diodes.",
                    List.of("VCC1 — logic supply 5 V", "VCC2 — motor supply 4.5–36 V", "EN1 enables 1Y/2Y, EN2 enables 3Y/4Y (PWM here = speed)",
                            "nA → nY: output follows the input when enabled", "GND pins also sink heat"),
                    List.of("Motor between 1Y and 2Y: 1A=1, 2A=0 forward; 1A=0, 2A=1 reverse; equal = brake", "Inputs TTL-compatible: HIGH ≥ 2.3 V, LOW ≤ 1.5 V (3.3 V logic works)", "Output drops ≈ 1.4 V (high side) + 1.2 V (low side)",
                            "Built-in flyback diodes: no external diodes needed"),
                    "Robot wheels: two motors, forward/backward, speed by PWM on EN.");
        }

        @Override public ComponentModel createModel(PlacedComponent pc) {
            return new DigitalModel(pc.id, "VCC1", List.of("EN1", "EN2", "1A", "2A", "3A", "4A")) {
                double vcc2;
                { for (String y : List.of("1Y", "2Y", "3Y", "4Y")) output(y, false, Out.RELEASED); }
                // TI L293D datasheet: V_IH ≥ 2.3 V, V_IL ≤ 1.5 V (TTL-compatible, so 3.3 V logic drives it)
                @Override protected double vih() { return 2.3; }
                @Override protected double vil() { return 1.5; }
                @Override public void commit(SolutionView sol, long t) { vcc2 = sol.v("VCC2") - sol.v("GND"); super.commit(sol, t); }
                @Override public void stamp(Stamper s) {
                    int g = s.node("GND");
                    for (String gp : List.of("GND2", "GND3", "GND4")) s.resistor(s.node(gp), g, 0.01);
                    s.resistor(s.node("VCC1"), g, 5000);
                    for (int ch = 1; ch <= 4; ch++) {
                        int n = s.node(ch + "Y");
                        Out o = output(ch + "Y");
                        if (!powered() || o == Out.RELEASED) continue;
                        if (o == Out.HIGH) s.thevenin(n, g, Math.max(0, vcc2 - 1.4), 1.0);
                        else s.thevenin(n, g, 1.2, 1.0);
                    }
                }
                @Override protected void inputsChanged(long t) {
                    boolean e1 = in("EN1"), e2 = in("EN2");
                    for (int ch = 1; ch <= 4; ch++) set(ch + "Y", (ch <= 2 ? e1 : e2) ? (in(ch + "A") ? Out.HIGH : Out.LOW) : Out.RELEASED);
                }
                @Override public List<Readout> readouts(long t) {
                    List<Readout> r = new ArrayList<>();
                    for (int ch = 1; ch <= 4; ch++) r.add(new Readout(ch + "Y", output(ch + "Y").name().toLowerCase().replace("released", "off (high-Z)")));
                    r.add(new Readout("VCC2 (motor)", String.format("%.1f V", vcc2)));
                    return r;
                }
            };
        }
    }

    // ================================================================== 28BYJ-48 + ULN2003

    static final class Stepper28byj extends BaseDef {
        Stepper28byj() {
            super("STEPPER", "Stepper motor 28BYJ-48", "Motors & actuators", "M",
                    "Unipolar 5 V stepper with gearbox: 2048 full steps per output revolution. Coils A–D from the red common to each wire.");
            pin("RED", -40, 40, PinDef.Kind.POWER_IN, "Common (+5 V)");
            pin("A", -20, 40, PinDef.Kind.PASSIVE, "Coil A (orange)");
            pin("B", 0, 40, PinDef.Kind.PASSIVE, "Coil B (yellow)");
            pin("C", 20, 40, PinDef.Kind.PASSIVE, "Coil C (pink)");
            pin("D", 40, 40, PinDef.Kind.PASSIVE, "Coil D (blue)");
            bounds = new Bounds(-50, -50, 100, 90);
            datasheet = Datasheet.of("28BYJ-48 5 V stepper", "Unipolar, 4 phases, gear ratio ≈ 64:1, 2048 full steps (4096 half steps) per revolution.",
                    List.of("RED — common, to +5 V", "A, B, C, D — coil ends (energise by pulling LOW through a ULN2003)"),
                    List.of("Full step order A+B, B+C, C+D, D+A (or single coils A, B, C, D)", "Coil resistance ≈ 50 Ω → ≈ 100 mA: use a ULN2003, never a pin",
                            "Arduino Stepper(2048, IN1, IN3, IN2, IN4) gives the right order on a ULN2003 board"),
                    "Precise positioning: dials, valves, camera sliders.");
        }

        @Override public ComponentModel createModel(PlacedComponent pc) {
            String[] coils = {"A", "B", "C", "D"};
            return new ComponentModel() {
                final boolean[] on = new boolean[4];
                double elec = Double.NaN;                         // electrical angle (degrees) of the last torque vector
                long steps;
                String status = "idle";
                @Override public void stamp(Stamper s) { for (String c : coils) s.resistor(s.node("RED"), s.node(c), 50); }
                @Override public void commit(SolutionView sol, long t) {
                    double x = 0, y = 0;
                    int n = 0;
                    for (int i = 0; i < 4; i++) {
                        on[i] = sol.v("RED") - sol.v(coils[i]) > 3.0;
                        if (on[i]) { x += Math.cos(Math.toRadians(90 * i)); y += Math.sin(Math.toRadians(90 * i)); n++; }
                    }
                    if (n == 0) { status = "no coil energised"; return; }
                    if (Math.hypot(x, y) < 0.1) { status = "opposite coils energised — no torque (check the coil order)"; return; }
                    double a = Math.toDegrees(Math.atan2(y, x));
                    if (!Double.isNaN(elec)) {
                        double d = ((a - elec) % 360 + 540) % 360 - 180;
                        if (Math.abs(d) > 135) status = "jumped 180° — the step order is wrong (it would stall/vibrate)";
                        else { steps += Math.round(d / 90.0 * 2) ; status = "turning"; }      // count in half steps
                    }
                    elec = a;
                }
                double outputDegrees() { return steps / 2.0 * 360.0 / 2048.0; }
                @Override public List<Readout> readouts(long t) {
                    StringBuilder c = new StringBuilder();
                    for (int i = 0; i < 4; i++) if (on[i]) c.append(coils[i]);
                    return List.of(new Readout("Shaft angle", String.format("%.1f°", outputDegrees())), new Readout("Full steps", String.valueOf(steps / 2)),
                            new Readout("Coils on", c.length() == 0 ? "none" : c.toString()), new Readout("State", status));
                }
            };
        }

        @Override public void draw(SymbolPainter p, DrawContext dc) {
            double deg = 0;
            if (dc.model() != null) deg = Units.parseOr(dc.model().readouts(0).get(0).value().replace("°", ""), 0);
            p.fill("#CBD5E1");
            p.fillCircle(0, -10, 30);
            p.stroke(SymbolPainter.FG);
            p.lineWidth(1.4);
            p.circle(0, -10, 30);
            double r = Math.toRadians(deg - 90);
            p.stroke("#1D4ED8");
            p.lineWidth(4);
            p.line(0, -10, 22 * Math.cos(r), -10 + 22 * Math.sin(r));
            p.lineWidth(1.2);
            p.stroke(SymbolPainter.FG);
            for (PinDef pin : pins) { p.line(pin.x(), 20, pin.x(), 40); p.fill(SymbolPainter.MUTED); p.text(pin.x(), 50, pin.name(), 6, Align.CENTER); }
        }
    }

    static final class Uln2003 extends BusParts.Chip {
        Uln2003() {
            super("ULN2003", "ULN2003 driver (7 Darlingtons)", "U", "Seven open-collector Darlington sinks with clamp diodes: INx HIGH → OUTx pulled to GND.",
                    new String[]{"IN1", "IN2", "IN3", "IN4", "IN5", "IN6", "IN7", "GND"}, new String[]{"COM", "OUT1", "OUT2", "OUT3", "OUT4", "OUT5", "OUT6", "OUT7"},
                    new PinDef.Kind[]{PinDef.Kind.INPUT, PinDef.Kind.INPUT, PinDef.Kind.INPUT, PinDef.Kind.INPUT, PinDef.Kind.INPUT, PinDef.Kind.INPUT, PinDef.Kind.INPUT, PinDef.Kind.GROUND},
                    new PinDef.Kind[]{PinDef.Kind.PASSIVE, PinDef.Kind.OUTPUT, PinDef.Kind.OUTPUT, PinDef.Kind.OUTPUT, PinDef.Kind.OUTPUT, PinDef.Kind.OUTPUT, PinDef.Kind.OUTPUT, PinDef.Kind.OUTPUT});
            datasheet = Datasheet.of("ULN2003A", "Darlington transistor array, 500 mA per channel, 50 V, inputs work from 3.3/5 V logic.",
                    List.of("IN1–IN7 — logic inputs (2.7 kΩ series resistor inside)", "OUT1–OUT7 — open collector: sinks current to GND when IN is HIGH",
                            "COM — clamp-diode common: connect to the load supply (+5 V) for inductive loads"),
                    List.of("V(CE, sat) ≈ 0.9 V at 100 mA", "Typical: 28BYJ-48 stepper board, relays, solenoids"),
                    "Driving coils and lamps from logic pins.");
        }

        @Override public ComponentModel createModel(PlacedComponent pc) {
            List<String> ins = List.of("IN1", "IN2", "IN3", "IN4", "IN5", "IN6", "IN7");
            return new DigitalModel(pc.id, null, ins) {
                { for (int i = 1; i <= 7; i++) output("OUT" + i, true, Out.RELEASED); }
                @Override protected boolean powered() { return true; }
                // Darlington inputs switch on at about 2.4 V: 3.3 V and 5 V logic both drive them
                @Override protected double vih() { return 2.0; }
                @Override protected double vil() { return 0.8; }
                @Override public void commit(SolutionView sol, long t) { vcc = 5; super.commit(sol, t); }
                @Override public void stamp(Stamper s) {
                    int g = s.node("GND");
                    for (int i = 1; i <= 7; i++) {
                        s.resistor(s.node("IN" + i), g, 30_000);
                        if (output("OUT" + i) == Out.LOW) s.thevenin(s.node("OUT" + i), g, 0.9, 1.0);
                    }
                    s.resistor(s.node("COM"), g, 1e9);
                }
                @Override protected void inputsChanged(long t) { for (int i = 1; i <= 7; i++) set("OUT" + i, in("IN" + i) ? Out.LOW : Out.RELEASED); }
            };
        }
    }

    // ================================================================== relay

    static final class Relay extends BaseDef {
        Relay() {
            super("RELAY", "Relay (5 V coil, SPDT)", "Motors & actuators", "K", "Electromechanical switch: coil current pulls COM from NC to NO after a few ms.");
            pin("COIL+", -40, 40, PinDef.Kind.PASSIVE, "Coil +");
            pin("COIL-", -20, 40, PinDef.Kind.PASSIVE, "Coil −");
            pin("NC", 0, 40, PinDef.Kind.PASSIVE, "Normally closed");
            pin("COM", 20, 40, PinDef.Kind.PASSIVE, "Common");
            pin("NO", 40, 40, PinDef.Kind.PASSIVE, "Normally open");
            bounds = new Bounds(-50, -46, 100, 86);
            datasheet = Datasheet.of("5 V SPDT relay (SRD-05VDC-SL-C type)", "Coil 70 Ω (≈ 71 mA at 5 V); contacts 10 A 250 VAC.",
                    List.of("COIL+ / COIL− — the coil", "COM — switched contact; NC closed at rest, NO closed when energised"),
                    List.of("Pull-in ≥ 3.75 V, drop-out ≤ 0.5 V; operate ≈ 10 ms, release ≈ 5 ms", "71 mA is too much for a GPIO pin: use a transistor (or a ULN2003)",
                            "Put a flyback diode across the coil (cathode to COIL+) or the turn-off spike can destroy the transistor"),
                    "Switching lamps, pumps and mains loads with an MCU.");
        }

        @Override public ComponentModel createModel(PlacedComponent pc) {
            return new ComponentModel() {
                boolean closed, wantClosed;
                long changeAt = -1;
                double vcoil, icoil;
                @Override public void stamp(Stamper s) {
                    s.resistor(s.node("COIL+"), s.node("COIL-"), 70);
                    s.resistor(s.node("COM"), s.node("NO"), closed ? 0.05 : 1e9);
                    s.resistor(s.node("COM"), s.node("NC"), closed ? 1e9 : 0.05);
                }
                @Override public void commit(SolutionView sol, long t) {
                    vcoil = sol.v("COIL+") - sol.v("COIL-");
                    icoil = vcoil / 70;
                    boolean w = closed ? vcoil > 0.5 : vcoil >= 3.75;
                    if (w != wantClosed) { wantClosed = w; changeAt = t + (w ? 10 : 5) * SimTime.MS; }
                }
                @Override public long nextEvent(long now) { return wantClosed != closed && changeAt >= 0 ? changeAt : Long.MAX_VALUE; }
                @Override public boolean onTime(long now) {
                    if (wantClosed != closed && now >= changeAt) { closed = wantClosed; return true; }
                    return false;
                }
                @Override public List<Readout> readouts(long t) {
                    return List.of(new Readout("Contacts", closed ? "COM–NO closed" : "COM–NC closed"),
                            new Readout("Coil", String.format("%.2f V, %.0f mA%s", vcoil, icoil * 1e3, vcoil > 0.5 && vcoil < 3.75 ? " (below pull-in 3.75 V)" : "")));
                }
            };
        }

        @Override public void draw(SymbolPainter p, DrawContext dc) {
            boolean closed = dc.model() != null && dc.model().readouts(0).get(0).value().contains("NO");
            p.fill("#1D4ED8");
            p.fillRoundRect(-50, -40, 100, 60, 4);
            p.fill("#F8FAFC");
            p.text(0, -24, "RELAY 5V", 8, Align.CENTER);
            p.stroke("#F8FAFC");
            p.lineWidth(2);
            p.line(20, 8, closed ? 40 : 0, -6);
            p.lineWidth(1.2);
            p.stroke(SymbolPainter.FG);
            for (PinDef pin : pins) { p.line(pin.x(), 20, pin.x(), 40); p.fill(SymbolPainter.MUTED); p.text(pin.x(), 50, pin.name(), 6, Align.CENTER); }
        }
    }

    // ================================================================== keypad

    static final class Keypad extends BaseDef {
        static final String KEYS = "123A456B789C*0#D";

        Keypad() {
            super("KEYPAD4X4", "4×4 matrix keypad", "Inputs", "KP", "16 keys at the crossings of 4 row and 4 column wires. Press a key with the Key property while running.");
            for (int i = 0; i < 4; i++) pin("R" + (i + 1), -70 + 20 * i, 80, PinDef.Kind.PASSIVE, "Row " + (i + 1));
            for (int i = 0; i < 4; i++) pin("C" + (i + 1), 10 + 20 * i, 80, PinDef.Kind.PASSIVE, "Column " + (i + 1));
            List<String> choices = new ArrayList<>(List.of("none"));
            for (char c : KEYS.toCharArray()) choices.add(String.valueOf(c));
            props.add(PropertyDef.liveChoice("key", "Key pressed", "none", choices, "Which key is held down (connects its row and column)."));
            bounds = new Bounds(-80, -80, 160, 160);
            datasheet = Datasheet.of("4×4 membrane keypad", "Each key connects one row wire to one column wire.",
                    List.of("R1–R4 — rows (top to bottom)", "C1–C4 — columns (left to right)"),
                    List.of("Scan: drive one row LOW at a time, read the columns with INPUT_PULLUP; a LOW column = key at that row/column",
                            "Debounce in software (≈ 20 ms)", "Layout: 1 2 3 A / 4 5 6 B / 7 8 9 C / * 0 # D"),
                    "PIN entry, menus, calculators.");
        }

        @Override public boolean interactive() { return true; }

        @Override public ComponentModel createModel(PlacedComponent pc) {
            return new ComponentModel() {
                String key = pc.prop("key", "none");
                @Override public void stamp(Stamper s) {
                    int k = KEYS.indexOf(key);
                    if (key.length() == 1 && k >= 0) s.resistor(s.node("R" + (k / 4 + 1)), s.node("C" + (k % 4 + 1)), 100);
                }
                @Override public boolean setProperty(String k, String v) { if (!k.equals("key")) return false; key = v; return true; }
                @Override public List<Readout> readouts(long t) { return List.of(new Readout("Key", key)); }
            };
        }

        @Override public void draw(SymbolPainter p, DrawContext dc) {
            String key = dc.model() != null ? dc.model().readouts(0).get(0).value() : dc.prop("key", "none");
            p.fill("#111827");
            p.fillRoundRect(-76, -76, 152, 144, 6);
            for (int i = 0; i < 16; i++) {
                double x = -66 + (i % 4) * 34, y = -66 + (i / 4) * 32;
                boolean down = key.equals(String.valueOf(KEYS.charAt(i)));
                p.fill(down ? "#F59E0B" : (i % 4 == 3 ? "#DC2626" : "#E5E7EB"));
                p.fillRoundRect(x, y, 28, 26, 4);
                p.fill(i % 4 == 3 && !down ? "#FFFFFF" : "#111827");
                p.text(x + 14, y + 18, String.valueOf(KEYS.charAt(i)), 12, Align.CENTER);
            }
            p.stroke(SymbolPainter.FG);
            p.lineWidth(1.2);
            for (PinDef pin : pins) { p.line(pin.x(), 68, pin.x(), 80); p.fill(SymbolPainter.MUTED); p.text(pin.x(), 90, pin.name(), 6, Align.CENTER); }
        }
    }

    // ================================================================== serial radio

    /** Radios of one simulation share a medium (keyed by the simulation's event log). */
    static final Map<Object, Map<Integer, List<RadioModel>>> MEDIA = Collections.synchronizedMap(new WeakHashMap<>());

    static final class Radio extends BaseDef {
        Radio() {
            super("RADIO", "Serial radio module (HC-12 type)", "Communication", "RF",
                    "Transparent wireless serial link: bytes into RXD come out of every other radio on the same channel. Abstraction — no RF physics.");
            pin("VCC", -30, 40, PinDef.Kind.POWER_IN, "3.3–5 V");
            pin("GND", -10, 40, PinDef.Kind.GROUND, "Ground");
            pin("RXD", 10, 40, PinDef.Kind.INPUT, "Data in (connect the MCU's TX)");
            pin("TXD", 30, 40, PinDef.Kind.OUTPUT, "Data out (connect the MCU's RX)");
            props.add(PropertyDef.number("channel", "Channel", "1", "", "Radios hear each other only on the same channel (1–100)."));
            props.add(PropertyDef.choice("baud", "Baud", "9600", List.of("1200", "2400", "4800", "9600", "19200", "38400", "57600", "115200"), "UART speed of the module."));
            props.add(PropertyDef.number("loss", "Packet loss", "0", "%", "Chance that a byte is lost on air (0–100 %)."));
            bounds = new Bounds(-40, -46, 80, 86);
            datasheet = Datasheet.of("HC-12-style transparent serial radio (simplified)", "Bytes are forwarded to the other radios after the air delay; lost bytes are counted.",
                    List.of("VCC, GND", "RXD ← MCU TX, TXD → MCU RX (cross over!)"),
                    List.of("Air delay ≈ 1 ms + one byte time", "Both ends must use the same baud and channel",
                            "Not simulated: range, interference, AT commands"),
                    "Wireless sensor nodes, remote controls, telemetry between two boards.");
        }

        @Override public ComponentModel createModel(PlacedComponent pc) { return createModel(pc, null); }

        @Override public ComponentModel createModel(PlacedComponent pc, ModelContext ctx) {
            return new RadioModel(pc, ctx);
        }

        @Override public void draw(SymbolPainter p, DrawContext dc) {
            p.fill("#065F46");
            p.fillRoundRect(-40, -36, 80, 56, 6);
            p.stroke("#D1FAE5");
            p.lineWidth(2);
            p.line(28, -36, 28, -46);
            for (int i = 1; i <= 2; i++) p.oval(28 - 6 * i, -46 - 6 * i, 12 * i, 12 * i);
            p.lineWidth(1.2);
            p.fill("#D1FAE5");
            p.text(0, -16, "RADIO ch " + dc.prop("channel", "1"), 9, Align.CENTER);
            p.stroke(SymbolPainter.FG);
            for (PinDef pin : pins) { p.line(pin.x(), 20, pin.x(), 40); p.fill(SymbolPainter.MUTED); p.text(pin.x(), 50, pin.name(), 6, Align.CENTER); }
        }
    }

    static final class RadioModel implements ComponentModel {
        final String id;
        final int channel, baud;
        final double loss;
        final long bit;
        final List<RadioModel> group;
        final java.util.Random random;
        boolean rxLevel = true, txLevel = true;
        long rxStart = -1;
        int rxBits, rxValue;
        final ArrayDeque<long[]> outQueue = new ArrayDeque<>();   // {earliest start, byte}
        long txStart = -1;
        int txByte;
        int sent, received, lost;
        double vcc;

        RadioModel(PlacedComponent pc, ModelContext ctx) {
            id = pc.id;
            channel = (int) SensorParts.num(pc, "channel", 1);
            baud = (int) SensorParts.num(pc, "baud", 9600);
            loss = Math.max(0, Math.min(100, SensorParts.num(pc, "loss", 0))) / 100.0;
            bit = Math.round(1e9 / baud);
            random = new java.util.Random(id.hashCode());
            Object key = ctx == null ? this : ctx.eventLog();
            group = MEDIA.computeIfAbsent(key, k -> Collections.synchronizedMap(new java.util.HashMap<>()))
                    .computeIfAbsent(channel, c -> Collections.synchronizedList(new ArrayList<>()));
            group.add(this);
        }

        @Override public void stamp(Stamper s) {
            int g = s.node("GND");
            s.resistor(s.node("VCC"), g, 200);
            s.thevenin(s.node("RXD"), g, Math.max(vcc, 0), 20_000);   // input pull-up
            s.thevenin(s.node("TXD"), g, txLevel ? Math.max(vcc, 0) : 0, 50);
        }

        @Override public void commit(SolutionView sol, long t) {
            vcc = sol.v("VCC") - sol.v("GND");
            boolean l = sol.v("RXD") - sol.v("GND") > vcc / 2;
            if (rxLevel && !l && rxStart < 0 && vcc > 2.5) { rxStart = t; rxBits = 0; rxValue = 0; }
            rxLevel = l;
        }

        private long nextSample() { return rxStart < 0 ? Long.MAX_VALUE : rxStart + bit / 2 + rxBits * bit; }

        private long nextTx() {
            if (txStart >= 0) return txStart + (txIndex + 1) * bit;
            return outQueue.isEmpty() ? Long.MAX_VALUE : outQueue.peek()[0];
        }

        private long txIndex;

        @Override public long nextEvent(long now) { return Math.min(nextSample(), nextTx()); }

        @Override public boolean onTime(long now) {
            boolean changed = false;
            if (now >= nextSample()) {
                if (rxBits == 0) { if (rxLevel) rxStart = -1; else rxBits++; }
                else if (rxBits <= 8) { if (rxLevel) rxValue |= 1 << (rxBits - 1); rxBits++; }
                else { rxStart = -1; airSend(rxValue, now); }
            }
            if (txStart < 0 && !outQueue.isEmpty() && now >= outQueue.peek()[0]) {
                txByte = (int) outQueue.poll()[1];
                txStart = now;
                txIndex = 0;
                txLevel = false;                                       // start bit
                return true;
            }
            if (txStart >= 0 && now >= txStart + (txIndex + 1) * bit) {
                txIndex++;
                boolean l = txIndex <= 8 ? ((txByte >> (txIndex - 1)) & 1) == 1 : true;
                if (txIndex >= 10) { txStart = -1; received++; }
                if (l != txLevel) { txLevel = l; changed = true; }
            }
            return changed;
        }

        private void airSend(int value, long now) {
            sent++;
            synchronized (group) {
                for (RadioModel r : group) {
                    if (r == this) continue;
                    if (random.nextDouble() < loss) { lost++; continue; }
                    long arrive = now + SimTime.MS + 10 * bit;
                    long earliest = r.outQueue.isEmpty() ? arrive : Math.max(arrive, r.outQueue.peekLast()[0] + 10 * r.bit);
                    r.outQueue.add(new long[]{earliest, value});
                }
            }
        }

        @Override public List<Readout> readouts(long t) {
            return List.of(new Readout("Channel", channel + " (" + group.size() + " radio" + (group.size() == 1 ? "" : "s") + ")"),
                    new Readout("Bytes sent / received", sent + " / " + received), new Readout("Lost", String.valueOf(lost)));
        }

        @Override public void dispose() { group.remove(this); }
    }
}
