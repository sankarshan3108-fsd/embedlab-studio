package com.embedlab.circuit.api;

/**
 * Vector drawing API that component symbols use. The UI implements it on a JavaFX canvas and the
 * exporter implements it as SVG, so new components need no UI code.
 * <p>Colours are CSS hex strings ("#RRGGBB" or "#RRGGBBAA") or the theme tokens {@link #FG}, {@link #BG},
 * {@link #ACCENT}, {@link #MUTED}.</p>
 */
public interface SymbolPainter {
    String FG = "fg";
    String BG = "bg";
    String ACCENT = "accent";
    String MUTED = "muted";
    /** Wire state tokens (resolved per theme; colour is always paired with a line style, see SchematicRenderer). */
    String WIRE = "wire", WIRE_HIGH = "wire-high", WIRE_LOW = "wire-low", WIRE_ANALOG = "wire-analog",
            WIRE_HIZ = "wire-hiz", WIRE_CONFLICT = "wire-conflict", OK = "ok", WARN = "warn-strong", ERROR = "error";

    enum Align { LEFT, CENTER, RIGHT }

    void stroke(String color);
    void fill(String color);
    void lineWidth(double w);
    /** Dash pattern in world units for following strokes; no arguments = solid. */
    default void dash(double... pattern) {}

    void line(double x1, double y1, double x2, double y2);
    void rect(double x, double y, double w, double h);
    void fillRect(double x, double y, double w, double h);
    void roundRect(double x, double y, double w, double h, double r);
    void fillRoundRect(double x, double y, double w, double h, double r);
    void oval(double x, double y, double w, double h);
    void fillOval(double x, double y, double w, double h);
    void polyline(double[] xs, double[] ys);
    void polygon(double[] xs, double[] ys);
    void fillPolygon(double[] xs, double[] ys);
    /** Arc of the ellipse bounding box, angles in degrees (0 = 3 o'clock, counter-clockwise positive). */
    void arc(double x, double y, double w, double h, double startDeg, double extentDeg);
    /** Text always drawn upright (not rotated with the component). */
    void text(double x, double y, String s, double size, Align align);

    /** Save/restore of the transform and style state. */
    void push();
    void pop();
    void translate(double dx, double dy);
    void rotate(double degrees);
    void scale(double sx, double sy);

    // ---------------------------------------------------------------- convenience

    default void circle(double cx, double cy, double r) { oval(cx - r, cy - r, 2 * r, 2 * r); }
    default void fillCircle(double cx, double cy, double r) { fillOval(cx - r, cy - r, 2 * r, 2 * r); }

    default void text(double x, double y, String s) { text(x, y, s, 11, Align.LEFT); }
}
