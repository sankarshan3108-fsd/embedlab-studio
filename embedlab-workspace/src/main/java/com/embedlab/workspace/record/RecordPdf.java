package com.embedlab.workspace.record;

import com.embedlab.circuit.registry.ComponentRegistry;
import com.embedlab.instruments.graph.GraphData;
import com.embedlab.workspace.model.LabRecord;
import com.embedlab.workspace.model.LabRecord.Section;
import com.embedlab.workspace.model.Practical;
import com.embedlab.workspace.settings.AppSettings;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/** Exports a practical's lab record to PDF. */
public final class RecordPdf {
    private RecordPdf() {}

    /** Student details for the record header (from Settings). */
    public record Header(String studentName, String registerNumber, String department, String course, String institution) {
        public static Header of(AppSettings s) {
            return new Header(s.studentName, s.registerNumber, s.department, s.course, s.institution);
        }
    }

    public static void export(Practical p, ComponentRegistry reg, Header h, byte[] schematicPng, Path out) throws IOException {
        LabRecord r = p.record;
        String title = r.practicalTitle == null || r.practicalTitle.isBlank() ? p.title : r.practicalTitle;
        try (PdfLayout pdf = new PdfLayout()) {
            // ---- title block
            if (h.institution() != null && !h.institution().isBlank()) pdf.paragraph(h.institution());
            pdf.heading("Lab Record", 0);
            pdf.heading((r.practicalNumber == null || r.practicalNumber.isBlank() ? "" : r.practicalNumber + ". ") + title, 1);
            List<String[]> kv = new ArrayList<>();
            kv.add(new String[]{"Name", nz(h.studentName())});
            kv.add(new String[]{"Register number", nz(h.registerNumber())});
            if (h.department() != null && !h.department().isBlank()) kv.add(new String[]{"Department", h.department()});
            if (h.course() != null && !h.course().isBlank()) kv.add(new String[]{"Course", h.course()});
            kv.add(new String[]{"Date", nz(r.date)});
            pdf.keyValues(kv);
            pdf.space(6);
            pdf.paragraph("All circuits, programs and measurements in this record were built and run on EmbedLab Studio's "
                            + "SIMULATED hardware (virtual microcontroller and simplified circuit models), not on real hardware.",
                    pdf.regular, 9, new java.awt.Color(0x9A, 0x34, 0x12));

            // ---- sections
            for (Section s : r.sections) {
                if (!s.enabled) continue;
                pdf.heading(s.title == null || s.title.isBlank() ? s.kind.defaultTitle : s.title, 1);
                switch (s.kind) {
                    case COMPONENTS -> {
                        pdf.paragraph(s.text);
                        List<List<String>> rows = new ArrayList<>();
                        int i = 1;
                        for (RecordContent.BomLine b : RecordContent.bom(p.schematic, reg))
                            rows.add(List.of(String.valueOf(i++), b.component(), b.value(), String.valueOf(b.quantity()), b.references()));
                        if (rows.isEmpty()) pdf.paragraph("(The circuit has no components.)");
                        else pdf.table("Components required", List.of("Sl.", "Component", "Value / specification", "Qty", "Reference"),
                                rows, new float[]{0.5f, 2.2f, 3.6f, 0.6f, 1.6f});
                    }
                    case CIRCUIT -> {
                        if (schematicPng != null) pdf.image(schematicPng, "Circuit diagram — " + title);
                        else pdf.paragraph("(No circuit diagram.)");
                        pdf.paragraph(s.text);
                    }
                    case CONNECTIONS -> {
                        pdf.paragraph(s.text);
                        List<List<String>> rows = new ArrayList<>();
                        for (RecordContent.Connection c : RecordContent.connections(p.schematic, reg)) rows.add(List.of(c.net(), c.pins()));
                        if (rows.isEmpty()) pdf.paragraph("(No connections.)");
                        else pdf.table("Pin-to-pin connections", List.of("Net", "Connected pins"), rows, new float[]{1.2f, 5f});
                    }
                    case PROGRAM -> {
                        pdf.paragraph(s.text);
                        List<Practical.SourceFile> files = new ArrayList<>();
                        if (s.programFiles.isEmpty()) files.addAll(p.sources);
                        else for (String n : s.programFiles) p.source(n).ifPresent(files::add);
                        if (files.isEmpty()) pdf.paragraph("(No program.)");
                        for (Practical.SourceFile f : files) pdf.code(f.name, f.text);
                    }
                    case OUTPUT -> {
                        pdf.paragraph(s.text);
                        List<GraphData> graphs = new ArrayList<>();
                        if (s.graphIds.isEmpty()) graphs.addAll(p.graphs);
                        else for (String id : s.graphIds) p.graph(id).ifPresent(graphs::add);
                        for (GraphData g : graphs) pdf.chart(g, g.title);
                        if (graphs.isEmpty() && (s.text == null || s.text.isBlank())) pdf.paragraph("(No graphs captured.)");
                    }
                    case OBSERVATIONS -> {
                        pdf.paragraph(s.text);
                        if (s.table != null && !s.table.columns.isEmpty()) {
                            float[] w = new float[s.table.columns.size()];
                            java.util.Arrays.fill(w, 1f);
                            pdf.table("Observations", s.table.columns, s.table.rows, w);
                        }
                    }
                    default -> pdf.paragraph(s.text == null || s.text.isBlank() ? "" : s.text);
                }
            }
            String student = h.studentName() == null || h.studentName().isBlank() ? "" : " — " + h.studentName();
            pdf.decorate(title + student + " · EmbedLab Studio (simulated)");
            Files.createDirectories(out.toAbsolutePath().getParent());
            pdf.doc.save(out.toFile());
        }
    }

    private static String nz(String s) { return s == null || s.isBlank() ? "—" : s; }
}
