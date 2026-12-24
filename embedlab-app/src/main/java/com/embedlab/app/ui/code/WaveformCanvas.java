package com.embedlab.app.ui.code;

import com.embedlab.app.ui.Theme;
import com.embedlab.hdl.Waveform;
import javafx.scene.canvas.Canvas;
import javafx.scene.canvas.GraphicsContext;
import javafx.scene.input.MouseButton;
import javafx.scene.input.ScrollEvent;
import javafx.scene.layout.Pane;
import javafx.scene.paint.Color;
import javafx.scene.text.Font;

import java.math.BigInteger;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

/**
 * GTKWave-style waveform viewer: one row per signal (single bits as HIGH/LOW lines, buses as value boxes in binary,
 * hex or decimal), a time axis, zoom (Ctrl+wheel or buttons), panning (wheel) and two cursors (click = A,
 * Shift+click = B) with the time difference.
 */
final class WaveformCanvas extends Pane {

    enum Radix { BIN, HEX, DEC }

    private static final double NAME_W = 150, ROW_H = 28, AXIS_H = 24;
    private final Canvas canvas = new Canvas();
    private Waveform wave;
    private List<String> order = new ArrayList<>();
    private double nsPerPx = 1;
    private double startNs;
    private long cursorA = -1, cursorB = -1;
    private Radix radix = Radix.BIN;
    private Consumer<String> status = s -> { };

    WaveformCanvas() {
        getChildren().add(canvas);
        canvas.widthProperty().bind(widthProperty());
        canvas.heightProperty().bind(heightProperty());
        canvas.widthProperty().addListener((o, a, b) -> draw());
        canvas.heightProperty().addListener((o, a, b) -> draw());
        setMinHeight(120);
        canvas.setOnMouseClicked(e -> {
            if (wave == null || e.getX() < NAME_W || e.getButton() != MouseButton.PRIMARY) return;
            long t = Math.max(0, Math.round(startNs + (e.getX() - NAME_W) * nsPerPx));
            if (e.isShiftDown()) cursorB = t; else cursorA = t;
            draw();
        });
        canvas.addEventHandler(ScrollEvent.SCROLL, e -> {
            if (e.isControlDown() || e.isShortcutDown()) zoom(e.getDeltaY() > 0 ? 0.8 : 1.25);
            else { startNs = Math.max(0, startNs - e.getDeltaY() * nsPerPx); draw(); }
            e.consume();
        });
        Theme.darkProperty().addListener((o, a, b) -> draw());
    }

    void setStatus(Consumer<String> s) { status = s; }

    void show(Waveform w, List<String> signalOrder) {
        wave = w;
        order = new ArrayList<>(signalOrder);
        setPrefHeight(AXIS_H + ROW_H * order.size() + 8);
        fit();
    }

    void fit() {
        if (wave == null) return;
        double w = Math.max(100, getWidth() - NAME_W - 10);
        nsPerPx = Math.max(1e-3, Math.max(1, wave.end()) / w);
        startNs = 0;
        draw();
    }

    void zoom(double f) { nsPerPx = Math.max(1e-3, nsPerPx * f); draw(); }
    void setRadix(Radix r) { radix = r; draw(); }

    private String fmt(String bits, int width) {
        if (width == 1 || bits.chars().anyMatch(c -> c != '0' && c != '1')) return bits;
        BigInteger v = new BigInteger(bits, 2);
        return switch (radix) {
            case BIN -> bits;
            case HEX -> "0x" + v.toString(16).toUpperCase();
            case DEC -> v.toString();
        };
    }

    private Color c(String token) { return Color.web(Theme.c(token)); }

    void draw() {
        GraphicsContext g = canvas.getGraphicsContext2D();
        double w = canvas.getWidth(), h = canvas.getHeight();
        g.setFill(c("canvas"));
        g.fillRect(0, 0, w, h);
        if (wave == null) return;
        Font mono = Font.font("IBM Plex Mono", 11);
        g.setFont(mono);
        // time axis
        double step = niceStep(nsPerPx * 90);
        g.setStroke(c("grid-major"));
        g.setFill(c("text-muted"));
        double first = Math.ceil(startNs / step) * step;
        for (double t = first; t < startNs + (w - NAME_W) * nsPerPx; t += step) {
            double x = NAME_W + (t - startNs) / nsPerPx;
            g.strokeLine(x, AXIS_H - 4, x, h);
            g.fillText(timeLabel(t), x + 2, 14);
        }
        int row = 0;
        for (String name : order) {
            Waveform.Trace tr = wave.traces().get(name);
            if (tr == null) continue;
            double top = AXIS_H + row * ROW_H, hi = top + 5, lo = top + ROW_H - 7;
            g.setFill(c("text"));
            g.fillText(name + (tr.width > 1 ? " [" + (tr.width - 1) + ":0]" : ""), 6, top + ROW_H / 2 + 4);
            List<Waveform.Change> ch = tr.changes;
            for (int i = 0; i < ch.size(); i++) {
                long t0 = ch.get(i).timeNs(), t1 = i + 1 < ch.size() ? ch.get(i + 1).timeNs() : Math.max(wave.end(), t0);
                double x0 = Math.max(NAME_W, NAME_W + (t0 - startNs) / nsPerPx), x1 = Math.min(w, NAME_W + (t1 - startNs) / nsPerPx);
                if (x1 < NAME_W || x0 > w) continue;
                String v = ch.get(i).value();
                if (tr.width == 1 && !tr.isEnum) {
                    char b = v.charAt(0);
                    boolean known = b == '0' || b == '1' || b == 'L' || b == 'H';
                    double y = b == '1' || b == 'H' ? hi : b == 'Z' ? (hi + lo) / 2 : lo;
                    g.setStroke(known ? c(b == '1' || b == 'H' ? "wire-high" : "wire-low") : c("error"));
                    g.setLineWidth(b == '1' || b == 'H' ? 2.2 : 1.4);
                    g.strokeLine(x0, y, x1, y);
                    if (i > 0 && NAME_W + (t0 - startNs) / nsPerPx >= NAME_W) g.strokeLine(x0, hi, x0, lo);
                    if (!known) { g.setFill(c("error")); g.fillText(String.valueOf(b), x0 + 2, lo - 3); }
                } else {
                    boolean bad = v.contains("U") || v.contains("X");
                    g.setStroke(bad ? c("error") : c("wire-analog"));
                    g.setLineWidth(1.3);
                    double m = Math.min(4, (x1 - x0) / 2);
                    g.strokeLine(x0 + m, hi, x1 - m, hi);
                    g.strokeLine(x0 + m, lo, x1 - m, lo);
                    g.strokeLine(x0, (hi + lo) / 2, x0 + m, hi);
                    g.strokeLine(x0, (hi + lo) / 2, x0 + m, lo);
                    g.strokeLine(x1 - m, hi, x1, (hi + lo) / 2);
                    g.strokeLine(x1 - m, lo, x1, (hi + lo) / 2);
                    String label = tr.isEnum ? v : fmt(v, tr.width);
                    if (x1 - x0 > label.length() * 7 + 6) { g.setFill(c("text")); g.fillText(label, x0 + 5, lo - 4); }
                }
            }
            row++;
        }
        g.setStroke(c("border"));
        g.setLineWidth(1);
        g.strokeLine(NAME_W - 4, 0, NAME_W - 4, h);
        // cursors
        StringBuilder st = new StringBuilder();
        for (long[] cur : new long[][]{{cursorA, 0}, {cursorB, 1}}) {
            if (cur[0] < 0) continue;
            double x = NAME_W + (cur[0] - startNs) / nsPerPx;
            g.setStroke(cur[1] == 0 ? c("accent") : c("info"));
            g.setLineDashes(4, 3);
            g.strokeLine(x, AXIS_H - 6, x, h);
            g.setLineDashes();
            st.append(cur[1] == 0 ? "A = " : "  B = ").append(timeLabel(cur[0]));
        }
        if (cursorA >= 0 && cursorB >= 0) st.append("  Δ = ").append(timeLabel(Math.abs(cursorB - cursorA)));
        if (cursorA >= 0) {
            st.append("  |  at A: ");
            for (String name : order) {
                Waveform.Trace tr = wave.traces().get(name);
                String v = tr == null ? null : tr.valueAt(cursorA);
                if (v != null) st.append(name).append('=').append(tr.isEnum ? v : fmt(v, tr.width)).append("  ");
            }
        }
        status.accept(st.length() == 0 ? "Click to place cursor A, Shift+click for cursor B; Ctrl+wheel zooms, wheel scrolls." : st.toString());
    }

    private static double niceStep(double raw) {
        double p = Math.pow(10, Math.floor(Math.log10(Math.max(raw, 1e-3))));
        for (double m : new double[]{1, 2, 5, 10}) if (m * p >= raw) return m * p;
        return 10 * p;
    }

    static String timeLabel(double ns) {
        if (ns >= 1e9) return trim(ns / 1e9) + " s";
        if (ns >= 1e6) return trim(ns / 1e6) + " ms";
        if (ns >= 1e3) return trim(ns / 1e3) + " µs";
        return trim(ns) + " ns";
    }

    private static String trim(double v) {
        String s = String.format(java.util.Locale.ROOT, "%.3f", v);
        return s.replaceAll("0+$", "").replaceAll("\\.$", "");
    }
}
