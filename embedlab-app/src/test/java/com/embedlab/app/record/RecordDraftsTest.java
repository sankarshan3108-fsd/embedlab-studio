package com.embedlab.app.record;

import com.embedlab.app.ui.views.GuideActions;
import com.embedlab.circuit.registry.ComponentRegistry;
import com.embedlab.content.labmanual.Experiment;
import com.embedlab.content.labmanual.LabManual;
import com.embedlab.workspace.model.Practical;
import com.embedlab.workspace.record.RecordDocument;
import com.embedlab.workspace.record.RecordDocxWriter;
import com.embedlab.workspace.record.RecordPdfWriter;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.text.PDFTextStripper;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/** Every experiment's record is pre-filled from its guide and exports to PDF and DOCX. */
class RecordDraftsTest {

    @Test void everyExperimentDraftsAndExports() throws Exception {
        ComponentRegistry reg = ComponentRegistry.loadDefault();
        for (Experiment e : LabManual.get().experiments()) {
            Practical p = GuideActions.blankFor(e);
            var r = p.practicum;
            assertEquals(e.id, r.draftFrom);
            assertFalse(r.significance.isBlank(), e.id);
            assertEquals(3, r.skills.size(), e.id);
            assertTrue(r.coText.startsWith(e.co + "."), e.id + " " + r.coText);
            assertFalse(r.practicalOutcome.isBlank(), e.id);
            assertFalse(r.theory.isBlank(), e.id);
            assertTrue(r.procedure.size() >= 5, e.id);
            assertEquals(2, r.questions.size(), e.id);
            assertEquals(18, r.processTotal(), e.id);
            assertEquals(12, r.productTotal(), e.id);
            RecordDocument d = RecordDocument.build(p, reg, new RecordDocument.Meta("Student", "URK25CS0000", "H", "H2", "F", null, null));
            byte[] pdf = RecordPdfWriter.write(d);
            try (var doc = Loader.loadPDF(pdf)) {
                String t = new PDFTextStripper().getText(doc);
                assertTrue(t.contains("Practical Significance") && t.contains("Total"), e.id);
                assertTrue(doc.getNumberOfPages() >= 3, e.id);
            }
            assertTrue(RecordDocxWriter.write(d).length > 2000, e.id);
        }
    }

    @Test void fileNames() {
        assertEquals("ES PR-01 URK25CS1001", RecordDrafts.fileBase("ES PR", "1", "URK25CS1001"));
        assertEquals("ES PR-12", RecordDrafts.fileBase("ES PR", "12", ""));
        assertEquals("ES PR-XX URK1", RecordDrafts.fileBase("", "", "URK1"));
    }
}
