package com.embedlab.workspace.record;

import com.embedlab.circuit.registry.ComponentRegistry;
import com.embedlab.workspace.model.Practical;
import com.embedlab.workspace.model.PracticumRecord;

import java.util.ArrayList;
import java.util.List;

/**
 * The practicum record as a sequence of layout blocks in the OBCFC order (title, sections I–XIX, listings, sample
 * output, student and faculty tables, end marker). The PDF and the DOCX writers render the same blocks, so both files
 * have the same structure.
 */
public final class RecordDocument {

    /** A run of text with its style. */
    public record Run(String text, boolean bold, boolean italic, boolean underline) {
        public static Run plain(String t) { return new Run(t, false, false, false); }
        public static Run bold(String t) { return new Run(t, true, false, false); }
        public static Run italic(String t) { return new Run(t, false, true, false); }
        /** The OBCFC key verb: bold, italic and underlined. */
        public static Run verb(String t) { return new Run(t, true, true, true); }
    }

    public enum ListKind { BULLET, ALPHA, NUMBER }

    /** A table cell; header cells may span columns/rows. */
    public record Cell(String text, int colspan, int rowspan, boolean bold) {
        public static Cell of(String t) { return new Cell(t == null ? "" : t, 1, 1, false); }
        public static Cell head(String t) { return new Cell(t, 1, 1, true); }
        public static Cell span(String t, int cols, int rows) { return new Cell(t, cols, rows, true); }
    }

    public sealed interface Block permits Title, Heading, Para, ListBlock, Table, Image, Listing, Dotted, Note, SubHeading, EndMarker {}

    public record Title(String practicumNo, String date, String title) implements Block {}
    /** "VI." "Minimum Underpinning Theory" "(Include relevant content & images for this practicum.)" */
    public record Heading(String numeral, String text, String hint) implements Block {}
    public record Para(List<Run> runs, int indent) implements Block {}
    public record ListBlock(ListKind kind, List<List<Run>> items, int indent) implements Block {}
    /**
     * @param header      header rows (light blue), cells may span
     * @param rows        body rows
     * @param widths      relative column widths
     * @param sectionRows indexes of body rows printed as bold sub-headings spanning all columns
     */
    public record Table(List<List<Cell>> header, List<List<Cell>> rows, double[] widths, List<Integer> sectionRows, String caption) implements Block {}
    public record Image(byte[] png, String caption) implements Block {}
    public record Listing(String title, String code) implements Block {}
    public record Dotted(int lines) implements Block {}
    public record Note(List<Run> runs) implements Block {}
    public record SubHeading(String text, boolean italic) implements Block {}
    public record EndMarker() implements Block {}

    /** Things that are not in the practical: who the student is, page furniture, the schematic picture. */
    public record Meta(String studentName, String registerNo, String headerLeft, String headerRight, String footerLeft,
                       byte[] watermark, byte[] schematicPng) {}

    public final Meta meta;
    public final List<Block> blocks = new ArrayList<>();

    private RecordDocument(Meta meta) { this.meta = meta; }

    // ================================================================== helpers

    /** "Apply the principles …" → verb "Apply" + the rest. Items starting with a lower-case word stay plain. */
    static List<Run> verbFirst(String item) {
        String s = item.strip();
        int sp = s.indexOf(' ');
        if (sp > 0 && Character.isUpperCase(s.charAt(0)) && s.substring(0, sp).chars().allMatch(Character::isLetter))
            return List.of(Run.verb(s.substring(0, sp)), Run.plain(s.substring(sp)));
        return List.of(Run.plain(s));
    }

    private void heading(String numeral, String text, String hint) { blocks.add(new Heading(numeral, text, hint)); }

    /** Paragraphs separated by blank lines; an empty text prints dotted lines (as in the reference). */
    private void text(String s, int dottedLines) {
        if (s == null || s.isBlank()) { blocks.add(new Dotted(dottedLines)); return; }
        for (String p : s.strip().split("\\n\\s*\\n")) blocks.add(new Para(List.of(Run.plain(p.replace('\n', ' ').strip())), 0));
    }

    private void list(ListKind k, List<String> items, boolean verbs, int indent, int dottedIfEmpty) {
        List<List<Run>> out = new ArrayList<>();
        for (String i : items) if (!i.isBlank()) out.add(verbs ? verbFirst(i) : List.of(Run.plain(i.strip())));
        if (out.isEmpty()) blocks.add(new Dotted(dottedIfEmpty));
        else blocks.add(new ListBlock(k, out, indent));
    }

    // ================================================================== build

    public static RecordDocument build(Practical p, ComponentRegistry reg, Meta meta) {
        RecordDocument d = new RecordDocument(meta);
        PracticumRecord r = p.practicum;
        String title = r.title.isBlank() ? (p.record.practicalTitle.isBlank() ? p.title : p.record.practicalTitle) : r.title;
        d.blocks.add(new Title(r.practicumNo, r.date, title));

        d.heading("I.", "Practical Significance", "");
        d.text(r.significance, 4);

        d.heading("II.", "Competency and Industry-Specific Practical Skills", "");
        d.blocks.add(new Para(List.of(Run.plain("This practicum exercise is expected to develop the following skills for the industry-identified competency.")), 0));
        if (!r.competency.isBlank()) {
            d.blocks.add(new ListBlock(ListKind.BULLET, List.of(verbFirst(r.competency)), 1));
            d.blocks.add(new Note(List.of(Run.italic("(As stated in the Course Structure)"))));
        }
        d.list(ListKind.ALPHA, r.skills, true, 1, 3);

        d.heading("III.", "Relevant CO(s)", "(As stated in the Course Structure)");
        if (r.coText.isBlank()) d.blocks.add(new Dotted(2));
        else d.blocks.add(new ListBlock(ListKind.BULLET, List.of(coRuns(r.coText)), 1));

        d.heading("IV.", "Practical Outcome (PrO)", "(As stated in the Course Structure)");
        if (r.practicalOutcome.isBlank()) d.blocks.add(new Dotted(2));
        else d.blocks.add(new ListBlock(ListKind.BULLET, List.of(verbFirst(r.practicalOutcome)), 1));

        d.heading("V.", "Related ADO(s)", "(As stated in the Course Structure)");
        d.list(ListKind.ALPHA, r.ado, true, 1, 3);

        d.heading("VI.", "Minimum Underpinning Theory", "(Include relevant content & images for this practicum.)");
        d.text(r.theory, 6);

        d.heading("VII.", "Practicum Set-up/Circuit Diagram/Algorithm/Flowchart", "(Include probable photos of experimental set-up.)");
        if (r.includeSchematic && meta.schematicPng() != null)
            d.blocks.add(new Image(meta.schematicPng(), "Fig. 1: " + (r.figureCaption.isBlank() ? "Circuit of " + title + " (EmbedLab Studio schematic)" : r.figureCaption)));
        else d.blocks.add(new Dotted(6));
        if (r.includePinTable) {
            List<RecordContent.Connection> conns = RecordContent.connections(p.schematic, reg);
            if (!conns.isEmpty()) {
                List<List<Cell>> rows = new ArrayList<>();
                for (RecordContent.Connection c : conns) rows.add(List.of(Cell.of(c.net()), Cell.of(c.pins())));
                d.blocks.add(new SubHeading("Pin-Connection Table", false));
                d.blocks.add(new Table(List.of(List.of(Cell.head("Net"), Cell.head("Connected pins"))), rows, new double[]{1, 4}, List.of(), ""));
            }
        }

        d.heading("VIII.", "Resources Required", "");
        d.blocks.add(resourcesRequired(p, reg));

        d.heading("IX.", "Safety Precautions", "");
        d.list(ListKind.ALPHA, r.safety, true, 1, 3);

        d.heading("X.", "Procedure", "(Self-Instructional)");
        d.list(ListKind.NUMBER, r.procedure, true, 1, 6);

        // listings of the board programs
        char letter = 'A';
        for (var c : p.schematic.components) {
            if (!c.props.containsKey("program")) continue;
            for (String key : new String[]{"program", "programDynamic"}) {
                boolean dyn = key.equals("programDynamic");
                if ((dyn && !r.includeDynamic) || (!dyn && !r.includeStatic)) continue;
                String file = c.props.getOrDefault(key, "");
                var src = p.source(file);
                if (file.isBlank() || src.isEmpty() || src.get().text.isBlank()) continue;
                d.blocks.add(new Listing("Listing " + letter++ + " – " + (dyn ? "Dynamic" : "Static") + " code (" + c.id + ": " + file + ")", src.get().text));
            }
        }

        d.blocks.add(new SubHeading("Sample Input & Sample Output", false));
        if (r.sampleOutput.isBlank()) d.blocks.add(new Dotted(3));
        else d.blocks.add(new Listing("", r.sampleOutput));

        d.heading("XI.", "Actual Resources Used", "(Mention the actual resources used.)");
        d.blocks.add(resourcesUsed(r));

        d.heading("XII.", "Actual Procedure Followed", "(Use an extra sheet if required.)");
        d.text(r.actualProcedure, 4);

        d.heading("XIII.", "Observations and Dimensional Measurement", "");
        if (r.observations.isEmpty()) d.blocks.add(new Dotted(4));
        else {
            List<Cell> head = new ArrayList<>();
            for (String c : r.observations.columns) head.add(Cell.head(c));
            List<List<Cell>> rows = new ArrayList<>();
            for (List<String> row : r.observations.rows) {
                List<Cell> cells = new ArrayList<>();
                for (int i = 0; i < r.observations.columns.size(); i++) cells.add(Cell.of(i < row.size() ? row.get(i) : ""));
                rows.add(cells);
            }
            double[] w = new double[head.size()];
            java.util.Arrays.fill(w, 1);
            if (w.length > 0) w[0] = 0.5;
            d.blocks.add(new Table(List.of(head), rows, w, List.of(), ""));
        }

        d.heading("XIV.", "Results/Observations", "");
        d.text(r.results, 3);
        d.heading("XV.", "Interpretation of Results", "");
        d.text(r.interpretation, 3);
        d.heading("XVI.", "Conclusions", "");
        d.text(r.conclusions, 3);

        d.heading("XVII.", "Suggested Practicum Related Questions:", "");
        d.blocks.add(new Note(List.of(Run.bold("Note: "), Run.italic("Below are a few questions related to industry-specific higher-order thinking skills (HOT) that "
                + "teachers must use to ensure students achieve the predetermined course outcomes."))));
        d.list(ListKind.NUMBER, r.questions, false, 1, 3);

        d.heading("XVIII", "References / Suggestions for further reading", "");
        d.list(ListKind.ALPHA, r.references, false, 1, 2);

        d.heading("XIX", "Suggested Assessment Scheme", "");
        d.blocks.add(new Para(List.of(Run.plain("The performance indicators given serve as a guideline for assessing the "), Run.italic("‘process-related skills/LOs’"),
                Run.plain(" (marks to be awarded in real-time in the laboratory by the faculty member, as these cannot be measured after the practicum is over) and "),
                Run.italic("‘product-related skills/LOs’")), 0));
        d.blocks.add(new Para(List.of(Run.bold("Note: "), Run.plain("The weightage for the "), Run.verb("process-related skills"), Run.plain(" and "),
                Run.verb("product-related skills"), Run.plain(" will change depending on the PrO, COs, and the competency related to the concerned course.")), 0));
        d.blocks.add(rubric(r));

        d.blocks.add(new SubHeading("To be filled by Student:", true));
        d.blocks.add(new Table(List.of(List.of(Cell.head("S.No."), Cell.head("Name of the Student"), Cell.head("Register No."))),
                List.of(List.of(Cell.of("1"), Cell.of(meta.studentName()), Cell.of(meta.registerNo()))), new double[]{0.6, 4, 2}, List.of(), ""));
        d.blocks.add(new SubHeading("To be filled by the Faculty Member:", true));
        d.blocks.add(new Table(List.of(
                List.of(Cell.span("Marks Obtained", 3, 1), Cell.span("Name and Designation of the Faculty Member", 1, 2), Cell.span("Date of Evaluation", 1, 2)),
                List.of(Cell.head("Process-Related Skills (18)"), Cell.head("Product-Related Skills (12)"), Cell.head("Total (30)"))),
                List.of(List.of(Cell.of(" "), Cell.of(" "), Cell.of(" "), Cell.of(" "), Cell.of(" "))), new double[]{1.1, 1.1, 0.8, 2, 1.8}, List.of(), ""));
        d.blocks.add(new EndMarker());
        return d;
    }

    /** "CO1. Configure …" → bold "CO1." and the verb emphasised. */
    private static List<Run> coRuns(String co) {
        String s = co.strip();
        List<Run> out = new ArrayList<>();
        int dot = s.indexOf(". ");
        if (s.startsWith("CO") && dot > 0 && dot < 6) {
            out.add(Run.bold(s.substring(0, dot + 1) + " "));
            out.addAll(verbFirst(s.substring(dot + 2)));
        } else out.addAll(verbFirst(s));
        return out;
    }

    private static Table resourcesRequired(Practical p, ComponentRegistry reg) {
        List<List<Cell>> rows = new ArrayList<>();
        int n = 1;
        rows.add(List.of(Cell.of(String.valueOf(n++)), Cell.of("Desktop / Laptop PC"), Cell.of("64-bit Windows 10/11, macOS or Linux, 8 GB RAM"), Cell.of("1 No.")));
        rows.add(List.of(Cell.of(String.valueOf(n++)), Cell.of("EmbedLab Studio"), Cell.of("Version 2.0 (simulation of boards, circuit, instruments)"), Cell.of("1 No.")));
        for (RecordContent.BomLine b : RecordContent.bom(p.schematic, reg)) {
            if (b.component().equals("Ground") || b.component().equals("Net label")) continue;
            rows.add(List.of(Cell.of(String.valueOf(n++)), Cell.of(b.component()), Cell.of(b.value()), Cell.of(b.quantity() + (b.quantity() == 1 ? " No." : " Nos."))));
        }
        return new Table(List.of(List.of(Cell.head("S. No."), Cell.head("Resource"), Cell.head("Suggested Broad Specification"), Cell.head("Quantity"))),
                rows, new double[]{0.6, 2.2, 3.6, 1}, List.of(), "");
    }

    private static Table resourcesUsed(PracticumRecord r) {
        List<List<Cell>> header = List.of(
                List.of(Cell.span("S. No.", 1, 2), Cell.span("Resource", 1, 2), Cell.span("Broad Specifications", 2, 1), Cell.span("Quantity", 1, 2), Cell.span("Remarks (If any)", 1, 2)),
                List.of(Cell.head("Make"), Cell.head("Details")));
        List<List<Cell>> rows = new ArrayList<>();
        int n = 1;
        for (PracticumRecord.ResourceUsed u : r.resourcesUsed)
            rows.add(List.of(Cell.of(String.valueOf(n++)), Cell.of(u.resource), Cell.of(u.make), Cell.of(u.details), Cell.of(u.quantity), Cell.of(u.remarks)));
        while (rows.size() < 3) rows.add(List.of(Cell.of(String.valueOf(n++)), Cell.of(""), Cell.of(""), Cell.of(""), Cell.of(""), Cell.of("")));
        return new Table(header, rows, new double[]{0.6, 2, 1.3, 2.2, 0.9, 1.3}, List.of(), "");
    }

    private static Table rubric(PracticumRecord r) {
        List<List<Cell>> rows = new ArrayList<>();
        List<Integer> sections = new ArrayList<>();
        sections.add(rows.size());
        int pt = r.processTotal(), dt = r.productTotal(), tot = pt + dt;
        rows.add(List.of(Cell.span("Process-related Skills: " + pt + " Marks - " + pct(pt, tot) + "%", 4, 1)));
        int i = 1;
        for (PracticumRecord.Rubric x : r.process) rows.add(List.of(Cell.of(String.valueOf(i++)), Cell.of(x.text), Cell.of(String.valueOf(x.marks)), Cell.of("")));
        sections.add(rows.size());
        rows.add(List.of(Cell.span("Product-related Skills: " + dt + " Marks - " + pct(dt, tot) + "%", 4, 1)));
        i = 1;
        for (PracticumRecord.Rubric x : r.product) rows.add(List.of(Cell.of(String.valueOf(i++)), Cell.of(x.text), Cell.of(String.valueOf(x.marks)), Cell.of("")));
        rows.add(List.of(Cell.of(""), new Cell("Total", 1, 1, true), new Cell(String.valueOf(tot), 1, 1, true), Cell.of("")));
        return new Table(List.of(List.of(Cell.span("Performance Indicators", 2, 1), Cell.head("Maximum Marks"), Cell.head("Marks Obtained"))),
                rows, new double[]{0.5, 6, 1.1, 1.1}, sections, "");
    }

    private static int pct(int part, int total) { return total == 0 ? 0 : Math.round(100f * part / total); }
}
