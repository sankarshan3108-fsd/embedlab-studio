package com.embedlab.app.ui.instruments;

import com.embedlab.app.ui.Theme;
import com.embedlab.core.SimTime;
import com.embedlab.instruments.decode.Decoders;
import com.embedlab.instruments.signal.Trace;
import javafx.geometry.VPos;
import javafx.scene.canvas.Canvas;
import javafx.scene.canvas.GraphicsContext;
import javafx.scene.layout.Pane;
import javafx.scene.paint.Color;
import javafx.scene.text.Font;
import javafx.scene.text.TextAlignment;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.DoubleUnaryOperator;

/**
 * Canvas that draws recorded traces over a time window: stacked digital rows (logic analyzer) or analog
 * waveforms on a 10 × 8 graticule (oscilloscope). Many samples per pixel are reduced to one min/max column,
 * so dense signals stay fast. Moving the mouse shows a time cursor with the values under it.
 */
public final class WaveformView extends Pane {

    public enum Mode { LOGIC, SCOPE }

    /** One drawn channel. {@code annotations} (decoded bytes etc.) are drawn above a logic row. */
    public record Channel(String label, Trace trace, Color color, List<Decoders.Annotation> annotations) {}

    public static final Color[] COLORS = {Color.web("#0969DA"), Color.web("#CF222E"), Color.web("#1A7F37"), Color.web("#8250DF"),
            Color.web("#BC4C00"), Color.web("#0E7490"), Color.web("#B35900"), Color.web("#6E7781")};

    private static final double GUTTER = 96, ROW = 34, ANN = 16, AXIS = 18;

    private final Canvas canvas = new Canvas();
    private Mode mode = Mode.LOGIC;
    private List<Channel> channels = List.of();
    private long t0, t1 = SimTime.MS;
    private double voltsPerDiv = 1;
    private String message = "";
    private Double cursorX;

    public WaveformView() {
        getChildren().add(canvas);
        canvas.widthProperty().bind(widthProperty());
        canvas.heightProperty().bind(heightProperty());
        canvas.widthProperty().addListener(o -> redraw());
        canvas.heightProperty().addListener(o -> redraw());
        setMinSize(200, 80);
        canvas.setOnMouseMoved(e -> { cursorX = e.getX(); redraw(); });
        canvas.setOnMouseExited(e -> { cursorX = null; redraw(); });
        Theme.darkProperty().addListener(o -> redraw());
    }

    public void show(Mode mode, List<Channel> channels, long t0, long t1, double voltsPerDiv, String message) {
        this.mode = mode;
        this.channels = channels;
        this.t0 = t0;
        this.t1 = Math.max(t0 + 1, t1);
        this.voltsPerDiv = voltsPerDiv;
        this.message = message == null ? "" : message;
        redraw();
    }

    public long windowStart() { return t0; }
    public long windowEnd() { return t1; }

    private double left() { return mode == Mode.LOGIC ? GUTTER : 46; }

    private double x(long t) { return left() + (canvas.getWidth() - left() - 8) * (t - t0) / (double) (t1 - t0); }

    private long timeAt(double x) { return t0 + (long) ((x - left()) / (canvas.getWidth() - left() - 8) * (t1 - t0)); }

    private void redraw() {
        double w = canvas.getWidth(), h = canvas.getHeight();
        if (w < 10 || h < 10) return;
        GraphicsContext g = canvas.getGraphicsContext2D();
        Color fg = Color.web(Theme.fg()), grid = Color.web(Theme.grid()), muted = Color.web(Theme.muted());
        g.setFill(Color.web(Theme.bg()));
        g.fillRect(0, 0, w, h);
        g.setFont(Font.font(11));
        double plotW = w - left() - 8;
        double plotH = h - AXIS - 4;
        // time grid: 10 divisions
        g.setStroke(grid);
        g.setLineWidth(1);
        for (int i = 0; i <= 10; i++) {
            double xx = Math.round(left() + plotW * i / 10) + 0.5;
            g.strokeLine(xx, 2, xx, plotH);
        }
        g.setFill(muted);
        g.setTextBaseline(VPos.TOP);
        g.setTextAlign(TextAlignment.LEFT);
        g.fillText(SimTime.format(t0), left(), plotH + 3);
        g.setTextAlign(TextAlignment.CENTER);
        g.fillText(SimTime.format((t1 - t0) / 10) + "/div", left() + plotW / 2, plotH + 3);
        g.setTextAlign(TextAlignment.RIGHT);
        g.fillText(SimTime.format(t1), left() + plotW, plotH + 3);
        g.setTextAlign(TextAlignment.LEFT);
        List<String> readout = new ArrayList<>();
        long tc = cursorX == null ? -1 : timeAt(cursorX);
        if (mode == Mode.LOGIC) drawLogic(g, plotW, plotH, fg, grid, muted, tc, readout);
        else drawScope(g, plotW, plotH, fg, grid, muted, tc, readout);
        if (cursorX != null && cursorX > left() && cursorX < left() + plotW) {
            g.setStroke(muted);
            g.setLineDashes(3, 3);
            g.strokeLine(cursorX, 2, cursorX, plotH);
            g.setLineDashes();
            readout.add(0, "t = " + SimTime.format(tc));
            String text = String.join("   ", readout);
            g.setFont(Font.font(11));
            double tw = text.length() * 6.2 + 10;
            double bx = Math.min(cursorX + 8, w - tw - 4);
            g.setFill(Color.web(Theme.bg()).deriveColor(0, 1, 1, 0.9));
            g.fillRect(bx, 4, tw, 18);
            g.setFill(fg);
            g.setTextBaseline(VPos.TOP);
            g.fillText(text, bx + 5, 7);
        }
        if (!message.isBlank()) {
            g.setFill(muted);
            g.setTextAlign(TextAlignment.CENTER);
            g.setTextBaseline(VPos.CENTER);
            g.setFont(Font.font(13));
            g.fillText(message, left() + plotW / 2, plotH / 2);
            g.setTextAlign(TextAlignment.LEFT);
        }
    }

    private void drawLogic(GraphicsContext g, double plotW, double plotH, Color fg, Color grid, Color muted, long tc, List<String> readout) {
        double y = 4;
        int annRows = 0;
        for (Channel c : channels) if (c.annotations() != null && !c.annotations().isEmpty()) annRows++;
        // rows shrink to fit the dock (down to 14 px) so every channel stays visible
        double rowH = channels.isEmpty() ? ROW : Math.max(14, Math.min(ROW, (plotH - 4 - annRows * ANN) / channels.size() - 2));
        for (Channel c : channels) {
            boolean hasAnn = c.annotations() != null && !c.annotations().isEmpty();
            double rowTop = y + (hasAnn ? ANN : 0);
            if (rowTop + rowH > plotH + 1) break;
            double vmax = 0.8;
            long[] t = c.trace().windowTimes(t0, t1);
            double[] v = c.trace().windowValues(t0, t1);
            for (double val : v) vmax = Math.max(vmax, val);
            double th = vmax / 2;
            g.setFill(c.color());
            g.setTextBaseline(VPos.CENTER);
            g.fillText(shorten(c.label(), 15), 6, rowTop + rowH / 2);
            double inset = Math.min(6, rowH / 5), hi = rowTop + inset, lo = rowTop + rowH - inset;
            g.setStroke(c.color());
            g.setLineWidth(1.5);
            drawColumns(g, t, v, plotW, val -> val > th ? hi : lo);
            g.setStroke(grid);
            g.setLineWidth(1);
            g.strokeLine(left(), rowTop + rowH + 0.5, left() + plotW, rowTop + rowH + 0.5);
            if (hasAnn) {
                g.setFont(Font.font(10));
                for (Decoders.Annotation a : c.annotations()) {
                    double xa = Math.max(left(), x(a.start())), xb = Math.min(left() + plotW, x(a.end()));
                    if (xb < left() || xa > left() + plotW) continue;
                    if (xb - xa < 2) xb = xa + 2;
                    g.setFill((a.error() ? Color.web("#CF222E") : c.color()).deriveColor(0, 1, 1, 0.18));
                    g.fillRect(xa, y + 1, xb - xa, ANN - 2);
                    g.setFill(a.error() ? Color.web("#CF222E") : fg);
                    if (xb - xa > 18) {
                        g.save();
                        g.beginPath();
                        g.rect(xa, y, xb - xa, ANN);
                        g.clip();
                        g.setTextBaseline(VPos.CENTER);
                        g.fillText(a.label(), xa + 2, y + ANN / 2);
                        g.restore();
                    }
                }
                g.setFont(Font.font(11));
            }
            if (tc >= 0) {
                double val = c.trace().valueAt(tc);
                if (!Double.isNaN(val)) readout.add(shorten(c.label(), 12) + " " + (val > th ? "1" : "0") + String.format(Locale.ROOT, " (%.2f V)", val));
            }
            y = rowTop + rowH + 2;
        }
    }

    private void drawScope(GraphicsContext g, double plotW, double plotH, Color fg, Color grid, Color muted, long tc, List<String> readout) {
        double divH = (plotH - 2) / 8;
        g.setStroke(grid);
        for (int i = 0; i <= 8; i++) {
            double yy = Math.round(2 + divH * i) + 0.5;
            g.strokeLine(left(), yy, left() + plotW, yy);
        }
        double zeroY = 2 + divH * 7;            // 0 V one division above the bottom
        g.setFill(muted);
        g.setTextBaseline(VPos.CENTER);
        g.setTextAlign(TextAlignment.RIGHT);
        int every = divH < 14 ? 2 : 1;
        for (int i = 0; i <= 8; i += every) {
            double volts = (7 - i) * voltsPerDiv;
            g.fillText(fmtV(volts), left() - 4, 2 + divH * i);
        }
        g.setTextAlign(TextAlignment.LEFT);
        DoubleUnaryOperator yOf = v -> Math.max(1, Math.min(plotH, zeroY - v / voltsPerDiv * divH));
        for (Channel c : channels) {
            long[] t = c.trace().windowTimes(t0, t1);
            double[] v = c.trace().windowValues(t0, t1);
            g.setStroke(c.color());
            g.setLineWidth(1.6);
            drawColumns(g, t, v, plotW, yOf);
            if (tc >= 0) {
                double val = c.trace().valueAt(tc);
                if (!Double.isNaN(val)) readout.add(shorten(c.label(), 12) + String.format(Locale.ROOT, " %.3f V", val));
            }
        }
    }

    private static String fmtV(double v) {
        return Math.abs(v) >= 1 || v == 0 ? String.format(Locale.ROOT, "%.0f V", v) : String.format(Locale.ROOT, "%.0f mV", v * 1000);
    }

    /** Sample-and-hold drawing, one column per pixel: a vertical stroke covering the column's min..max, then the held level. */
    private void drawColumns(GraphicsContext g, long[] t, double[] v, double plotW, DoubleUnaryOperator yOf) {
        if (t.length == 0) return;
        int cols = Math.max(1, (int) plotW);
        double span = t1 - t0;
        int i = 0;
        double cur = v[0];
        double prevEndY = Double.NaN;
        for (int c = 0; c < cols; c++) {
            long colStart = t0 + (long) (span * c / cols), colEnd = t0 + (long) (span * (c + 1) / cols);
            if (t[0] >= colEnd) continue;                       // no data yet in this column
            double lo = cur, hi = cur;
            while (i + 1 < t.length && t[i + 1] < colEnd) {
                i++;
                cur = v[i];
                lo = Math.min(lo, cur);
                hi = Math.max(hi, cur);
            }
            double xx = left() + c + 0.5;
            double yLo = yOf.applyAsDouble(lo), yHi = yOf.applyAsDouble(hi), yEnd = yOf.applyAsDouble(cur);
            if (!Double.isNaN(prevEndY)) {
                double a = Math.min(prevEndY, Math.min(yLo, yHi)), b = Math.max(prevEndY, Math.max(yLo, yHi));
                if (b - a > 0.5) g.strokeLine(xx, a, xx, b);
            } else if (Math.abs(yHi - yLo) > 0.5) g.strokeLine(xx, yLo, xx, yHi);
            g.strokeLine(xx, yEnd, xx + 1, yEnd);
            prevEndY = yEnd;
            if (colStart > t1) break;
        }
    }

    private static String shorten(String s, int n) { return s.length() <= n ? s : s.substring(0, n - 1) + "…"; }
}
