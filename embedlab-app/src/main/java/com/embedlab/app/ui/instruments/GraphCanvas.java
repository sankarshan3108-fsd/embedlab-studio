package com.embedlab.app.ui.instruments;

import com.embedlab.app.ui.Theme;
import com.embedlab.instruments.graph.GraphData;
import javafx.embed.swing.SwingFXUtils;
import javafx.geometry.VPos;
import javafx.scene.SnapshotParameters;
import javafx.scene.canvas.Canvas;
import javafx.scene.canvas.GraphicsContext;
import javafx.scene.layout.Pane;
import javafx.scene.paint.Color;
import javafx.scene.text.Font;
import javafx.scene.text.FontWeight;
import javafx.scene.text.TextAlignment;

import javax.imageio.ImageIO;
import java.io.ByteArrayOutputStream;
import java.util.Locale;

/** Draws a {@link GraphData} (line, step, scatter or bar) with title, axis titles with units, legend and notes. */
public final class GraphCanvas extends Pane {

    private final Canvas canvas = new Canvas();
    private GraphData graph;

    public GraphCanvas() {
        getChildren().add(canvas);
        canvas.widthProperty().bind(widthProperty());
        canvas.heightProperty().bind(heightProperty());
        canvas.widthProperty().addListener(o -> redraw());
        canvas.heightProperty().addListener(o -> redraw());
        Theme.darkProperty().addListener(o -> redraw());
        setMinSize(200, 150);
    }

    public void setGraph(GraphData g) { graph = g; redraw(); }

    public void redraw() { paint(canvas, graph, Theme.isDark()); }

    /** PNG of the graph at a fixed size on a white background (for files and reports). */
    public static byte[] png(GraphData g, int w, int h) {
        Canvas c = new Canvas(w, h);
        paint(c, g, false);
        try {
            var img = c.snapshot(new SnapshotParameters(), null);
            ByteArrayOutputStream bos = new ByteArrayOutputStream();
            ImageIO.write(SwingFXUtils.fromFXImage(img, null), "png", bos);
            return bos.toByteArray();
        } catch (Exception e) {
            return null;
        }
    }

    private static String tick(double v) {
        double a = Math.abs(v);
        if (a != 0 && (a < 1e-3 || a >= 1e5)) return String.format(Locale.ROOT, "%.2e", v);
        if (a >= 100) return String.format(Locale.ROOT, "%.0f", v);
        return String.format(Locale.ROOT, a >= 1 ? "%.2f" : "%.3f", v).replaceAll("\\.?0+$", "");
    }

    /** 1, 2 or 5 × 10^n closest above the raw step. */
    static double niceStep(double raw) {
        if (!(raw > 0) || Double.isInfinite(raw)) return 1;
        double p = Math.pow(10, Math.floor(Math.log10(raw))), f = raw / p;
        return (f <= 1 ? 1 : f <= 2 ? 2 : f <= 5 ? 5 : 10) * p;
    }

    static void paint(Canvas canvas, GraphData g, boolean dark) {
        double w = canvas.getWidth(), h = canvas.getHeight();
        if (w < 10 || h < 10) return;
        GraphicsContext gc = canvas.getGraphicsContext2D();
        Color bg = dark ? Color.web("#0D1117") : Color.WHITE, fg = dark ? Color.web("#E6EDF3") : Color.web("#1F2328");
        Color grid = dark ? Color.web("#30363D") : Color.web("#E5E7EB"), muted = dark ? Color.web("#8B949E") : Color.web("#57606A");
        gc.setFill(bg);
        gc.fillRect(0, 0, w, h);
        if (g == null) {
            gc.setFill(muted);
            gc.setTextAlign(TextAlignment.CENTER);
            gc.setTextBaseline(VPos.CENTER);
            gc.setFont(Font.font(13));
            gc.fillText("No graph selected. Capture one from the Logic Analyzer, Oscilloscope, Plots or Serial Plotter,\n"
                    + "or generate one with the sweep generator on the Instruments tab.", w / 2, h / 2);
            return;
        }
        boolean bars = g.kind == GraphData.Kind.BAR;
        double xmin = Double.MAX_VALUE, xmax = -Double.MAX_VALUE, ymin = Double.MAX_VALUE, ymax = -Double.MAX_VALUE;
        for (GraphData.Series s : g.series) for (int i = 0; i < s.size(); i++) {
            double x = s.x.get(i), y = s.y.get(i);
            if (Double.isNaN(x) || Double.isNaN(y)) continue;
            xmin = Math.min(xmin, x); xmax = Math.max(xmax, x);
            ymin = Math.min(ymin, y); ymax = Math.max(ymax, y);
        }
        if (xmin == Double.MAX_VALUE) { xmin = 0; xmax = 1; ymin = 0; ymax = 1; }
        if (bars) { ymin = Math.min(0, ymin); xmin = -0.5; xmax = Math.max(g.categories.size(), (int) xmax + 1) - 0.5; }
        if (ymax == ymin) { ymax += 1; if (!bars) ymin -= 1; }
        if (xmax == xmin) { xmax += 1; xmin -= 1; }
        double pad = (ymax - ymin) * 0.08;
        ymax += pad;
        if (!bars || ymin < 0) ymin -= pad;
        double left = 72, right = 20, top = 54, bottom = g.notes == null || g.notes.isBlank() ? 48 : 66;
        double pw = w - left - right, ph = h - top - bottom;
        final double fx0 = xmin, fx1 = xmax, fy0 = ymin, fy1 = ymax;
        java.util.function.DoubleUnaryOperator X = x -> left + pw * (x - fx0) / (fx1 - fx0);
        java.util.function.DoubleUnaryOperator Y = y -> top + ph - ph * (y - fy0) / (fy1 - fy0);
        gc.setFill(fg);
        gc.setFont(Font.font(null, FontWeight.BOLD, 15));
        gc.setTextAlign(TextAlignment.CENTER);
        gc.setTextBaseline(VPos.TOP);
        gc.fillText(g.title, w / 2, 8);
        gc.setFont(Font.font(11));
        gc.setStroke(grid);
        gc.setLineWidth(1);
        gc.setTextBaseline(VPos.CENTER);
        double ys = niceStep((fy1 - fy0) / 5);
        for (double yv = Math.ceil(fy0 / ys) * ys; yv <= fy1 + ys * 1e-6; yv += ys) {
            double yy = Y.applyAsDouble(yv);
            if (Math.abs(yv) < ys * 1e-6) yv = 0;
            gc.strokeLine(left, yy, left + pw, yy);
            gc.setFill(muted);
            gc.setTextAlign(TextAlignment.RIGHT);
            gc.fillText(tick(yv), left - 6, yy);
        }
        gc.setTextAlign(TextAlignment.CENTER);
        gc.setTextBaseline(VPos.TOP);
        if (bars) {
            for (int i = 0; i < g.categories.size(); i++) gc.fillText(g.categories.get(i), X.applyAsDouble(i), top + ph + 4);
        } else {
            double xs = niceStep((fx1 - fx0) / 6);
            for (double xv = Math.ceil(fx0 / xs) * xs; xv <= fx1 + xs * 1e-6; xv += xs) {
                double xx = X.applyAsDouble(xv);
                if (Math.abs(xv) < xs * 1e-6) xv = 0;
                gc.strokeLine(xx, top, xx, top + ph);
                gc.fillText(tick(xv), xx, top + ph + 4);
            }
        }
        gc.setStroke(muted);
        gc.strokeLine(left, top, left, top + ph);
        gc.strokeLine(left, top + ph, left + pw, top + ph);
        gc.setFill(fg);
        gc.fillText(g.xAxisTitle(), left + pw / 2, top + ph + 20);
        gc.save();
        gc.translate(16, top + ph / 2);
        gc.rotate(-90);
        gc.setTextBaseline(VPos.CENTER);
        gc.fillText(g.yAxisTitle(), 0, 0);
        gc.restore();
        if (g.notes != null && !g.notes.isBlank()) {
            gc.setFill(muted);
            gc.setFont(Font.font(10));
            gc.setTextAlign(TextAlignment.LEFT);
            gc.fillText(g.notes, left, h - 18);
            gc.setFont(Font.font(11));
        }
        gc.save();
        gc.beginPath();
        gc.rect(left, top - 2, pw, ph + 4);
        gc.clip();
        int si = 0, ns = Math.max(1, g.series.size());
        for (GraphData.Series s : g.series) {
            Color c = WaveformView.COLORS[si % WaveformView.COLORS.length];
            gc.setStroke(c);
            gc.setFill(c);
            gc.setLineWidth(1.8);
            if (bars) {
                double bw = 0.8 / ns;
                for (int i = 0; i < s.size(); i++) {
                    double cx = s.x.get(i) - 0.4 + bw * si;
                    double x0 = X.applyAsDouble(cx), x1 = X.applyAsDouble(cx + bw);
                    double y0 = Y.applyAsDouble(0), y1 = Y.applyAsDouble(s.y.get(i));
                    gc.fillRect(x0, Math.min(y0, y1), Math.max(1, x1 - x0 - 1), Math.abs(y1 - y0));
                }
            } else {
                double px = Double.NaN, py = Double.NaN;
                for (int i = 0; i < s.size(); i++) {
                    double xv = s.x.get(i), yv = s.y.get(i);
                    if (Double.isNaN(xv) || Double.isNaN(yv)) { px = Double.NaN; continue; }
                    double xx = X.applyAsDouble(xv), yy = Y.applyAsDouble(yv);
                    switch (g.kind) {
                        case SCATTER -> gc.fillOval(xx - 2.5, yy - 2.5, 5, 5);
                        case STEP -> { if (!Double.isNaN(px)) { gc.strokeLine(px, py, xx, py); gc.strokeLine(xx, py, xx, yy); } }
                        default -> {
                            if (!Double.isNaN(px)) gc.strokeLine(px, py, xx, yy);
                            if (s.size() <= 60) gc.fillOval(xx - 2.5, yy - 2.5, 5, 5);
                        }
                    }
                    px = xx;
                    py = yy;
                }
            }
            si++;
        }
        gc.restore();
        // legend
        gc.setFont(Font.font(11));
        gc.setTextAlign(TextAlignment.LEFT);
        gc.setTextBaseline(VPos.CENTER);
        double lx = left + 6;
        si = 0;
        for (GraphData.Series s : g.series) {
            Color c = WaveformView.COLORS[si++ % WaveformView.COLORS.length];
            gc.setFill(c);
            gc.fillRect(lx, top - 16, 12, 6);
            gc.setFill(fg);
            gc.fillText(s.name, lx + 16, top - 13);
            lx += 30 + s.name.length() * 6.5;
        }
        gc.setLineWidth(1);
    }
}
