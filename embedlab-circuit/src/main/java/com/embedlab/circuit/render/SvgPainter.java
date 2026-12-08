package com.embedlab.circuit.render;

import com.embedlab.circuit.api.SymbolPainter;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Locale;

/** {@link SymbolPainter} that produces an SVG document (used for "Export SVG" and lab-record figures). */
public final class SvgPainter implements SymbolPainter {

    /** Colours used for theme tokens in exported SVG (always a light, printable palette). */
    private static final String FG_HEX = "#1F2328", BG_HEX = "#FFFFFF", ACCENT_HEX = "#0969DA", MUTED_HEX = "#57606A";

    private final StringBuilder body = new StringBuilder();
    private final Deque<double[]> stack = new ArrayDeque<>();
    private final Deque<String[]> styleStack = new ArrayDeque<>();
    /** Affine matrix {a, b, c, d, e, f}: x' = a·x + c·y + e, y' = b·x + d·y + f. */
    private double[] m = {1, 0, 0, 1, 0, 0};
    private String stroke = FG_HEX, fill = FG_HEX;
    private double lineWidth = 1.5;

    private static String resolve(String c) {
        if (c == null) return "none";
        return switch (c) {
            case FG -> FG_HEX;
            case BG -> BG_HEX;
            case ACCENT -> ACCENT_HEX;
            case MUTED -> MUTED_HEX;
            default -> c;
        };
    }

    /** SVG colour + opacity attributes for "#RRGGBB" or "#RRGGBBAA". */
    private static String paint(String attr, String hex) {
        if (hex.length() == 9 && hex.startsWith("#")) {
            double a = Integer.parseInt(hex.substring(7), 16) / 255.0;
            return attr + "=\"" + hex.substring(0, 7) + "\" " + attr + "-opacity=\"" + fmt(a) + "\"";
        }
        return attr + "=\"" + hex + "\"";
    }

    private static String fmt(double v) {
        String s = String.format(Locale.ROOT, "%.2f", v);
        return s.endsWith(".00") ? s.substring(0, s.length() - 3) : s;
    }

    private String tf() {
        return " transform=\"matrix(" + fmt(m[0]) + " " + fmt(m[1]) + " " + fmt(m[2]) + " " + fmt(m[3]) + " "
                + fmt(m[4]) + " " + fmt(m[5]) + ")\"";
    }

    private String strokeAttrs() {
        return paint("stroke", stroke) + " stroke-width=\"" + fmt(lineWidth) + "\" fill=\"none\" stroke-linecap=\"round\" stroke-linejoin=\"round\"";
    }

    @Override public void stroke(String color) { stroke = resolve(color); }
    @Override public void fill(String color) { fill = resolve(color); }
    @Override public void lineWidth(double w) { lineWidth = w; }

    @Override public void line(double x1, double y1, double x2, double y2) {
        body.append("<line x1=\"").append(fmt(x1)).append("\" y1=\"").append(fmt(y1)).append("\" x2=\"").append(fmt(x2))
                .append("\" y2=\"").append(fmt(y2)).append("\" ").append(strokeAttrs()).append(tf()).append("/>\n");
    }

    @Override public void rect(double x, double y, double w, double h) {
        body.append("<rect x=\"").append(fmt(x)).append("\" y=\"").append(fmt(y)).append("\" width=\"").append(fmt(w))
                .append("\" height=\"").append(fmt(h)).append("\" ").append(strokeAttrs()).append(tf()).append("/>\n");
    }

    @Override public void fillRect(double x, double y, double w, double h) {
        body.append("<rect x=\"").append(fmt(x)).append("\" y=\"").append(fmt(y)).append("\" width=\"").append(fmt(w))
                .append("\" height=\"").append(fmt(h)).append("\" ").append(paint("fill", fill)).append(tf()).append("/>\n");
    }

    @Override public void roundRect(double x, double y, double w, double h, double r) {
        body.append("<rect x=\"").append(fmt(x)).append("\" y=\"").append(fmt(y)).append("\" width=\"").append(fmt(w))
                .append("\" height=\"").append(fmt(h)).append("\" rx=\"").append(fmt(r)).append("\" ")
                .append(strokeAttrs()).append(tf()).append("/>\n");
    }

    @Override public void fillRoundRect(double x, double y, double w, double h, double r) {
        body.append("<rect x=\"").append(fmt(x)).append("\" y=\"").append(fmt(y)).append("\" width=\"").append(fmt(w))
                .append("\" height=\"").append(fmt(h)).append("\" rx=\"").append(fmt(r)).append("\" ")
                .append(paint("fill", fill)).append(tf()).append("/>\n");
    }

    @Override public void oval(double x, double y, double w, double h) {
        body.append("<ellipse cx=\"").append(fmt(x + w / 2)).append("\" cy=\"").append(fmt(y + h / 2)).append("\" rx=\"")
                .append(fmt(w / 2)).append("\" ry=\"").append(fmt(h / 2)).append("\" ").append(strokeAttrs()).append(tf()).append("/>\n");
    }

    @Override public void fillOval(double x, double y, double w, double h) {
        body.append("<ellipse cx=\"").append(fmt(x + w / 2)).append("\" cy=\"").append(fmt(y + h / 2)).append("\" rx=\"")
                .append(fmt(w / 2)).append("\" ry=\"").append(fmt(h / 2)).append("\" ").append(paint("fill", fill)).append(tf()).append("/>\n");
    }

    private static String points(double[] xs, double[] ys) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < xs.length; i++) sb.append(fmt(xs[i])).append(',').append(fmt(ys[i])).append(' ');
        return sb.toString().trim();
    }

    @Override public void polyline(double[] xs, double[] ys) {
        body.append("<polyline points=\"").append(points(xs, ys)).append("\" ").append(strokeAttrs()).append(tf()).append("/>\n");
    }

    @Override public void polygon(double[] xs, double[] ys) {
        body.append("<polygon points=\"").append(points(xs, ys)).append("\" ").append(strokeAttrs()).append(tf()).append("/>\n");
    }

    @Override public void fillPolygon(double[] xs, double[] ys) {
        body.append("<polygon points=\"").append(points(xs, ys)).append("\" ").append(paint("fill", fill)).append(tf()).append("/>\n");
    }

    @Override public void arc(double x, double y, double w, double h, double startDeg, double extentDeg) {
        double cx = x + w / 2, cy = y + h / 2, rx = w / 2, ry = h / 2;
        // y axis points down on screen: positive angles are counter-clockwise visually, so negate the sine
        double a0 = Math.toRadians(startDeg), a1 = Math.toRadians(startDeg + extentDeg);
        double x0 = cx + rx * Math.cos(a0), y0 = cy - ry * Math.sin(a0);
        double x1 = cx + rx * Math.cos(a1), y1 = cy - ry * Math.sin(a1);
        int large = Math.abs(extentDeg) > 180 ? 1 : 0;
        int sweep = extentDeg > 0 ? 0 : 1;
        body.append("<path d=\"M").append(fmt(x0)).append(',').append(fmt(y0)).append(" A").append(fmt(rx)).append(',')
                .append(fmt(ry)).append(" 0 ").append(large).append(',').append(sweep).append(' ').append(fmt(x1)).append(',')
                .append(fmt(y1)).append("\" ").append(strokeAttrs()).append(tf()).append("/>\n");
    }

    @Override public void text(double x, double y, String s, double size, Align align) {
        double wx = m[0] * x + m[2] * y + m[4];
        double wy = m[1] * x + m[3] * y + m[5];
        String anchor = switch (align) { case LEFT -> "start"; case CENTER -> "middle"; case RIGHT -> "end"; };
        // keep text upright: position follows the transform, glyphs are not rotated
        double scale = Math.sqrt(Math.abs(m[0] * m[3] - m[1] * m[2]));
        body.append("<text x=\"").append(fmt(wx)).append("\" y=\"").append(fmt(wy)).append("\" font-family=\"Source Sans 3, Arial, sans-serif\" font-size=\"")
                .append(fmt(size * scale)).append("\" text-anchor=\"").append(anchor).append("\" ").append(paint("fill", fill)).append(">")
                .append(escape(s)).append("</text>\n");
    }

    private static String escape(String s) {
        return s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
    }

    @Override public void push() {
        stack.push(m.clone());
        styleStack.push(new String[]{stroke, fill, Double.toString(lineWidth)});
    }

    @Override public void pop() {
        if (!stack.isEmpty()) m = stack.pop();
        if (!styleStack.isEmpty()) {
            String[] st = styleStack.pop();
            stroke = st[0]; fill = st[1]; lineWidth = Double.parseDouble(st[2]);
        }
    }

    @Override public void translate(double dx, double dy) {
        m[4] += m[0] * dx + m[2] * dy;
        m[5] += m[1] * dx + m[3] * dy;
    }

    @Override public void rotate(double degrees) {
        double r = Math.toRadians(degrees);
        double cos = Math.cos(r), sin = Math.sin(r);
        // snap 90° multiples to exact values
        if (Math.abs(cos) < 1e-12) cos = 0;
        if (Math.abs(sin) < 1e-12) sin = 0;
        double a = m[0] * cos + m[2] * sin, b = m[1] * cos + m[3] * sin;
        double c = -m[0] * sin + m[2] * cos, d = -m[1] * sin + m[3] * cos;
        m[0] = a; m[1] = b; m[2] = c; m[3] = d;
    }

    @Override public void scale(double sx, double sy) {
        m[0] *= sx; m[1] *= sx; m[2] *= sy; m[3] *= sy;
    }

    /** Complete SVG document for the given world viewport. */
    public String document(double x, double y, double w, double h) {
        return "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n<svg xmlns=\"http://www.w3.org/2000/svg\" viewBox=\""
                + fmt(x) + " " + fmt(y) + " " + fmt(w) + " " + fmt(h) + "\" width=\"" + fmt(w) + "\" height=\"" + fmt(h) + "\">\n"
                + "<rect x=\"" + fmt(x) + "\" y=\"" + fmt(y) + "\" width=\"" + fmt(w) + "\" height=\"" + fmt(h) + "\" fill=\"#FFFFFF\"/>\n"
                + body + "</svg>\n";
    }
}
