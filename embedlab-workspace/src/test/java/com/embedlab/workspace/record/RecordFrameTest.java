package com.embedlab.workspace.record;

import com.embedlab.circuit.registry.ComponentRegistry;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.contentstream.PDFGraphicsStreamEngine;
import org.apache.pdfbox.cos.COSName;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.font.PDFont;
import org.apache.pdfbox.pdmodel.graphics.image.PDImage;
import org.apache.pdfbox.rendering.ImageType;
import org.apache.pdfbox.rendering.PDFRenderer;
import org.apache.pdfbox.rendering.PageDrawer;
import org.apache.pdfbox.rendering.PageDrawerParameters;
import org.apache.pdfbox.util.Matrix;
import org.apache.pdfbox.util.Vector;
import org.junit.jupiter.api.Test;

import javax.imageio.ImageIO;
import java.awt.geom.PathIterator;
import java.awt.geom.Point2D;
import java.awt.image.BufferedImage;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Golden-image test of the page frame against the reference practicum manual: page 1 of an exported record and page 1
 * of the reference PDF are rendered with only the frame — the watermark and the page border, no text, underlines or
 * tables — and must line up to within half a point. The reference PDF is not in the repository (university document),
 * so its frame is committed as src/test/resources/golden/reference-frame-page1.png; when docs/reference/ holds the PDF
 * the test renders it directly as well (-Dgolden.update=true rewrites the PNG from it).
 */
class RecordFrameTest {

    static final float DPI = 144;
    static final Path REFERENCE = Path.of("..", "docs", "reference", "Practicum_Manual_Reference.pdf");
    static final Path GOLDEN = Path.of("src", "test", "resources", "golden", "reference-frame-page1.png");

    /** Renders only images at least 300 pt wide and paths whose every point lies in the 30 pt band along the page edges. */
    static final class FrameRenderer extends PDFRenderer {
        FrameRenderer(PDDocument d) { super(d); }

        @Override protected PageDrawer createPageDrawer(PageDrawerParameters p) throws IOException {
            float w = p.getPage().getMediaBox().getWidth(), h = p.getPage().getMediaBox().getHeight();
            return new PageDrawer(p) {
                @Override protected void showFontGlyph(Matrix m, PDFont f, int code, Vector d) { }

                private boolean inBand() {
                    float[] c = new float[6];
                    boolean any = false;
                    for (PathIterator it = getLinePath().getPathIterator(null); !it.isDone(); it.next()) {
                        int t = it.currentSegment(c);
                        if (t == PathIterator.SEG_CLOSE) continue;
                        any = true;
                        double x = c[0], y = c[1];
                        if (x > 30 && x < w - 30 && y > 30 && y < h - 30) return false;
                    }
                    return any;
                }

                @Override public void fillPath(int rule) throws IOException { if (inBand()) super.fillPath(rule); else getLinePath().reset(); }
                @Override public void strokePath() throws IOException { if (inBand()) super.strokePath(); else getLinePath().reset(); }
                @Override public void fillAndStrokePath(int rule) throws IOException { if (inBand()) super.fillAndStrokePath(rule); else getLinePath().reset(); }
                @Override public void drawImage(PDImage img) throws IOException {
                    if (getGraphicsState().getCurrentTransformationMatrix().getScalingFactorX() >= 300) super.drawImage(img);
                }
            };
        }
    }

    static BufferedImage frame(PDDocument d, int page) throws IOException {
        return new FrameRenderer(d).renderImageWithDPI(page, DPI, ImageType.GRAY);
    }

    /** True when the page draws an image at least 300 pt wide (the watermark). */
    static boolean hasLargeImage(PDDocument d, int page) throws IOException {
        boolean[] found = {false};
        new PDFGraphicsStreamEngine(d.getPage(page)) {
            @Override public void drawImage(PDImage img) { if (getGraphicsState().getCurrentTransformationMatrix().getScalingFactorX() >= 300) found[0] = true; }
            @Override public void appendRectangle(Point2D a, Point2D b, Point2D c, Point2D e) { }
            @Override public void clip(int r) { }
            @Override public void moveTo(float x, float y) { }
            @Override public void lineTo(float x, float y) { }
            @Override public void curveTo(float a, float b, float c, float e, float f, float g) { }
            @Override public Point2D getCurrentPoint() { return new Point2D.Float(); }
            @Override public void closePath() { }
            @Override public void endPath() { }
            @Override public void strokePath() { }
            @Override public void fillPath(int r) { }
            @Override public void fillAndStrokePath(int r) { }
            @Override public void shadingFill(COSName n) { }
        }.processPage(d.getPage(page));
        return found[0];
    }

    /** x, y, width, height (points) of the first image at least 300 pt wide on the page. */
    static float[] watermarkBox(PDDocument d, int page) throws IOException {
        float[] box = new float[4];
        new PDFGraphicsStreamEngine(d.getPage(page)) {
            boolean done;
            @Override public void drawImage(PDImage img) {
                Matrix m = getGraphicsState().getCurrentTransformationMatrix();
                if (!done && m.getScalingFactorX() >= 300) { box[0] = m.getTranslateX(); box[1] = m.getTranslateY(); box[2] = m.getScalingFactorX(); box[3] = m.getScalingFactorY(); done = true; }
            }
            @Override public void appendRectangle(Point2D a, Point2D b, Point2D c, Point2D e) { }
            @Override public void clip(int r) { }
            @Override public void moveTo(float x, float y) { }
            @Override public void lineTo(float x, float y) { }
            @Override public void curveTo(float a, float b, float c, float e, float f, float g) { }
            @Override public Point2D getCurrentPoint() { return new Point2D.Float(); }
            @Override public void closePath() { }
            @Override public void endPath() { }
            @Override public void strokePath() { }
            @Override public void fillPath(int r) { }
            @Override public void fillAndStrokePath(int r) { }
            @Override public void shadingFill(COSName n) { }
        }.processPage(d.getPage(page));
        return box;
    }

    /** Mean absolute grey difference (0–255) of a region of b shifted by (dx, dy) against a. */
    static double diff(BufferedImage a, BufferedImage b, int x0, int y0, int x1, int y1, int dx, int dy) {
        long sum = 0, n = 0;
        for (int y = y0; y < y1; y++)
            for (int x = x0; x < x1; x++) {
                sum += Math.abs((a.getRaster().getSample(x, y, 0)) - b.getRaster().getSample(x + dx, y + dy, 0));
                n++;
            }
        return sum / (double) n;
    }

    /** The shift (within ±rx, ±ry pixels) that best aligns b with a in the region, and the difference there. */
    static int[] bestShift(BufferedImage a, BufferedImage b, int x0, int y0, int x1, int y1, int rx, int ry) {
        int bx = 0, by = 0;
        double best = Double.MAX_VALUE;
        for (int dy = -ry; dy <= ry; dy++)
            for (int dx = -rx; dx <= rx; dx++) {
                double v = diff(a, b, x0, y0, x1, y1, dx, dy);
                if (v < best - 1e-9) { best = v; bx = dx; by = dy; }
            }
        return new int[]{bx, by, (int) Math.round(best * 100)};
    }

    private static BufferedImage reference() throws IOException {
        if (Files.exists(REFERENCE)) {
            BufferedImage img;
            try (PDDocument d = Loader.loadPDF(REFERENCE.toFile())) { img = frame(d, 0); }
            if (Boolean.getBoolean("golden.update") || !Files.exists(GOLDEN)) {
                Files.createDirectories(GOLDEN.getParent());
                ImageIO.write(img, "png", GOLDEN.toFile());
            }
            return img;
        }
        assertTrue(Files.exists(GOLDEN), "golden frame missing: " + GOLDEN.toAbsolutePath());
        return ImageIO.read(GOLDEN.toFile());
    }

    @Test void watermarkAndBorderMatchTheReference() throws Exception {
        BufferedImage ref = reference();
        // the committed golden is the reference: check it still agrees with the PDF when that is available
        if (Files.exists(REFERENCE) && Files.exists(GOLDEN)) {
            BufferedImage g = ImageIO.read(GOLDEN.toFile());
            assertEquals(0, diff(ref, g, 0, 0, Math.min(ref.getWidth(), g.getWidth()), Math.min(ref.getHeight(), g.getHeight()), 0, 0), 0.05, "golden PNG is stale");
        }
        byte[] pdf = RecordPdfWriter.write(RecordDocument.build(RecordPdfTest.sample(), ComponentRegistry.loadDefault(), RecordPdfTest.meta()));
        BufferedImage ours;
        try (PDDocument d = Loader.loadPDF(pdf)) {
            assertEquals(595.28f, d.getPage(0).getMediaBox().getWidth(), 0.1f);
            assertEquals(841.89f, d.getPage(0).getMediaBox().getHeight(), 0.1f);
            for (int i = 0; i < d.getNumberOfPages(); i++) {
                assertTrue(hasLargeImage(d, i), "watermark on page " + (i + 1));
                float[] box = watermarkBox(d, i);                      // exact placement: 15.50 x 14.95 cm, 2.89 cm from the left, centred
                assertEquals(1039615 / 12700.0, box[0], 0.01, "left edge");
                assertEquals(5581611 / 12700.0, box[2], 0.01, "width");
                assertEquals(5383423 / 12700.0, box[3], 0.01, "height");
                assertEquals((d.getPage(i).getMediaBox().getHeight() - box[3]) / 2, box[1], 0.02, "vertically centred");
            }
            ours = frame(d, 0);
            Files.createDirectories(Path.of("target", "record-preview"));
            ImageIO.write(ours, "png", new File("target/record-preview/frame-ours.png"));
            ImageIO.write(ref, "png", new File("target/record-preview/frame-reference.png"));
        }
        int w = Math.min(ref.getWidth(), ours.getWidth()), h = Math.min(ref.getHeight(), ours.getHeight());
        double px = DPI / 72;                                          // pixels per point
        int band = (int) (40 * px), r = 6;
        int[][] regions = {
                // name index: 0 left border, 1 right border, 2 top border, 3 bottom border, 4 watermark
                {r, (int) (300 * px), band, (int) (540 * px), r, 0},
                {w - band, (int) (300 * px), w - r, (int) (540 * px), r, 0},
                {(int) (120 * px), r, (int) (470 * px), band, 0, r},
                {(int) (120 * px), h - band, (int) (470 * px), h - r, 0, r},
                {(int) (75 * px), (int) (200 * px), (int) (530 * px), (int) (642 * px), r, r}};
        String[] names = {"left border", "right border", "top border", "bottom border", "watermark"};
        StringBuilder report = new StringBuilder();
        for (int i = 0; i < regions.length; i++) {
            int[] g = regions[i];
            int[] s = bestShift(ref, ours, g[0], g[1], g[2], g[3], g[4], g[5]);
            double at0 = diff(ref, ours, g[0], g[1], g[2], g[3], 0, 0);
            report.append(String.format("%s: best shift (%d, %d) px, difference %.2f at best, %.2f unshifted%n", names[i], s[0], s[1], s[2] / 100.0, at0));
            // Word's own PDF export draws the logo padded to 300 x 273 px (one blank row at the bottom) and centres the padded
            // image, so its visible logo sits 0.8 pt (1.6 px here) above true centre; the record centres the logo itself
            int ry = i == 4 ? 2 : 1;
            assertTrue(Math.abs(s[0]) <= 1 && Math.abs(s[1]) <= ry, names[i] + " is offset from the reference\n" + report);
            assertTrue(at0 < (i == 4 ? 4.0 : 6.0), names[i] + " differs from the reference\n" + report);
        }
        double whole = diff(ref, ours, 0, 0, w, h, 0, 0);
        report.append(String.format("whole page: %.2f%n", whole));
        System.out.print(report);
        assertTrue(whole < 1.5, "page frame differs from the reference\n" + report);
    }
}
