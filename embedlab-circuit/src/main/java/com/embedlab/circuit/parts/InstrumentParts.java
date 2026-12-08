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
import com.embedlab.circuit.sim.NetState;
import com.embedlab.core.LogicFamily;
import com.embedlab.core.LogicLevel;
import com.embedlab.core.Units;

import java.util.List;

/** Probe, voltmeter, ammeter and multimeter placed on the canvas. */
public final class InstrumentParts {
    private InstrumentParts() {}

    public static List<BaseDef> all() { return List.of(new Probe(), new Voltmeter(), new Ammeter(), new Multimeter()); }

    static final List<String> FAMILIES = List.of("Auto", "3.3 V CMOS (typical MCU)", "5 V CMOS (74HC)",
            "5 V TTL (standard 74)", "5 V TTL (74LS)");

    static LogicFamily family(String name, double v) {
        return switch (name) {
            case "3.3 V CMOS (typical MCU)" -> LogicFamily.CMOS_3V3;
            case "5 V CMOS (74HC)" -> LogicFamily.CMOS_5V;
            case "5 V TTL (standard 74)" -> LogicFamily.TTL_74;
            case "5 V TTL (74LS)" -> LogicFamily.TTL_74LS;
            default -> v > 3.6 ? LogicFamily.CMOS_5V : LogicFamily.CMOS_3V3;
        };
    }

    // ------------------------------------------------------------------ logic/voltage probe

    static final class Probe extends BaseDef {
        Probe() {
            super("PROBE", "Probe", "Instruments", "P",
                    "Shows the voltage and logic level of a net (HIGH / LOW / X undefined / Z floating).");
            pin("P", 0, 0, PinDef.Kind.ANALOG, "Probe tip");
            bounds = new Bounds(-34, -44, 68, 46);
            props.add(PropertyDef.choice("family", "Logic thresholds", "Auto", FAMILIES,
                    "Which VIL/VIH thresholds decide HIGH/LOW. Auto uses 3.3 V CMOS below 3.6 V, otherwise 74HC."));
            datasheet = Datasheet.of("Logic probe / voltage probe", "Ideal (infinite impedance) probe.",
                    List.of("P — tip"), List.of("Reads net voltage", "Shows Z when nothing drives the net",
                            "Shows X between VIL and VIH or when outputs conflict"),
                    "Quick check of any node while the simulation runs.");
        }

        @Override public void draw(SymbolPainter p, DrawContext dc) {
            p.stroke(SymbolPainter.ACCENT);
            p.lineWidth(1.5);
            p.line(0, 0, 0, -16);
            p.fill(SymbolPainter.BG);
            p.fillRoundRect(-32, -42, 64, 26, 5);
            p.roundRect(-32, -42, 64, 26, 5);
            String text = dc.id();
            if (dc.model() instanceof ProbeModel m && m.valid) text = m.text();
            p.fill(SymbolPainter.ACCENT);
            p.text(0, -25, text, 10, Align.CENTER);
        }

        @Override public ComponentModel createModel(PlacedComponent pc) { return new ProbeModel(pc.prop("family", "Auto")); }
    }

    static final class ProbeModel implements ComponentModel {
        final String familyName;
        double v;
        NetState state = NetState.UNKNOWN;
        boolean valid;

        ProbeModel(String familyName) { this.familyName = familyName; }

        @Override public void stamp(Stamper s) { }

        @Override public void commit(SolutionView sol, long t) {
            state = sol.state("P");
            v = state.voltage();
            valid = true;
        }

        LogicLevel level() { return state.logic(family(familyName, v)); }

        String text() {
            LogicLevel l = level();
            if (l == LogicLevel.Z) return "Z (floating)";
            return String.format("%.2f V %s", v, l == LogicLevel.HIGH ? "HIGH" : l == LogicLevel.LOW ? "LOW" : "X");
        }

        @Override public List<Readout> readouts(long now) {
            return List.of(new Readout("Voltage", Units.format(v, "V")), new Readout("Logic", level().name()));
        }
    }

    // ------------------------------------------------------------------ voltmeter

    static abstract class MeterDef extends BaseDef {
        final String letter;

        MeterDef(String type, String name, String letter, String summary) {
            super(type, name, "Instruments", letter.equals("V") ? "VM" : "AM", summary);
            this.letter = letter;
            pin("+", -40, 0, PinDef.Kind.PASSIVE, "Positive (red) lead");
            pin("-", 40, 0, PinDef.Kind.PASSIVE, "Negative / COM (black) lead");
            bounds = new Bounds(-40, -34, 80, 56);
        }

        @Override public void draw(SymbolPainter p, DrawContext dc) {
            Symbols.lead(p, -40, 0, -16, 0);
            Symbols.lead(p, 16, 0, 40, 0);
            p.stroke(SymbolPainter.FG);
            p.lineWidth(1.5);
            p.fill(SymbolPainter.BG);
            p.fillCircle(0, 0, 16);
            p.circle(0, 0, 16);
            p.fill(SymbolPainter.FG);
            p.text(0, 5, letter, 14, Align.CENTER);
            p.text(-26, -6, "+", 10, Align.CENTER);
            p.fill(SymbolPainter.MUTED);
            p.text(0, -22, dc.id(), 10, Align.CENTER);
            if (dc.model() instanceof MeterModel m && m.valid()) {
                p.fill(SymbolPainter.ACCENT);
                p.text(0, 30, m.display(), 11, Align.CENTER);
            }
        }
    }

    interface MeterModel extends ComponentModel {
        String display();

        default boolean valid() { return true; }
    }

    static final class Voltmeter extends MeterDef {
        Voltmeter() {
            super("VOLTMETER", "Voltmeter", "V", "Measures V(+) − V(−). Connect in parallel. 10 MΩ input resistance.");
            datasheet = Datasheet.of("DC voltmeter (10 MΩ)", "Reads the voltage between its leads.",
                    List.of("+ — red lead", "− — black lead (COM)"), List.of("Input resistance 10 MΩ", "Connect across the part (in parallel)"),
                    "Checking supply rails, divider outputs and voltage drops.");
        }

        @Override public ComponentModel createModel(PlacedComponent pc) {
            return new MeterModel() {
                double v;
                boolean valid;
                @Override public void stamp(Stamper s) { s.resistor("+", "-", 10e6); }
                @Override public void commit(SolutionView sol, long t) { v = sol.v("+") - sol.v("-"); valid = true; }
                @Override public String display() { return String.format("%.3f V", v); }
                @Override public List<Readout> readouts(long now) { return List.of(new Readout("Reading", display())); }
                @Override public boolean valid() { return valid; }
            };
        }
    }

    static final class Ammeter extends MeterDef {
        Ammeter() {
            super("AMMETER", "Ammeter", "A", "Measures current entering +. Connect in series. ~0 Ω burden.");
            datasheet = Datasheet.of("DC ammeter (ideal)", "Reads the current flowing into + and out of −.",
                    List.of("+ — current in", "− — current out"), List.of("Ideal 0 Ω shunt", "Connect in series (break the circuit)"),
                    "Measuring LED, motor and supply currents.");
        }

        @Override public ComponentModel createModel(PlacedComponent pc) {
            return new MeterModel() {
                int branch = -1;
                double i;
                @Override public void stamp(Stamper s) { branch = s.voltageSource(s.node("+"), s.node("-"), 0); }
                @Override public void commit(SolutionView sol, long t) { i = sol.branchCurrent(branch); }
                @Override public String display() { return Units.format(i, "A"); }
                @Override public List<Readout> readouts(long now) { return List.of(new Readout("Reading", display())); }
            };
        }
    }

    // ------------------------------------------------------------------ multimeter

    static final class Multimeter extends BaseDef {
        static final List<String> MODES = List.of("DC V", "DC A", "Ω");

        Multimeter() {
            super("MULTIMETER", "Digital multimeter", "Instruments", "DMM",
                    "Voltage, current or resistance. Switch the mode while running.");
            pin("COM", -20, 60, PinDef.Kind.PASSIVE, "COM (black lead)");
            pin("IN", 20, 60, PinDef.Kind.PASSIVE, "V/Ω/A input (red lead)");
            bounds = new Bounds(-36, -40, 72, 100);
            props.add(PropertyDef.liveChoice("mode", "Mode", "DC V", MODES,
                    "DC V: parallel, 10 MΩ. DC A: series, 0 Ω. Ω: measures with a 1 mA test current — only on an unpowered part."));
            datasheet = Datasheet.of("3½-digit DMM", "Multi-function meter.",
                    List.of("COM — black lead", "IN — red lead (V, Ω or A)"),
                    List.of("DC V: 10 MΩ input", "DC A: ideal shunt", "Ω: 1 mA test current, reads OL above 20 MΩ"),
                    "General measurements in any practical.");
        }

        @Override public void draw(SymbolPainter p, DrawContext dc) {
            p.stroke(SymbolPainter.FG);
            p.lineWidth(1.5);
            p.fill("#F5C518");
            p.fillRoundRect(-34, -38, 68, 78, 8);
            p.roundRect(-34, -38, 68, 78, 8);
            p.fill("#1F2937");
            p.fillRect(-28, -32, 56, 22);
            String disp = "----";
            if (dc.model() instanceof DmmModel m && m.valid) disp = m.display();
            p.fill("#A7F3D0");
            p.text(0, -16, disp, 10, Align.CENTER);
            p.fill("#1F2937");
            p.text(0, 6, dc.model() instanceof DmmModel m2 ? m2.mode : dc.prop("mode", "DC V"), 11, Align.CENTER);
            p.text(0, 30, dc.id(), 9, Align.CENTER);
            p.stroke(SymbolPainter.FG);
            p.line(-20, 40, -20, 60);
            p.line(20, 40, 20, 60);
            p.fill("#111111");
            p.fillCircle(-20, 40, 4);
            p.fill("#DC2626");
            p.fillCircle(20, 40, 4);
        }

        @Override public ComponentModel createModel(PlacedComponent pc) { return new DmmModel(pc.prop("mode", "DC V")); }
    }

    static final class DmmModel implements ComponentModel {
        String mode;
        int branch = -1;
        double value;
        boolean valid;

        DmmModel(String mode) { this.mode = mode; }

        @Override public void stamp(Stamper s) {
            int com = s.node("COM"), in = s.node("IN");
            switch (mode) {
                case "DC A" -> branch = s.voltageSource(in, com, 0);
                case "Ω" -> s.currentSource(com, in, 1e-3);
                default -> s.resistor(in, com, 10e6);
            }
        }

        @Override public void commit(SolutionView sol, long t) {
            double v = sol.v("IN") - sol.v("COM");
            value = switch (mode) {
                case "DC A" -> sol.branchCurrent(branch);
                case "Ω" -> v / 1e-3;
                default -> v;
            };
            valid = true;
        }

        @Override public boolean setProperty(String k, String v) {
            if (!k.equals("mode")) return false;
            mode = v;
            return true;
        }

        String display() {
            return switch (mode) {
                case "DC A" -> Units.format(value, "A");
                case "Ω" -> value > 20e6 || value < 0 ? "OL" : Units.format(value, "Ω");
                default -> String.format("%.3f V", value);
            };
        }

        @Override public List<Readout> readouts(long now) { return List.of(new Readout("Reading", display())); }
    }
}
