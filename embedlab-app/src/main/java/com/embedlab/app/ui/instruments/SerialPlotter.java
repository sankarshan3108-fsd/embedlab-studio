package com.embedlab.app.ui.instruments;

import com.embedlab.app.ui.Theme;
import com.embedlab.instruments.graph.GraphData;
import javafx.geometry.VPos;
import javafx.scene.canvas.Canvas;
import javafx.scene.canvas.GraphicsContext;
import javafx.scene.layout.Pane;
import javafx.scene.paint.Color;
import javafx.scene.text.Font;
import javafx.scene.text.TextAlignment;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Serial Plotter: every complete line of serial text is split into numbers ("23.5,48" or "temp:23.5 hum:48")
 * and each number becomes a point of its series, plotted against simulated time with an auto-scaled y axis.
 */
public final class SerialPlotter extends Pane {

    public static final int MAX_POINTS = 2000;

    private final Canvas canvas = new Canvas();
    private final Map<String, List<double[]>> series = new LinkedHashMap<>();

    public SerialPlotter() {
        getChildren().add(canvas);
        canvas.widthProperty().bind(widthProperty());
        canvas.heightProperty().bind(heightProperty());
        canvas.widthProperty().addListener(o -> redraw());
        canvas.heightProperty().addListener(o -> redraw());
        setMinSize(100, 60);
    }

    /** Parse one line; returns the number of values found. Public for tests. */
    public static Map<String, Double> parse(String line) {
        Map<String, Double> out = new LinkedHashMap<>();
        String[] tokens = line.trim().split("[,;\\t ]+");
        int n = 0;
        for (String tok : tokens) {
            if (tok.isEmpty()) continue;
            String name;
            String num;
            int colon = tok.indexOf(':');
            if (colon < 0) colon = tok.indexOf('=');
            if (colon > 0) { name = tok.substring(0, colon); num = tok.substring(colon + 1); }
            else { name = "value " + (n + 1); num = tok; }
            try {
                out.put(name, Double.parseDouble(num));
                n++;
            } catch (NumberFormatException ignored) {
                // text like "Distance" between numbers is simply skipped
            }
        }
        return out;
    }

    public void addLine(double timeS, String line) {
        Map<String, Double> vals = parse(line);
        for (var e : vals.entrySet()) {
            List<double[]> pts = series.computeIfAbsent(e.getKey(), k -> new ArrayList<>());
            pts.add(new double[]{timeS, e.getValue()});
            if (pts.size() > MAX_POINTS) pts.subList(0, pts.size() - MAX_POINTS).clear();
        }
    }

    public void clear() { series.clear(); redraw(); }

    public boolean isEmpty() { return series.isEmpty(); }

    public GraphData toGraph(String source) {
        GraphData g = new GraphData("Serial Plotter: " + source, "Time", "s", "Value", "");
        g.notes = "Numbers printed on " + source + ", one point per line. SIMULATED — not real hardware.";
        for (var e : series.entrySet()) {
            GraphData.Series s = g.addSeries(e.getKey());
            for (double[] p : e.getValue()) s.add(p[0], p[1]);
        }
        return g;
    }

    public void redraw() {
        double w = canvas.getWidth(), h = canvas.getHeight();
        if (w < 10 || h < 10) return;
        GraphicsContext g = canvas.getGraphicsContext2D();
        g.setFill(Color.web(Theme.bg()));
        g.fillRect(0, 0, w, h);
        g.setFont(Font.font(11));
        Color muted = Color.web(Theme.muted());
        if (series.isEmpty()) {
            g.setFill(muted);
            g.setTextAlign(TextAlignment.CENTER);
            g.setTextBaseline(VPos.CENTER);
            g.fillText("Print numbers on one line, e.g.  Serial.print(t); Serial.print(\",\"); Serial.println(h);", w / 2, h / 2);
            g.setTextAlign(TextAlignment.LEFT);
            return;
        }
        double xmin = Double.MAX_VALUE, xmax = -Double.MAX_VALUE, ymin = Double.MAX_VALUE, ymax = -Double.MAX_VALUE;
        for (List<double[]> pts : series.values()) for (double[] p : pts) {
            xmin = Math.min(xmin, p[0]); xmax = Math.max(xmax, p[0]);
            ymin = Math.min(ymin, p[1]); ymax = Math.max(ymax, p[1]);
        }
        if (ymax - ymin < 1e-9) { ymax += 1; ymin -= 1; }
        double pad = (ymax - ymin) * 0.08;
        ymin -= pad; ymax += pad;
        if (xmax - xmin < 1e-9) xmax = xmin + 1;
        double left = 56, right = 8, top = 22, bottom = 18;
        double pw = w - left - right, ph = h - top - bottom;
        g.setStroke(Color.web(Theme.grid()));
        g.setFill(muted);
        g.setTextBaseline(VPos.CENTER);
        g.setTextAlign(TextAlignment.RIGHT);
        for (int i = 0; i <= 4; i++) {
            double yv = ymin + (ymax - ymin) * i / 4, yy = top + ph - ph * i / 4;
            g.strokeLine(left, yy, left + pw, yy);
            g.fillText(String.format(Locale.ROOT, Math.abs(yv) >= 100 ? "%.0f" : "%.2f", yv), left - 4, yy);
        }
        g.setTextAlign(TextAlignment.LEFT);
        g.setTextBaseline(VPos.TOP);
        g.fillText(String.format(Locale.ROOT, "%.3f s", xmin), left, top + ph + 3);
        g.setTextAlign(TextAlignment.RIGHT);
        g.fillText(String.format(Locale.ROOT, "%.3f s", xmax), left + pw, top + ph + 3);
        g.setTextAlign(TextAlignment.LEFT);
        int i = 0;
        double lx = left;
        for (var e : series.entrySet()) {
            Color c = WaveformView.COLORS[i % WaveformView.COLORS.length];
            g.setStroke(c);
            g.setLineWidth(1.6);
            List<double[]> pts = e.getValue();
            for (int k = 1; k < pts.size(); k++) {
                double x0 = left + pw * (pts.get(k - 1)[0] - xmin) / (xmax - xmin), x1 = left + pw * (pts.get(k)[0] - xmin) / (xmax - xmin);
                double y0 = top + ph - ph * (pts.get(k - 1)[1] - ymin) / (ymax - ymin), y1 = top + ph - ph * (pts.get(k)[1] - ymin) / (ymax - ymin);
                g.strokeLine(x0, y0, x1, y1);
            }
            g.setFill(c);
            g.fillRect(lx, 7, 10, 6);
            String label = e.getKey() + " = " + String.format(Locale.ROOT, "%.3f", pts.get(pts.size() - 1)[1]);
            g.setTextBaseline(VPos.CENTER);
            g.fillText(label, lx + 14, 10);
            lx += 24 + label.length() * 6.5;
            i++;
        }
        g.setLineWidth(1);
    }
}
