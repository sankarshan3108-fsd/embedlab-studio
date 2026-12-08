package com.embedlab.circuit.parts;

import com.embedlab.circuit.api.ComponentModel;
import com.embedlab.circuit.api.Datasheet;
import com.embedlab.circuit.api.DrawContext;
import com.embedlab.circuit.api.PinDef;
import com.embedlab.circuit.api.PropertyDef;
import com.embedlab.circuit.api.SolutionView;
import com.embedlab.circuit.api.Stamper;
import com.embedlab.circuit.api.SymbolPainter;
import com.embedlab.circuit.model.Schematic.PlacedComponent;
import com.embedlab.core.Units;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/** Output devices. Phase 2: LED. */
public final class OutputParts {
    private OutputParts() {}

    public static List<BaseDef> all() { return List.of(new Led()); }

    /** Forward voltage at 20 mA and display colour for each LED colour. */
    static final Map<String, double[]> LED_VF = Map.of(
            "red", new double[]{2.0}, "yellow", new double[]{2.1}, "green", new double[]{2.2},
            "blue", new double[]{3.1}, "white", new double[]{3.1});
    static final Map<String, String> LED_HEX = Map.of(
            "red", "#FF2A2A", "yellow", "#FFD000", "green", "#22DD44", "blue", "#2A7BFF", "white", "#F4F4FF");

    static final class Led extends BaseDef {
        Led() {
            super("LED", "LED", "Outputs", "D",
                    "Light-emitting diode. Brightness follows the average current, so PWM dimming is visible.");
            pin("A", -40, 0, PinDef.Kind.PASSIVE, "Anode (+, longer leg)");
            pin("K", 40, 0, PinDef.Kind.PASSIVE, "Cathode (−, flat side, shorter leg)");
            bounds = new Bounds(-40, -26, 80, 46);
            props.add(PropertyDef.choice("color", "Colour", "red", List.of("red", "yellow", "green", "blue", "white"),
                    "Sets the forward voltage: red 2.0 V, yellow 2.1 V, green (GaP) 2.2 V, blue/white 3.1 V at 20 mA."));
            props.add(PropertyDef.number("vf", "Forward voltage", "", "V", "Leave empty to use the colour's typical Vf at 20 mA."));
            props.add(PropertyDef.number("imax", "Max current", "30m", "A", "Absolute maximum continuous forward current."));
            datasheet = Datasheet.of("5 mm through-hole indicator LED",
                    "Piecewise-linear model: Vf at 20 mA with 10 Ω dynamic resistance. Brightness ∝ average current.",
                    List.of("A — anode (+), longer leg", "K — cathode (−), flat edge / shorter leg"),
                    List.of("Rated current 20 mA (indicators work well at 2–10 mA)", "Absolute maximum 30 mA continuous",
                            "Maximum reverse voltage 5 V", "Series resistor R = (Vs − Vf) / If"),
                    "Status indicators, displays, PWM brightness control.");
        }

        @Override public void draw(SymbolPainter p, DrawContext dc) {
            String color = dc.prop("color", "red");
            String hex = LED_HEX.getOrDefault(color, "#FF2A2A");
            double b = 0;
            boolean burnt = false;
            if (dc.model() instanceof LedModel m) {
                b = m.brightness(dc.now());
                burnt = m.burnt;
            }
            if (b > 0.02) {
                p.fill(Symbols.withAlpha(hex, 0.18 + 0.5 * b));
                p.fillCircle(0, 0, 10 + 12 * b);
            }
            Symbols.lead(p, -40, 0, -10, 0);
            Symbols.lead(p, 10, 0, 40, 0);
            Symbols.diodeBody(p, -10, 10, Symbols.withAlpha(hex, 0.25 + 0.75 * b));
            p.stroke(b > 0.02 ? hex : SymbolPainter.FG);
            p.lineWidth(1.2);
            Symbols.arrow(p, 0, -12, 8, -22);
            Symbols.arrow(p, 6, -10, 14, -20);
            if (burnt) {
                p.stroke("#DC2626");
                p.lineWidth(2.5);
                p.line(-12, -12, 12, 12);
                p.line(-12, 12, 12, -12);
            }
            p.fill(SymbolPainter.MUTED);
            p.text(-22, -16, dc.id(), 10, SymbolPainter.Align.CENTER);
            Symbols.readouts(p, dc, 0, 24);
        }

        @Override public boolean requiresConnection(PinDef pin) { return true; }

        @Override public ComponentModel createModel(PlacedComponent pc) { return new LedModel(pc); }
    }

    static final class LedModel implements ComponentModel, LedState {
        static final double TAU = 0.020;
        static final double RS = 10.0;
        static final double RATED = 0.020;
        final PwlDiode d;
        final double imax;
        final String id;
        double i, iPrev, avg;
        long lastT = -1;
        boolean burnt, warnedOver, warnedReverse;
        final List<String> warn = new ArrayList<>();

        LedModel(PlacedComponent pc) {
            id = pc.id;
            String color = pc.prop("color", "red");
            double vf = Units.parseOr(pc.props.get("vf"), LED_VF.getOrDefault(color, new double[]{2.0})[0]);
            d = new PwlDiode("A", "K", vf - RATED * RS, RS);
            imax = Units.parseOr(pc.props.get("imax"), 0.030);
        }

        @Override public void stamp(Stamper s) {
            if (burnt) s.conductance(s.node("A"), s.node("K"), 1e-10);
            else d.stamp(s);
        }

        @Override public boolean update(SolutionView sol) { return !burnt && d.update(sol); }

        @Override public void commit(SolutionView sol, long t) {
            double inow = burnt ? 0 : d.current(sol);
            if (lastT >= 0) {
                double dt = (t - lastT) / 1e9;
                avg += (iPrev - avg) * (1 - Math.exp(-dt / TAU));
            }
            lastT = t;
            iPrev = inow;
            i = inow;
            if (!burnt && inow > 3 * imax) {
                burnt = true;
                warn.add(String.format("LED %s burnt out: %s flowed (max %s). Add a series resistor: R = (Vs − Vf) / If.",
                        id, Units.format(inow, "A"), Units.format(imax, "A")));
            } else if (!burnt && inow > imax && !warnedOver) {
                warnedOver = true;
                warn.add(String.format("LED %s carries %s, above its %s maximum. Increase the series resistor.",
                        id, Units.format(inow, "A"), Units.format(imax, "A")));
            }
            double vr = sol.v("K") - sol.v("A");
            if (vr > 5.0 && !warnedReverse) {
                warnedReverse = true;
                warn.add(String.format("LED %s is reverse-biased by %.1f V (maximum 5 V). Check its orientation.", id, vr));
            }
        }

        /** Brightness 0..1 from the exponentially averaged current up to time {@code now}. */
        @Override public double brightness(long now) {
            if (burnt || lastT < 0) return 0;
            double dt = Math.max(0, (now - lastT) / 1e9);
            double a = avg + (iPrev - avg) * (1 - Math.exp(-dt / TAU));
            return Math.max(0, Math.min(1, a / RATED));
        }

        @Override public double averageCurrent(long now) {
            if (burnt || lastT < 0) return 0;
            double dt = Math.max(0, (now - lastT) / 1e9);
            return Math.max(0, avg + (iPrev - avg) * (1 - Math.exp(-dt / TAU)));
        }

        @Override public boolean burnt() { return burnt; }

        @Override public List<Readout> readouts(long now) {
            if (burnt) return List.of(new Readout("", "BURNT"));
            return List.of(new Readout("", Units.format(Math.max(0, i), "A")));
        }

        @Override public List<String> drainWarnings() {
            List<String> w = List.copyOf(warn);
            warn.clear();
            return w;
        }
    }
}
