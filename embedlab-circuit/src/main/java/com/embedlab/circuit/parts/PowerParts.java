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

import java.util.List;

/** Ground symbol, power-rail symbol and bench DC supply. */
public final class PowerParts {
    private PowerParts() {}

    public static List<BaseDef> all() {
        return List.of(new Ground(), new Rail(), new DcSupply());
    }

    // ------------------------------------------------------------------ GROUND

    static final class Ground extends BaseDef {
        Ground() {
            super("GROUND", "Ground", "Power", "GND", "0 V reference. Every circuit needs one.");
            pin("GND", 0, 0, PinDef.Kind.GROUND, "0 V reference");
            bounds = new Bounds(-14, -4, 28, 28);
            datasheet = Datasheet.of("—", "Ground (0 V) reference symbol. All ground symbols are connected together.",
                    List.of("GND — 0 V"), List.of("All voltages in the simulation are measured relative to ground"),
                    "Connect the negative terminal of every supply and the GND pins of boards here.");
        }

        @Override public String globalNet(PlacedComponent pc, String pin) { return "GND"; }
        @Override public boolean requiresConnection(PinDef p) { return true; }
        @Override public void draw(SymbolPainter p, DrawContext dc) { Symbols.ground(p); }
        @Override public ComponentModel createModel(PlacedComponent pc) { return s -> { }; }
    }

    // ------------------------------------------------------------------ VCC rail

    static final class Rail extends BaseDef {
        Rail() {
            super("VCC", "Power rail (VCC)", "Power", "PWR",
                    "Named supply rail, e.g. +5V. Every rail symbol with the same name is the same net.");
            pin("V", 0, 0, PinDef.Kind.POWER_OUT, "Supply rail output");
            bounds = new Bounds(-16, -26, 32, 28);
            props.add(PropertyDef.number("voltage", "Voltage", "5", "V", "Rail voltage relative to ground."));
            props.add(PropertyDef.text("net", "Rail name", "", "Leave empty to use +<voltage>V, e.g. +5V."));
            datasheet = Datasheet.of("—", "An ideal regulated rail (0.01 Ω source resistance) referenced to ground.",
                    List.of("V — rail output"), List.of("Source resistance 0.01 Ω (ideal)"),
                    "Quick way to power a circuit without drawing a supply.");
        }

        static String railName(PlacedComponent pc) {
            String n = pc.prop("net", "");
            if (!n.isBlank()) return n.trim();
            double v = Units.parseOr(pc.props.get("voltage"), 5);
            String vs = v == Math.rint(v) ? String.valueOf((long) v) : String.valueOf(v);
            return "+" + vs + "V";
        }

        @Override public String globalNet(PlacedComponent pc, String pin) { return railName(pc); }
        @Override public double nominalVoltage(PlacedComponent pc, String pin) { return Units.parseOr(pc.props.get("voltage"), 5); }

        @Override public void draw(SymbolPainter p, DrawContext dc) {
            p.stroke(SymbolPainter.FG);
            p.lineWidth(1.5);
            p.line(0, 0, 0, -14);
            p.line(-10, -14, 10, -14);
            p.fill(SymbolPainter.FG);
            p.text(0, -18, railName(dc.component()), 11, Align.CENTER);
        }

        @Override public ComponentModel createModel(PlacedComponent pc) {
            return new ComponentModel() {
                double v = Units.parseOr(pc.props.get("voltage"), 5);
                @Override public void stamp(Stamper s) { s.thevenin(s.node("V"), 0, v, 0.01); }
                @Override public boolean setProperty(String k, String val) {
                    if (!k.equals("voltage")) return false;
                    v = Units.parseOr(val, v);
                    return true;
                }
            };
        }
    }

    // ------------------------------------------------------------------ DC supply

    static final class DcSupply extends BaseDef {
        DcSupply() {
            super("DC_SUPPLY", "Bench DC supply", "Power", "V",
                    "Adjustable DC supply with current limit (constant-voltage / constant-current).");
            pin("+", 0, -40, PinDef.Kind.POWER_OUT, "Positive output");
            pin("-", 0, 40, PinDef.Kind.GROUND, "Negative output (connect to GND)");
            bounds = new Bounds(-24, -40, 48, 80);
            props.add(PropertyDef.live("voltage", "Voltage", "5", "V", 0, 30, "Output voltage set point (0–30 V)."));
            props.add(PropertyDef.number("ilimit", "Current limit", "1", "A",
                    "When the load tries to draw more, the supply switches to constant-current mode."));
            datasheet = Datasheet.of("Generic 0–30 V / 0–3 A bench supply",
                    "Laboratory supply with CV/CC operation. Source resistance 10 mΩ in CV mode.",
                    List.of("+ — positive output", "− — negative output"),
                    List.of("Voltage 0–30 V", "Current limit 0–3 A", "CV → CC crossover at the current limit"),
                    "Powering breadboard circuits; the current limit protects parts during experiments.");
        }

        @Override public double nominalVoltage(PlacedComponent pc, String pin) {
            return pin.equals("+") ? Units.parseOr(pc.props.get("voltage"), 5) : 0;
        }

        @Override public void draw(SymbolPainter p, DrawContext dc) {
            p.stroke(SymbolPainter.FG);
            p.lineWidth(1.5);
            p.line(0, -40, 0, -18);
            p.line(0, 18, 0, 40);
            p.circle(0, 0, 18);
            p.fill(SymbolPainter.FG);
            p.text(0, -4, "+", 12, Align.CENTER);
            p.text(0, 12, "−", 12, Align.CENTER);
            p.fill(SymbolPainter.MUTED);
            p.text(28, -6, dc.id(), 10, Align.LEFT);
            p.text(28, 6, Units.format(dc.num("voltage", 5), "V"), 10, Align.LEFT);
            if (dc.model() instanceof SupplyModel m) {
                p.fill(SymbolPainter.ACCENT);
                p.text(28, 18, Units.format(Math.abs(m.current), "A") + (m.cc ? " CC" : ""), 10, Align.LEFT);
            }
        }

        @Override public ComponentModel createModel(PlacedComponent pc) { return new SupplyModel(pc); }
    }

    static final class SupplyModel implements ComponentModel {
        static final double R = 0.01;
        double v, limit;
        boolean cc;
        double current, vout;
        boolean warnedCc;
        final String id;
        private final java.util.List<String> warnings = new java.util.ArrayList<>();

        SupplyModel(PlacedComponent pc) {
            id = pc.id;
            v = Units.parseOr(pc.props.get("voltage"), 5);
            limit = Math.max(1e-3, Units.parseOr(pc.props.get("ilimit"), 1));
        }

        @Override public void stamp(Stamper s) {
            int p = s.node("+"), m = s.node("-");
            if (!cc) s.thevenin(p, m, v, R);
            else {
                s.currentSource(m, p, limit);
                s.conductance(p, m, 1e-6);
            }
        }

        @Override public boolean update(SolutionView sol) {
            double vout = sol.v("+") - sol.v("-");
            if (!cc) {
                double i = (v - vout) / R;
                if (i > limit * 1.0001) { cc = true; return true; }
            } else if (vout > v + 1e-6) {
                cc = false;
                return true;
            }
            return false;
        }

        /** Constant-current mode shorter than this is start-up inrush (a motor starting, capacitors charging). */
        static final long INRUSH_NS = 200 * com.embedlab.core.SimTime.MS;
        long ccSince = -1, lastT;

        @Override public void commit(SolutionView sol, long t) {
            lastT = t;
            vout = sol.v("+") - sol.v("-");
            current = cc ? limit : (v - vout) / R;
            // sub-nanoamp values are model leakage (open switches, off diodes), not a real load current
            if (Math.abs(current) < 1e-9) current = 0;
            if (cc && ccSince < 0) ccSince = t;
            if (cc) checkLong(t);
            if (!cc && ccSince >= 0) {
                if (!warnedCc) warnings.add(id + " limited the current to " + Units.format(limit, "A") + " for "
                        + Units.format(Math.max(1, t - ccSince) / 1e9, "s") + " at start-up — normal inrush (e.g. a motor starting"
                        + " or capacitors charging). Raise the current limit if it should not limit at all.");
                ccSince = -1;
                warnedCc = false;
            }
        }

        private void checkLong(long t) {
            if (!warnedCc && ccSince >= 0 && t - ccSince >= INRUSH_NS) {
                warnings.add(id + " is current-limiting at " + Units.format(limit, "A") + " for more than "
                        + Units.format(INRUSH_NS / 1e9, "s") + " — the load draws too much (possible short circuit) or the limit is set too low.");
                warnedCc = true;
            }
        }

        @Override public long nextEvent(long now) { return cc && !warnedCc && ccSince >= 0 ? Math.max(now, ccSince + INRUSH_NS) : Long.MAX_VALUE; }

        /** Re-solving when the warning is raised lets the engine collect it (component warnings are drained per solve). */
        @Override public boolean onTime(long now) { boolean was = warnedCc; checkLong(now); return warnedCc && !was; }

        @Override public boolean setProperty(String k, String val) {
            if (k.equals("voltage")) { v = Units.parseOr(val, v); return true; }
            if (k.equals("ilimit")) { limit = Math.max(1e-3, Units.parseOr(val, limit)); return true; }
            return false;
        }

        @Override public List<Readout> readouts(long now) {
            return List.of(new Readout("Vout", Units.format(vout, "V")),
                    new Readout("Iout", Units.format(current, "A")),
                    new Readout("Mode", cc ? "CC (current limit)" : "CV"));
        }

        @Override public List<String> drainWarnings() {
            List<String> w = List.copyOf(warnings);
            warnings.clear();
            return w;
        }
    }
}
