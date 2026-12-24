package com.embedlab.app.ui.views;

import com.embedlab.app.ui.Theme;
import com.embedlab.content.labmanual.Experiment;
import javafx.scene.canvas.Canvas;
import javafx.scene.canvas.GraphicsContext;
import javafx.scene.paint.Color;
import javafx.scene.text.Font;
import javafx.scene.text.TextAlignment;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * The guide's reference circuit, redrawn from its connection list: boards on the left, parts on the right, one wire
 * channel per connection, resistor symbols where the connection goes through a resistor, and ground / supply symbols
 * for GND, 3V3, 5V and the supply. The same data drives "Check my circuit", so the drawing and the check always agree.
 */
final class ReferenceDiagram extends Canvas {

    private static final Set<String> BOARDS = Set.of("ESP32", "UNO", "LPC2148", "FPGA", "ARM7");
    private static final Set<String> RAILS = Set.of("GND", "3V3", "5V", "VSUPPLY");
    private static final double PIN_H = 22, BOX_W = 150, TOP = 30;

    private record Box(String key, String title, boolean board, List<String> pins, double x, double y) {
        double height() { return 34 + PIN_H * pins.size(); }
        double pinY(String pin) { return y + 30 + PIN_H * pins.indexOf(pin) + PIN_H / 2; }
    }

    private final List<Experiment.Connection> conns;
    private final Map<String, Box> boxes = new LinkedHashMap<>();

    ReferenceDiagram(Experiment e) {
        this.conns = e.connections;
        Map<String, Set<String>> pins = new LinkedHashMap<>();
        for (Experiment.Connection c : conns) for (String end : new String[]{c.from, c.to}) {
            if (RAILS.contains(end)) continue;
            int dot = end.indexOf('.');
            pins.computeIfAbsent(end.substring(0, dot), k -> new LinkedHashSet<>()).add(end.substring(dot + 1));
        }
        double ly = TOP, ry = TOP;
        int channels = conns.size();
        double rightX = 40 + BOX_W + 60 + channels * 14;
        for (Map.Entry<String, Set<String>> p : pins.entrySet()) {
            boolean board = BOARDS.contains(p.getKey());
            String title = title(p.getKey(), e);
            Box b = new Box(p.getKey(), title, board, new ArrayList<>(p.getValue()), board ? 40 : rightX, board ? ly : ry);
            boxes.put(p.getKey(), b);
            if (board) ly += b.height() + 30; else ry += b.height() + 24;
        }
        setWidth(rightX + BOX_W + 90);
        setHeight(Math.max(ly, ry) + 20);
        draw();
        Theme.darkProperty().addListener((o, a, b) -> draw());
    }

    private static String title(String key, Experiment e) {
        return switch (key) {
            case "ESP32" -> "ESP32 DevKit";
            case "UNO" -> "Arduino Uno";
            case "LPC2148" -> "LPC2148";
            case "FPGA" -> "FPGA board";
            case "ARM7" -> "ARM7TDMI core";
            default -> {
                for (Experiment.Component c : e.components) if (key.equals(c.type)) yield c.spec != null && !c.spec.isBlank() && c.spec.length() < 22 ? c.spec : c.name;
                yield key.replace('_', ' ').toLowerCase();
            }
        };
    }

    private Color c(String t) { return Color.web(Theme.c(t)); }

    private double[] pinPoint(String end) {
        int dot = end.indexOf('.');
        Box b = boxes.get(end.substring(0, dot));
        String pin = end.substring(dot + 1);
        return new double[]{b.board() ? b.x() + BOX_W : b.x(), b.pinY(pin), b.board() ? 1 : -1};
    }

    private void draw() {
        GraphicsContext g = getGraphicsContext2D();
        g.setFill(c("canvas"));
        g.fillRect(0, 0, getWidth(), getHeight());
        Font mono = Font.font("IBM Plex Mono", 11), sans = Font.font("IBM Plex Sans", 12);
        for (Box b : boxes.values()) {
            g.setFill(c("raised"));
            g.fillRoundRect(b.x(), b.y(), BOX_W, b.height(), 6, 6);
            g.setStroke(c(b.board() ? "accent" : "border-strong"));
            g.setLineWidth(1.4);
            g.strokeRoundRect(b.x(), b.y(), BOX_W, b.height(), 6, 6);
            g.setFill(c("text"));
            g.setFont(sans);
            g.setTextAlign(TextAlignment.CENTER);
            g.fillText(b.title(), b.x() + BOX_W / 2, b.y() + 18);
            g.setFont(mono);
            for (String p : b.pins()) {
                double y = b.pinY(p);
                g.setTextAlign(b.board() ? TextAlignment.RIGHT : TextAlignment.LEFT);
                g.fillText(p, b.board() ? b.x() + BOX_W - 8 : b.x() + 8, y + 4);
                g.fillOval((b.board() ? b.x() + BOX_W : b.x()) - 3, y - 3, 6, 6);
            }
        }
        int ch = 0;
        double channel0 = 40 + BOX_W + 30;
        g.setLineWidth(1.6);
        for (Experiment.Connection cn : conns) {
            boolean railA = RAILS.contains(cn.from), railB = RAILS.contains(cn.to);
            boolean via = "R".equalsIgnoreCase(cn.via);
            g.setStroke(c("wire"));
            if (railA && railB) continue;
            if (railA || railB) {
                String end = railA ? cn.to : cn.from, rail = railA ? cn.from : cn.to;
                double[] p = pinPoint(end);
                double len = via ? 70 : 34;
                double x2 = p[0] + p[2] * len;
                if (via) resistorLine(g, p[0], p[1], x2, p[1]);
                else g.strokeLine(p[0], p[1], x2, p[1]);
                rail(g, rail, x2, p[1], p[2]);
                continue;
            }
            double[] a = pinPoint(cn.from), b = pinPoint(cn.to);
            double cx = channel0 + 14 * ch++;
            if (a[2] < 0 && b[2] < 0) cx = Math.max(a[0], b[0]) + BOX_W + 20 + 10 * ch;            // part ↔ part: route on the right
            else if (a[2] > 0 && b[2] > 0) cx = channel0 + 14 * ch;
            double ax2 = cx, bx2 = cx;
            if (a[2] < 0 && b[2] < 0) { ax2 = cx; bx2 = cx; }
            g.strokeLine(a[0], a[1], ax2, a[1]);
            if (via) resistorLine(g, cx, a[1], cx, b[1]);
            else g.strokeLine(cx, a[1], cx, b[1]);
            g.strokeLine(bx2, b[1], b[0], b[1]);
            g.setFill(c("wire"));
            g.fillOval(cx - 2, a[1] - 2, 4, 4);
            g.fillOval(cx - 2, b[1] - 2, 4, 4);
        }
        if (boxes.isEmpty()) {
            g.setFill(c("text-muted"));
            g.setFont(sans);
            g.setTextAlign(TextAlignment.LEFT);
            g.fillText("No external wiring: this experiment runs on the board alone.", 20, 30);
        }
    }

    /** A wire with a resistor zigzag in its middle (horizontal or vertical). */
    private void resistorLine(GraphicsContext g, double x1, double y1, double x2, double y2) {
        boolean horiz = Math.abs(y2 - y1) < 0.5;
        double len = horiz ? Math.abs(x2 - x1) : Math.abs(y2 - y1);
        double zig = Math.min(36, len * 0.6), start = (len - zig) / 2;
        double sx = Math.signum(x2 - x1), sy = Math.signum(y2 - y1);
        if (horiz) {
            g.strokeLine(x1, y1, x1 + sx * start, y1);
            double px = x1 + sx * start, py = y1;
            for (int i = 1; i <= 6; i++) {
                double nx = x1 + sx * (start + zig * i / 6), ny = y1 + (i == 6 ? 0 : (i % 2 == 1 ? -5 : 5));
                g.strokeLine(px, py, nx, ny);
                px = nx; py = ny;
            }
            g.strokeLine(px, py, x2, y2);
        } else {
            g.strokeLine(x1, y1, x1, y1 + sy * start);
            double px = x1, py = y1 + sy * start;
            for (int i = 1; i <= 6; i++) {
                double ny = y1 + sy * (start + zig * i / 6), nx = x1 + (i == 6 ? 0 : (i % 2 == 1 ? -5 : 5));
                g.strokeLine(px, py, nx, ny);
                px = nx; py = ny;
            }
            g.strokeLine(px, py, x2, y2);
        }
    }

    private void rail(GraphicsContext g, String rail, double x, double y, double dir) {
        g.setFont(Font.font("IBM Plex Mono", 10.5));
        if (rail.equals("GND")) {
            g.setStroke(c("wire"));
            g.strokeLine(x, y, x, y + 8);
            g.strokeLine(x - 8, y + 8, x + 8, y + 8);
            g.strokeLine(x - 5, y + 11, x + 5, y + 11);
            g.strokeLine(x - 2, y + 14, x + 2, y + 14);
            return;
        }
        String label = switch (rail) { case "3V3" -> "3.3 V"; case "5V" -> "5 V"; default -> "V+ supply"; };
        g.setStroke(c("error"));
        g.strokeLine(x, y, x, y - 8);
        g.strokeLine(x - 5, y - 8, x + 5, y - 8);
        g.setFill(c("text"));
        g.setTextAlign(dir > 0 ? TextAlignment.LEFT : TextAlignment.RIGHT);
        g.fillText(label, x + (dir > 0 ? 7 : -7), y - 10);
    }
}
