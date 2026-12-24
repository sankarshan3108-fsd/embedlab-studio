package com.embedlab.workspace.record;

import com.embedlab.circuit.registry.ComponentRegistry;
import com.embedlab.workspace.model.Practical;
import com.embedlab.workspace.model.PracticumRecord;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.rendering.PDFRenderer;
import org.apache.pdfbox.text.PDFTextStripper;
import org.junit.jupiter.api.Test;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** The OBCFC record PDF: structure, page furniture and a rendering of every page for review (target/record-preview). */
public class RecordPdfTest {

    /** A complete sample record (Exp 1 style), reused by the golden-image test. */
    public static Practical sample() {
        Practical p = new Practical();
        p.title = "Exp 1 — PWM pump control";
        var c = new com.embedlab.circuit.model.Schematic.PlacedComponent("U1", "ESP32_DEVKIT", 200, 200);
        p.sources.add(new Practical.SourceFile("sketch_static.ino", "cpp", "const int PUMP_PIN = 25;\nvoid setup() {\n  pinMode(PUMP_PIN, OUTPUT);\n}\nvoid loop() {\n  analogWrite(PUMP_PIN, 191);\n  delay(5000);\n  analogWrite(PUMP_PIN, 0);\n  delay(5000);\n}\n"));
        c.props.put("program", "sketch_static.ino");
        c.props.put("programDynamic", "");
        p.schematic.components.add(c);
        p.schematic.components.add(new com.embedlab.circuit.model.Schematic.PlacedComponent("R1", "RESISTOR", 400, 200));
        p.schematic.components.add(new com.embedlab.circuit.model.Schematic.PlacedComponent("Q1", "MOSFET_N", 500, 300));
        PracticumRecord r = p.practicum;
        r.practicumNo = "1";
        r.date = "05-01-2027";
        r.title = "DC Motor Pump — Modulates Duty Cycle — Under Sensor Threshold Trigger — For Automated Plant Irrigation";
        r.significance = "Automatic irrigation, fans, pumps and dimmers all need a microcontroller to control the power delivered to a load. "
                + "Pulse-width modulation does this efficiently by switching the load fully on and off, and a logic-level MOSFET lets a 3.3 V GPIO "
                + "switch a pump that draws far more current than a pin can supply.";
        r.competency = "Apply embedded programming and interfacing to control actuators from sensor inputs.";
        r.skills = new ArrayList<>(List.of("Interface an analog soil moisture sensor to the ESP32 ADC. (PDO)", "Build a low-side MOSFET driver with a flyback diode. (PDO)",
                "Verify fixed and proportional PWM duty cycles. (CDO)"));
        r.coText = "CO1. Explain the characteristics of embedded and real-time systems and apply PWM, interrupts and memory techniques.";
        r.practicalOutcome = "Control the speed of a DC pump with PWM from a soil moisture threshold using a logic-level MOSFET driver.";
        r.ado = new ArrayList<>(List.of("Follow responsible laboratory practices", "Practice teamwork and documentation discipline", "Comply with ethical conventions and institutional policies"));
        r.theory = "PWM switches an output between 0 and V at a fixed frequency; the duty cycle D = t_on / T sets the average voltage V_avg = D × V.\n\n"
                + "A GPIO can only source a few milliamps, so the pump is switched on the low side by an N-channel MOSFET.";
        r.safety = new ArrayList<>(List.of("Keep the pump supply and the ESP32 grounds connected.", "Fit the flyback diode with the correct polarity."));
        r.procedure = new ArrayList<>(List.of("Create a new practical for Exp 1.", "Place the parts and wire them.", "Run the Static code and observe the waveform."));
        r.sampleOutput = "ADC: 3100 | Pump PWM: 163\nADC: 3300 | Pump PWM: 181";
        r.resourcesUsed = new ArrayList<>(List.of(new PracticumRecord.ResourceUsed("ESP32 DevKit V1", "Espressif", "ESP32-WROOM-32, 30 pins", "1", "")));
        r.observations.rows = new ArrayList<>(List.of(List.of("1", "ADC 2500", "PWM 0", ""), List.of("2", "ADC 3300", "PWM 181", "")));
        r.results = "";
        r.questions = new ArrayList<>(List.of("Calculate the gate resistor value for 15 mA.", "Add hysteresis to the dynamic program."));
        r.references = new ArrayList<>(List.of("Espressif, ESP32 Technical Reference Manual.", "Infineon, IRLZ44N datasheet."));
        r.process = new ArrayList<>(List.of(new PracticumRecord.Rubric("Correctly building and wiring the circuit", 6), new PracticumRecord.Rubric("Writing and running the programs", 5),
                new PracticumRecord.Rubric("Following safety and good laboratory practices", 4), new PracticumRecord.Rubric("Contribution as a team member", 3)));
        r.product = new ArrayList<>(List.of(new PracticumRecord.Rubric("Correct output and measurements", 3), new PracticumRecord.Rubric("Interpretation of the waveforms", 2),
                new PracticumRecord.Rubric("Interpretation of results", 3), new PracticumRecord.Rubric("Drawing meaningful conclusions", 2),
                new PracticumRecord.Rubric("Answering practicum-related questions", 1), new PracticumRecord.Rubric("Submitting the record on time", 1)));
        return p;
    }

    public static RecordDocument.Meta meta() {
        return new RecordDocument.Meta("A. Student", "URK25CS1001", "OBCFC - Practicum Manual (2026-27)", "Division of Computer Science and Engineering",
                "Karunya Institute of Technology and Sciences", RecordPage.defaultWatermark(), null);
    }

    @Test void docxHasTheSameStructureAndIsWellFormed() throws Exception {
        byte[] docx = RecordDocxWriter.write(RecordDocument.build(sample(), ComponentRegistry.loadDefault(), meta()));
        Files.createDirectories(Path.of("target", "record-preview"));
        Files.write(Path.of("target", "record-preview", "sample-record.docx"), docx);
        java.util.Map<String, String> parts = new java.util.HashMap<>();
        java.util.Map<String, byte[]> raw = new java.util.HashMap<>();
        try (var z = new java.util.zip.ZipInputStream(new java.io.ByteArrayInputStream(docx))) {
            for (var e = z.getNextEntry(); e != null; e = z.getNextEntry()) {
                byte[] bytes = z.readAllBytes();
                raw.put(e.getName(), bytes);
                parts.put(e.getName(), new String(bytes, java.nio.charset.StandardCharsets.UTF_8));
            }
        }
        for (String n : new String[]{"[Content_Types].xml", "_rels/.rels", "word/document.xml", "word/_rels/document.xml.rels", "word/styles.xml", "word/header1.xml",
                "word/_rels/header1.xml.rels", "word/footer1.xml"}) {
            assertTrue(parts.containsKey(n), n);
            javax.xml.parsers.DocumentBuilderFactory f = javax.xml.parsers.DocumentBuilderFactory.newInstance();
            f.setNamespaceAware(true);
            f.newDocumentBuilder().parse(new java.io.ByteArrayInputStream(parts.get(n).getBytes(java.nio.charset.StandardCharsets.UTF_8)));   // well-formed
        }
        String body = parts.get("word/document.xml");
        for (String s : new String[]{"Practicum No.1", "Practical Significance", "Resources Required", "analogWrite(PUMP_PIN, 191);", "Actual Resources Used",
                "Process-related Skills: 18 Marks - 60%", "URK25CS1001", "********", "w:pgBorders", "w:val=\"double\"", "DCE6F2", "w:gridSpan", "w:vMerge"})
            assertTrue(body.contains(s), "docx missing: " + s);
        assertTrue(parts.get("word/footer1.xml").contains("NUMPAGES") && parts.get("word/footer1.xml").contains("Karunya Institute of Technology and Sciences"));
        assertTrue(parts.get("word/header1.xml").contains("OBCFC - Practicum Manual (2026-27)"));
        // page setup of the reference: A4, margins 1.83/1.62/2.25/1.50 cm, header 0.96 cm, footer 1.29 cm; double 0.5 pt black border 24 pt from the edge
        assertTrue(body.contains("<w:pgSz w:w=\"11906\" w:h=\"16838\"/><w:pgMar w:top=\"1037\" w:right=\"850\" w:bottom=\"918\" w:left=\"1276\" w:header=\"544\" w:footer=\"731\""), body);
        for (String side : new String[]{"top", "left", "bottom", "right"})
            assertTrue(body.contains("<w:" + side + " w:val=\"double\" w:sz=\"4\" w:space=\"24\" w:color=\"000000\"/>"), side);
        // watermark: behind-text image anchored in the header, 15.50 x 14.95 cm, 2.89 cm from the left page edge, centred vertically
        String hdr = parts.get("word/header1.xml");
        for (String s : new String[]{"<wp:anchor ", "behindDoc=\"1\"", "<wp:positionH relativeFrom=\"page\"><wp:posOffset>1039615</wp:posOffset></wp:positionH>",
                "<wp:positionV relativeFrom=\"page\"><wp:align>center</wp:align></wp:positionV>", "<wp:extent cx=\"5581611\" cy=\"5383423\"/>", "<wp:wrapNone/>", "r:embed=\"rIdWm\""})
            assertTrue(hdr.contains(s), "header missing: " + s);
        assertTrue(parts.get("word/_rels/header1.xml.rels").contains("Target=\"media/watermark.jpeg\""));
        assertTrue(parts.get("[Content_Types].xml").contains("Extension=\"jpeg\""));
        assertArrayEquals(RecordPage.defaultWatermark(), raw.get("word/media/watermark.jpeg"), "the watermark image is stored unchanged");
    }

    @Test void watermarkCanBeRemoved() throws Exception {
        RecordDocument.Meta m = meta();
        RecordDocument.Meta none = new RecordDocument.Meta(m.studentName(), m.registerNo(), m.headerLeft(), m.headerRight(), m.footerLeft(), null, null);
        byte[] docx = RecordDocxWriter.write(RecordDocument.build(sample(), ComponentRegistry.loadDefault(), none));
        try (var z = new java.util.zip.ZipInputStream(new java.io.ByteArrayInputStream(docx))) {
            for (var e = z.getNextEntry(); e != null; e = z.getNextEntry()) {
                assertFalse(e.getName().contains("watermark") || e.getName().equals("word/_rels/header1.xml.rels"), e.getName());
                if (e.getName().equals("word/header1.xml")) assertFalse(new String(z.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8).contains("wp:anchor"));
            }
        }
        try (var d = Loader.loadPDF(RecordPdfWriter.write(RecordDocument.build(sample(), ComponentRegistry.loadDefault(), none)))) {
            for (int i = 0; i < d.getNumberOfPages(); i++) assertFalse(RecordFrameTest.hasLargeImage(d, i), "no watermark on page " + (i + 1));
        }
    }

    /** Page 1 at 40 dpi in grey compared with the committed golden image (mean difference below 3 %). */
    @Test void firstPageMatchesTheGoldenImage() throws Exception {
        byte[] pdf = RecordPdfWriter.write(RecordDocument.build(sample(), ComponentRegistry.loadDefault(), meta()));
        BufferedImage page;
        try (var d = Loader.loadPDF(pdf)) { page = new PDFRenderer(d).renderImageWithDPI(0, 40, org.apache.pdfbox.rendering.ImageType.GRAY); }
        Path golden = Path.of("src", "test", "resources", "golden", "record-page1.png");
        if (Boolean.getBoolean("golden.update") || !Files.exists(golden)) {
            Files.createDirectories(golden.getParent());
            ImageIO.write(page, "png", golden.toFile());
            if (!Boolean.getBoolean("golden.update")) fail("Golden image created at " + golden.toAbsolutePath() + " — review it and run again.");
            return;
        }
        BufferedImage g = ImageIO.read(golden.toFile());
        assertEquals(g.getWidth(), page.getWidth());
        assertEquals(g.getHeight(), page.getHeight());
        long diff = 0;
        for (int yy = 0; yy < g.getHeight(); yy++)
            for (int xx = 0; xx < g.getWidth(); xx++) diff += Math.abs((g.getRGB(xx, yy) & 0xFF) - (page.getRGB(xx, yy) & 0xFF));
        double mean = diff / (double) (g.getWidth() * g.getHeight()) / 255.0;
        assertTrue(mean < 0.03, "page 1 differs from the golden image by " + String.format("%.2f %%", mean * 100));
    }

    @Test void structureAndPageFurniture() throws Exception {
        byte[] pdf = RecordPdfWriter.write(RecordDocument.build(sample(), ComponentRegistry.loadDefault(), meta()));
        Path out = Path.of("target", "record-preview");
        Files.createDirectories(out);
        Files.write(out.resolve("sample-record.pdf"), pdf);
        try (var d = Loader.loadPDF(pdf)) {
            int n = d.getNumberOfPages();
            assertTrue(n >= 3, "pages " + n);
            String text = new PDFTextStripper().getText(d);
            for (String s : new String[]{"OBCFC - Practicum Manual (2026-27)", "Division of Computer Science and Engineering", "Karunya Institute of Technology and Sciences",
                    "Practicum No.1", "Date:05-01-2027", "I. Practical Significance", "VII. Practicum Set-up/Circuit Diagram/Algorithm/Flowchart",
                    "VIII. Resources Required", "Suggested Broad Specification", "Listing A", "analogWrite(PUMP_PIN, 191);", "Sample Input & Sample Output",
                    "XI. Actual Resources Used", "Make", "XIX Suggested Assessment Scheme", "Process-related Skills: 18 Marks - 60%", "Product-related Skills: 12 Marks - 40%",
                    "To be filled by Student:", "URK25CS1001", "To be filled by the Faculty Member:", "********", "Page 1 of " + n, "Page " + n + " of " + n})
                assertTrue(text.contains(s), "missing: " + s);
            PDFRenderer r = new PDFRenderer(d);
            for (int i = 0; i < n; i++) {
                BufferedImage img = r.renderImageWithDPI(i, 70);
                ImageIO.write(img, "png", new File(out.toFile(), "page-" + (i + 1) + ".png"));
            }
        }
    }
}
