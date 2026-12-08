package com.embedlab.circuit.parts;

import com.embedlab.circuit.api.ComponentModel;
import com.embedlab.circuit.api.Datasheet;
import com.embedlab.circuit.api.DrawContext;
import com.embedlab.circuit.api.PinDef;
import com.embedlab.circuit.api.PropertyDef;
import com.embedlab.circuit.api.Stamper;
import com.embedlab.circuit.api.SymbolPainter;
import com.embedlab.circuit.model.Schematic.PlacedComponent;
import com.embedlab.core.SimTime;
import com.embedlab.core.Units;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.List;
import java.util.Random;

/** Push-button (with optional contact-bounce model), SPST toggle switch and SPDT switch. */
public final class InputParts {
    private InputParts() {}

    public static List<BaseDef> all() { return List.of(new PushButton(), new ToggleSwitch(), new SpdtSwitch()); }

    static final double R_ON = 0.05;

    // ------------------------------------------------------------------ push-button

    static final class PushButton extends BaseDef {
        PushButton() {
            super("PUSH_BUTTON", "Push-button", "Inputs", "SW",
                    "Momentary tactile switch. Click and hold while running; optional contact bounce.");
            pin("1", -40, 0, PinDef.Kind.PASSIVE, "Contact 1");
            pin("2", 40, 0, PinDef.Kind.PASSIVE, "Contact 2");
            bounds = new Bounds(-40, -28, 80, 40);
            props.add(PropertyDef.choice("contact", "Contact type", "Normally open", List.of("Normally open", "Normally closed"),
                    "NO conducts only while pressed; NC conducts until pressed."));
            props.add(PropertyDef.bool("bounce", "Simulate contact bounce", false,
                    "Real contacts chatter for a few ms. Watch it on the logic analyzer and debounce in hardware or software."));
            props.add(PropertyDef.number("bounceMs", "Bounce duration", "5", "ms", "Typical 1–10 ms."));
            datasheet = Datasheet.of("6×6 mm tactile switch",
                    "Momentary switch, 0.05 Ω closed, open otherwise. Bounce model: a deterministic burst of open/close "
                            + "transitions within the bounce duration after each press and release.",
                    List.of("1, 2 — contacts (the 4-pin part has two pairs connected internally)"),
                    List.of("Contact resistance < 100 mΩ", "Bounce typically 1–10 ms", "Rating 50 mA at 12 V DC"),
                    "User input with a pull-up/pull-down resistor; reset buttons.");
        }

        @Override public boolean interactive() { return true; }

        @Override public void draw(SymbolPainter p, DrawContext dc) {
            boolean closed = dc.model() instanceof ButtonModel m && m.conducting();
            boolean pressed = dc.model() instanceof ButtonModel m2 && m2.pressed;
            Symbols.lead(p, -40, 0, -20, 0);
            Symbols.lead(p, 20, 0, 40, 0);
            Symbols.pinDot(p, -20, 0);
            Symbols.pinDot(p, 20, 0);
            p.stroke(pressed ? SymbolPainter.ACCENT : SymbolPainter.FG);
            p.lineWidth(1.8);
            double y = closed ? -2 : -10;
            p.line(-22, y, 22, y);
            p.line(0, y, 0, y - 10);
            p.line(-8, y - 10, 8, y - 10);
            if (dc.prop("contact", "Normally open").startsWith("Normally closed")) {
                p.fill(SymbolPainter.MUTED);
                p.text(30, -14, "NC", 9, SymbolPainter.Align.CENTER);
            }
            p.fill(SymbolPainter.MUTED);
            p.text(0, 14, dc.id() + (dc.running() ? "  (click)" : ""), 10, SymbolPainter.Align.CENTER);
        }

        @Override public ComponentModel createModel(PlacedComponent pc) { return new ButtonModel(pc); }
    }

    static final class ButtonModel implements ComponentModel {
        final boolean nc;
        final boolean bounce;
        final long bounceNs;
        final long seed;
        boolean pressed;
        boolean contact;           // true = contacts touching (for NO: while pressed)
        final Deque<Long> events = new ArrayDeque<>();
        int presses;

        ButtonModel(PlacedComponent pc) {
            nc = pc.prop("contact", "Normally open").startsWith("Normally closed");
            bounce = Boolean.parseBoolean(pc.prop("bounce", "false"));
            bounceNs = (long) (Units.parseOr(pc.props.get("bounceMs"), 5) * SimTime.MS);
            seed = pc.id.hashCode();
        }

        boolean conducting() { return nc != contact; }

        @Override public void stamp(Stamper s) {
            if (conducting()) s.resistor("1", "2", R_ON);
        }

        @Override public boolean press(boolean down, long now) {
            if (down == pressed) return false;
            pressed = down;
            contact = down;
            events.clear();
            if (bounce && bounceNs > 0) {
                Random r = new Random(seed * 31 + presses);
                int pairs = 2 + r.nextInt(3);
                long t = now;
                long slot = bounceNs / (pairs * 2 + 1);
                for (int k = 0; k < pairs * 2; k++) {
                    t += Math.max(SimTime.US, (long) (slot * (0.4 + 1.2 * r.nextDouble())));
                    events.add(Math.min(now + bounceNs, t));
                }
            }
            presses++;
            return true;
        }

        @Override public long nextEvent(long now) { return events.isEmpty() ? Long.MAX_VALUE : events.peekFirst(); }

        @Override public boolean onTime(long now) {
            boolean changed = false;
            while (!events.isEmpty() && events.peekFirst() <= now) {
                events.pollFirst();
                contact = !contact;
                changed = true;
            }
            if (events.isEmpty()) contact = pressed;   // settle exactly on the final state
            return changed;
        }

        @Override public List<Readout> readouts(long now) {
            return List.of(new Readout("", pressed ? "pressed" : "released"));
        }
    }

    // ------------------------------------------------------------------ SPST toggle switch

    static final class ToggleSwitch extends BaseDef {
        ToggleSwitch() {
            super("SWITCH", "Toggle switch (SPST)", "Inputs", "SW", "On/off switch. Click to toggle while running.");
            pin("1", -40, 0, PinDef.Kind.PASSIVE, "Terminal 1");
            pin("2", 40, 0, PinDef.Kind.PASSIVE, "Terminal 2");
            bounds = new Bounds(-40, -26, 80, 40);
            props.add(PropertyDef.liveBool("closed", "Closed (ON)", false, "Initial position; click the switch to toggle."));
            datasheet = Datasheet.of("SPST slide/toggle switch", "Single-pole single-throw switch, 0.05 Ω when closed.",
                    List.of("1, 2 — terminals"), List.of("Contact resistance < 100 mΩ", "Latching (stays in position)"),
                    "Power switches, mode selection inputs.");
        }

        @Override public boolean interactive() { return true; }

        @Override public void draw(SymbolPainter p, DrawContext dc) {
            boolean closed = dc.model() instanceof SwitchModel m ? m.closed : Boolean.parseBoolean(dc.prop("closed", "false"));
            Symbols.lead(p, -40, 0, -20, 0);
            Symbols.lead(p, 20, 0, 40, 0);
            Symbols.pinDot(p, -20, 0);
            Symbols.pinDot(p, 20, 0);
            p.stroke(closed ? SymbolPainter.ACCENT : SymbolPainter.FG);
            p.lineWidth(1.8);
            if (closed) p.line(-20, 0, 20, -2);
            else p.line(-20, 0, 16, -16);
            p.fill(SymbolPainter.MUTED);
            p.text(0, 14, dc.id() + " " + (closed ? "ON" : "OFF"), 10, SymbolPainter.Align.CENTER);
        }

        @Override public ComponentModel createModel(PlacedComponent pc) { return new SwitchModel(pc); }
    }

    static final class SwitchModel implements ComponentModel {
        boolean closed;

        SwitchModel(PlacedComponent pc) { closed = Boolean.parseBoolean(pc.prop("closed", "false")); }

        @Override public void stamp(Stamper s) { if (closed) s.resistor("1", "2", R_ON); }

        @Override public boolean press(boolean down, long now) {
            if (!down) return false;
            closed = !closed;
            return true;
        }

        @Override public boolean setProperty(String k, String v) {
            if (!k.equals("closed")) return false;
            closed = Boolean.parseBoolean(v);
            return true;
        }

        @Override public List<Readout> readouts(long now) { return List.of(new Readout("", closed ? "ON" : "OFF")); }
    }

    // ------------------------------------------------------------------ SPDT switch

    static final class SpdtSwitch extends BaseDef {
        SpdtSwitch() {
            super("SPDT_SWITCH", "Changeover switch (SPDT)", "Inputs", "SW",
                    "Common terminal connects to A or B. Click to toggle while running.");
            pin("COM", -40, 0, PinDef.Kind.PASSIVE, "Common");
            pin("A", 40, -20, PinDef.Kind.PASSIVE, "Throw A");
            pin("B", 40, 20, PinDef.Kind.PASSIVE, "Throw B");
            bounds = new Bounds(-40, -30, 80, 60);
            props.add(PropertyDef.liveChoice("position", "Position", "A", List.of("A", "B"), "Which throw the common terminal touches."));
            datasheet = Datasheet.of("SPDT slide switch", "Single-pole double-throw: COM connects to A or to B.",
                    List.of("COM — common", "A — throw A", "B — throw B"), List.of("Break-before-make", "0.05 Ω contact"),
                    "Selecting between two signals, e.g. a logic HIGH or LOW for an input.");
        }

        @Override public boolean interactive() { return true; }

        @Override public void draw(SymbolPainter p, DrawContext dc) {
            boolean a = dc.model() instanceof SpdtModel m ? m.a : dc.prop("position", "A").equals("A");
            Symbols.lead(p, -40, 0, -16, 0);
            Symbols.lead(p, 16, -20, 40, -20);
            Symbols.lead(p, 16, 20, 40, 20);
            Symbols.pinDot(p, -16, 0);
            Symbols.pinDot(p, 16, -20);
            Symbols.pinDot(p, 16, 20);
            p.stroke(SymbolPainter.ACCENT);
            p.lineWidth(1.8);
            p.line(-16, 0, 14, a ? -18 : 18);
            p.fill(SymbolPainter.MUTED);
            p.text(22, -24, "A", 9, SymbolPainter.Align.LEFT);
            p.text(22, 32, "B", 9, SymbolPainter.Align.LEFT);
            p.text(-20, -14, dc.id(), 10, SymbolPainter.Align.CENTER);
        }

        @Override public ComponentModel createModel(PlacedComponent pc) { return new SpdtModel(pc); }
    }

    static final class SpdtModel implements ComponentModel {
        boolean a;

        SpdtModel(PlacedComponent pc) { a = pc.prop("position", "A").equals("A"); }

        @Override public void stamp(Stamper s) { s.resistor("COM", a ? "A" : "B", R_ON); }

        @Override public boolean press(boolean down, long now) {
            if (!down) return false;
            a = !a;
            return true;
        }

        @Override public boolean setProperty(String k, String v) {
            if (!k.equals("position")) return false;
            a = v.equals("A");
            return true;
        }
    }
}
