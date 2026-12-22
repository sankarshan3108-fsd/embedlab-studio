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
        return List.of(new DcMotor(), new Relay());
    }

    static String angleText(double a) { return String.format("%.0f°", a); }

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

}
