package com.embedlab.app.ui.instruments;

import com.embedlab.app.ui.Dialogs;
import com.embedlab.app.ui.Theme;
import com.embedlab.app.ui.practical.PracticalContext;
import com.embedlab.core.SimTime;
import com.embedlab.instruments.graph.GraphData;
import com.embedlab.instruments.signal.Trace;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.geometry.VPos;
import javafx.scene.canvas.Canvas;
import javafx.scene.canvas.GraphicsContext;
import javafx.scene.control.Button;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.Pane;
import javafx.scene.paint.Color;
import javafx.scene.text.Font;
import javafx.scene.text.TextAlignment;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.TreeSet;

/**
 * Bottom-dock Plots: one or two pin voltages against time, or Y against another pin's voltage (X–Y mode, e.g. a
 * transfer characteristic while a potentiometer is turned). Plots can be added to the Graphs tab.
 */
public final class PlotsPane extends BorderPane {

    private static final String TIME = "Time";

    private final PracticalContext ctx;
    private final InstrumentHub hub;
    private final ComboBox<String> xSel = new ComboBox<>();
    private final ComboBox<String> y1, y2;
    private final ComboBox<Long> window;
    private final Canvas canvas = new Canvas();
    private final Pane holder = new Pane(canvas);

    public PlotsPane(PracticalContext ctx, InstrumentHub hub) {
        this.ctx = ctx;
        this.hub = hub;
        var extra = ctx.practical().instruments.extra;
        y1 = InstrumentUi.pinCombo(hub, extra.get(InstrumentHub.PLOT_Y1));
        y2 = InstrumentUi.pinCombo(hub, extra.get(InstrumentHub.PLOT_Y2));
        String xk = extra.get(InstrumentHub.PLOT_X);
        xSel.setValue(xk == null || xk.isBlank() ? TIME : xk);
        xSel.setPrefWidth(130);
        xSel.setVisibleRowCount(16);
        xSel.setOnShowing(e -> { String k = xSel.getValue(); xSel.getItems().setAll(TIME); xSel.getItems().addAll(hub.pinKeys()); xSel.setValue(k); });
        window = InstrumentUi.timeDivCombo(Long.parseLong(extra.getOrDefault("plot.window", String.valueOf(100 * SimTime.MS))));
        window.setConverter(new javafx.util.StringConverter<>() {
            @Override public String toString(Long v) { return v == null ? "" : "last " + SimTime.format(v * 10); }
            @Override public Long fromString(String s) { return null; }
        });
        Runnable changed = () -> {
            extra.put(InstrumentHub.PLOT_X, TIME.equals(xSel.getValue()) ? "" : xSel.getValue());
            extra.put(InstrumentHub.PLOT_Y1, InstrumentUi.key(y1));
            extra.put(InstrumentHub.PLOT_Y2, InstrumentUi.key(y2));
            extra.put("plot.window", String.valueOf(window.getValue()));
            ctx.changed();
            hub.updateChannels();
            redraw();
        };
        xSel.setOnAction(e -> changed.run());
        y1.setOnAction(e -> changed.run());
        y2.setOnAction(e -> changed.run());
        window.setOnAction(e -> changed.run());
        Button toGraph = new Button("Add to Graphs");
        toGraph.setOnAction(e -> addToGraphs());
        FlowPane bar = new FlowPane(8, 4, new Label("X"), xSel, new Label("Y1"), y1, new Label("Y2"), y2, window, toGraph);
        bar.setAlignment(Pos.CENTER_LEFT);
        bar.setPadding(new Insets(4));
        canvas.widthProperty().bind(holder.widthProperty());
        canvas.heightProperty().bind(holder.heightProperty());
        canvas.widthProperty().addListener(o -> redraw());
        canvas.heightProperty().addListener(o -> redraw());
        holder.setMinSize(100, 60);
        setTop(bar);
        setCenter(holder);
        ctx.sim().onFrame(this::redraw);
        hub.onReset(this::redraw);
        visibleProperty().addListener(o -> redraw());
    }

    private Trace trace(String key) { return key == null || key.isBlank() || TIME.equals(key) ? null : hub.recorder().get(key); }

    /** Points (x, y) of each Y channel in the window. In X–Y mode both signals are sampled at every change of either. */
    private List<double[][]> points(long from, long to) {
        List<double[][]> out = new ArrayList<>();
        Trace xt = trace(xSel.getValue());
        for (ComboBox<String> yc : List.of(y1, y2)) {
            Trace yt = trace(InstrumentUi.key(yc));
            if (yt == null) { out.add(null); continue; }
            if (xt == null) {
                long[] t = yt.windowTimes(from, to);
                double[] v = yt.windowValues(from, to);
                double[][] p = new double[2][t.length];
                for (int i = 0; i < t.length; i++) { p[0][i] = Math.max(t[i], from) / 1e9; p[1][i] = v[i]; }
                out.add(p);
            } else {
                TreeSet<Long> times = new TreeSet<>();
                for (long t : xt.windowTimes(from, to)) times.add(Math.max(t, from));
                for (long t : yt.windowTimes(from, to)) times.add(Math.max(t, from));
                double[][] p = new double[2][times.size()];
                int i = 0;
                for (long t : times) { p[0][i] = xt.valueAt(t); p[1][i] = yt.valueAt(t); i++; }
                out.add(p);
            }
        }
        return out;
    }

    private void redraw() {
        double w = canvas.getWidth(), h = canvas.getHeight();
        if (w < 10 || h < 10 || getScene() == null || !isVisible()) return;
        GraphicsContext g = canvas.getGraphicsContext2D();
        g.setFill(Color.web(Theme.bg()));
        g.fillRect(0, 0, w, h);
        g.setFont(Font.font(11));
        Color muted = Color.web(Theme.muted());
        long now = hub.now(), span = window.getValue() * 10;
        long from = Math.max(0, now - span);
        List<double[][]> pts = points(from, now);
        boolean xy = trace(xSel.getValue()) != null;
        double xmin = Double.MAX_VALUE, xmax = -Double.MAX_VALUE, ymin = Double.MAX_VALUE, ymax = -Double.MAX_VALUE;
        for (double[][] p : pts) if (p != null) for (int i = 0; i < p[0].length; i++) {
            if (Double.isNaN(p[0][i]) || Double.isNaN(p[1][i])) continue;
            xmin = Math.min(xmin, p[0][i]); xmax = Math.max(xmax, p[0][i]);
            ymin = Math.min(ymin, p[1][i]); ymax = Math.max(ymax, p[1][i]);
        }
        if (xmin == Double.MAX_VALUE) {
            g.setFill(muted);
            g.setTextAlign(TextAlignment.CENTER);
            g.setTextBaseline(VPos.CENTER);
            g.fillText(pts.stream().allMatch(p -> p == null) ? "Pick a pin for Y1 (and X for an X–Y plot), then press Run (F5)."
                    : "Press Run (F5) to plot. SIMULATED — not real hardware.", w / 2, h / 2);
            g.setTextAlign(TextAlignment.LEFT);
            return;
        }
        if (!xy) { xmin = from / 1e9; xmax = Math.max(xmin + 1e-9, now / 1e9); }
        if (ymax - ymin < 1e-6) { ymax += 0.5; ymin -= 0.5; }
        if (xmax - xmin < 1e-9) { xmax += 0.5; xmin -= 0.5; }
        double left = 56, top = 10, right = 10, bottom = 30;
        double pw = w - left - right, ph = h - top - bottom;
        final double fx0 = xmin, fx1 = xmax, fy0 = ymin, fy1 = ymax;
        g.setStroke(Color.web(Theme.grid()));
        g.setFill(muted);
        for (int i = 0; i <= 4; i++) {
            double yy = top + ph * i / 4, xx = left + pw * i / 4;
            g.strokeLine(left, yy, left + pw, yy);
            g.strokeLine(xx, top, xx, top + ph);
            g.setTextAlign(TextAlignment.RIGHT);
            g.setTextBaseline(VPos.CENTER);
            g.fillText(String.format(Locale.ROOT, "%.2f V", fy1 - (fy1 - fy0) * i / 4), left - 4, yy);
            g.setTextAlign(TextAlignment.CENTER);
            g.setTextBaseline(VPos.TOP);
            double xv = fx0 + (fx1 - fx0) * i / 4;
            g.fillText(xy ? String.format(Locale.ROOT, "%.2f V", xv) : SimTime.format((long) (xv * 1e9)), xx, top + ph + 3);
        }
        g.setTextAlign(TextAlignment.CENTER);
        g.fillText(xy ? "X = " + xSel.getValue() + " (V)" : "Time", left + pw / 2, top + ph + 16);
        g.setTextAlign(TextAlignment.LEFT);
        for (int k = 0; k < pts.size(); k++) {
            double[][] p = pts.get(k);
            if (p == null) continue;
            Color c = WaveformView.COLORS[k];
            g.setStroke(c);
            g.setFill(c);
            g.setLineWidth(1.5);
            double px = Double.NaN, py = Double.NaN;
            for (int i = 0; i < p[0].length; i++) {
                if (Double.isNaN(p[0][i]) || Double.isNaN(p[1][i])) continue;
                double x = left + pw * (p[0][i] - fx0) / (fx1 - fx0), y = top + ph - ph * (p[1][i] - fy0) / (fy1 - fy0);
                if (xy) g.fillOval(x - 1.5, y - 1.5, 3, 3);
                else if (!Double.isNaN(px)) { g.strokeLine(px, py, x, py); g.strokeLine(x, py, x, y); }
                px = x;
                py = y;
            }
            if (!xy && !Double.isNaN(px)) g.strokeLine(px, py, left + pw, py);
        }
        g.setLineWidth(1);
    }

    private void addToGraphs() {
        long now = hub.now(), span = window.getValue() * 10, from = Math.max(0, now - span);
        List<double[][]> pts = points(from, now);
        boolean xy = trace(xSel.getValue()) != null;
        if (pts.stream().allMatch(p -> p == null || p[0].length == 0)) {
            Dialogs.info("Nothing to add", "Pick pins and run the simulation first.");
            return;
        }
        GraphData g = xy ? new GraphData(InstrumentUi.key(y1) + " vs " + xSel.getValue(), xSel.getValue(), "V", "Voltage", "V")
                : new GraphData("Plot", "Time", "s", "Voltage", "V");
        g.kind = xy ? GraphData.Kind.SCATTER : GraphData.Kind.STEP;
        g.notes = "Plots, last " + SimTime.format(span) + ". SIMULATED — not real hardware.";
        List<ComboBox<String>> ys = List.of(y1, y2);
        for (int k = 0; k < pts.size(); k++) {
            double[][] p = pts.get(k);
            if (p == null) continue;
            GraphData.Series s = g.addSeries(InstrumentUi.key(ys.get(k)));
            for (int i = 0; i < p[0].length && s.size() < 20_000; i++) if (!Double.isNaN(p[0][i]) && !Double.isNaN(p[1][i])) s.add(p[0][i], p[1][i]);
        }
        ctx.addGraph(g);
    }
}
