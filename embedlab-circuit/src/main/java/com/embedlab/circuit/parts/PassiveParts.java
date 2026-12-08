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
import com.embedlab.core.Units;

import java.util.ArrayList;
import java.util.List;

/** Resistor, potentiometer, capacitor and diode. */
public final class PassiveParts {
    private PassiveParts() {}

    public static List<BaseDef> all() {
        return List.of(new Resistor(), new Potentiometer(), new Capacitor(), new Diode());
    }

    // ------------------------------------------------------------------ RESISTOR

    static final class Resistor extends BaseDef {
        Resistor() {
            super("RESISTOR", "Resistor", "Passives", "R", "Fixed resistor. V = I·R.");
            pin("1", -40, 0, PinDef.Kind.PASSIVE, "Terminal 1");
            pin("2", 40, 0, PinDef.Kind.PASSIVE, "Terminal 2");
            props.add(PropertyDef.number("resistance", "Resistance", "220", "Ω", "e.g. 220, 4.7k, 1M"));
            props.add(PropertyDef.choice("power", "Power rating", "0.25 W", List.of("0.125 W", "0.25 W", "0.5 W", "1 W", "2 W"),
                    "Maximum continuous dissipation. EmbedLab warns if P = I²R exceeds it."));
            props.add(PropertyDef.choice("tolerance", "Tolerance", "5 %", List.of("1 %", "2 %", "5 %", "10 %"), "Colour-code tolerance band."));
            datasheet = Datasheet.of("Carbon/metal film, axial", "Linear resistor (E12/E24 values).",
                    List.of("1, 2 — non-polarised terminals"),
                    List.of("Power ratings ⅛ W to 2 W", "Tolerance 1–10 %", "Ohm's law: V = I·R; P = I²·R"),
                    "Current limiting (LEDs), pull-ups/pull-downs, voltage dividers, base resistors.");
        }

        @Override public void draw(SymbolPainter p, DrawContext dc) {
            Symbols.lead(p, -40, 0, -20, 0);
            Symbols.lead(p, 20, 0, 40, 0);
            Symbols.resistorBody(p, -20, 20);
            Symbols.label(p, dc, Units.format(dc.num("resistance", 220), "Ω"), 0, -12);
            Symbols.readouts(p, dc, 0, 20);
        }

        @Override public ComponentModel createModel(PlacedComponent pc) {
            return new ComponentModel() {
                double r = Math.max(1e-3, Units.parseOr(pc.props.get("resistance"), 220));
                final double rating = Units.parseOr(pc.prop("power", "0.25 W").replace(" W", ""), 0.25);
                double v, i;
                boolean warned;
                final List<String> warn = new ArrayList<>();

                @Override public void stamp(Stamper s) { s.resistor("1", "2", r); }

                @Override public void commit(SolutionView sol, long t) {
                    v = sol.v("1") - sol.v("2");
                    i = v / r;
                    double pw = v * i;
                    if (pw > rating && !warned) {
                        warned = true;
                        warn.add(String.format("%s dissipates %s but is rated %s. Use a higher-wattage resistor or a larger value.",
                                pc.id, Units.format(pw, "W"), Units.format(rating, "W")));
                    }
                }

                @Override public boolean setProperty(String k, String val) {
                    if (!k.equals("resistance")) return false;
                    r = Math.max(1e-3, Units.parseOr(val, r));
                    return true;
                }

                @Override public List<Readout> readouts(long now) {
                    return List.of(new Readout("", Units.format(Math.abs(i), "A")));
                }

                @Override public List<String> drainWarnings() {
                    List<String> w = List.copyOf(warn);
                    warn.clear();
                    return w;
                }
            };
        }
    }

    // ------------------------------------------------------------------ POTENTIOMETER

    static final class Potentiometer extends BaseDef {
        Potentiometer() {
            super("POTENTIOMETER", "Potentiometer", "Passives", "RV",
                    "Variable resistor / voltage divider. Wiper position is adjustable while running.");
            pin("A", -40, 0, PinDef.Kind.PASSIVE, "End terminal A");
            pin("B", 40, 0, PinDef.Kind.PASSIVE, "End terminal B");
            pin("W", 0, -40, PinDef.Kind.PASSIVE, "Wiper");
            bounds = new Bounds(-40, -40, 80, 56);
            props.add(PropertyDef.number("resistance", "Total resistance", "10k", "Ω", "Resistance between A and B."));
            props.add(PropertyDef.live("position", "Wiper position", "50", "%", 0, 100,
                    "0 % = wiper at A, 100 % = wiper at B. Drag the slider while running."));
            datasheet = Datasheet.of("Linear-taper rotary potentiometer (e.g. 10 kΩ)",
                    "Three-terminal resistor; the wiper divides the track.",
                    List.of("A — track end", "W — wiper", "B — track end"),
                    List.of("Linear taper", "Vw = V_A + (V_B − V_A)·position (unloaded)", "Typical 0.1–0.5 W"),
                    "Analog input for ADC experiments, contrast adjust for LCDs, volume controls.");
        }

        @Override public void draw(SymbolPainter p, DrawContext dc) {
            Symbols.lead(p, -40, 0, -20, 0);
            Symbols.lead(p, 20, 0, 40, 0);
            Symbols.resistorBody(p, -20, 20);
            double pos = Math.max(0, Math.min(100, dc.num("position", 50))) / 100.0;
            double wx = -20 + 40 * pos;
            p.stroke(SymbolPainter.ACCENT);
            p.lineWidth(1.5);
            p.line(0, -40, 0, -24);
            p.line(0, -24, wx, -24);
            Symbols.arrow(p, wx, -24, wx, -8);
            p.fill(SymbolPainter.MUTED);
            p.text(24, -26, dc.id() + " " + Units.format(dc.num("resistance", 10e3), "Ω"), 10, Align.LEFT);
            p.text(24, -14, Math.round(pos * 100) + " %", 10, Align.LEFT);
        }

        @Override public ComponentModel createModel(PlacedComponent pc) {
            return new ComponentModel() {
                final double r = Math.max(1, Units.parseOr(pc.props.get("resistance"), 10e3));
                double pos = Units.parseOr(pc.props.get("position"), 50) / 100.0;

                @Override public void stamp(Stamper s) {
                    double p = Math.max(0, Math.min(1, pos));
                    s.resistor("A", "W", Math.max(0.5, r * p));
                    s.resistor("W", "B", Math.max(0.5, r * (1 - p)));
                }

                @Override public boolean setProperty(String k, String val) {
                    if (!k.equals("position")) return false;
                    pos = Units.parseOr(val, pos * 100) / 100.0;
                    return true;
                }
            };
        }
    }

    // ------------------------------------------------------------------ CAPACITOR

    static final class Capacitor extends BaseDef {
        Capacitor() {
            super("CAPACITOR", "Capacitor", "Passives", "C",
                    "Ceramic or electrolytic capacitor. Charges and discharges with τ = R·C (backward-Euler transient).");
            pin("1", -40, 0, PinDef.Kind.PASSIVE, "Terminal 1 (+ for electrolytic)");
            pin("2", 40, 0, PinDef.Kind.PASSIVE, "Terminal 2 (− for electrolytic)");
            props.add(PropertyDef.number("capacitance", "Capacitance", "100n", "F", "e.g. 100n, 10u, 1000u"));
            props.add(PropertyDef.choice("kind", "Type", "Ceramic", List.of("Ceramic", "Electrolytic"),
                    "Electrolytic capacitors are polarised: pin 1 is +."));
            props.add(PropertyDef.number("vrating", "Voltage rating", "16", "V", "Maximum working voltage."));
            datasheet = Datasheet.of("MLCC 100 nF / aluminium electrolytic",
                    "Stores charge: Q = C·V, i = C·dV/dt.",
                    List.of("1 — terminal (+ on electrolytic)", "2 — terminal (− on electrolytic)"),
                    List.of("Ceramic: non-polarised, low ESR, decoupling", "Electrolytic: polarised, bulk storage",
                            "Never exceed the voltage rating or reverse an electrolytic"),
                    "Decoupling (100 nF per VCC pin), filtering, RC timing, debouncing, reset circuits.");
        }

        @Override public void draw(SymbolPainter p, DrawContext dc) {
            boolean electro = dc.prop("kind", "Ceramic").equals("Electrolytic");
            Symbols.lead(p, -40, 0, -4, 0);
            Symbols.lead(p, 4, 0, 40, 0);
            p.stroke(SymbolPainter.FG);
            p.lineWidth(2);
            p.line(-4, -12, -4, 12);
            if (electro) {
                p.arc(4, -14, 12, 28, 120, 120);
                p.fill(SymbolPainter.FG);
                p.text(-12, -8, "+", 10, Align.CENTER);
            } else {
                p.line(4, -12, 4, 12);
            }
            Symbols.label(p, dc, Units.format(dc.num("capacitance", 100e-9), "F"), 0, -16);
            Symbols.readouts(p, dc, 0, 24);
        }

        @Override public ComponentModel createModel(PlacedComponent pc) { return new CapModel(pc); }
    }

    static final class CapModel implements ComponentModel {
        final double c;
        final boolean electro;
        final double rating;
        final String id;
        double vPrev, lastR = 1e-3, current = Double.MAX_VALUE;
        boolean warnedReverse, warnedOver;
        final List<String> warn = new ArrayList<>();

        CapModel(PlacedComponent pc) {
            id = pc.id;
            c = Math.max(1e-15, Units.parseOr(pc.props.get("capacitance"), 100e-9));
            electro = pc.prop("kind", "Ceramic").equals("Electrolytic");
            rating = Units.parseOr(pc.props.get("vrating"), 16);
        }

        @Override public void stamp(Stamper s) {
            double dt = s.dt();
            double r = Math.max(dt / c, 1e-3);
            lastR = r;
            s.thevenin(s.node("1"), s.node("2"), vPrev, r);
        }

        @Override public void commit(SolutionView sol, long t) {
            double v = sol.v("1") - sol.v("2");
            // current through the companion model (vPrev in series with lastR)
            current = (v - vPrev) / lastR;
            vPrev = v;
            if (electro && v < -1.0 && !warnedReverse) {
                warnedReverse = true;
                warn.add(id + " is an electrolytic capacitor connected in reverse (" + String.format("%.1f V", v)
                        + "). Pin 1 must be the positive side.");
            }
            if (Math.abs(v) > rating && !warnedOver) {
                warnedOver = true;
                warn.add(id + " has " + String.format("%.1f V", Math.abs(v)) + " across it but is rated " + rating + " V.");
            }
        }

        @Override public boolean dynamic() { return true; }
        /** Settled when the charging current would change the voltage by < 1 µV per 100 µs step. */
        @Override public boolean settled() { return Math.abs(current) * 100e-6 / c < 1e-6; }

        @Override public List<Readout> readouts(long now) {
            return List.of(new Readout("", Units.format(vPrev, "V")));
        }

        @Override public List<String> drainWarnings() {
            List<String> w = List.copyOf(warn);
            warn.clear();
            return w;
        }
    }

    // ------------------------------------------------------------------ DIODE

    static final class Diode extends BaseDef {
        static final List<String> TYPES = List.of("1N4007 (rectifier)", "1N4148 (signal)", "1N5819 (Schottky)");

        Diode() {
            super("DIODE", "Diode", "Passives", "D", "Conducts from anode to cathode above its forward voltage.");
            pin("A", -40, 0, PinDef.Kind.PASSIVE, "Anode");
            pin("K", 40, 0, PinDef.Kind.PASSIVE, "Cathode (band)");
            props.add(PropertyDef.choice("part", "Part", TYPES.get(0), TYPES, "Sets the forward-voltage model."));
            datasheet = Datasheet.of("1N4007 / 1N4148 / 1N5819",
                    "Piecewise-linear model: V = Vth + I·Rs when forward biased, open when reverse biased.",
                    List.of("A — anode", "K — cathode (marked by the band)"),
                    List.of("1N4007: 1 A, 1000 V PIV, Vf ≈ 0.9 V at 1 A", "1N4148: 200 mA signal diode, fast",
                            "1N5819: 1 A Schottky, Vf ≈ 0.45 V at 1 A"),
                    "Rectifiers, reverse-polarity protection, flyback diodes across relay coils and motors.");
        }

        static double[] params(String part) {
            if (part.startsWith("1N4148")) return new double[]{0.6, 3.0};
            if (part.startsWith("1N5819")) return new double[]{0.25, 0.2};
            return new double[]{0.6, 0.35};
        }

        @Override public void draw(SymbolPainter p, DrawContext dc) {
            Symbols.lead(p, -40, 0, -10, 0);
            Symbols.lead(p, 10, 0, 40, 0);
            Symbols.diodeBody(p, -10, 10, null);
            Symbols.label(p, dc, dc.prop("part", TYPES.get(0)).split(" ")[0], 0, -16);
            Symbols.readouts(p, dc, 0, 24);
        }

        @Override public ComponentModel createModel(PlacedComponent pc) {
            double[] prm = params(pc.prop("part", TYPES.get(0)));
            PwlDiode d = new PwlDiode("A", "K", prm[0], prm[1]);
            return new ComponentModel() {
                double i;
                @Override public void stamp(Stamper s) { d.stamp(s); }
                @Override public boolean update(SolutionView sol) { return d.update(sol); }
                @Override public void commit(SolutionView sol, long t) { i = d.current(sol); }
                @Override public List<Readout> readouts(long now) { return List.of(new Readout("", Units.format(i, "A"))); }
            };
        }
    }
}
