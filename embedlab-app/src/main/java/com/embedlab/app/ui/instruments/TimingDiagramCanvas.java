package com.embedlab.app.ui.instruments;

import com.embedlab.app.ui.Theme;
import com.embedlab.instruments.timing.TimingDiagram;
import javafx.geometry.VPos;
import javafx.scene.canvas.Canvas;
import javafx.scene.canvas.GraphicsContext;
import javafx.scene.layout.Pane;
import javafx.scene.paint.Color;
import javafx.scene.text.Font;
import javafx.scene.text.FontWeight;
import javafx.scene.text.TextAlignment;

/** Draws a {@link TimingDiagram}: digital rows, labelled bus rows, red dashed markers and a caption. */
public final class TimingDiagramCanvas extends Pane {

    private final Canvas canvas = new Canvas();
    private TimingDiagram diagram;

    public TimingDiagramCanvas() {
        getChildren().add(canvas);
        canvas.widthProperty().bind(widthProperty());
        canvas.heightProperty().bind(heightProperty());
        canvas.widthProperty().addListener(o -> redraw());
        canvas.heightProperty().addListener(o -> redraw());
        Theme.darkProperty().addListener(o -> redraw());
        setMinHeight(220);
        setPrefHeight(260);
    }

    public void setDiagram(TimingDiagram d) { diagram = d; redraw(); }

    private void redraw() {
        double w = canvas.getWidth(), h = canvas.getHeight();
        if (w < 10 || h < 10) return;
        GraphicsContext g = canvas.getGraphicsContext2D();
        Color fg = Color.web(Theme.fg()), accent = Color.web(Theme.accent()), muted = Color.web(Theme.muted());
        g.setFill(Color.web(Theme.bg()));
        g.fillRect(0, 0, w, h);
        if (diagram == null) return;
        g.setFill(fg);
        g.setFont(Font.font(null, FontWeight.BOLD, 13));
        g.setTextBaseline(VPos.TOP);
        g.setTextAlign(TextAlignment.LEFT);
        g.fillText(diagram.title, 8, 6);
        double left = 70, top = 40, right = 16;
        int rows = diagram.signals.size();
        double rowH = Math.min(52, (h - top - 40) / Math.max(1, rows));
        double end = Math.max(1e-9, diagram.end());
        double sx = (w - left - right) / end;
        g.setFont(Font.font(12));
        for (int r = 0; r < rows; r++) {
            TimingDiagram.Signal s = diagram.signals.get(r);
            double y = top + r * rowH, hi = y + 6, lo = y + rowH - 12;
            g.setFill(fg);
            g.setTextBaseline(VPos.CENTER);
            g.fillText(s.name(), 8, (hi + lo) / 2);
            double prevY = Double.NaN;
            for (TimingDiagram.Segment seg : s.segments()) {
                double x0 = left + seg.t0() * sx, x1 = left + seg.t1() * sx;
                if (s.bus()) {
                    g.setFill(accent.deriveColor(0, 1, 1, 0.15));
                    g.fillRect(x0, hi, x1 - x0, lo - hi);
                    g.setStroke(accent);
                    g.setLineWidth(1);
                    g.strokeRect(x0, hi, x1 - x0, lo - hi);
                    if (seg.label() != null && x1 - x0 > 14) {
                        g.setFill(fg);
                        g.setFont(Font.font(Math.min(11, Math.max(8, (x1 - x0) / 5))));
                        g.setTextAlign(TextAlignment.CENTER);
                        g.fillText(seg.label(), (x0 + x1) / 2, (hi + lo) / 2);
                        g.setTextAlign(TextAlignment.LEFT);
                        g.setFont(Font.font(12));
                    }
                } else {
                    double yy = seg.level() < 0 ? (hi + lo) / 2 : seg.level() == 1 ? hi : lo;
                    g.setStroke(seg.level() < 0 ? muted : accent);
                    g.setLineWidth(2);
                    if (!Double.isNaN(prevY) && prevY != yy) g.strokeLine(x0, prevY, x0, yy);
                    g.strokeLine(x0, yy, x1, yy);
                    prevY = yy;
                }
            }
        }
        g.setLineWidth(1);
        g.setStroke(Color.web("#CF222E"));
        g.setFill(Color.web("#CF222E"));
        g.setLineDashes(4, 3);
        g.setFont(Font.font(10));
        for (TimingDiagram.Marker m : diagram.markers) {
            double x = left + m.t() * sx;
            g.strokeLine(x, top - 4, x, top + rows * rowH);
            if (!m.label().isBlank()) {
                g.setTextBaseline(VPos.BOTTOM);
                g.fillText(m.label(), x + 3, top - 2);
            }
        }
        g.setLineDashes();
        g.setFill(muted);
        g.setFont(Font.font(11));
        g.setTextBaseline(VPos.TOP);
        g.fillText(diagram.caption, 8, top + rows * rowH + 8);
    }
}
