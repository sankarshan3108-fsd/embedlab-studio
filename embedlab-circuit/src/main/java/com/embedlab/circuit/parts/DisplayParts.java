package com.embedlab.circuit.parts;

import com.embedlab.circuit.api.ComponentDefinition;
import com.embedlab.circuit.api.ComponentModel;
import com.embedlab.circuit.api.ComponentModel.Readout;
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

import java.util.ArrayList;
import java.util.List;

/**
 * Displays: HD44780 16×2 character LCD (parallel, 4- or 8-bit), SSD1306 128×64 OLED (I2C), single and 4-digit
 * seven-segment displays, RGB LED and buzzer. The LCD and OLED execute the real command sets.
 */
public final class DisplayParts {
    private DisplayParts() {}

    public static List<ComponentDefinition> all() {
        return List.of(new Buzzer());
    }

    static final String SEGS = "ABCDEFG";

    /** Segment drawing for one digit at (x, y), height h; on[i] = segment A..G, dp. */
    static void digit(SymbolPainter p, double x, double y, double h, boolean[] on, boolean dp) {
        double w = h * 0.55, t = h * 0.09;
        double[][] seg = {{x + t, y, w - 2 * t, t}, {x + w - t, y + t, t, h / 2 - 1.5 * t}, {x + w - t, y + h / 2 + 0.5 * t, t, h / 2 - 1.5 * t},
                {x + t, y + h - t, w - 2 * t, t}, {x, y + h / 2 + 0.5 * t, t, h / 2 - 1.5 * t}, {x, y + t, t, h / 2 - 1.5 * t}, {x + t, y + h / 2 - t / 2, w - 2 * t, t}};
        for (int i = 0; i < 7; i++) { p.fill(on[i] ? "#FF3B30" : "#3A1512"); p.fillRect(seg[i][0], seg[i][1], seg[i][2], seg[i][3]); }
        p.fill(dp ? "#FF3B30" : "#3A1512");
        p.fillRect(x + w + t * 0.6, y + h - t, t, t);
    }

    // ================================================================== buzzer

    static final class Buzzer extends BaseDef {
        Buzzer() {
            super("BUZZER", "Piezo buzzer", "Outputs", "BZ", "Active buzzer (beeps when powered) or passive buzzer (sounds at the frequency you toggle it).");
            pin("+", -20, 40, PinDef.Kind.PASSIVE, "Positive");
            pin("-", 20, 40, PinDef.Kind.PASSIVE, "Negative");
            props.add(PropertyDef.choice("kind", "Type", "active", List.of("active", "passive"),
                    "Active: has its own oscillator (2.3 kHz) — just apply voltage. Passive: needs a square wave (tone())."));
            bounds = new Bounds(-30, -36, 60, 76);
            datasheet = Datasheet.of("Piezo buzzer", "Small sounder, ≈ 30 mA at 5 V (active) / ≈ 16 Ω coil or piezo (passive).",
                    List.of("+ — to the signal / supply", "- — to GND"),
                    List.of("Active: HIGH = beep (fixed tone)", "Passive: tone(pin, f) toggles the pin at f Hz", "A pin can drive it directly; for > 20 mA use a transistor"),
                    "Alarms, key clicks, simple melodies.");
        }

        @Override public ComponentModel createModel(PlacedComponent pc) {
            boolean active = pc.prop("kind", "active").equals("active");
            return new ComponentModel() {
                boolean high;
                long lastRise = -1, period = -1, lastEdge;
                @Override public void stamp(Stamper s) { s.resistor(s.node("+"), s.node("-"), active ? 160 : 300); }
                @Override public void commit(SolutionView sol, long t) {
                    boolean h = sol.v("+") - sol.v("-") > 1.5;
                    if (h && !high) { if (lastRise >= 0) period = t - lastRise; lastRise = t; }
                    if (h != high) lastEdge = t;
                    high = h;
                }
                @Override public long nextEvent(long now) { return now + 5 * SimTime.MS; }
                @Override public boolean onTime(long now) { return false; }
                boolean sounding(long now) {
                    if (active) return high;
                    return period > 0 && now - lastEdge < 3 * period && now - lastEdge < 50 * SimTime.MS;
                }
                @Override public List<Readout> readouts(long t) {
                    String f = active ? (high ? "≈ 2.3 kHz (built-in)" : "silent")
                            : sounding(t) ? String.format("%.0f Hz", 1e9 / period) : "silent";
                    return List.of(new Readout("Sound", f));
                }
            };
        }

        @Override public void draw(SymbolPainter p, DrawContext dc) {
            String s = dc.model() == null ? "silent" : dc.model().readouts(0).get(0).value();
            boolean on = !s.equals("silent");
            p.fill("#111827");
            p.fillCircle(0, -8, 24);
            p.fill("#374151");
            p.fillCircle(0, -8, 6);
            p.stroke(SymbolPainter.FG);
            p.lineWidth(1.2);
            p.line(-20, 16, -20, 40);
            p.line(20, 16, 20, 40);
            if (on) {
                p.stroke("#F59E0B");
                p.circle(0, -8, 30);
                p.circle(0, -8, 36);
                p.fill("#F59E0B");
                p.text(0, -40, "♪ " + s, 8, Align.CENTER);
            }
            p.fill(SymbolPainter.MUTED);
            p.text(-20, 50, "+", 8, Align.CENTER);
            p.text(20, 50, "−", 8, Align.CENTER);
        }
    }
}
