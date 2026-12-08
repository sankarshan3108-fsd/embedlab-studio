package com.embedlab.app.ui.workbench;

import com.embedlab.circuit.api.SymbolPainter;

/** Delegating painter that drops text (used for small palette icons). */
final class NoTextPainter implements SymbolPainter {
    private final SymbolPainter d;

    NoTextPainter(SymbolPainter d) { this.d = d; }

    @Override public void stroke(String c) { d.stroke(c); }
    @Override public void fill(String c) { d.fill(c); }
    @Override public void lineWidth(double w) { d.lineWidth(w); }
    @Override public void line(double x1, double y1, double x2, double y2) { d.line(x1, y1, x2, y2); }
    @Override public void rect(double x, double y, double w, double h) { d.rect(x, y, w, h); }
    @Override public void fillRect(double x, double y, double w, double h) { d.fillRect(x, y, w, h); }
    @Override public void roundRect(double x, double y, double w, double h, double r) { d.roundRect(x, y, w, h, r); }
    @Override public void fillRoundRect(double x, double y, double w, double h, double r) { d.fillRoundRect(x, y, w, h, r); }
    @Override public void oval(double x, double y, double w, double h) { d.oval(x, y, w, h); }
    @Override public void fillOval(double x, double y, double w, double h) { d.fillOval(x, y, w, h); }
    @Override public void polyline(double[] xs, double[] ys) { d.polyline(xs, ys); }
    @Override public void polygon(double[] xs, double[] ys) { d.polygon(xs, ys); }
    @Override public void fillPolygon(double[] xs, double[] ys) { d.fillPolygon(xs, ys); }
    @Override public void arc(double x, double y, double w, double h, double s, double e) { d.arc(x, y, w, h, s, e); }
    @Override public void text(double x, double y, String s, double size, Align align) { }
    @Override public void push() { d.push(); }
    @Override public void pop() { d.pop(); }
    @Override public void translate(double dx, double dy) { d.translate(dx, dy); }
    @Override public void rotate(double deg) { d.rotate(deg); }
    @Override public void scale(double sx, double sy) { d.scale(sx, sy); }
}
