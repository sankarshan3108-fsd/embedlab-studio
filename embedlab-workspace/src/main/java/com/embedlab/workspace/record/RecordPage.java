package com.embedlab.workspace.record;

import java.io.IOException;
import java.io.InputStream;

/**
 * Page setup of the OBCFC practicum record, measured from the reference practicum manual and shared by the PDF and
 * DOCX writers: A4, margins top 1.83 / bottom 1.62 / left 2.25 / right 1.50 cm, header 0.96 cm, footer 1.29 cm, a
 * double 0.5 pt black page border 24 pt from the page edge, and the watermark 15.50 × 14.95 cm with its left edge
 * 2.89 cm from the page edge, centred vertically, behind everything.
 */
public final class RecordPage {
    private RecordPage() {}

    static final double PT_PER_CM = 72 / 2.54;
    static final double TOP_CM = 1.83, BOTTOM_CM = 1.62, LEFT_CM = 2.25, RIGHT_CM = 1.50, HEADER_CM = 0.96, FOOTER_CM = 1.29;
    /** Paragraph indents of the reference body text (text runs from x = 70.9 pt to 541.4 pt). */
    static final double INDENT_LEFT_CM = 0.25, INDENT_RIGHT_CM = 0.40;
    /** Page border: offset of its outer edge from the page edge, and Word's w:sz in eighths of a point (4 = 0.5 pt). */
    static final float BORDER_SPACE_PT = 24;
    static final int BORDER_SZ = 4;
    /** Watermark box in EMU (12700 per point): size and left offset from the page edge; vertically centred. */
    static final long WM_CX = 5581611, WM_CY = 5383423, WM_X = 1039615;
    static final double EMU_PER_PT = 12700;

    static float pt(double cm) { return (float) (cm * PT_PER_CM); }

    static int twips(double cm) { return (int) Math.round(cm * PT_PER_CM * 20); }

    /**
     * Where an image of {@code w × h} pixels goes inside the watermark box (points: x, width, height): fitted, keeping
     * its aspect ratio, and centred in the box. The bundled image has the box's aspect ratio, so it fills it exactly.
     */
    static double[] watermarkFit(int w, int h) {
        double bw = WM_CX / EMU_PER_PT, bh = WM_CY / EMU_PER_PT, bx = WM_X / EMU_PER_PT;
        if (w <= 0 || h <= 0) return new double[]{bx, bw, bh};
        double s = Math.min(bw / w, bh / h), iw = w * s, ih = h * s;
        if (Math.abs(iw - bw) < 0.5 && Math.abs(ih - bh) < 0.5) return new double[]{bx, bw, bh};
        return new double[]{bx + (bw - iw) / 2, iw, ih};
    }

    /** The bundled Karunya watermark (the original image from the reference practicum manual, unchanged). */
    public static byte[] defaultWatermark() {
        try (InputStream in = RecordPage.class.getResourceAsStream("/com/embedlab/record/karunya_watermark.jpeg")) {
            return in == null ? null : in.readAllBytes();
        } catch (IOException e) {
            return null;
        }
    }

    /** Pixel size of a PNG or JPEG (null when unknown). */
    static int[] imageSize(byte[] img) {
        if (img == null || img.length < 24) return null;
        if ((img[0] & 0xFF) == 0x89 && img[1] == 'P') return RecordDocxWriter.pngSize(img);
        if ((img[0] & 0xFF) == 0xFF && (img[1] & 0xFF) == 0xD8) {
            int i = 2;
            while (i + 9 < img.length) {
                if ((img[i] & 0xFF) != 0xFF) { i++; continue; }
                int m = img[i + 1] & 0xFF;
                int len = ((img[i + 2] & 0xFF) << 8) | (img[i + 3] & 0xFF);
                if (m >= 0xC0 && m <= 0xCF && m != 0xC4 && m != 0xC8 && m != 0xCC)
                    return new int[]{((img[i + 7] & 0xFF) << 8) | (img[i + 8] & 0xFF), ((img[i + 5] & 0xFF) << 8) | (img[i + 6] & 0xFF)};
                i += 2 + len;
            }
        }
        return null;
    }

    /** True for JPEG data (the DOCX stores it as .jpeg, otherwise .png). */
    static boolean isJpeg(byte[] img) { return img != null && img.length > 2 && (img[0] & 0xFF) == 0xFF && (img[1] & 0xFF) == 0xD8; }
}
