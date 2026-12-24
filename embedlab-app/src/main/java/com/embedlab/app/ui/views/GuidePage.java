package com.embedlab.app.ui.views;

import com.embedlab.app.AppContext;
import com.embedlab.app.ui.Icons;
import com.embedlab.app.ui.MainWindow;
import com.embedlab.app.ui.Toasts;
import com.embedlab.app.ui.code.SyntaxHighlighter;
import com.embedlab.assess.progress.ProgressStore;
import com.embedlab.content.labmanual.Experiment;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.Hyperlink;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.TitledPane;
import javafx.scene.input.Clipboard;
import javafx.scene.input.ClipboardContent;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import org.fxmisc.richtext.CodeArea;

/**
 * One experiment guide: title, description, corrections (Note boxes), reference circuit, components, Static and
 * Dynamic code with "Copy into my practical", expected outcome, troubleshooting, viva questions and theory links.
 * Students build the circuit themselves — the guide never builds it.
 */
public final class GuidePage {
    private final VBox page = new VBox(14);
    private final AppContext ctx;
    private final MainWindow window;
    private final Experiment e;
    private final FlowPane progress = new FlowPane(6, 6);

    public GuidePage(AppContext ctx, MainWindow window, Experiment e) {
        this.ctx = ctx;
        this.window = window;
        this.e = e;
        page.getStyleClass().add("page");
        Label eyebrow = new Label("MODULE " + e.module + " · EXPERIMENT " + e.number + " · " + e.co);
        eyebrow.getStyleClass().add("eyebrow");
        Label title = new Label(e.title);
        title.getStyleClass().add("page-title");
        title.setWrapText(true);
        FlowPane tags = new FlowPane(6, 6);
        for (String b : e.boards) {
            Label t = new Label(boardName(b));
            t.getStyleClass().add("tag");
            tags.getChildren().add(t);
        }
        Button newPractical = Icons.on(new Button("New practical for this experiment"), Icons.NEW);
        newPractical.getStyleClass().add("accent");
        newPractical.setOnAction(x -> GuideActions.newPractical(ctx, window, e));
        Button check = Icons.on(new Button("Check my circuit"), Icons.CHECK);
        check.setOnAction(x -> { GuideActions.checkCircuit(ctx, window, e); refreshProgress(); });
        Label hint = new Label("You build the circuit yourself in the Workbench; the guide only pre-selects the board(s).");
        hint.getStyleClass().add("muted");
        hint.setWrapText(true);
        HBox actions = new HBox(8, newPractical, check);
        actions.setAlignment(Pos.CENTER_LEFT);
        page.getChildren().addAll(eyebrow, title, tags, actions, hint, progress);
        refreshProgress();

        section("Description", text(e.description));
        for (Experiment.Note n : e.notes) {
            Label h = new Label("Note — " + n.title);
            h.getStyleClass().add("h3");
            VBox box = new VBox(4, h, text(n.text));
            box.getStyleClass().addAll("note-box", "warn");
            page.getChildren().add(box);
        }
        ReferenceDiagram d = new ReferenceDiagram(e);
        ScrollPane ds = new ScrollPane(d);
        ds.setPrefViewportHeight(Math.min(d.getHeight(), 420));
        ds.getStyleClass().add("diagram-frame");
        Label cap = new Label(e.figureCaption == null ? "" : e.figureCaption + "  (redrawn by EmbedLab from the reference connections)");
        cap.getStyleClass().add("muted");
        cap.setWrapText(true);
        section("Reference circuit", new VBox(6, ds, cap, connectionList()));
        section("Components", components());
        code(e.staticCode, "static");
        code(e.dynamicCode, "dynamic");
        GridPane out = new GridPane();
        out.setHgap(12);
        out.setVgap(8);
        Label s = new Label("Static"), dy = new Label("Dynamic");
        s.getStyleClass().add("h3");
        dy.getStyleClass().add("h3");
        out.addRow(0, s, text(e.expectedStatic));
        out.addRow(1, dy, text(e.expectedDynamic));
        section("Expected outcome", out);
        VBox ts = new VBox(6);
        for (String t : e.troubleshooting) ts.getChildren().add(text("•  " + t));
        section("Troubleshooting", ts);
        VBox viva = new VBox(4);
        int i = 1;
        for (Experiment.Viva v : e.viva) {
            TitledPane tp = new TitledPane(i++ + ". " + v.q, text(v.a));
            tp.setExpanded(false);
            tp.setWrapText(true);
            viva.getChildren().add(tp);
        }
        section("Viva questions (click to show the model answer)", viva);
        if (!e.topics.isEmpty()) {
            FlowPane links = new FlowPane(10, 6);
            for (String t : e.topics) {
                String name = ctx.content().topic(t).map(x -> x.title).orElse(t);
                Hyperlink h = new Hyperlink(name);
                h.setOnAction(x -> {
                    window.navigate(MainWindow.Nav.COURSE);
                    if (window.view(MainWindow.Nav.COURSE) instanceof CourseView cv) cv.openTopic(t);
                });
                links.getChildren().add(h);
            }
            section("Theory", links);
        }
        ctx.progress().experimentStep(e.id, ProgressStore.Step.GUIDE_VIEWED, "Viewed the guide of Exp " + e.number);
    }

    private void refreshProgress() {
        progress.getChildren().clear();
        ProgressStore.ExperimentProgress p = ctx.progress().experiment(e.id);
        for (ProgressStore.Step st : ProgressStore.Step.values()) {
            boolean done = p != null && p.has(st);
            Label l = new Label((done ? "✓ " : "○ ") + st.label);
            l.getStyleClass().addAll("tag", done ? "tag-ok" : "tag-muted");
            progress.getChildren().add(l);
        }
    }

    private void section(String heading, Node content) {
        Label h = new Label(heading);
        h.getStyleClass().add("h2");
        page.getChildren().addAll(h, content);
    }

    private static Label text(String s) {
        Label l = new Label(s == null ? "" : s);
        l.setWrapText(true);
        l.setMaxWidth(900);
        return l;
    }

    private Node connectionList() {
        VBox v = new VBox(3);
        for (Experiment.Connection c : e.connections) v.getChildren().add(text("•  " + (c.note == null ? c.from + " — " + c.to : c.note)));
        TitledPane tp = new TitledPane("Connections (" + e.connections.size() + ")", v);
        tp.setExpanded(false);
        return e.connections.isEmpty() ? new Region() : tp;
    }

    private Node components() {
        GridPane g = new GridPane();
        g.setHgap(16);
        g.setVgap(4);
        g.getStyleClass().add("data-grid");
        Label a = new Label("Component"), b = new Label("Specification"), q = new Label("Qty");
        for (Label l : new Label[]{a, b, q}) l.getStyleClass().add("h3");
        g.addRow(0, a, b, q);
        int r = 1;
        for (Experiment.Component c : e.components) g.addRow(r++, text(c.name), text(c.spec == null ? "" : c.spec), new Label(c.quantity));
        return g;
    }

    private void code(Experiment.Code c, String which) {
        if (c == null || c.text == null) return;
        CodeArea area = new CodeArea(c.text);
        area.setEditable(false);
        area.getStyleClass().add("guide-code");
        String lang = switch (c.language) { case "asm" -> "arm-asm"; default -> c.language; };
        area.setStyleSpans(0, SyntaxHighlighter.compute(c.text, lang));
        int lines = c.text.split("\n").length;
        area.setPrefHeight(Math.min(520, 22 + lines * 17.5));
        Button copy = Icons.on(new Button("Copy into my practical"), Icons.COPY);
        copy.setOnAction(x -> GuideActions.copyIntoPractical(ctx, window, e, c, which));
        Button clip = new Button("Copy text");
        clip.setOnAction(x -> {
            ClipboardContent cc = new ClipboardContent();
            cc.putString(c.text);
            Clipboard.getSystemClipboard().setContent(cc);
            Toasts.ok("Copied " + c.fileName);
        });
        Label file = new Label(c.fileName + " · " + boardName(c.board == null || c.board.isBlank() ? e.boards.get(0) : c.board));
        file.getStyleClass().add("muted");
        Region sp = new Region();
        HBox.setHgrow(sp, Priority.ALWAYS);
        HBox bar = new HBox(8, file, sp, clip, copy);
        bar.setAlignment(Pos.CENTER_LEFT);
        VBox box = new VBox(6, bar, area);
        if (c.secondaryText != null) {
            CodeArea sec = new CodeArea(c.secondaryText);
            sec.setEditable(false);
            sec.getStyleClass().add("guide-code");
            sec.setStyleSpans(0, SyntaxHighlighter.compute(c.secondaryText, "cpp"));
            sec.setPrefHeight(Math.min(400, 22 + c.secondaryText.split("\n").length * 17.5));
            Label sl = new Label(c.secondaryFileName + " · " + boardName(c.secondaryBoard) + " (second board — copied together with the program above)");
            sl.getStyleClass().add("muted");
            box.getChildren().addAll(sl, sec);
        }
        box.setPadding(new Insets(0, 0, 4, 0));
        section(c.title == null ? (which.equals("static") ? "Static code" : "Dynamic code") : c.title, box);
    }

    public Node node() { return page; }

    static String boardName(String id) {
        if (id == null) return "";
        return switch (id) {
            case "ESP32" -> "ESP32 DevKit V1";
            case "UNO" -> "Arduino Uno";
            case "LPC2148" -> "LPC2148 (ARM7TDMI-S)";
            case "ARM7" -> "ARM7TDMI core";
            case "FPGA" -> "FPGA board";
            default -> id;
        };
    }
}
