package com.embedlab.app.ui.workbench;

import com.embedlab.app.ui.Theme;
import com.embedlab.circuit.api.SymbolPainter;
import javafx.geometry.Point2D;
import javafx.geometry.VPos;
import javafx.scene.canvas.GraphicsContext;
import javafx.scene.paint.Color;
import javafx.scene.shape.ArcType;
import javafx.scene.text.Font;
import javafx.scene.text.TextAlignment;
import javafx.scene.transform.Affine;

import java.util.HashMap;
import java.util.Map;

/** {@link SymbolPainter} on a JavaFX canvas. Text is always drawn upright regardless of component rotation. */
public final class FxPainter implements SymbolPainter {
    private final GraphicsContext g;
    private final Map<String, Color> cache = new HashMap<>();
    private final Map<Double, Font> fonts = new HashMap<>();

    public FxPainter(GraphicsContext g) {
        this.g = g;
        g.setLineCap(javafx.scene.shape.StrokeLineCap.ROUND);
        g.setLineJoin(javafx.scene.shape.StrokeLineJoin.ROUND);
    }

    public GraphicsContext gc() { return g; }

    private Color color(String c) {
        if (c == null) return Color.TRANSPARENT;
        return switch (c) {
            case FG -> Color.web(Theme.c("wire"));
            case BG -> Color.web(Theme.bg());
            case ACCENT -> Color.web(Theme.accent());
            case MUTED -> Color.web(Theme.muted());
            default -> c.startsWith("#") ? cache.computeIfAbsent(c, k -> {
                try {
                    return Color.web(k);
                } catch (IllegalArgumentException e) {
                    return Color.MAGENTA;
                }
            }) : Color.web(Theme.c(c));
        };
    }

    @Override public void stroke(String color) { g.setStroke(color(color)); }
    @Override public void fill(String color) { g.setFill(color(color)); }
    @Override public void lineWidth(double w) { g.setLineWidth(w); }
    @Override public void dash(double... pattern) { g.setLineDashes(pattern == null || pattern.length == 0 ? null : pattern); }
    @Override public void line(double x1, double y1, double x2, double y2) { g.strokeLine(x1, y1, x2, y2); }
    @Override public void rect(double x, double y, double w, double h) { g.strokeRect(x, y, w, h); }
    @Override public void fillRect(double x, double y, double w, double h) { g.fillRect(x, y, w, h); }
    @Override public void roundRect(double x, double y, double w, double h, double r) { g.strokeRoundRect(x, y, w, h, 2 * r, 2 * r); }
    @Override public void fillRoundRect(double x, double y, double w, double h, double r) { g.fillRoundRect(x, y, w, h, 2 * r, 2 * r); }
    @Override public void oval(double x, double y, double w, double h) { g.strokeOval(x, y, w, h); }
    @Override public void fillOval(double x, double y, double w, double h) { g.fillOval(x, y, w, h); }
    @Override public void polyline(double[] xs, double[] ys) { g.strokePolyline(xs, ys, xs.length); }
    @Override public void polygon(double[] xs, double[] ys) { g.strokePolygon(xs, ys, xs.length); }
    @Override public void fillPolygon(double[] xs, double[] ys) { g.fillPolygon(xs, ys, xs.length); }

    @Override public void arc(double x, double y, double w, double h, double startDeg, double extentDeg) {
        g.strokeArc(x, y, w, h, startDeg, extentDeg, ArcType.OPEN);
    }

    @Override public void text(double x, double y, String s, double size, Align align) {
        Affine t = g.getTransform();
        Point2D p = t.transform(x, y);
        double scale = Math.sqrt(Math.abs(t.getMxx() * t.getMyy() - t.getMxy() * t.getMyx()));
        g.save();
        g.setTransform(new Affine());
        double fs = Math.max(4, size * scale);
        g.setFont(fonts.computeIfAbsent(Math.rint(fs * 4) / 4, f -> Font.font("IBM Plex Sans", f)));
        g.setTextBaseline(VPos.BASELINE);
        g.setTextAlign(switch (align) {
            case LEFT -> TextAlignment.LEFT;
            case CENTER -> TextAlignment.CENTER;
            case RIGHT -> TextAlignment.RIGHT;
        });
        g.fillText(s, p.getX(), p.getY());
        g.restore();
    }

    @Override public void push() { g.save(); }
    @Override public void pop() { g.restore(); }
    @Override public void translate(double dx, double dy) { g.translate(dx, dy); }
    @Override public void rotate(double degrees) { g.rotate(degrees); }
    @Override public void scale(double sx, double sy) { g.scale(sx, sy); }
}
