package com.embedlab.circuit.parts;

import com.embedlab.circuit.api.ComponentModel;
import com.embedlab.circuit.api.DrawContext;
import com.embedlab.circuit.api.SymbolPainter;
import com.embedlab.circuit.api.SymbolPainter.Align;

import java.util.List;

/** Shared symbol-drawing helpers (IEEE/ANSI-style schematic symbols). */
public final class Symbols {
    private Symbols() {}

    public static final String WIRE = SymbolPainter.FG;

    /** Horizontal lead from x1 to x2 at y. */
    public static void lead(SymbolPainter p, double x1, double y1, double x2, double y2) {
        p.stroke(SymbolPainter.FG);
        p.lineWidth(1.5);
        p.line(x1, y1, x2, y2);
    }

    /** Zig-zag resistor body between x=-20 and x=20 on y=0. */
    public static void resistorBody(SymbolPainter p, double x1, double x2) {
        int n = 6;
        double[] xs = new double[n + 2];
        double[] ys = new double[n + 2];
        double seg = (x2 - x1) / n;
        xs[0] = x1; ys[0] = 0;
        for (int i = 1; i <= n; i++) {
            xs[i] = x1 + seg * (i - 0.5);
            ys[i] = (i % 2 == 1) ? -6 : 6;
        }
        xs[n + 1] = x2; ys[n + 1] = 0;
        p.stroke(SymbolPainter.FG);
        p.lineWidth(1.5);
        p.polyline(xs, ys);
    }

    /** Diode triangle pointing right (anode left, cathode bar at x2). */
    public static void diodeBody(SymbolPainter p, double x1, double x2, String fill) {
        double h = 10;
        if (fill != null) {
            p.fill(fill);
            p.fillPolygon(new double[]{x1, x1, x2}, new double[]{-h, h, 0});
        }
        p.stroke(SymbolPainter.FG);
        p.lineWidth(1.5);
        p.polygon(new double[]{x1, x1, x2}, new double[]{-h, h, 0});
        p.line(x2, -h, x2, h);
    }

    public static void arrow(SymbolPainter p, double x1, double y1, double x2, double y2) {
        p.line(x1, y1, x2, y2);
        double ang = Math.atan2(y2 - y1, x2 - x1);
        double a1 = ang + Math.PI * 0.8, a2 = ang - Math.PI * 0.8;
        p.line(x2, y2, x2 + 5 * Math.cos(a1), y2 + 5 * Math.sin(a1));
        p.line(x2, y2, x2 + 5 * Math.cos(a2), y2 + 5 * Math.sin(a2));
    }

    /** Ground symbol with its connection point at (0,0). */
    public static void ground(SymbolPainter p) {
        p.stroke(SymbolPainter.FG);
        p.lineWidth(1.5);
        p.line(0, 0, 0, 10);
        p.line(-12, 10, 12, 10);
        p.line(-7, 15, 7, 15);
        p.line(-3, 20, 3, 20);
    }

    /** Reference designator and value label above a horizontal part. */
    public static void label(SymbolPainter p, DrawContext dc, String value, double x, double y) {
        p.fill(SymbolPainter.MUTED);
        String t = value == null || value.isBlank() ? dc.id() : dc.id() + "  " + value;
        p.text(x, y, t, 10, Align.CENTER);
    }

    /** Live readouts under a part while simulating. */
    public static void readouts(SymbolPainter p, DrawContext dc, double x, double y) {
        ComponentModel m = dc.model();
        if (m == null) return;
        List<ComponentModel.Readout> r = m.readouts(dc.now());
        p.fill(SymbolPainter.ACCENT);
        double yy = y;
        for (ComponentModel.Readout ro : r) {
            p.text(x, yy, ro.label() + " " + ro.value(), 10, Align.CENTER);
            yy += 12;
        }
    }

    /** Pin dot at a connection point. */
    public static void pinDot(SymbolPainter p, double x, double y) {
        p.fill(SymbolPainter.FG);
        p.fillCircle(x, y, 1.8);
    }

    /** Blend a colour toward the background by intensity 0..1 ("#RRGGBB" → "#RRGGBBAA"). */
    public static String withAlpha(String hex, double alpha) {
        int a = (int) Math.round(Math.max(0, Math.min(1, alpha)) * 255);
        return hex + String.format("%02X", a);
    }
}
