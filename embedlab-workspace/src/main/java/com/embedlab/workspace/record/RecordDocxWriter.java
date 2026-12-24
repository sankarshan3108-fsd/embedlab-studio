package com.embedlab.workspace.record;

import com.embedlab.workspace.record.RecordDocument.Block;
import com.embedlab.workspace.record.RecordDocument.Cell;
import com.embedlab.workspace.record.RecordDocument.Run;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/**
 * Writes a {@link RecordDocument} as a Word document (.docx, Office Open XML) with the same structure as the PDF:
 * A4, double page border, header and footer with "Page X of N" fields, Times New Roman body text, Roman-numeral
 * headings, light-blue table headers. Plain WordprocessingML written directly — no extra library. (The optional
 * watermark is printed in the PDF only.)
 */
public final class RecordDocxWriter {

    private static final int TEXT_TWIPS = 11906 - 2 * 1240;            // A4 width minus left/right margins
    private final RecordDocument doc;
    private final StringBuilder body = new StringBuilder();
    private final List<byte[]> images = new ArrayList<>();

    private RecordDocxWriter(RecordDocument doc) { this.doc = doc; }

    public static byte[] write(RecordDocument doc) throws IOException {
        RecordDocxWriter w = new RecordDocxWriter(doc);
        for (Block b : doc.blocks) w.block(b);
        return w.zip();
    }

    // ================================================================== XML helpers

    static String esc(String s) {
        StringBuilder sb = new StringBuilder();
        for (char c : s.toCharArray()) {
            switch (c) {
                case '&' -> sb.append("&amp;");
                case '<' -> sb.append("&lt;");
                case '>' -> sb.append("&gt;");
                case '"' -> sb.append("&quot;");
                default -> { if (c >= 0x20 || c == '\t') sb.append(c); }
            }
        }
        return sb.toString();
    }

    private static String run(Run r, int halfPoints) {
        StringBuilder sb = new StringBuilder("<w:r><w:rPr>");
        if (r.bold()) sb.append("<w:b/>");
        if (r.italic()) sb.append("<w:i/>");
        if (r.underline()) sb.append("<w:u w:val=\"single\"/>");
        if (halfPoints > 0) sb.append("<w:sz w:val=\"").append(halfPoints).append("\"/><w:szCs w:val=\"").append(halfPoints).append("\"/>");
        sb.append("</w:rPr><w:t xml:space=\"preserve\">").append(esc(r.text())).append("</w:t></w:r>");
        return sb.toString();
    }

    private static String runs(List<Run> rs, int hp) {
        StringBuilder sb = new StringBuilder();
        for (Run r : rs) sb.append(run(r, hp));
        return sb.toString();
    }

    private void para(String pPr, String content) { body.append("<w:p><w:pPr>").append(pPr).append("</w:pPr>").append(content).append("</w:p>"); }

    private static String spacing(int before, int after) { return "<w:spacing w:before=\"" + before + "\" w:after=\"" + after + "\"/>"; }

    // ================================================================== blocks

    private void block(Block b) {
        switch (b) {
            case RecordDocument.Title t -> {
                para("<w:tabs><w:tab w:val=\"right\" w:pos=\"" + TEXT_TWIPS + "\"/></w:tabs>" + spacing(120, 60),
                        run(Run.bold("Practicum No." + (t.practicumNo().isBlank() ? "……" : t.practicumNo())), 25) + "<w:r><w:tab/></w:r>"
                                + run(Run.bold("Date:" + (t.date().isBlank() ? "……….." : t.date())), 25));
                para("<w:jc w:val=\"center\"/>" + spacing(0, 160), run(new Run(t.title(), true, false, true), 25));
            }
            case RecordDocument.Heading h -> para("<w:keepNext/><w:tabs><w:tab w:val=\"left\" w:pos=\"680\"/></w:tabs>" + spacing(200, 80),
                    run(Run.bold(h.numeral()), 24) + "<w:r><w:tab/></w:r>" + run(Run.bold(h.text()), 24)
                            + (h.hint().isBlank() ? "" : run(Run.plain(" "), 24) + run(Run.italic(h.hint()), 15)));
            case RecordDocument.Para p -> para("<w:jc w:val=\"both\"/>" + spacing(0, 80) + indent(p.indent() * 360, 0), runs(p.runs(), 23));
            case RecordDocument.ListBlock l -> {
                int n = 1;
                for (List<Run> item : l.items()) {
                    String marker = switch (l.kind()) { case BULLET -> "•"; case ALPHA -> (char) ('a' + n - 1) + ")"; case NUMBER -> n + "."; };
                    int left = l.indent() * 360 + 400;
                    para("<w:jc w:val=\"both\"/>" + spacing(0, 40) + indent(left, 400) + "<w:tabs><w:tab w:val=\"left\" w:pos=\"" + left + "\"/></w:tabs>",
                            run(Run.plain(marker), 23) + "<w:r><w:tab/></w:r>" + runs(item, 23));
                    n++;
                }
            }
            case RecordDocument.Table t -> table(t);
            case RecordDocument.Image im -> image(im);
            case RecordDocument.Listing l -> {
                if (!l.title().isBlank()) para("<w:keepNext/>" + spacing(160, 60), run(Run.bold(l.title()), 23));
                for (String line : l.code().replace("\r", "").split("\n", -1))
                    para(spacing(0, 0) + indent(600, 0), "<w:r><w:rPr><w:rFonts w:ascii=\"Courier New\" w:hAnsi=\"Courier New\" w:cs=\"Courier New\"/>"
                            + "<w:sz w:val=\"18\"/></w:rPr><w:t xml:space=\"preserve\">" + esc(line.replace("\t", "    ")) + "</w:t></w:r>");
                para(spacing(0, 80), "");
            }
            case RecordDocument.Dotted d -> {
                for (int i = 0; i < d.lines(); i++)
                    para(indent(600, 0) + spacing(80, 80) + "<w:tabs><w:tab w:val=\"right\" w:leader=\"dot\" w:pos=\"" + TEXT_TWIPS + "\"/></w:tabs>", "<w:r><w:tab/></w:r>");
            }
            case RecordDocument.Note n -> para("<w:jc w:val=\"both\"/>" + spacing(0, 60) + indent(360, 0), runs(n.runs(), 17));
            case RecordDocument.SubHeading s -> para("<w:keepNext/>" + spacing(160, 60), run(new Run(s.text(), true, s.italic(), false), 23));
            case RecordDocument.EndMarker e -> para("<w:jc w:val=\"center\"/>" + spacing(120, 0), run(Run.bold("********"), 23));
        }
    }

    private static String indent(int left, int hanging) {
        return left == 0 && hanging == 0 ? "" : "<w:ind w:left=\"" + left + "\"" + (hanging > 0 ? " w:hanging=\"" + hanging + "\"" : "") + "/>";
    }

    private void table(RecordDocument.Table t) {
        int cols = t.widths().length;
        double sum = 0;
        for (double w : t.widths()) sum += w;
        int[] tw = new int[cols];
        for (int i = 0; i < cols; i++) tw[i] = (int) Math.round(t.widths()[i] / sum * TEXT_TWIPS);
        StringBuilder sb = new StringBuilder("<w:tbl><w:tblPr><w:tblW w:w=\"" + TEXT_TWIPS + "\" w:type=\"dxa\"/><w:tblBorders>");
        for (String side : new String[]{"top", "left", "bottom", "right", "insideH", "insideV"})
            sb.append("<w:").append(side).append(" w:val=\"single\" w:sz=\"4\" w:space=\"0\" w:color=\"606060\"/>");
        sb.append("</w:tblBorders><w:tblLayout w:type=\"fixed\"/><w:tblCellMar><w:left w:w=\"70\" w:type=\"dxa\"/><w:right w:w=\"70\" w:type=\"dxa\"/></w:tblCellMar></w:tblPr><w:tblGrid>");
        for (int w : tw) sb.append("<w:gridCol w:w=\"").append(w).append("\"/>");
        sb.append("</w:tblGrid>");
        // header rows: spans via gridSpan and vMerge
        int nRows = t.header().size();
        int[][] cont = new int[nRows][cols];                          // >0: covered by a row-span from above (value = colspan)
        for (int r = 0; r < nRows; r++) {
            sb.append("<w:tr><w:trPr><w:tblHeader/></w:trPr>");
            int c = 0;
            List<Cell> cells = t.header().get(r);
            int k = 0;
            while (c < cols) {
                if (cont[r][c] > 0) {
                    int span = cont[r][c];
                    sb.append(tc(sum(tw, c, span), span, "continue", "", true, true, true));
                    c += span;
                    continue;
                }
                if (k >= cells.size()) break;
                Cell cell = cells.get(k++);
                int span = Math.max(1, cell.colspan());
                if (cell.rowspan() > 1) for (int rr = 1; rr < cell.rowspan() && r + rr < nRows; rr++) cont[r + rr][c] = span;
                sb.append(tc(sum(tw, c, span), span, cell.rowspan() > 1 ? "restart" : "", cell.text(), true, true, true));
                c += span;
            }
            sb.append("</w:tr>");
        }
        boolean[] centred = new boolean[cols];
        java.util.Arrays.fill(centred, true);
        for (int r = 0; r < t.rows().size(); r++) {
            if (t.sectionRows().contains(r)) continue;
            int c = 0;
            for (Cell cell : t.rows().get(r)) {
                String v = cell.text().strip();
                if (c < cols && !v.isEmpty() && !(v.length() <= 8 && v.matches("[0-9.]+( Nos?[.])?"))) centred[c] = false;
                c += Math.max(1, cell.colspan());
            }
        }
        for (int r = 0; r < t.rows().size(); r++) {
            sb.append("<w:tr><w:trPr><w:cantSplit/></w:trPr>");
            List<Cell> row = t.rows().get(r);
            if (t.sectionRows().contains(r)) sb.append(tc(TEXT_TWIPS, cols, "", row.get(0).text(), true, false, false));
            else {
                int c = 0;
                for (Cell cell : row) {
                    int span = Math.max(1, cell.colspan());
                    sb.append(tc(sum(tw, c, span), span, "", cell.text(), cell.bold(), false, c < cols && centred[c]));
                    c += span;
                }
            }
            sb.append("</w:tr>");
        }
        sb.append("</w:tbl>");
        body.append(sb);
        para(spacing(0, 120), "");
    }

    private static int sum(int[] tw, int from, int span) {
        int s = 0;
        for (int i = from; i < Math.min(tw.length, from + span); i++) s += tw[i];
        return s;
    }

    private static String tc(int width, int span, String vMerge, String text, boolean bold, boolean shade, boolean center) {
        StringBuilder sb = new StringBuilder("<w:tc><w:tcPr><w:tcW w:w=\"" + width + "\" w:type=\"dxa\"/>");
        if (span > 1) sb.append("<w:gridSpan w:val=\"").append(span).append("\"/>");
        if (!vMerge.isEmpty()) sb.append(vMerge.equals("restart") ? "<w:vMerge w:val=\"restart\"/>" : "<w:vMerge/>");
        if (shade) sb.append("<w:shd w:val=\"clear\" w:color=\"auto\" w:fill=\"DCE6F2\"/>");
        sb.append("<w:vAlign w:val=\"center\"/></w:tcPr><w:p><w:pPr>").append(spacing(30, 30));
        if (center) sb.append("<w:jc w:val=\"center\"/>");
        sb.append("</w:pPr>");
        if (!text.isEmpty()) sb.append(run(bold ? Run.bold(text) : Run.plain(text), 21));
        sb.append("</w:p></w:tc>");
        return sb.toString();
    }

    private void image(RecordDocument.Image im) {
        images.add(im.png());
        int id = images.size();
        int[] px = pngSize(im.png());
        long maxW = (long) TEXT_TWIPS * 635, maxH = 380L * 12700;      // twips → EMU (635), points → EMU (12700)
        double s = Math.min(Math.min((double) maxW / (px[0] * 9525.0), (double) maxH / (px[1] * 9525.0)), 1.2);
        long cx = Math.round(px[0] * 9525.0 * s), cy = Math.round(px[1] * 9525.0 * s);
        String drawing = "<w:r><w:drawing><wp:inline distT=\"0\" distB=\"0\" distL=\"0\" distR=\"0\"><wp:extent cx=\"" + cx + "\" cy=\"" + cy + "\"/>"
                + "<wp:docPr id=\"" + id + "\" name=\"Figure " + id + "\"/><a:graphic xmlns:a=\"http://schemas.openxmlformats.org/drawingml/2006/main\">"
                + "<a:graphicData uri=\"http://schemas.openxmlformats.org/drawingml/2006/picture\"><pic:pic xmlns:pic=\"http://schemas.openxmlformats.org/drawingml/2006/picture\">"
                + "<pic:nvPicPr><pic:cNvPr id=\"" + id + "\" name=\"image" + id + ".png\"/><pic:cNvPicPr/></pic:nvPicPr><pic:blipFill><a:blip r:embed=\"rIdImg" + id + "\"/>"
                + "<a:stretch><a:fillRect/></a:stretch></pic:blipFill><pic:spPr><a:xfrm><a:off x=\"0\" y=\"0\"/><a:ext cx=\"" + cx + "\" cy=\"" + cy + "\"/></a:xfrm>"
                + "<a:prstGeom prst=\"rect\"><a:avLst/></a:prstGeom></pic:spPr></pic:pic></a:graphicData></a:graphic></wp:inline></w:drawing></w:r>";
        para("<w:jc w:val=\"center\"/>" + spacing(60, 60), drawing);
        para("<w:jc w:val=\"center\"/>" + spacing(0, 160), run(Run.italic(im.caption()), 23));
    }

    /** Width and height from a PNG's IHDR chunk (fallback 800 × 500). */
    static int[] pngSize(byte[] png) {
        if (png.length > 24 && png[1] == 'P' && png[2] == 'N' && png[3] == 'G') {
            int w = ((png[16] & 0xFF) << 24) | ((png[17] & 0xFF) << 16) | ((png[18] & 0xFF) << 8) | (png[19] & 0xFF);
            int h = ((png[20] & 0xFF) << 24) | ((png[21] & 0xFF) << 16) | ((png[22] & 0xFF) << 8) | (png[23] & 0xFF);
            if (w > 0 && h > 0) return new int[]{w, h};
        }
        return new int[]{800, 500};
    }

    // ================================================================== package parts

    private static final String NS = "xmlns:w=\"http://schemas.openxmlformats.org/wordprocessingml/2006/main\" "
            + "xmlns:r=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships\" "
            + "xmlns:wp=\"http://schemas.openxmlformats.org/drawingml/2006/wordprocessingDrawing\"";

    private String headerXml() {
        return "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?><w:hdr " + NS + "><w:p><w:pPr><w:tabs><w:tab w:val=\"right\" w:pos=\"" + TEXT_TWIPS
                + "\"/></w:tabs></w:pPr>" + run(Run.plain(doc.meta.headerLeft()), 19) + "<w:r><w:tab/></w:r>" + run(Run.plain(doc.meta.headerRight()), 19) + "</w:p></w:hdr>";
    }

    private static String field(String instr) {
        return "<w:r><w:rPr><w:b/><w:sz w:val=\"19\"/></w:rPr><w:fldChar w:fldCharType=\"begin\"/></w:r><w:r><w:rPr><w:b/><w:sz w:val=\"19\"/></w:rPr><w:instrText xml:space=\"preserve\"> "
                + instr + " </w:instrText></w:r><w:r><w:rPr><w:b/><w:sz w:val=\"19\"/></w:rPr><w:fldChar w:fldCharType=\"separate\"/></w:r><w:r><w:rPr><w:b/><w:sz w:val=\"19\"/></w:rPr>"
                + "<w:t>1</w:t></w:r><w:r><w:rPr><w:b/><w:sz w:val=\"19\"/></w:rPr><w:fldChar w:fldCharType=\"end\"/></w:r>";
    }

    private String footerXml() {
        return "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?><w:ftr " + NS + "><w:p><w:pPr><w:tabs><w:tab w:val=\"right\" w:pos=\"" + TEXT_TWIPS
                + "\"/></w:tabs></w:pPr>" + run(Run.plain(doc.meta.footerLeft()), 19) + "<w:r><w:tab/></w:r>" + run(Run.plain("Page "), 19) + field("PAGE")
                + run(Run.plain(" of "), 19) + field("NUMPAGES") + "</w:p></w:ftr>";
    }

    private String documentXml() {
        return "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?><w:document " + NS + "><w:body>" + body
                + "<w:sectPr><w:headerReference w:type=\"default\" r:id=\"rIdHdr\"/><w:footerReference w:type=\"default\" r:id=\"rIdFtr\"/>"
                + "<w:pgSz w:w=\"11906\" w:h=\"16838\"/><w:pgMar w:top=\"1440\" w:right=\"1240\" w:bottom=\"1440\" w:left=\"1240\" w:header=\"700\" w:footer=\"600\" w:gutter=\"0\"/>"
                + "<w:pgBorders w:offsetFrom=\"page\"><w:top w:val=\"double\" w:sz=\"6\" w:space=\"22\" w:color=\"404040\"/><w:left w:val=\"double\" w:sz=\"6\" w:space=\"22\" w:color=\"404040\"/>"
                + "<w:bottom w:val=\"double\" w:sz=\"6\" w:space=\"22\" w:color=\"404040\"/><w:right w:val=\"double\" w:sz=\"6\" w:space=\"22\" w:color=\"404040\"/></w:pgBorders>"
                + "</w:sectPr></w:body></w:document>";
    }

    private static final String STYLES = "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?><w:styles xmlns:w=\"http://schemas.openxmlformats.org/wordprocessingml/2006/main\">"
            + "<w:docDefaults><w:rPrDefault><w:rPr><w:rFonts w:ascii=\"Times New Roman\" w:hAnsi=\"Times New Roman\" w:cs=\"Times New Roman\" w:eastAsia=\"Times New Roman\"/>"
            + "<w:sz w:val=\"23\"/><w:szCs w:val=\"23\"/><w:lang w:val=\"en-IN\"/></w:rPr></w:rPrDefault><w:pPrDefault><w:pPr><w:spacing w:after=\"80\" w:line=\"264\" w:lineRule=\"auto\"/></w:pPr></w:pPrDefault></w:docDefaults>"
            + "<w:style w:type=\"paragraph\" w:default=\"1\" w:styleId=\"Normal\"><w:name w:val=\"Normal\"/></w:style></w:styles>";

    private byte[] zip() throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (ZipOutputStream z = new ZipOutputStream(bytes)) {
            put(z, "[Content_Types].xml", "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?><Types xmlns=\"http://schemas.openxmlformats.org/package/2006/content-types\">"
                    + "<Default Extension=\"rels\" ContentType=\"application/vnd.openxmlformats-package.relationships+xml\"/><Default Extension=\"xml\" ContentType=\"application/xml\"/>"
                    + "<Default Extension=\"png\" ContentType=\"image/png\"/>"
                    + "<Override PartName=\"/word/document.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.wordprocessingml.document.main+xml\"/>"
                    + "<Override PartName=\"/word/styles.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.wordprocessingml.styles+xml\"/>"
                    + "<Override PartName=\"/word/settings.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.wordprocessingml.settings+xml\"/>"
                    + "<Override PartName=\"/word/header1.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.wordprocessingml.header+xml\"/>"
                    + "<Override PartName=\"/word/footer1.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.wordprocessingml.footer+xml\"/>"
                    + "<Override PartName=\"/docProps/core.xml\" ContentType=\"application/vnd.openxmlformats-package.core-properties+xml\"/></Types>");
            put(z, "_rels/.rels", "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?><Relationships xmlns=\"http://schemas.openxmlformats.org/package/2006/relationships\">"
                    + "<Relationship Id=\"rId1\" Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument\" Target=\"word/document.xml\"/>"
                    + "<Relationship Id=\"rId2\" Type=\"http://schemas.openxmlformats.org/package/2006/relationships/metadata/core-properties\" Target=\"docProps/core.xml\"/></Relationships>");
            put(z, "docProps/core.xml", "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?><cp:coreProperties xmlns:cp=\"http://schemas.openxmlformats.org/package/2006/metadata/core-properties\" "
                    + "xmlns:dc=\"http://purl.org/dc/elements/1.1/\"><dc:title>Practicum record</dc:title><dc:creator>" + esc(doc.meta.studentName()) + "</dc:creator></cp:coreProperties>");
            StringBuilder rels = new StringBuilder("<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?><Relationships xmlns=\"http://schemas.openxmlformats.org/package/2006/relationships\">"
                    + "<Relationship Id=\"rIdStyles\" Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/styles\" Target=\"styles.xml\"/>"
                    + "<Relationship Id=\"rIdSettings\" Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/settings\" Target=\"settings.xml\"/>"
                    + "<Relationship Id=\"rIdHdr\" Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/header\" Target=\"header1.xml\"/>"
                    + "<Relationship Id=\"rIdFtr\" Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/footer\" Target=\"footer1.xml\"/>");
            for (int i = 1; i <= images.size(); i++)
                rels.append("<Relationship Id=\"rIdImg").append(i).append("\" Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/image\" Target=\"media/image")
                        .append(i).append(".png\"/>");
            rels.append("</Relationships>");
            put(z, "word/_rels/document.xml.rels", rels.toString());
            put(z, "word/document.xml", documentXml());
            put(z, "word/styles.xml", STYLES);
            put(z, "word/settings.xml", "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?><w:settings xmlns:w=\"http://schemas.openxmlformats.org/wordprocessingml/2006/main\">"
                    + "<w:updateFields w:val=\"true\"/><w:defaultTabStop w:val=\"720\"/></w:settings>");
            put(z, "word/header1.xml", headerXml());
            put(z, "word/footer1.xml", footerXml());
            for (int i = 0; i < images.size(); i++) {
                z.putNextEntry(new ZipEntry("word/media/image" + (i + 1) + ".png"));
                z.write(images.get(i));
                z.closeEntry();
            }
        }
        return bytes.toByteArray();
    }

    private static void put(ZipOutputStream z, String name, String xml) throws IOException {
        z.putNextEntry(new ZipEntry(name));
        z.write(xml.getBytes(StandardCharsets.UTF_8));
        z.closeEntry();
    }
}
