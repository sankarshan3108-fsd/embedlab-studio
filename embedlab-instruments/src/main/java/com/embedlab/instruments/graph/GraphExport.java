package com.embedlab.instruments.graph;

import java.util.Locale;

/** CSV and SVG export of {@link GraphData} (PNG export is done by the UI from the rendered chart). */
public final class GraphExport {
    private GraphExport() {}

    private static String csvCell(String s) {
        if (s == null) return "";
        return s.contains(",") || s.contains("\"") || s.contains("\n") ? "\"" + s.replace("\"", "\"\"") + "\"" : s;
    }

    private static String num(double v) {
        if (Double.isNaN(v)) return "";
        return v == Math.rint(v) && Math.abs(v) < 1e15 ? String.valueOf((long) v) : String.format(Locale.ROOT, "%.9g", v).trim();
    }

    /**
     * CSV: when all series share the same x values a wide table "x, series1, series2…"; otherwise a long table
     * "series, x, y". Bar graphs use the category labels as the first column.
     */
    public static String csv(GraphData g) {
        StringBuilder sb = new StringBuilder();
        sb.append("# ").append(g.title.replace("\n", " ")).append('\n');
        if (g.notes != null && !g.notes.isBlank()) sb.append("# ").append(g.notes.replace("\n", " ")).append('\n');
        boolean shared = !g.series.isEmpty();
        GraphData.Series first = shared ? g.series.get(0) : null;
        for (GraphData.Series s : g.series) if (!s.x.equals(first.x)) { shared = false; break; }
        if (shared) {
            sb.append(csvCell(g.kind == GraphData.Kind.BAR ? "Category" : g.xAxisTitle()));
            for (GraphData.Series s : g.series) sb.append(',').append(csvCell(s.name + (g.yUnit.isBlank() ? "" : " (" + g.yUnit + ")")));
            sb.append('\n');
            for (int i = 0; i < first.size(); i++) {
                if (g.kind == GraphData.Kind.BAR && i < g.categories.size()) sb.append(csvCell(g.categories.get(i)));
                else sb.append(num(first.x.get(i)));
                for (GraphData.Series s : g.series) sb.append(',').append(i < s.size() ? num(s.y.get(i)) : "");
                sb.append('\n');
            }
        } else {
            sb.append("Series,").append(csvCell(g.xAxisTitle())).append(',').append(csvCell(g.yAxisTitle())).append('\n');
            for (GraphData.Series s : g.series)
                for (int i = 0; i < s.size(); i++) sb.append(csvCell(s.name)).append(',').append(num(s.x.get(i))).append(',').append(num(s.y.get(i))).append('\n');
        }
        return sb.toString();
    }

    private static final String[] COLORS = {"#0969DA", "#CF222E", "#1A7F37", "#8250DF", "#BC4C00", "#0E7490"};

    private static String esc(String s) { return s == null ? "" : s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;"); }

    private static String tick(double v) {
        double a = Math.abs(v);
        if (a != 0 && (a < 1e-3 || a >= 1e5)) return String.format(Locale.ROOT, "%.2e", v);
        if (a >= 100) return String.format(Locale.ROOT, "%.0f", v);
        return String.format(Locale.ROOT, a >= 1 ? "%.2f" : "%.3f", v).replaceAll("\\.?0+$", "");
    }

    /** A self-contained SVG chart with title, labelled axes (with units), ticks, legend and notes. */
    public static String svg(GraphData g, int width, int height) {
        int left = 70, right = 20, top = 50, bottom = 60;
        int w = width - left - right, h = height - top - bottom;
        double xmin = Double.MAX_VALUE, xmax = -Double.MAX_VALUE, ymin = Double.MAX_VALUE, ymax = -Double.MAX_VALUE;
        boolean bars = g.kind == GraphData.Kind.BAR;
        for (GraphData.Series s : g.series) for (int i = 0; i < s.size(); i++) {
            xmin = Math.min(xmin, s.x.get(i)); xmax = Math.max(xmax, s.x.get(i));
            ymin = Math.min(ymin, s.y.get(i)); ymax = Math.max(ymax, s.y.get(i));
        }
        if (xmin == Double.MAX_VALUE) { xmin = 0; xmax = 1; ymin = 0; ymax = 1; }
        if (bars) { ymin = Math.min(0, ymin); xmin = -0.5; xmax = Math.max(g.categories.size(), (int) xmax + 1) - 0.5; }
        if (ymax == ymin) { ymax += 1; if (!bars) ymin -= 1; }
        if (xmax == xmin) { xmax += 1; xmin -= 1; }
        double pad = (ymax - ymin) * 0.08;
        ymax += pad;
        if (!bars || ymin < 0) ymin -= pad;
        final double fx0 = xmin, fx1 = xmax, fy0 = ymin, fy1 = ymax;
        java.util.function.DoubleUnaryOperator X = x -> left + w * (x - fx0) / (fx1 - fx0);
        java.util.function.DoubleUnaryOperator Y = y -> top + h - h * (y - fy0) / (fy1 - fy0);
        StringBuilder sb = new StringBuilder();
        sb.append("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n<svg xmlns=\"http://www.w3.org/2000/svg\" width=\"").append(width)
                .append("\" height=\"").append(height).append("\" font-family=\"Source Sans 3, Arial, sans-serif\">\n");
        sb.append("<rect width=\"100%\" height=\"100%\" fill=\"#FFFFFF\"/>\n");
        sb.append("<text x=\"").append(width / 2).append("\" y=\"24\" text-anchor=\"middle\" font-size=\"16\" font-weight=\"bold\">")
                .append(esc(g.title)).append("</text>\n");
        for (int i = 0; i <= 5; i++) {
            double yv = ymin + (ymax - ymin) * i / 5;
            double yy = Y.applyAsDouble(yv);
            sb.append(String.format(Locale.ROOT, "<line x1=\"%d\" y1=\"%.1f\" x2=\"%d\" y2=\"%.1f\" stroke=\"#E5E7EB\"/>\n", left, yy, left + w, yy));
            sb.append(String.format(Locale.ROOT, "<text x=\"%d\" y=\"%.1f\" text-anchor=\"end\" font-size=\"10\" fill=\"#57606A\">%s</text>\n",
                    left - 6, yy + 3, tick(yv)));
        }
        if (bars) {
            for (int i = 0; i < g.categories.size(); i++)
                sb.append(String.format(Locale.ROOT, "<text x=\"%.1f\" y=\"%d\" text-anchor=\"middle\" font-size=\"10\" fill=\"#57606A\">%s</text>\n",
                        X.applyAsDouble(i), top + h + 14, esc(g.categories.get(i))));
        } else {
            for (int i = 0; i <= 5; i++) {
                double xv = xmin + (xmax - xmin) * i / 5;
                sb.append(String.format(Locale.ROOT, "<text x=\"%.1f\" y=\"%d\" text-anchor=\"middle\" font-size=\"10\" fill=\"#57606A\">%s</text>\n",
                        X.applyAsDouble(xv), top + h + 14, tick(xv)));
            }
        }
        sb.append(String.format("<line x1=\"%d\" y1=\"%d\" x2=\"%d\" y2=\"%d\" stroke=\"#57606A\"/>\n", left, top, left, top + h));
        sb.append(String.format("<line x1=\"%d\" y1=\"%d\" x2=\"%d\" y2=\"%d\" stroke=\"#57606A\"/>\n", left, top + h, left + w, top + h));
        int si = 0, ns = Math.max(1, g.series.size());
        for (GraphData.Series s : g.series) {
            String c = COLORS[si % COLORS.length];
            if (bars) {
                double bw = 0.8 / ns;
                for (int i = 0; i < s.size(); i++) {
                    double cx = s.x.get(i) - 0.4 + bw * si;
                    double x0 = X.applyAsDouble(cx), x1 = X.applyAsDouble(cx + bw);
                    double y0 = Y.applyAsDouble(0), y1 = Y.applyAsDouble(s.y.get(i));
                    sb.append(String.format(Locale.ROOT, "<rect x=\"%.1f\" y=\"%.1f\" width=\"%.1f\" height=\"%.1f\" fill=\"%s\"/>\n",
                            x0, Math.min(y0, y1), Math.max(0.5, x1 - x0 - 1), Math.abs(y1 - y0), c));
                }
            } else {
                StringBuilder pts = new StringBuilder();
                for (int i = 0; i < s.size(); i++) {
                    double xx = X.applyAsDouble(s.x.get(i)), yy = Y.applyAsDouble(s.y.get(i));
                    if (g.kind == GraphData.Kind.STEP && i > 0)
                        pts.append(String.format(Locale.ROOT, "%.1f,%.1f ", xx, Y.applyAsDouble(s.y.get(i - 1))));
                    pts.append(String.format(Locale.ROOT, "%.1f,%.1f ", xx, yy));
                }
                if (g.kind == GraphData.Kind.SCATTER) {
                    for (int i = 0; i < s.size(); i++)
                        sb.append(String.format(Locale.ROOT, "<circle cx=\"%.1f\" cy=\"%.1f\" r=\"2.5\" fill=\"%s\"/>\n",
                                X.applyAsDouble(s.x.get(i)), Y.applyAsDouble(s.y.get(i)), c));
                } else {
                    sb.append("<polyline fill=\"none\" stroke=\"").append(c).append("\" stroke-width=\"1.6\" points=\"").append(pts.toString().trim()).append("\"/>\n");
                }
            }
            sb.append(String.format("<rect x=\"%d\" y=\"%d\" width=\"10\" height=\"6\" fill=\"%s\"/>", left + 8 + si * 120, top - 14, c));
            sb.append(String.format("<text x=\"%d\" y=\"%d\" font-size=\"10\">%s</text>\n", left + 22 + si * 120, top - 8, esc(s.name)));
            si++;
        }
        sb.append(String.format("<text x=\"%d\" y=\"%d\" text-anchor=\"middle\" font-size=\"11\">%s</text>\n", left + w / 2, top + h + 32, esc(g.xAxisTitle())));
        sb.append(String.format("<text x=\"14\" y=\"%d\" font-size=\"11\" transform=\"rotate(-90 14 %d)\" text-anchor=\"middle\">%s</text>\n",
                top + h / 2, top + h / 2, esc(g.yAxisTitle())));
        if (g.notes != null && !g.notes.isBlank())
            sb.append(String.format("<text x=\"%d\" y=\"%d\" font-size=\"9\" fill=\"#57606A\">%s</text>\n", left, height - 8, esc(g.notes)));
        sb.append("</svg>\n");
        return sb.toString();
    }
}
