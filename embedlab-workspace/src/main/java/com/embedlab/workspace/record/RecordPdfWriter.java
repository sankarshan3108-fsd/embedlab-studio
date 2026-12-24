package com.embedlab.workspace.record;

import com.embedlab.workspace.record.RecordDocument.Block;
import com.embedlab.workspace.record.RecordDocument.Cell;
import com.embedlab.workspace.record.RecordDocument.Run;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.font.PDFont;
import org.apache.pdfbox.pdmodel.font.PDType0Font;
import org.apache.pdfbox.pdmodel.graphics.image.PDImageXObject;

import java.awt.Color;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Writes a {@link RecordDocument} as a PDF in the OBCFC practicum layout (page setup in {@link RecordPage}): A4, double-line page border, header
 * "OBCFC - Practicum Manual (2026-27)" / division, footer institution / "Page X of N", Tinos (metric-compatible with
 * Times New Roman) 11 pt justified body text, Roman-numeral bold headings with small italic hints, light-blue table
 * headers, IBM Plex Mono listings without a background box, dotted lines for empty sections.
 */
public final class RecordPdfWriter {

    static final float W = PDRectangle.A4.getWidth(), H = PDRectangle.A4.getHeight();
    /** Text box: the margins of {@link RecordPage} plus the reference's paragraph indents (x 70.9 … 541.4 pt). */
    static final float LEFT = RecordPage.pt(RecordPage.LEFT_CM + RecordPage.INDENT_LEFT_CM),
            RIGHT = W - RecordPage.pt(RecordPage.RIGHT_CM + RecordPage.INDENT_RIGHT_CM);
    /** First baseline 66.8 pt below the top edge (1.83 cm margin + line ascent), as in the reference. */
    static final float TOP = H - RecordPage.pt(RecordPage.TOP_CM) - 3.9f;
    /** Lowest text: the 1.62 cm bottom margin, raised to clear the footer line as Word does. */
    static final float BOTTOM = Math.max(RecordPage.pt(RecordPage.BOTTOM_CM), 47f);
    /** Times New Roman 11 pt, single spacing (1.15 × size). */
    static final float BODY = 11f, LEAD = 12.65f;
    /** Header and footer: 8 pt; baselines 35.5 pt from the top and 39.5 pt from the bottom; right text ends at 536.9 pt. */
    static final float HF = 8f, HEADER_BASE = H - 35.5f, FOOTER_BASE = 39.5f, HF_RIGHT = 536.9f;
    static final Color TEXT = Color.BLACK, HEAD_FILL = new Color(0xDC, 0xE6, 0xF2), MUTED = new Color(0x33, 0x33, 0x33);

    private final RecordDocument doc;
    private final PDDocument pdf = new PDDocument();
    private PDFont reg, bold, ital, boldItal, mono;
    private PDPageContentStream cs;
    private float y;
    private PDImageXObject watermark;
    private final Map<PDFont, Map<Integer, Boolean>> glyphCache = new HashMap<>();

    private RecordPdfWriter(RecordDocument doc) { this.doc = doc; }

    /** The PDF file as bytes. */
    public static byte[] write(RecordDocument doc) throws IOException {
        RecordPdfWriter w = new RecordPdfWriter(doc);
        return w.render();
    }

    private PDFont font(String file) throws IOException {
        try (InputStream in = RecordPdfWriter.class.getResourceAsStream("/com/embedlab/fonts/" + file)) {
            if (in == null) throw new IOException("Font " + file + " is missing");
            return PDType0Font.load(pdf, in);
        }
    }

    private byte[] render() throws IOException {
        reg = font("Tinos-Regular.ttf");
        bold = font("Tinos-Bold.ttf");
        ital = font("Tinos-Italic.ttf");
        boldItal = font("Tinos-BoldItalic.ttf");
        mono = font("IBMPlexMono-Regular.ttf");
        if (doc.meta.watermark() != null && doc.meta.watermark().length > 0) {
            try { watermark = PDImageXObject.createFromByteArray(pdf, doc.meta.watermark(), "watermark"); } catch (IOException e) { watermark = null; }
        }
        newPage();
        for (Block b : doc.blocks) block(b);
        cs.close();
        footers();
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        pdf.save(out);
        pdf.close();
        return out.toByteArray();
    }

    // ================================================================== pages

    private void newPage() throws IOException {
        if (cs != null) cs.close();
        PDPage page = new PDPage(PDRectangle.A4);
        pdf.addPage(page);
        cs = new PDPageContentStream(pdf, page);
        if (watermark != null) {                                      // first, so it lies behind text, tables and border
            double[] f = RecordPage.watermarkFit(watermark.getWidth(), watermark.getHeight());
            cs.drawImage(watermark, (float) f[0], (float) ((H - f[2]) / 2), (float) f[1], (float) f[2]);   // image as is: no opacity change
        }
        // double 0.5 pt border, outer edge 24 pt from the page edge: Word draws it as 0.48 pt line, 0.48 pt gap, 0.48 pt line
        float o = RecordPage.BORDER_SPACE_PT, lw = 0.48f;
        cs.setStrokingColor(Color.BLACK);
        cs.setLineWidth(lw);
        for (float inset : new float[]{o + lw / 2, o + 2.5f * lw}) {
            cs.addRect(inset, inset, W - 2 * inset, H - 2 * inset);
            cs.stroke();
        }
        text(reg, HF, LEFT, HEADER_BASE, doc.meta.headerLeft(), MUTED);
        text(reg, HF, HF_RIGHT - width(reg, HF, doc.meta.headerRight()), HEADER_BASE, doc.meta.headerRight(), MUTED);
        y = TOP;
    }

    /** Footer on every page: institution left, "Page X of N" right (second pass, when N is known). */
    private void footers() throws IOException {
        int n = pdf.getNumberOfPages();
        for (int i = 0; i < n; i++) {
            try (PDPageContentStream c = new PDPageContentStream(pdf, pdf.getPage(i), PDPageContentStream.AppendMode.APPEND, true, true)) {
                PDPageContentStream saved = cs;
                cs = c;
                text(reg, HF, LEFT, FOOTER_BASE, doc.meta.footerLeft(), MUTED);
                String num = String.valueOf(i + 1), tot = String.valueOf(n);
                float wTot = width(reg, HF, "Page ") + width(bold, HF, num) + width(reg, HF, " of ") + width(bold, HF, tot);
                float x = HF_RIGHT - wTot;
                text(reg, HF, x, FOOTER_BASE, "Page ", MUTED);
                x += width(reg, HF, "Page ");
                text(bold, HF, x, FOOTER_BASE, num, MUTED);
                x += width(bold, HF, num);
                text(reg, HF, x, FOOTER_BASE, " of ", MUTED);
                x += width(reg, HF, " of ");
                text(bold, HF, x, FOOTER_BASE, tot, MUTED);
                cs = saved;
            }
        }
    }

    private void need(float h) throws IOException { if (y - h < BOTTOM) newPage(); }

    // ================================================================== text primitives

    /** Characters the font cannot draw are replaced by close ASCII equivalents. */
    private String safe(PDFont f, String s) {
        StringBuilder sb = new StringBuilder();
        Map<Integer, Boolean> cache = glyphCache.computeIfAbsent(f, k -> new HashMap<>());
        s.codePoints().forEach(cp -> {
            boolean ok = cache.computeIfAbsent(cp, c -> {
                try { f.encode(new String(Character.toChars(c))); return true; } catch (Exception e) { return false; }
            });
            if (ok) sb.appendCodePoint(cp);
            else sb.append(switch (cp) {
                case 0x2192 -> "->"; case 0x2190 -> "<-"; case 0x2194 -> "<->"; case 0x2248 -> "~"; case 0x2264 -> "<="; case 0x2265 -> ">=";
                case 0x2212 -> "-"; case 0x00D7 -> "x"; case 0x2713 -> "v"; case 0x2717 -> "x"; case 0x2022 -> "*"; case 0x221A -> "sqrt";
                case 0x2018, 0x2019 -> "'"; case 0x201C, 0x201D -> "\""; case 0x2013, 0x2014 -> "-"; case 0x2026 -> "..."; case 0x00B5 -> "u";
                case '\t' -> "    ";
                default -> "?";
            });
        });
        return sb.toString();
    }

    private float width(PDFont f, float size, String s) throws IOException {
        return f.getStringWidth(safe(f, s)) / 1000f * size;
    }

    private void text(PDFont f, float size, float x, float yy, String s, Color c) throws IOException {
        if (s == null || s.isEmpty()) return;
        cs.beginText();
        cs.setFont(f, size);
        cs.setNonStrokingColor(c);
        cs.newLineAtOffset(x, yy);
        cs.showText(safe(f, s));
        cs.endText();
    }

    private PDFont fontOf(Run r) {
        if (r.bold() && r.italic()) return boldItal;
        if (r.bold()) return bold;
        if (r.italic()) return ital;
        return reg;
    }

    /** A word with the style of the run it came from; {@code space} = a space follows it. */
    private record Word(String text, Run style, boolean space) {}

    private record Line(List<Word> words, float width, boolean last) {}

    private List<Line> wrap(List<Run> runs, float maxWidth, float size) throws IOException {
        List<Word> words = new ArrayList<>();
        for (Run r : runs) {
            String t = r.text().replace('\n', ' ');
            int i = 0, n = t.length();
            while (i < n) {
                if (t.charAt(i) == ' ') {                      // a space ends the previous word (also across runs)
                    if (!words.isEmpty() && !words.get(words.size() - 1).space()) {
                        Word last = words.remove(words.size() - 1);
                        words.add(new Word(last.text(), last.style(), true));
                    }
                    i++;
                    continue;
                }
                int j = i;
                while (j < n && t.charAt(j) != ' ') j++;
                words.add(new Word(t.substring(i, j), r, false));
                i = j;
            }
        }
        List<Line> lines = new ArrayList<>();
        List<Word> cur = new ArrayList<>();
        float cw = 0, space = width(reg, size, " ");
        for (Word w : words) {
            float ww = width(fontOf(w.style()), size, w.text());
            float add = (cur.isEmpty() ? 0 : (cur.get(cur.size() - 1).space() ? space : 0)) + ww;
            if (!cur.isEmpty() && cw + add > maxWidth) {
                lines.add(new Line(cur, cw, false));
                cur = new ArrayList<>();
                cw = 0;
                add = ww;
            }
            cur.add(w);
            cw += add;
        }
        if (!cur.isEmpty()) lines.add(new Line(cur, cw, true));
        return lines;
    }

    /** Draw wrapped runs at x with the given width; justified except the last line. Underlined runs get a rule. */
    private void paragraph(List<Run> runs, float x, float maxWidth, float size, float lead, boolean justify) throws IOException {
        float space = width(reg, size, " ");
        for (Line l : wrap(runs, maxWidth, size)) {
            need(lead);
            float gaps = 0;
            for (int i = 0; i < l.words().size() - 1; i++) if (l.words().get(i).space()) gaps++;
            float extra = justify && !l.last() && gaps > 0 ? (maxWidth - l.width()) / gaps : 0;
            float cx = x, base = y - size;
            for (int i = 0; i < l.words().size(); i++) {
                Word w = l.words().get(i);
                PDFont f = fontOf(w.style());
                float ww = width(f, size, w.text());
                text(f, size, cx, base, w.text(), TEXT);
                if (w.style().underline()) line(cx, base - 1.6f, cx + ww, base - 1.6f, 0.6f);
                cx += ww;
                if (w.space() && i < l.words().size() - 1) cx += space + extra;
            }
            y -= lead;
        }
    }

    private void line(float x1, float y1, float x2, float y2, float wdt) throws IOException {
        cs.setStrokingColor(TEXT);
        cs.setLineWidth(wdt);
        cs.moveTo(x1, y1);
        cs.lineTo(x2, y2);
        cs.stroke();
    }

    // ================================================================== blocks

    private void block(Block b) throws IOException {
        switch (b) {
            case RecordDocument.Title t -> title(t);
            case RecordDocument.Heading h -> heading(h);
            case RecordDocument.Para p -> { paragraph(p.runs(), LEFT + 18 * p.indent(), RIGHT - LEFT - 18 * p.indent(), BODY, LEAD, true); y -= 4; }
            case RecordDocument.ListBlock l -> list(l);
            case RecordDocument.Table t -> table(t);
            case RecordDocument.Image i -> image(i);
            case RecordDocument.Listing l -> listing(l);
            case RecordDocument.Dotted d -> dotted(d.lines());
            case RecordDocument.Note n -> { paragraph(n.runs(), LEFT + 18, RIGHT - LEFT - 18, 8.5f, 10.5f, true); y -= 3; }
            case RecordDocument.SubHeading s -> { y -= 6; need(LEAD * 2); text(s.italic() ? boldItal : bold, BODY, LEFT, y - BODY, s.text(), TEXT); y -= LEAD + 2; }
            case RecordDocument.EndMarker e -> { y -= 4; need(LEAD); float w = width(bold, BODY, "********"); text(bold, BODY, (LEFT + RIGHT - w) / 2, y - BODY, "********", TEXT); y -= LEAD; }
        }
    }

    private void title(RecordDocument.Title t) throws IOException {
        String no = "Practicum No." + (t.practicumNo().isBlank() ? "……" : t.practicumNo());
        String date = "Date:" + (t.date().isBlank() ? "……….." : t.date());
        text(bold, BODY, LEFT, y - BODY, no, TEXT);
        text(bold, BODY, RIGHT - width(bold, BODY, date), y - BODY, date, TEXT);
        y -= 12.8f;
        // bold, underlined title centred on the text box (wrapped if long)
        for (Line l : wrap(List.of(Run.bold(t.title())), RIGHT - LEFT - 40, BODY)) {
            StringBuilder sb = new StringBuilder();
            for (Word w : l.words()) sb.append(w.text()).append(w.space() ? " " : "");
            String s = sb.toString().strip();
            float w = width(bold, BODY, s), x = (LEFT + RIGHT - w) / 2;
            text(bold, BODY, x, y - BODY, s, TEXT);
            line(x, y - BODY - 1.7f, x + w, y - BODY - 1.7f, 1.08f);
            y -= LEAD;
        }
        y -= 5.6f;
    }

    private void heading(RecordDocument.Heading h) throws IOException {
        y -= 7;
        need(LEAD * 3);
        float size = BODY, base = y - size;
        text(bold, size, LEFT, base, h.numeral(), TEXT);
        float x = LEFT + 36;                                          // 0.5 in tab, as in the reference
        text(bold, size, x, base, h.text(), TEXT);
        if (!h.hint().isBlank()) {
            float hx = x + width(bold, size, h.text()) + 4;
            if (hx + width(ital, 7.5f, h.hint()) > RIGHT) { y -= LEAD; hx = x; base = y - size; }
            text(ital, 7.5f, hx, base, h.hint(), TEXT);
        }
        y -= 18.1f;                                                   // the next line's baseline 18.1 pt lower
    }

    private void list(RecordDocument.ListBlock l) throws IOException {
        float indent = LEFT + 18 * l.indent();
        int n = 1;
        for (List<Run> item : l.items()) {
            String marker = switch (l.kind()) {
                case BULLET -> "•";
                case ALPHA -> (char) ('a' + n - 1) + ")";
                case NUMBER -> n + ".";
            };
            need(LEAD);
            text(l.kind() == RecordDocument.ListKind.BULLET ? reg : reg, BODY, indent, y - BODY, marker, TEXT);
            float tx = indent + (l.kind() == RecordDocument.ListKind.BULLET ? 14 : 20);
            paragraph(item, tx, RIGHT - tx, BODY, LEAD, true);
            y -= 1;
            n++;
        }
        y -= 3;
    }

    private void dotted(int lines) throws IOException {
        String dot = ".";
        float dw = width(reg, BODY, dot);
        int count = (int) ((RIGHT - LEFT - 30) / (dw * 1.7f));
        for (int i = 0; i < lines; i++) {
            need(19);
            StringBuilder sb = new StringBuilder();
            for (int k = 0; k < count; k++) sb.append('.');
            float x = LEFT + 30;
            cs.beginText();
            cs.setFont(reg, BODY);
            cs.setNonStrokingColor(TEXT);
            cs.setCharacterSpacing(dw * 0.7f);
            cs.newLineAtOffset(x, y - BODY - 3);
            cs.showText(sb.toString());
            cs.setCharacterSpacing(0);
            cs.endText();
            y -= 19;
        }
        y -= 2;
    }

    private void image(RecordDocument.Image im) throws IOException {
        PDImageXObject img = PDImageXObject.createFromByteArray(pdf, im.png(), "schematic");
        float maxW = RIGHT - LEFT, maxH = 380;
        float s = Math.min(maxW / img.getWidth(), maxH / img.getHeight());
        s = Math.min(s, 1.2f);
        float w = img.getWidth() * s, h = img.getHeight() * s;
        need(h + 24);
        cs.drawImage(img, (LEFT + RIGHT - w) / 2, y - h, w, h);
        y -= h + 6;
        float cw = width(ital, BODY, im.caption());
        if (cw < RIGHT - LEFT) text(ital, BODY, (LEFT + RIGHT - cw) / 2, y - BODY, im.caption(), TEXT);
        else paragraph(List.of(Run.italic(im.caption())), LEFT, RIGHT - LEFT, BODY, LEAD, false);
        y -= LEAD + 6;
    }

    private void listing(RecordDocument.Listing l) throws IOException {
        if (!l.title().isBlank()) { y -= 6; need(LEAD * 3); text(bold, BODY, LEFT, y - BODY, l.title(), TEXT); y -= LEAD + 2; }
        float size = 9.4f, lead = 11.6f, x = LEFT + 30, maxW = RIGHT - x;
        int perLine = Math.max(20, (int) (maxW / width(mono, size, "M")));
        for (String raw : l.code().replace("\r", "").split("\n", -1)) {
            String s = raw.replace("\t", "    ");
            do {
                String part = s.length() > perLine ? s.substring(0, perLine) : s;
                s = s.length() > perLine ? "    " + s.substring(perLine) : "";
                need(lead);
                text(mono, size, x, y - size, part, TEXT);
                y -= lead;
            } while (!s.isEmpty());
        }
        y -= 6;
    }

    // ------------------------------------------------------------------ tables

    private static final float CELL = 10.4f, CELL_LEAD = 12.6f, PAD = 3.4f;

    private void table(RecordDocument.Table t) throws IOException {
        float total = RIGHT - LEFT, sum = 0;
        for (double w : t.widths()) sum += (float) w;
        int cols = t.widths().length;
        float[] cw = new float[cols], cx = new float[cols + 1];
        cx[0] = LEFT;
        for (int i = 0; i < cols; i++) { cw[i] = (float) (t.widths()[i] / sum * total); cx[i + 1] = cx[i] + cw[i]; }
        y -= 2;
        boolean[] centred = centredColumns(t, cols);
        drawHeader(t, cx);
        for (int r = 0; r < t.rows().size(); r++) {
            List<Cell> row = t.rows().get(r);
            boolean section = t.sectionRows().contains(r);
            float h = rowHeight(row, cx, section);
            if (y - h < BOTTOM) { newPage(); drawHeader(t, cx); }
            if (section) {
                cell(row.get(0), cx[0], cx[cols], y, h, null, true, false);
            } else {
                int c = 0;
                for (Cell cell : row) {
                    int span = Math.max(1, cell.colspan());
                    cell(cell, cx[c], cx[Math.min(cols, c + span)], y, h, null, cell.bold(), c < cols && centred[c]);
                    c += span;
                }
            }
            y -= h;
        }
        y -= 8;
    }

    /** A column is centred when every body value is a short number ("1", "6", "30") — S. No., marks, quantities. */
    private static boolean[] centredColumns(RecordDocument.Table t, int cols) {
        boolean[] c = new boolean[cols];
        java.util.Arrays.fill(c, true);
        for (int r = 0; r < t.rows().size(); r++) {
            if (t.sectionRows().contains(r)) continue;
            int i = 0;
            for (Cell cell : t.rows().get(r)) {
                String v = cell.text().strip();
                if (i < cols && !v.isEmpty() && !(v.length() <= 8 && v.matches("[0-9.]+( Nos?[.])?"))) c[i] = false;
                i += Math.max(1, cell.colspan());
            }
        }
        return c;
    }

    private float rowHeight(List<Cell> row, float[] cx, boolean section) throws IOException {
        float h = CELL_LEAD + 2 * PAD;
        int c = 0;
        int cols = cx.length - 1;
        for (Cell cell : row) {
            int span = section ? cols : Math.max(1, cell.colspan());
            float w = cx[Math.min(cols, c + span)] - cx[c] - 2 * PAD;
            int lines = Math.max(1, wrap(List.of(cell.bold() ? Run.bold(cell.text()) : Run.plain(cell.text())), w, CELL).size());
            h = Math.max(h, lines * CELL_LEAD + 2 * PAD);
            c += span;
        }
        return h;
    }

    /** Header rows with column/row spans, shaded light blue. */
    private void drawHeader(RecordDocument.Table t, float[] cx) throws IOException {
        int cols = cx.length - 1, nRows = t.header().size();
        boolean[][] taken = new boolean[nRows][cols];
        float[] heights = new float[nRows];
        for (int r = 0; r < nRows; r++) {
            int c = 0;
            float h = CELL_LEAD + 2 * PAD;
            for (Cell cell : t.header().get(r)) {
                while (c < cols && taken[r][c]) c++;
                int span = Math.max(1, cell.colspan());
                float w = cx[Math.min(cols, c + span)] - cx[c] - 2 * PAD;
                int lines = wrap(List.of(Run.bold(cell.text())), w, CELL).size();
                if (cell.rowspan() <= 1) h = Math.max(h, lines * CELL_LEAD + 2 * PAD);
                for (int k = 0; k < cell.rowspan() && r + k < nRows; k++) for (int j = c; j < Math.min(cols, c + span); j++) taken[r + k][j] = true;
                c += span;
            }
            heights[r] = h;
        }
        float totalH = 0;
        for (float h : heights) totalH += h;
        need(totalH + CELL_LEAD + 2 * PAD);
        taken = new boolean[nRows][cols];
        float top = y;
        for (int r = 0; r < nRows; r++) {
            int c = 0;
            for (Cell cell : t.header().get(r)) {
                while (c < cols && taken[r][c]) c++;
                int span = Math.max(1, cell.colspan()), rs = Math.max(1, cell.rowspan());
                float h = 0;
                for (int k = 0; k < rs && r + k < nRows; k++) h += heights[r + k];
                cell(cell, cx[c], cx[Math.min(cols, c + span)], top, h, HEAD_FILL, true, true);
                for (int k = 0; k < rs && r + k < nRows; k++) for (int j = c; j < Math.min(cols, c + span); j++) taken[r + k][j] = true;
                c += span;
            }
            top -= heights[r];
        }
        y = top;
    }

    private void cell(Cell cell, float x1, float x2, float top, float h, Color fill, boolean boldText, boolean center) throws IOException {
        if (fill != null) {
            cs.setNonStrokingColor(fill);
            cs.addRect(x1, top - h, x2 - x1, h);
            cs.fill();
        }
        cs.setStrokingColor(new Color(0x60, 0x60, 0x60));
        cs.setLineWidth(0.5f);
        cs.addRect(x1, top - h, x2 - x1, h);
        cs.stroke();
        PDFont f = boldText ? bold : reg;
        List<Line> lines = wrap(List.of(boldText ? Run.bold(cell.text()) : Run.plain(cell.text())), x2 - x1 - 2 * PAD, CELL);
        float textH = lines.size() * CELL_LEAD;
        float ty = top - (h - textH) / 2 - CELL;
        for (Line l : lines) {
            StringBuilder sb = new StringBuilder();
            for (Word w : l.words()) sb.append(w.text()).append(w.space() ? " " : "");
            String s = sb.toString().strip();
            float tw = width(f, CELL, s);
            float tx = center ? (x1 + x2 - tw) / 2 : x1 + PAD;
            text(f, CELL, tx, ty, s, TEXT);
            ty -= CELL_LEAD;
        }
    }
}
