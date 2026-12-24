package com.embedlab.app.ui.practical;

import com.embedlab.app.record.RecordDrafts;
import com.embedlab.app.ui.Dialogs;
import com.embedlab.app.ui.Icons;
import com.embedlab.app.ui.Toasts;
import com.embedlab.assess.progress.ProgressStore;
import com.embedlab.content.labmanual.Experiment;
import com.embedlab.content.labmanual.LabManual;
import com.embedlab.workspace.model.PracticumRecord;
import com.embedlab.workspace.record.RecordDocument;
import com.embedlab.workspace.record.RecordDocxWriter;
import com.embedlab.workspace.record.RecordPdfWriter;
import com.embedlab.workspace.settings.AppSettings;
import javafx.animation.PauseTransition;
import javafx.concurrent.Task;
import javafx.embed.swing.SwingFXUtils;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.CheckBox;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.SplitPane;
import javafx.scene.control.TextArea;
import javafx.scene.control.TextField;
import javafx.scene.control.TitledPane;
import javafx.scene.control.ToolBar;
import javafx.scene.image.ImageView;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.stage.FileChooser;
import javafx.util.Duration;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.rendering.PDFRenderer;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * Record tab: every section of the OBCFC practicum record as an editable form, with a live page preview of the PDF and
 * PDF / Word export. Sections I–X and XVII–XIX start as drafts from the Lab Manual guide; XI–XVI are the student's.
 */
final class RecordTab implements PracticalTab {

    private final PracticalContext ctx;
    private final Supplier<byte[]> schematicPng;
    private final BorderPane root = new BorderPane();
    private final VBox form = new VBox(10);
    private final ImageView page = new ImageView();
    private final Label pageLabel = new Label();
    private final PauseTransition debounce = new PauseTransition(Duration.millis(700));
    private byte[] lastPdf;
    private int pageIndex;
    private int pages = 1;
    private boolean building;

    RecordTab(PracticalContext ctx, Supplier<byte[]> schematicPng) {
        this.ctx = ctx;
        this.schematicPng = schematicPng;
        debounce.setOnFinished(e -> refreshPreview());
        root.setTop(toolbar());
        ScrollPane fs = new ScrollPane(form);
        fs.setFitToWidth(true);
        form.setPadding(new Insets(10));
        Button prev = Icons.iconOnly(new Button(), org.kordamp.ikonli.feather.Feather.CHEVRON_LEFT, "Previous page");
        Button next = Icons.iconOnly(new Button(), Icons.CHEVRON_RIGHT, "Next page");
        prev.setOnAction(e -> { if (pageIndex > 0) { pageIndex--; renderPage(); } });
        next.setOnAction(e -> { if (pageIndex < pages - 1) { pageIndex++; renderPage(); } });
        Button refresh = new Button("Refresh preview");
        refresh.setOnAction(e -> refreshPreview());
        HBox nav = new HBox(8, prev, pageLabel, next, refresh);
        nav.setAlignment(Pos.CENTER_LEFT);
        nav.setPadding(new Insets(6));
        page.setPreserveRatio(true);
        page.setSmooth(true);
        ScrollPane ps = new ScrollPane(page);
        ps.setFitToWidth(true);
        ps.getStyleClass().add("record-preview");
        page.fitWidthProperty().bind(ps.widthProperty().subtract(24));
        BorderPane preview = new BorderPane(ps);
        preview.setTop(nav);
        SplitPane split = new SplitPane(fs, preview);
        split.setDividerPositions(0.5);
        root.setCenter(split);
        buildForm();
    }

    private PracticumRecord rec() { return ctx.practical().practicum; }

    private void changed() {
        ctx.changed();
        debounce.playFromStart();
    }

    // ================================================================== toolbar

    private Node toolbar() {
        Button fill = Icons.on(new Button("Fill drafts from the Lab Manual"), Icons.LAB_MANUAL);
        fill.setOnAction(e -> fillDrafts());
        Button pdf = Icons.on(new Button("Export PDF…"), Icons.EXPORT);
        pdf.getStyleClass().add("accent");
        pdf.setOnAction(e -> export(false));
        Button docx = Icons.on(new Button("Export Word…"), Icons.FILE);
        docx.setOnAction(e -> export(true));
        Label hint = new Label("Header, footer, name and register number: Settings → Practicum record");
        hint.getStyleClass().add("muted");
        Region sp = new Region();
        HBox.setHgrow(sp, Priority.ALWAYS);
        return new ToolBar(fill, sp, hint, docx, pdf);
    }

    private void fillDrafts() {
        String id = ctx.practical().experimentId;
        Experiment e = id == null || id.isBlank() ? null : LabManual.get().experiment(id).orElse(null);
        if (e == null) {
            ComboBox<Experiment> pick = new ComboBox<>();
            pick.getItems().setAll(LabManual.get().experiments());
            pick.setValue(pick.getItems().get(0));
            pick.setConverter(new javafx.util.StringConverter<>() {
                @Override public String toString(Experiment x) { return x == null ? "" : "Exp " + x.number + " — " + x.shortTitle; }
                @Override public Experiment fromString(String s) { return null; }
            });
            if (!Dialogs.confirm("Fill drafts", "This practical was not started from a guide. Use the drafts of the first experiment in the list? "
                    + "(Start the practical from the guide's 'New practical for this experiment' to link it.)")) return;
            e = pick.getValue();
        }
        if (!rec().isBlank() && !Dialogs.confirm("Fill drafts", "Replace sections I–X and XVII–XIX with the drafts of Exp " + e.number
                + "? Your practicum number, date and sections XI–XVI are kept.")) return;
        RecordDrafts.fill(rec(), e);
        buildForm();
        changed();
        Toasts.ok("Drafts filled from the Exp " + e.number + " guide — edit them freely.");
    }

    private RecordDocument document() throws Exception {
        AppSettings s = ctx.app().settings();
        byte[] wm = null;
        if (s.recordWatermark != null && !s.recordWatermark.isBlank()) {
            try { wm = Files.readAllBytes(Path.of(s.recordWatermark)); } catch (Exception ignored) { wm = null; }
        }
        byte[] png = rec().includeSchematic ? schematicPng.get() : null;
        return RecordDocument.build(ctx.practical(), ctx.registry(), new RecordDocument.Meta(s.studentName, s.registerNumber,
                s.recordHeaderLeft, s.recordHeaderRight, s.recordFooterLeft, wm, png));
    }

    private void export(boolean word) {
        AppSettings s = ctx.app().settings();
        FileChooser fc = new FileChooser();
        fc.setTitle(word ? "Export the practicum record (Word)" : "Export the practicum record (PDF)");
        fc.setInitialFileName(RecordDrafts.fileBase(s.recordFilePrefix, rec().practicumNo, s.registerNumber) + (word ? ".docx" : ".pdf"));
        fc.getExtensionFilters().add(word ? new FileChooser.ExtensionFilter("Word document (*.docx)", "*.docx")
                : new FileChooser.ExtensionFilter("PDF document (*.pdf)", "*.pdf"));
        File f = fc.showSaveDialog(root.getScene().getWindow());
        if (f == null) return;
        try {
            RecordDocument d = document();
            Files.write(f.toPath(), word ? RecordDocxWriter.write(d) : RecordPdfWriter.write(d));
            String exp = ctx.practical().experimentId;
            if (exp != null && !exp.isBlank()) ctx.app().progress().experimentStep(exp, ProgressStore.Step.RECORD_EXPORTED, "Exported the record of " + exp);
            Toasts.ok("Saved " + f.getName());
        } catch (Exception ex) {
            Dialogs.error("Export failed", ex.getMessage());
        }
    }

    // ================================================================== preview

    private void refreshPreview() {
        if (building || root.getScene() == null) return;
        building = true;
        Task<byte[]> t = new Task<>() {
            @Override protected byte[] call() throws Exception { return RecordPdfWriter.write(document()); }
        };
        t.setOnSucceeded(e -> {
            building = false;
            lastPdf = t.getValue();
            renderPage();
        });
        t.setOnFailed(e -> { building = false; pageLabel.setText("Preview failed: " + t.getException().getMessage()); });
        Thread th = new Thread(t, "record-preview");
        th.setDaemon(true);
        th.start();
    }

    private void renderPage() {
        if (lastPdf == null) return;
        byte[] pdf = lastPdf;
        int want = pageIndex;
        Task<javafx.scene.image.Image> t = new Task<>() {
            @Override protected javafx.scene.image.Image call() throws Exception {
                try (var d = Loader.loadPDF(pdf)) {
                    pages = d.getNumberOfPages();
                    int i = Math.min(want, pages - 1);
                    return SwingFXUtils.toFXImage(new PDFRenderer(d).renderImageWithDPI(i, 96), null);
                }
            }
        };
        t.setOnSucceeded(e -> {
            page.setImage(t.getValue());
            pageIndex = Math.min(pageIndex, pages - 1);
            pageLabel.setText("Page " + (pageIndex + 1) + " of " + pages);
        });
        Thread th = new Thread(t, "record-page");
        th.setDaemon(true);
        th.start();
    }

    // ================================================================== form

    private static List<String> lines(String s) {
        List<String> out = new ArrayList<>();
        for (String l : s.split("\n")) if (!l.isBlank()) out.add(l.strip());
        return out;
    }

    private TextField field(String value, Consumer<String> set) {
        TextField f = new TextField(value);
        f.textProperty().addListener((o, a, b) -> { set.accept(b); changed(); });
        return f;
    }

    private TextArea area(String value, int rows, Consumer<String> set) {
        TextArea a = new TextArea(value);
        a.setWrapText(true);
        a.setPrefRowCount(rows);
        a.textProperty().addListener((o, x, b) -> { set.accept(b); changed(); });
        return a;
    }

    private TextArea listArea(List<String> value, int rows, Consumer<List<String>> set) {
        return area(String.join("\n", value), rows, s -> set.accept(lines(s)));
    }

    private void section(String title, String hint, boolean expanded, Node... content) {
        VBox box = new VBox(6);
        if (!hint.isBlank()) {
            Label h = new Label(hint);
            h.getStyleClass().add("muted");
            h.setWrapText(true);
            box.getChildren().add(h);
        }
        box.getChildren().addAll(content);
        TitledPane tp = new TitledPane(title, box);
        tp.setExpanded(expanded);
        form.getChildren().add(tp);
    }

    private static Label label(String s) { Label l = new Label(s); l.getStyleClass().add("h3"); return l; }

    private void buildForm() {
        form.getChildren().clear();
        PracticumRecord r = rec();
        HBox top = new HBox(10, new Label("Practicum No."), field(r.practicumNo, v -> r.practicumNo = v), new Label("Date"), field(r.date, v -> r.date = v));
        top.setAlignment(Pos.CENTER_LEFT);
        Label source = new Label(r.draftFrom.isBlank() ? "No drafts yet — press 'Fill drafts from the Lab Manual'." : "Drafts from the " + r.draftFrom + " guide (edit freely).");
        source.getStyleClass().add("muted");
        form.getChildren().addAll(top, label("Title"), field(r.title, v -> r.title = v), source);

        section("I. Practical Significance", "", true, area(r.significance, 5, v -> r.significance = v));
        section("II. Competency and Industry-Specific Practical Skills", "Competency, then one skill per line ending with (PDO) or (CDO). The first word of each line prints bold-italic-underlined.",
                false, field(r.competency, v -> r.competency = v), listArea(r.skills, 4, v -> r.skills = v));
        section("III. Relevant CO(s)", "As stated in the Course Structure.", false, field(r.coText, v -> r.coText = v));
        section("IV. Practical Outcome (PrO)", "", false, field(r.practicalOutcome, v -> r.practicalOutcome = v));
        section("V. Related ADO(s)", "One per line.", false, listArea(r.ado, 3, v -> r.ado = v));
        section("VI. Minimum Underpinning Theory", "Separate paragraphs with a blank line.", false, area(r.theory, 8, v -> r.theory = v));
        CheckBox sch = new CheckBox("Include my schematic from the Workbench as Fig. 1");
        sch.setSelected(r.includeSchematic);
        sch.selectedProperty().addListener((o, a, b) -> { r.includeSchematic = b; changed(); });
        CheckBox pins = new CheckBox("Include the pin-connection table");
        pins.setSelected(r.includePinTable);
        pins.selectedProperty().addListener((o, a, b) -> { r.includePinTable = b; changed(); });
        section("VII. Practicum Set-up / Circuit Diagram", "", false, sch, new Label("Figure caption"), field(r.figureCaption, v -> r.figureCaption = v), pins);
        section("VIII. Resources Required", "Filled automatically from the parts and boards of this practical.", false);
        section("IX. Safety Precautions", "One per line.", false, listArea(r.safety, 4, v -> r.safety = v));
        section("X. Procedure (Self-Instructional)", "One step per line.", false, listArea(r.procedure, 8, v -> r.procedure = v));
        CheckBox st = new CheckBox("Static code listing");
        st.setSelected(r.includeStatic);
        st.selectedProperty().addListener((o, a, b) -> { r.includeStatic = b; changed(); });
        CheckBox dy = new CheckBox("Dynamic code listing");
        dy.setSelected(r.includeDynamic);
        dy.selectedProperty().addListener((o, a, b) -> { r.includeDynamic = b; changed(); });
        TextArea sample = area(r.sampleOutput, 6, v -> r.sampleOutput = v);
        sample.getStyleClass().add("mono");
        Button capture = new Button("Capture Serial Monitor output");
        capture.setOnAction(e -> {
            var run = ctx.sim().runner();
            String txt = run == null ? "" : run.environment().serial().transcripts();
            if (txt.isBlank()) { Toasts.info("Run the practical first — nothing has been printed yet."); return; }
            String[] all = txt.split("\n");
            sample.setText(String.join("\n", Arrays.copyOfRange(all, Math.max(0, all.length - 40), all.length)));
        });
        section("Listings and Sample Input & Sample Output", "The board programs are printed in a monospace font; the sample output is your captured Serial output.",
                false, new HBox(12, st, dy), capture, sample);

        TextArea used = area(resourcesText(r), 4, v -> r.resourcesUsed = parseResources(v));
        used.setPromptText("ESP32 DevKit V1 | Espressif | ESP32-WROOM-32, 30 pins | 1 | ");
        section("XI. Actual Resources Used", "One per line: resource | make | details | quantity | remarks", false, used);
        section("XII. Actual Procedure Followed", "", false, area(r.actualProcedure, 5, v -> r.actualProcedure = v));
        TextField cols = field(String.join(" | ", r.observations.columns), v -> r.observations.columns = new ArrayList<>(splitBar(v)));
        TextArea rows = area(rowsText(r.observations.rows), 5, v -> { List<List<String>> out = new ArrayList<>(); for (String l : lines(v)) out.add(splitBar(l)); r.observations.rows = out; });
        section("XIII. Observations and Dimensional Measurement", "Columns separated by |, then one row per line.", false, new Label("Columns"), cols, new Label("Rows"), rows);
        section("XIV. Results/Observations", "", false, area(r.results, 4, v -> r.results = v));
        section("XV. Interpretation of Results", "", false, area(r.interpretation, 4, v -> r.interpretation = v));
        section("XVI. Conclusions", "", false, area(r.conclusions, 4, v -> r.conclusions = v));
        section("XVII. Suggested Practicum Related Questions", "One per line.", false, listArea(r.questions, 3, v -> r.questions = v));
        section("XVIII. References / Suggestions for further reading", "One per line.", false, listArea(r.references, 3, v -> r.references = v));
        section("XIX. Suggested Assessment Scheme", "One indicator per line: text | maximum marks (default 18 process + 12 product = 30).", false,
                new Label("Process-related skills"), area(rubricText(r.process), 4, v -> r.process = parseRubric(v)),
                new Label("Product-related skills"), area(rubricText(r.product), 6, v -> r.product = parseRubric(v)));
        debounce.playFromStart();
    }

    private static List<String> splitBar(String s) {
        List<String> out = new ArrayList<>();
        for (String p : s.split("\\|", -1)) out.add(p.strip());
        return out;
    }

    private static String rowsText(List<List<String>> rows) {
        List<String> out = new ArrayList<>();
        for (List<String> r : rows) out.add(String.join(" | ", r));
        return String.join("\n", out);
    }

    private static String resourcesText(PracticumRecord r) {
        List<String> out = new ArrayList<>();
        for (PracticumRecord.ResourceUsed u : r.resourcesUsed) out.add(String.join(" | ", u.resource, u.make, u.details, u.quantity, u.remarks));
        return String.join("\n", out);
    }

    private static List<PracticumRecord.ResourceUsed> parseResources(String s) {
        List<PracticumRecord.ResourceUsed> out = new ArrayList<>();
        for (String l : lines(s)) {
            List<String> p = splitBar(l);
            while (p.size() < 5) p.add("");
            out.add(new PracticumRecord.ResourceUsed(p.get(0), p.get(1), p.get(2), p.get(3), p.get(4)));
        }
        return out;
    }

    private static String rubricText(List<PracticumRecord.Rubric> rs) {
        List<String> out = new ArrayList<>();
        for (PracticumRecord.Rubric x : rs) out.add(x.text + " | " + x.marks);
        return String.join("\n", out);
    }

    private static List<PracticumRecord.Rubric> parseRubric(String s) {
        List<PracticumRecord.Rubric> out = new ArrayList<>();
        for (String l : lines(s)) {
            int bar = l.lastIndexOf('|');
            int m = 0;
            String text = l;
            if (bar > 0) {
                try { m = Integer.parseInt(l.substring(bar + 1).strip()); text = l.substring(0, bar).strip(); } catch (NumberFormatException ignored) { }
            }
            out.add(new PracticumRecord.Rubric(text, m));
        }
        return out;
    }

    @Override public String name() { return PracticalView.RECORD; }
    @Override public Node node() { return root; }
    @Override public void onSelected() { refreshPreview(); }
    @Override public void reload() { buildForm(); }
}
