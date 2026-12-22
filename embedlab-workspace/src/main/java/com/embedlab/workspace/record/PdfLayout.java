package com.embedlab.workspace.record;

import com.embedlab.instruments.graph.GraphData;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.font.PDFont;
import org.apache.pdfbox.pdmodel.font.PDType0Font;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.apache.pdfbox.pdmodel.font.Standard14Fonts;
import org.apache.pdfbox.pdmodel.graphics.image.PDImageXObject;

import java.awt.Color;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** Minimal flowing-layout engine on top of PDFBox: headings, paragraphs, tables, code, images and charts. */
final class PdfLayout implements AutoCloseable {

    static final float MARGIN = 56, PAGE_W = PDRectangle.A4.getWidth(), PAGE_H = PDRectangle.A4.getHeight();
    static final float CONTENT_W = PAGE_W - 2 * MARGIN;
    private static final float TOP = PAGE_H - MARGIN - 14, BOTTOM = MARGIN + 24;

    final PDDocument doc = new PDDocument();
    final PDFont regular, bold, mono;
    private PDPageContentStream cs;
    private float y;
    private int figure, table;

    PdfLayout() throws IOException {
        regular = load("IBMPlexSans-Regular.ttf", Standard14Fonts.FontName.HELVETICA);
        bold = load("IBMPlexSans-SemiBold.ttf", Standard14Fonts.FontName.HELVETICA_BOLD);
        mono = load("IBMPlexMono-Regular.ttf", Standard14Fonts.FontName.COURIER);
        newPage();
    }

    private PDFont load(String file, Standard14Fonts.FontName fallback) throws IOException {
        try (InputStream in = PdfLayout.class.getResourceAsStream("/com/embedlab/fonts/" + file)) {
            if (in != null) return PDType0Font.load(doc, in);
        }
        return new PDType1Font(fallback);
    }

    // ------------------------------------------------------------------ pages

    void newPage() throws IOException {
        if (cs != null) cs.close();
        PDPage page = new PDPage(PDRectangle.A4);
        doc.addPage(page);
        cs = new PDPageContentStream(doc, page);
        y = TOP;
    }

    private void ensure(float h) throws IOException {
        if (y - h < BOTTOM) newPage();
    }

    void space(float h) { y -= h; }

    // ------------------------------------------------------------------ text

    /** Replace characters the font cannot draw. */
    String safe(PDFont f, String s) {
        StringBuilder sb = new StringBuilder();
        s.codePoints().forEach(cp -> {
            String ch = new String(Character.toChars(cp));
            if (cp == '\t') { sb.append("    "); return; }
            if (cp < 32) return;
            try {
                f.encode(ch);
                sb.append(ch);
            } catch (Exception e) {
                sb.append('?');
            }
        });
        return sb.toString();
    }

    float width(PDFont f, float size, String s) {
        try {
            return f.getStringWidth(safe(f, s)) / 1000f * size;
        } catch (IOException e) {
            return s.length() * size * 0.5f;
        }
    }

    void text(PDFont f, float size, float x, float yy, String s, Color c) throws IOException {
        cs.beginText();
        cs.setFont(f, size);
        cs.setNonStrokingColor(c);
        cs.newLineAtOffset(x, yy);
        cs.showText(safe(f, s));
        cs.endText();
    }

    List<String> wrap(PDFont f, float size, String text, float maxW) {
        List<String> lines = new ArrayList<>();
        for (String para : text.split("\n", -1)) {
            StringBuilder line = new StringBuilder();
            for (String word : para.split(" ")) {
                String trial = line.length() == 0 ? word : line + " " + word;
                if (width(f, size, trial) <= maxW || line.length() == 0) {
                    // very long single words are hard-broken
                    if (line.length() == 0 && width(f, size, word) > maxW) {
                        StringBuilder chunk = new StringBuilder();
                        for (char c : word.toCharArray()) {
                            if (width(f, size, chunk.toString() + c) > maxW) { lines.add(chunk.toString()); chunk.setLength(0); }
                            chunk.append(c);
                        }
                        line.append(chunk);
                    } else line = new StringBuilder(trial);
                } else {
                    lines.add(line.toString());
                    line = new StringBuilder(word);
                }
            }
            lines.add(line.toString());
        }
        return lines;
    }

    void heading(String s, int level) throws IOException {
        float size = level == 0 ? 20 : level == 1 ? 14 : 12;
        ensure(size + 24);
        space(level == 0 ? 0 : 10);
        text(bold, size, MARGIN, y - size, s, new Color(0x1F, 0x23, 0x28));
        y -= size + 6;
        if (level == 1) {
            cs.setStrokingColor(new Color(0xD0, 0xD7, 0xDE));
            cs.setLineWidth(0.6f);
            cs.moveTo(MARGIN, y);
            cs.lineTo(PAGE_W - MARGIN, y);
            cs.stroke();
            y -= 6;
        }
    }

    void paragraph(String s) throws IOException { paragraph(s, regular, 11, new Color(0x1F, 0x23, 0x28)); }

    void paragraph(String s, PDFont f, float size, Color c) throws IOException {
        if (s == null || s.isBlank()) return;
        float lh = size * 1.35f;
        for (String block : s.strip().split("\\n\\s*\\n")) {
            for (String raw : block.split("\n")) {
                boolean bullet = raw.stripLeading().startsWith("- ") || raw.stripLeading().startsWith("* ");
                String body = bullet ? raw.stripLeading().substring(2) : raw;
                float indent = bullet ? 14 : 0;
                List<String> lines = wrap(f, size, body, CONTENT_W - indent);
                for (int i = 0; i < lines.size(); i++) {
                    ensure(lh);
                    if (bullet && i == 0) text(f, size, MARGIN + 3, y - size, "•", c);
                    text(f, size, MARGIN + indent, y - size, lines.get(i), c);
                    y -= lh;
                }
            }
            y -= size * 0.5f;
        }
    }

    void keyValues(List<String[]> rows) throws IOException {
        for (String[] r : rows) {
            ensure(16);
            text(bold, 11, MARGIN, y - 11, r[0], new Color(0x57, 0x60, 0x6A));
            text(regular, 11, MARGIN + 130, y - 11, r[1], new Color(0x1F, 0x23, 0x28));
            y -= 16;
        }
    }

    // ------------------------------------------------------------------ code listing

    void code(String title, String source) throws IOException {
        float size = 8.5f, lh = size * 1.3f;
        ensure(lh * 3);
        text(bold, 10, MARGIN, y - 10, title, new Color(0x1F, 0x23, 0x28));
        y -= 16;
        String[] lines = source.replace("\r", "").split("\n", -1);
        int digits = String.valueOf(lines.length).length();
        for (int i = 0; i < lines.length; i++) {
            List<String> parts = wrap(mono, size, lines[i].isEmpty() ? " " : lines[i], CONTENT_W - 34);
            for (int k = 0; k < parts.size(); k++) {
                ensure(lh);
                if (k == 0) text(mono, size, MARGIN, y - size, String.format("%" + digits + "d", i + 1), new Color(0x8B, 0x94, 0x9E));
                text(mono, size, MARGIN + 28, y - size, parts.get(k), new Color(0x1F, 0x23, 0x28));
                y -= lh;
            }
        }
        y -= 8;
    }

    // ------------------------------------------------------------------ tables

    void table(String caption, List<String> headers, List<List<String>> rows, float[] weights) throws IOException {
        float size = 9.5f, pad = 4, lh = size * 1.3f;
        float total = 0;
        for (float w : weights) total += w;
        float[] cw = new float[weights.length];
        for (int i = 0; i < cw.length; i++) cw[i] = CONTENT_W * weights[i] / total;
        ensure(lh * 3 + 20);
        drawRow(headers, cw, size, pad, lh, true);
        for (List<String> r : rows) drawRow(r, cw, size, pad, lh, false);
        table++;
        y -= 4;
        String cap = "Table " + table + (caption == null || caption.isBlank() ? "" : ": " + caption);
        text(regular, 9, MARGIN, y - 9, cap, new Color(0x57, 0x60, 0x6A));
        y -= 20;
    }

    private void drawRow(List<String> cells, float[] cw, float size, float pad, float lh, boolean header) throws IOException {
        List<List<String>> wrapped = new ArrayList<>();
        int maxLines = 1;
        for (int i = 0; i < cw.length; i++) {
            String v = i < cells.size() && cells.get(i) != null ? cells.get(i) : "";
            List<String> w = wrap(header ? bold : regular, size, v, cw[i] - 2 * pad);
            wrapped.add(w);
            maxLines = Math.max(maxLines, w.size());
        }
        float h = maxLines * lh + 2 * pad;
        if (y - h < BOTTOM) newPage();
        float x = MARGIN;
        if (header) {
            cs.setNonStrokingColor(new Color(0xF0, 0xF3, 0xF6));
            cs.addRect(MARGIN, y - h, CONTENT_W, h);
            cs.fill();
        }
        cs.setStrokingColor(new Color(0xB8, 0xC0, 0xC8));
        cs.setLineWidth(0.5f);
        for (int i = 0; i < cw.length; i++) {
            cs.addRect(x, y - h, cw[i], h);
            cs.stroke();
            for (int k = 0; k < wrapped.get(i).size(); k++) {
                text(header ? bold : regular, size, x + pad, y - pad - size - k * lh, wrapped.get(i).get(k), new Color(0x1F, 0x23, 0x28));
            }
            x += cw[i];
        }
        y -= h;
    }

    // ------------------------------------------------------------------ figures

    void image(byte[] png, String caption) throws IOException {
        if (png == null || png.length == 0) return;
        PDImageXObject img = PDImageXObject.createFromByteArray(doc, png, "figure");
        float scale = Math.min(CONTENT_W / img.getWidth(), 360f / img.getHeight());
        scale = Math.min(scale, 1.0f);
        float w = img.getWidth() * scale, h = img.getHeight() * scale;
        ensure(h + 30);
        cs.drawImage(img, MARGIN + (CONTENT_W - w) / 2, y - h, w, h);
        y -= h + 6;
        figureCaption(caption);
    }

    private void figureCaption(String caption) throws IOException {
        figure++;
        String cap = "Figure " + figure + (caption == null || caption.isBlank() ? "" : ": " + caption);
        float w = width(regular, 9, cap);
        text(regular, 9, MARGIN + (CONTENT_W - w) / 2, y - 9, cap, new Color(0x57, 0x60, 0x6A));
        y -= 22;
    }

    private static final Color[] SERIES = {new Color(0x09, 0x69, 0xDA), new Color(0xCF, 0x22, 0x2E), new Color(0x1A, 0x7F, 0x37),
            new Color(0x82, 0x50, 0xDF), new Color(0xBC, 0x4C, 0x00)};

    /** Vector chart: axes with units, ticks, series polylines (or bars) and a legend. */
    void chart(GraphData g, String caption) throws IOException {
        float h = 220, left = MARGIN + 46, w = CONTENT_W - 60, top;
        ensure(h + 70);
        text(bold, 10.5f, MARGIN, y - 11, g.title, new Color(0x1F, 0x23, 0x28));
        y -= 18;
        top = y;
        float bottom = top - h;
        double xmin = Double.MAX_VALUE, xmax = -Double.MAX_VALUE, ymin = Double.MAX_VALUE, ymax = -Double.MAX_VALUE;
        boolean bars = g.kind == GraphData.Kind.BAR;
        for (GraphData.Series s : g.series) {
            for (int i = 0; i < s.size(); i++) {
                xmin = Math.min(xmin, s.x.get(i)); xmax = Math.max(xmax, s.x.get(i));
                ymin = Math.min(ymin, s.y.get(i)); ymax = Math.max(ymax, s.y.get(i));
            }
        }
        if (xmin == Double.MAX_VALUE) { xmin = 0; xmax = 1; ymin = 0; ymax = 1; }
        if (bars) { ymin = Math.min(0, ymin); xmin = -0.5; xmax = Math.max(g.categories.size(), (int) xmax + 1) - 0.5; }
        if (ymax == ymin) { ymax += 1; ymin -= bars ? 0 : 1; }
        if (xmax == xmin) { xmax += 1; xmin -= 1; }
        double ypad = (ymax - ymin) * 0.08;
        ymax += ypad;
        if (!bars || ymin < 0) ymin -= ypad;
        cs.setStrokingColor(new Color(0x57, 0x60, 0x6A));
        cs.setLineWidth(0.8f);
        cs.moveTo(left, top); cs.lineTo(left, bottom); cs.lineTo(left + w, bottom); cs.stroke();
        cs.setStrokingColor(new Color(0xE5, 0xE7, 0xEB));
        cs.setLineWidth(0.4f);
        for (int i = 0; i <= 5; i++) {
            float yy = bottom + h * i / 5f;
            double v = ymin + (ymax - ymin) * i / 5.0;
            if (i > 0) { cs.moveTo(left, yy); cs.lineTo(left + w, yy); cs.stroke(); }
            String lbl = tick(v);
            text(regular, 8, left - 4 - width(regular, 8, lbl), yy - 3, lbl, new Color(0x57, 0x60, 0x6A));
        }
        if (!bars) {
            for (int i = 0; i <= 5; i++) {
                float xx = left + w * i / 5f;
                String lbl = tick(xmin + (xmax - xmin) * i / 5.0);
                text(regular, 8, xx - width(regular, 8, lbl) / 2, bottom - 11, lbl, new Color(0x57, 0x60, 0x6A));
            }
        } else {
            for (int i = 0; i < g.categories.size(); i++) {
                float xx = (float) (left + w * ((i - xmin) / (xmax - xmin)));
                String lbl = g.categories.get(i);
                text(regular, 8, xx - width(regular, 8, lbl) / 2, bottom - 11, lbl, new Color(0x57, 0x60, 0x6A));
            }
        }
        int si = 0;
        int ns = Math.max(1, g.series.size());
        for (GraphData.Series s : g.series) {
            Color c = SERIES[si % SERIES.length];
            if (bars) {
                cs.setNonStrokingColor(c);
                double bw = 0.8 / ns;
                for (int i = 0; i < s.size(); i++) {
                    double cx = s.x.get(i) - 0.4 + bw * si;
                    float x0 = (float) (left + w * ((cx - xmin) / (xmax - xmin)));
                    float x1 = (float) (left + w * ((cx + bw - xmin) / (xmax - xmin)));
                    float y0 = (float) (bottom + h * ((0 - ymin) / (ymax - ymin)));
                    float y1 = (float) (bottom + h * ((s.y.get(i) - ymin) / (ymax - ymin)));
                    cs.addRect(x0, Math.min(y0, y1), x1 - x0 - 1, Math.abs(y1 - y0));
                    cs.fill();
                }
            } else {
                cs.setStrokingColor(c);
                cs.setLineWidth(1.2f);
                boolean first = true;
                for (int i = 0; i < s.size(); i++) {
                    float xx = (float) (left + w * ((s.x.get(i) - xmin) / (xmax - xmin)));
                    float yy = (float) (bottom + h * ((s.y.get(i) - ymin) / (ymax - ymin)));
                    if (first) { cs.moveTo(xx, yy); first = false; }
                    else if (g.kind == GraphData.Kind.STEP) {
                        float prevY = (float) (bottom + h * ((s.y.get(i - 1) - ymin) / (ymax - ymin)));
                        cs.lineTo(xx, prevY);
                        cs.lineTo(xx, yy);
                    } else cs.lineTo(xx, yy);
                }
                if (!first) cs.stroke();
            }
            si++;
        }
        // axis titles and legend
        String xt = g.xAxisTitle(), yt = g.yAxisTitle();
        text(regular, 9, left + (w - width(regular, 9, xt)) / 2, bottom - 24, xt, new Color(0x1F, 0x23, 0x28));
        text(regular, 9, MARGIN - 6, top + 4, yt, new Color(0x1F, 0x23, 0x28));
        float lx = left + 6;
        si = 0;
        for (GraphData.Series s : g.series) {
            Color c = SERIES[si % SERIES.length];
            cs.setNonStrokingColor(c);
            cs.addRect(lx, top - 10, 10, 6);
            cs.fill();
            text(regular, 8.5f, lx + 13, top - 10, s.name, new Color(0x1F, 0x23, 0x28));
            lx += 26 + width(regular, 8.5f, s.name);
            si++;
        }
        y = bottom - 30;
        if (g.notes != null && !g.notes.isBlank()) paragraph(g.notes, regular, 8.5f, new Color(0x57, 0x60, 0x6A));
        figureCaption(caption != null ? caption : g.title);
    }

    private static String tick(double v) {
        double a = Math.abs(v);
        if (a != 0 && (a < 1e-3 || a >= 1e5)) return String.format(Locale.ROOT, "%.2e", v);
        if (a >= 100) return String.format(Locale.ROOT, "%.0f", v);
        if (a >= 1) return String.format(Locale.ROOT, "%.2f", v).replaceAll("\\.?0+$", "");
        return String.format(Locale.ROOT, "%.3f", v).replaceAll("\\.?0+$", "");
    }

    // ------------------------------------------------------------------ finishing

    /** Header line and "Page X of Y" footer on every page. */
    void decorate(String header) throws IOException {
        if (cs != null) { cs.close(); cs = null; }
        int n = doc.getNumberOfPages();
        for (int i = 0; i < n; i++) {
            PDPage page = doc.getPage(i);
            try (PDPageContentStream c = new PDPageContentStream(doc, page, PDPageContentStream.AppendMode.APPEND, true, true)) {
                c.setStrokingColor(new Color(0xD0, 0xD7, 0xDE));
                c.setLineWidth(0.5f);
                c.moveTo(MARGIN, MARGIN + 12);
                c.lineTo(PAGE_W - MARGIN, MARGIN + 12);
                c.stroke();
                String foot = "Page " + (i + 1) + " of " + n;
                c.beginText();
                c.setFont(regular, 9);
                c.setNonStrokingColor(new Color(0x57, 0x60, 0x6A));
                c.newLineAtOffset(PAGE_W - MARGIN - width(regular, 9, foot), MARGIN);
                c.showText(foot);
                c.endText();
                c.beginText();
                c.setFont(regular, 9);
                c.newLineAtOffset(MARGIN, MARGIN);
                c.showText(safe(regular, header));
                c.endText();
            }
        }
    }

    @Override public void close() throws IOException {
        if (cs != null) cs.close();
        doc.close();
    }
}
