package com.embedlab.workspace.record;

import com.embedlab.circuit.registry.ComponentRegistry;
import com.embedlab.instruments.graph.GraphData;
import com.embedlab.workspace.model.LabRecord;
import com.embedlab.workspace.model.Practical;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.text.PDFTextStripper;
import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class RecordPdfTest {

    @Test void exportsCompleteRecord() throws Exception {
        Practical p = new com.embedlab.workspace.sim.Phase3AcceptanceTestAccess().practical();
        LabRecord r = p.record;
        r.practicalTitle = "Blink and button interrupt";
        r.practicalNumber = "Ex 3";     // typed by the student
        r.section(LabRecord.Kind.AIM).text = "To blink an LED and count button presses with an external interrupt.";
        r.section(LabRecord.Kind.THEORY).text = "An EXTI line raises an interrupt on a falling edge.\n\n- R = (Vs − Vf) / If\n- 3.3 V GPIO, 330 Ω resistor";
        r.section(LabRecord.Kind.RESULT).text = "The LED blinked with a 200 ms period and each press was counted once.";
        LabRecord.ObservationTable t = r.section(LabRecord.Kind.OBSERVATIONS).table;
        t.columns = List.of("Press no.", "Time (ms)", "Count");
        t.rows.add(List.of("1", "300", "1"));
        t.rows.add(List.of("2", "700", "2"));
        GraphData g = new GraphData("LED voltage", "Time", "ms", "Voltage", "V");
        g.kind = GraphData.Kind.STEP;
        var s = g.addSeries("PB3");
        s.add(0, 3.3); s.add(100, 0); s.add(200, 3.3); s.add(300, 0);
        g.notes = "Clock 16 MHz; approximate timing.";
        p.graphs.add(g);

        Path out = Path.of("target", "test-records", "record.pdf");
        RecordPdf.export(p, ComponentRegistry.loadDefault(),
                new RecordPdf.Header("A. Student", "21EC001", "ECE", "Embedded Systems Engineering", ""), null, out);
        assertTrue(Files.size(out) > 2000);
        try (PDDocument doc = Loader.loadPDF(out.toFile())) {
            String text = new PDFTextStripper().getText(doc);
            assertTrue(text.contains("Lab Record"));
            assertTrue(text.contains("Ex 3. Blink and button interrupt"));
            assertTrue(text.contains("21EC001"));
            assertTrue(text.contains("Components required"));
            assertTrue(text.contains("VMCU board"));
            assertTrue(text.contains("330 Ω"), "Unicode Ω must survive (bundled font)");
            assertTrue(text.contains("U1.PB3"), "connections table from the netlist");
            assertTrue(text.contains("attachInterrupt"), "program listing");
            assertTrue(text.contains("Table 1"));
            assertTrue(text.contains("Figure 1"));
            assertTrue(text.contains("Page 1 of " + doc.getNumberOfPages()));
            assertTrue(text.contains("SIMULATED"));
            // page images for visual review (target/ only)
            var renderer = new org.apache.pdfbox.rendering.PDFRenderer(doc);
            for (int i = 0; i < Math.min(3, doc.getNumberOfPages()); i++) {
                javax.imageio.ImageIO.write(renderer.renderImageWithDPI(i, 70), "png",
                        out.resolveSibling("record-page-" + (i + 1) + ".png").toFile());
            }
        }
    }
}
