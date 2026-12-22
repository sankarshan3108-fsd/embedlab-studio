package com.embedlab.app.ui.code;

import com.embedlab.app.ui.Icons;

import com.embedlab.app.AppContext;
import com.embedlab.app.session.NewPracticals;
import com.embedlab.app.ui.Dialogs;
import com.embedlab.app.ui.EditTarget;
import com.embedlab.app.ui.practical.PracticalContext;
import com.embedlab.app.ui.practical.PracticalTab;
import com.embedlab.app.ui.practical.PracticalView;
import com.embedlab.clang.CompileException;
import com.embedlab.clang.Compiler;
import com.embedlab.clang.Diagnostic;
import com.embedlab.clang.Program;
import com.embedlab.clang.ast.Ast;
import com.embedlab.clang.hal.VmcuHal;
import com.embedlab.clang.interp.Costs;
import com.embedlab.clang.interp.Interpreter;
import com.embedlab.clang.interp.ProgramRunner;
import com.embedlab.clang.rt.Builtin;
import com.embedlab.clang.rt.Builtins;
import com.embedlab.circuit.model.Schematic.PlacedComponent;
import com.embedlab.core.Units;
import com.embedlab.workspace.boards.IsaBoardModel;
import com.embedlab.workspace.boards.VmcuBoardModel;
import com.embedlab.workspace.model.Practical;
import javafx.beans.property.SimpleStringProperty;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.control.ListView;
import javafx.scene.control.Separator;
import javafx.scene.control.SplitPane;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableView;
import javafx.scene.control.TextArea;
import javafx.scene.control.TextField;
import javafx.scene.control.ToolBar;
import javafx.scene.control.Tooltip;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyCodeCombination;
import javafx.scene.input.KeyCombination;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.scene.paint.Color;
import javafx.scene.shape.Circle;
import org.fxmisc.flowless.VirtualizedScrollPane;
import org.fxmisc.richtext.CodeArea;

import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The Code tab: source files of the practical, a syntax-highlighting editor with breakpoints and error markers,
 * Build, debugger controls (step into/over/out), call stack and variables.
 */
public final class CodeTab implements PracticalTab, EditTarget {

    private final PracticalContext ctx;
    private final BorderPane root = new BorderPane();
    private final ObservableList<String> files = FXCollections.observableArrayList();
    private final ListView<String> fileList = new ListView<>(files);
    private final Map<String, CodeArea> editors = new HashMap<>();
    private final StackPane editorHolder = new StackPane();
    private final Map<String, Set<Integer>> breakpoints = new HashMap<>();
    private final Map<String, List<Diagnostic>> problems = new HashMap<>();
    private final ObservableList<Diagnostic> problemItems = FXCollections.observableArrayList();
    private final ListView<Diagnostic> problemList = new ListView<>(problemItems);
    private final ComboBox<String> boardBox = new ComboBox<>();
    private final ListView<String> stackList = new ListView<>();
    private final TableView<String[]> varTable = new TableView<>();
    private final ComboBox<String> baseBox = new ComboBox<>(FXCollections.observableArrayList("Dec", "Hex", "Bin"));
    private final Label status = new Label();
    private final Label timing = new Label();
    private String current;
    private int pausedLine = -1;
    private String pausedFile;

    public CodeTab(PracticalContext ctx) {
        this.ctx = ctx;
        fileList.setCellFactory(lv -> new ListCell<>() {
            @Override protected void updateItem(String f, boolean empty) {
                super.updateItem(f, empty);
                if (empty || f == null) { setText(null); return; }
                String boards = boardsUsing(f);
                setText(f + (boards.isEmpty() ? "" : "   ← " + boards));
            }
        });
        fileList.getSelectionModel().selectedItemProperty().addListener((o, a, b) -> { if (b != null) show(b); });
        Button add = small(Icons.NEW, null, "New source file", this::newFile);
        Button ren = small(Icons.EDIT, null, "Rename the selected file", this::renameFile);
        Button del = small(Icons.TRASH, null, "Delete the selected file", this::deleteFile);
        VBox left = new VBox(6, new Label("Files"), fileList, new HBox(4, add, ren, del));
        left.setPadding(new Insets(6));
        VBox.setVgrow(fileList, Priority.ALWAYS);
        left.setMinWidth(170);

        problemList.setPrefHeight(90);
        problemList.setCellFactory(lv -> new ListCell<>() {
            @Override protected void updateItem(Diagnostic d, boolean empty) {
                super.updateItem(d, empty);
                if (empty || d == null) { setText(null); return; }
                setText((d.severity() == Diagnostic.Severity.ERROR ? "✖ " : "⚠ ") + d.file() + ":" + d.line() + "  " + d.message()
                        + (d.hint().isBlank() ? "" : "  — " + d.hint()));
                setWrapText(true);
                setPrefWidth(0);
            }
        });
        problemList.setOnMouseClicked(e -> {
            Diagnostic d = problemList.getSelectionModel().getSelectedItem();
            if (d != null) openAt(d.file(), d.line());
        });
        problemList.setPlaceholder(new Label("No problems. Press Build to check your code."));

        VBox center = new VBox(editorHolder, problemList);
        VBox.setVgrow(editorHolder, Priority.ALWAYS);

        SplitPane split = new SplitPane(left, center, debuggerPanel());
        split.setDividerPositions(0.16, 0.74);
        SplitPane.setResizableWithParent(left, false);
        root.setCenter(split);
        root.setTop(toolbar());
        setTimingNote("c");
        timing.getStyleClass().add("assumption-note");
        Region sp = new Region();
        HBox.setHgrow(sp, Priority.ALWAYS);
        HBox bottom = new HBox(10, status, sp, timing);
        bottom.setPadding(new Insets(3, 8, 3, 8));
        root.setBottom(bottom);

        ctx.sim().onPaused(this::onPaused);
        ctx.sim().onBuilt(r -> pushBreakpoints());
        ctx.sim().onActiveChanged(a -> { if (!a) clearPaused(); });
        ctx.sim().onReport(this::addProblem);
        reload();
    }

    // ------------------------------------------------------------------ layout pieces

    private Node toolbar() {
        Button build = small(org.kordamp.ikonli.feather.Feather.TOOL, "Build", "Check the selected file for errors (" + com.embedlab.core.Platform.shortcutKeyName() + "+B)", this::build);
        Button cont = small(Icons.RUN, "Continue", "Run until the next breakpoint (F5)", this::debugContinue);
        Button pause = small(Icons.PAUSE, "Pause", "Pause the program at the next statement", this::debugPause);
        Button into = small(org.kordamp.ikonli.feather.Feather.ARROW_DOWN_RIGHT, "Into", "Step into: run one statement, entering function calls (F11)", () -> debugStep("into"));
        Button over = small(org.kordamp.ikonli.feather.Feather.CORNER_DOWN_RIGHT, "Over", "Step over: run one statement, without stopping inside calls (F10)", () -> debugStep("over"));
        Button out = small(org.kordamp.ikonli.feather.Feather.ARROW_UP_LEFT, "Out", "Step out: run until the current function returns (Shift+F11)", () -> debugStep("out"));
        Button hal = small(Icons.INFO, "What does this call do?", "Shows the register writes behind the HAL call on the caret line", this::explainHal);
        boardBox.setPromptText("board");
        boardBox.setTooltip(new Tooltip("Which board the debugger controls"));
        return new ToolBar(build, new Separator(), cont, pause, into, over, out, new Label("Board"), boardBox, new Separator(), hal);
    }

    private Node debuggerPanel() {
        stackList.setPrefHeight(140);
        stackList.setMinHeight(90);
        stackList.setPlaceholder(new Label("Pause the program to see the call stack."));
        stackList.getSelectionModel().selectedIndexProperty().addListener((o, a, b) -> refreshVariables());
        TableColumn<String[], String> name = new TableColumn<>("Variable");
        name.setCellValueFactory(c -> new SimpleStringProperty(c.getValue()[0]));
        TableColumn<String[], String> val = new TableColumn<>("Value");
        val.setCellValueFactory(c -> new SimpleStringProperty(c.getValue()[1]));
        TableColumn<String[], String> type = new TableColumn<>("Type");
        type.setCellValueFactory(c -> new SimpleStringProperty(c.getValue()[2]));
        name.setPrefWidth(100);
        val.setPrefWidth(120);
        type.setPrefWidth(80);
        varTable.getColumns().setAll(List.of(name, val, type));
        Label noVars = new Label("Variables appear here while the program is paused.");
        noVars.setWrapText(true);
        noVars.getStyleClass().add("muted");
        varTable.setPlaceholder(noVars);
        baseBox.setValue("Dec");
        baseBox.valueProperty().addListener((o, a, b) -> refreshVariables());
        VBox box = new VBox(6, new Label("Call stack"), stackList, new HBox(8, new Label("Variables"), baseBox), varTable);
        VBox.setVgrow(varTable, Priority.ALWAYS);
        box.setPadding(new Insets(6));
        box.setMinWidth(230);
        return box;
    }

    private static Button small(org.kordamp.ikonli.Ikon icon, String t, String tip, Runnable r) {
        Button b = new Button(t, Icons.of(icon));
        if (t == null) b.setAccessibleText(tip);
        b.setTooltip(new Tooltip(tip));
        b.setOnAction(e -> r.run());
        b.setFocusTraversable(false);
        return b;
    }

    // ------------------------------------------------------------------ files

    private Practical p() { return ctx.practical(); }

    private String boardsUsing(String file) {
        List<String> ids = new ArrayList<>();
        for (PlacedComponent c : p().schematic.components) if (file.equals(c.props.get("program"))) ids.add(c.id);
        return String.join(", ", ids);
    }

    @Override public void reload() {
        String keep = current;
        files.setAll(p().sources.stream().map(s -> s.name).toList());
        for (String f : new ArrayList<>(editors.keySet())) if (p().source(f).isEmpty()) editors.remove(f);
        refreshBoards();
        if (keep != null && files.contains(keep)) fileList.getSelectionModel().select(keep);
        else if (!files.isEmpty()) fileList.getSelectionModel().select(0);
        else {
            Label l = new Label("No source files yet. Click ＋ New to add one, or place a board on the Circuit tab.");
            l.getStyleClass().add("muted");
            editorHolder.getChildren().setAll(l);
        }
    }

    private void refreshBoards() {
        String sel = boardBox.getValue();
        List<String> ids = new ArrayList<>();
        for (PlacedComponent c : p().schematic.components) if (c.props.containsKey("program")) ids.add(c.id);
        boardBox.getItems().setAll(ids);
        if (sel != null && ids.contains(sel)) boardBox.setValue(sel);
        else if (!ids.isEmpty()) boardBox.setValue(ids.get(0));
    }

    private String languageOf(String file) {
        return p().source(file).map(s -> s.language).orElse(file.endsWith(".c") || file.endsWith(".h") ? "c" : "asm8051");
    }

    private CodeArea editorFor(String file) {
        return editors.computeIfAbsent(file, f -> {
            CodeArea area = new CodeArea(p().source(f).map(s -> s.text).orElse(""));
            area.getStyleClass().add("code-area");
            area.setParagraphGraphicFactory(line -> gutter(f, line));
            String lang = languageOf(f);
            area.setStyleSpans(0, SyntaxHighlighter.compute(area.getText(), lang));
            area.multiPlainChanges().successionEnds(Duration.ofMillis(200)).subscribe(ch -> {
                area.setStyleSpans(0, SyntaxHighlighter.compute(area.getText(), lang));
                markLines(f);
            });
            area.textProperty().addListener((o, a, b) -> {
                p().source(f).ifPresent(s -> s.text = b);
                ctx.changed();
            });
            area.addEventFilter(javafx.scene.input.KeyEvent.KEY_PRESSED, e -> {
                if (new KeyCodeCombination(KeyCode.B, KeyCombination.SHORTCUT_DOWN).match(e)) { build(); e.consume(); }
                else if (e.getCode() == KeyCode.F9) { toggleBreakpoint(f, area.getCurrentParagraph() + 1); e.consume(); }
                else if (e.getCode() == KeyCode.F11 && e.isShiftDown()) { debugStep("out"); e.consume(); }
                else if (e.getCode() == KeyCode.F11) { debugStep("into"); e.consume(); }
                else if (e.getCode() == KeyCode.TAB && !e.isShiftDown()) { area.replaceSelection("    "); e.consume(); }
                else if (e.getCode() == KeyCode.ENTER) {
                    // keep the indentation of the current line
                    String line = area.getParagraph(area.getCurrentParagraph()).getText();
                    int n = 0;
                    while (n < line.length() && line.charAt(n) == ' ') n++;
                    int indent = n + (line.stripTrailing().endsWith("{") ? 4 : 0);
                    javafx.application.Platform.runLater(() -> area.insertText(area.getCaretPosition(), " ".repeat(indent)));
                }
            });
            area.focusedProperty().addListener((o, a, foc) -> { if (foc) ctx.window().setEditTarget(this); });
            return area;
        });
    }

    private Node gutter(String file, int paragraph) {
        int line = paragraph + 1;
        boolean bp = breakpoints.getOrDefault(file, Set.of()).contains(line);
        boolean err = problems.getOrDefault(file, List.of()).stream().anyMatch(d -> d.line() == line && d.severity() == Diagnostic.Severity.ERROR);
        boolean here = line == pausedLine && file.equals(pausedFile);
        Circle dot = new Circle(5, bp ? Color.web("#DC2626") : Color.TRANSPARENT);
        dot.setStroke(bp ? Color.web("#991B1B") : Color.TRANSPARENT);
        Label num = new Label(String.format("%3d", line));
        num.getStyleClass().addAll("lineno", "mono");
        Label marker = new Label(here ? "➜" : err ? "✖" : " ");
        marker.setStyle(here ? "-fx-text-fill: #CA8A04; -fx-font-weight: bold;" : "-fx-text-fill: #DC2626;");
        marker.setMinWidth(12);
        HBox h = new HBox(3, dot, num, marker);
        h.setAlignment(Pos.CENTER_LEFT);
        h.setPadding(new Insets(0, 4, 0, 4));
        h.setStyle("-fx-cursor: hand;");
        Tooltip.install(h, new Tooltip("Click to toggle a breakpoint (F9)"));
        h.setOnMouseClicked(e -> toggleBreakpoint(file, line));
        return h;
    }

    private void markLines(String file) {
        CodeArea a = editors.get(file);
        if (a == null) return;
        Set<Integer> errLines = new HashSet<>();
        for (Diagnostic d : problems.getOrDefault(file, List.of())) if (d.severity() == Diagnostic.Severity.ERROR) errLines.add(d.line());
        for (int i = 0; i < a.getParagraphs().size(); i++) {
            int line = i + 1;
            List<String> st = new ArrayList<>();
            if (line == pausedLine && file.equals(pausedFile)) st.add("current-line");
            else if (errLines.contains(line)) st.add("error-line");
            a.setParagraphStyle(i, st);
        }
        a.setParagraphGraphicFactory(l -> gutter(file, l));
    }

    private void show(String file) {
        current = file;
        CodeArea a = editorFor(file);
        editorHolder.getChildren().setAll(new VirtualizedScrollPane<>(a));
        markLines(file);
        setTimingNote(languageOf(file));
        String boards = boardsUsing(file);
        status.setText(file + (boards.isEmpty() ? "  (not used by any board — select it in a board's Program property)" : "  ·  runs on " + boards));
    }

    /** The timing assumption depends on what runs the file: C on the VMCU is approximate, assembly is cycle-counted. */
    private void setTimingNote(String lang) {
        switch (lang) {
            case "asm8051" -> { timing.setText("8051 timing: cycle-exact, 12 clocks per machine cycle · SIMULATED — not real hardware");
                timing.setTooltip(new Tooltip("Every instruction takes its datasheet number of machine cycles (1, 2 or 4).")); }
            case "rv32i" -> { timing.setText("RV32I timing: 5-stage pipeline model · SIMULATED — not real hardware");
                timing.setTooltip(new Tooltip("1 cycle per instruction + 1 per load-use stall + 2 per taken branch or jump (flush).")); }
            default -> { timing.setText("Approximate timing (cycle-cost model) · SIMULATED — not real hardware");
                timing.setTooltip(new Tooltip(Costs.DESCRIPTION)); }
        }
    }

    /** Open a file at a line (from console links and breakpoints). */
    public void openAt(String file, int line) {
        ctx.view().select(PracticalView.CODE);
        if (file != null && files.contains(file)) fileList.getSelectionModel().select(file);
        CodeArea a = current == null ? null : editors.get(current);
        if (a == null || line < 1) return;
        int para = Math.min(line - 1, a.getParagraphs().size() - 1);
        a.moveTo(para, 0);
        a.requestFollowCaret();
        a.requestFocus();
    }

    private void newFile() {
        Optional<String> n = Dialogs.prompt("New source file", "File name (e.g. sensors.c, util.h, main_8051.asm, prog.s)", "main.c");
        if (n.isEmpty() || n.get().isBlank()) return;
        String name = NewPracticals.uniqueName(p(), n.get().trim());
        String lang = name.endsWith(".asm") || name.endsWith(".a51") ? "asm8051" : name.endsWith(".s") || name.endsWith(".S") ? "rv32i" : "c";
        String text = lang.equals("c") && name.endsWith(".c") ? NewPracticals.template(NewPracticals.Board.VMCU) : "";
        p().sources.add(new Practical.SourceFile(name, lang, text));
        ctx.changed();
        reload();
        fileList.getSelectionModel().select(name);
    }

    private void renameFile() {
        if (current == null) return;
        Optional<String> n = Dialogs.prompt("Rename file", "New name for " + current, current);
        if (n.isEmpty() || n.get().isBlank() || n.get().equals(current)) return;
        if (p().source(n.get()).isPresent()) { Dialogs.error("Rename", "A file named " + n.get() + " already exists."); return; }
        String old = current;
        p().source(old).ifPresent(s -> s.name = n.get().trim());
        for (PlacedComponent c : p().schematic.components) if (old.equals(c.props.get("program"))) c.props.put("program", n.get().trim());
        CodeArea a = editors.remove(old);
        if (a != null) editors.put(n.get().trim(), a);
        current = n.get().trim();
        ctx.changed();
        reload();
    }

    private void deleteFile() {
        if (current == null) return;
        String used = boardsUsing(current);
        if (!Dialogs.confirm("Delete file", "Delete " + current + "?" + (used.isEmpty() ? "" : "\nIt is the program of " + used + ".")
                + "\nThis can be undone only by closing the practical without saving.")) return;
        String f = current;
        p().sources.removeIf(s -> s.name.equals(f));
        editors.remove(f);
        current = null;
        ctx.changed();
        reload();
    }

    // ------------------------------------------------------------------ build & problems

    private void build() {
        if (current == null) return;
        flush();
        String lang = languageOf(current);
        problems.remove(current);
        if (!lang.equals("c")) {
            String text = p().source(current).map(s -> s.text).orElse("");
            boolean m51 = lang.equals("asm8051");
            var res = m51 ? com.embedlab.isa.mcs51.Mcs51Asm.assemble(current, text) : com.embedlab.isa.rv32.Rv32Asm.assemble(current, text);
            List<Diagnostic> ds = new ArrayList<>();
            for (var d : res.diagnostics)
                ds.add(d.severity() == com.embedlab.isa.asm.AsmResult.Severity.ERROR ? Diagnostic.error(d.file(), d.line(), 1, d.message(), d.hint())
                        : Diagnostic.warning(d.file(), d.line(), 1, d.message(), d.hint()));
            problems.put(current, ds);
            String isa = m51 ? "8051" : "RV32I";
            if (res.ok()) {
                status.setText("Assembled for " + isa + ": " + res.codeSize + " bytes of code, " + res.lineToAddress.size() + " instructions"
                        + (ds.isEmpty() ? "." : ", " + ds.size() + " warning(s)."));
                ctx.app().console(AppContext.ConsoleLevel.INFO, "Build", current + ": assembled for " + isa + " (" + res.codeSize + " bytes).");
            } else {
                status.setText("Assembly failed: " + res.errors().get(0).message());
            }
            for (Diagnostic d : ds) ctx.app().console(d.severity() == Diagnostic.Severity.ERROR ? AppContext.ConsoleLevel.ERROR : AppContext.ConsoleLevel.WARN,
                    "Build", d.toString(), () -> openAt(d.file(), d.line()));
            refreshProblems();
            markLines(current);
            return;
        }
        long clock = 16_000_000;
        double vdd = 3.3;
        for (PlacedComponent c : p().schematic.components) {
            if (current.equals(c.props.get("program"))) {
                clock = (long) (Units.parseOr(c.props.get("clock"), 16) * 1e6);
                vdd = c.prop("io", "3.3 V").startsWith("5") ? 5.0 : 3.3;
            }
        }
        try {
            Program prog = Compiler.compile(current, n -> p().source(n).map(s -> s.text).orElse(null), new Compiler.Options(clock, vdd));
            List<Diagnostic> w = new ArrayList<>(prog.warnings());
            problems.put(current, w);
            status.setText("Build OK: ~" + prog.codeSizeBytes() + " bytes of code (estimate), " + prog.globalsBytes() + " bytes of globals"
                    + (w.isEmpty() ? "." : ", " + w.size() + " warning(s)."));
            ctx.app().console(AppContext.ConsoleLevel.INFO, "Build", current + ": build OK (" + w.size() + " warnings).");
            for (Diagnostic d : w) ctx.app().console(AppContext.ConsoleLevel.WARN, "Build", d.toString(), () -> openAt(d.file(), d.line()));
        } catch (CompileException e) {
            problems.put(current, new ArrayList<>(e.diagnostics()));
            status.setText("Build failed: " + e.diagnostics().get(0).message());
            for (Diagnostic d : e.diagnostics())
                ctx.app().console(AppContext.ConsoleLevel.ERROR, "Build", d.toString(), () -> openAt(d.file(), d.line()));
        }
        refreshProblems();
        markLines(current);
    }

    private void addProblem(com.embedlab.workspace.sim.SimEnvironment.Report r) {
        Diagnostic d = r.error() ? Diagnostic.error(r.file(), r.line(), 1, r.message(), r.hint())
                : Diagnostic.warning(r.file(), r.line(), 1, r.message(), r.hint());
        problems.computeIfAbsent(r.file(), k -> new ArrayList<>()).add(d);
        javafx.application.Platform.runLater(() -> {
            refreshProblems();
            if (r.file() != null && r.file().equals(current)) markLines(current);
        });
    }

    /** Forget run-time problems from a previous simulation (called when a new simulation starts). */
    public void clearProblems() {
        problems.clear();
        refreshProblems();
        if (current != null) markLines(current);
    }

    private void refreshProblems() {
        List<Diagnostic> all = new ArrayList<>();
        problems.values().forEach(all::addAll);
        all.sort((a, b) -> a.severity() == b.severity() ? Integer.compare(a.line(), b.line()) : a.severity().compareTo(b.severity()));
        problemItems.setAll(all);
    }

    // ------------------------------------------------------------------ breakpoints & debugging

    /** Toggle a breakpoint (also used by the developer UI-check script). */
    public void toggleBreakpointAt(String file, int line) { toggleBreakpoint(file, line); }

    private void toggleBreakpoint(String file, int line) {
        Set<Integer> s = breakpoints.computeIfAbsent(file, k -> new HashSet<>());
        if (!s.remove(line)) s.add(line);
        markLines(file);
        pushBreakpoints();
    }

    private void pushBreakpoints() {
        Set<String> all = new HashSet<>();
        breakpoints.forEach((f, lines) -> lines.forEach(l -> all.add(f + ":" + l)));
        for (VmcuBoardModel b : boards()) if (b.runner() != null) b.runner().setBreakpoints(all);
        Map<String, Set<Integer>> copy = new HashMap<>();
        breakpoints.forEach((f, l) -> copy.put(f, Set.copyOf(l)));
        ctx.sim().post(e -> {
            for (var s : e.slots()) if (s.model() instanceof IsaBoardModel b) b.setBreakpointLines(copy.getOrDefault(b.programFile(), Set.of()));
        });
    }

    private List<VmcuBoardModel> boards() {
        List<VmcuBoardModel> out = new ArrayList<>();
        var r = ctx.sim().runner();
        if (r == null) return out;
        for (var s : r.engine().slots()) if (s.model() instanceof VmcuBoardModel b) out.add(b);
        return out;
    }

    /** What the debugger needs from a board, for the C interpreter (VMCU) and the instruction-set boards alike. */
    private interface Debuggable {
        String id();
        boolean paused();
        String pausedFile();
        int pausedLine();
        void requestPause();
        void resume();
        void step(String how);
    }

    private Debuggable adapt(String id, Object model) {
        if (model instanceof VmcuBoardModel b && b.runner() != null) return new Debuggable() {
            public String id() { return id; }
            public boolean paused() { return b.runner().state() == ProgramRunner.State.PAUSED; }
            public String pausedFile() { return b.runner().pausedFile(); }
            public int pausedLine() { return b.runner().pausedLine(); }
            public void requestPause() { b.runner().requestPause(); }
            public void resume() { b.runner().resume(); }
            public void step(String how) {
                switch (how) {
                    case "into" -> b.runner().stepInto();
                    case "out" -> b.runner().stepOut();
                    default -> b.runner().stepOver();
                }
            }
        };
        if (model instanceof IsaBoardModel b && b.machine() != null) return new Debuggable() {
            public String id() { return id; }
            public boolean paused() { return b.state() == IsaBoardModel.State.PAUSED; }
            public String pausedFile() { return b.programFile(); }
            public int pausedLine() { return b.currentLine(); }
            public void requestPause() { ctx.sim().post(e -> b.requestPause()); }
            public void resume() { ctx.sim().post(e -> b.resume()); }
            public void step(String how) { ctx.sim().post(e -> b.stepInstruction()); }   // assembly: always one instruction
        };
        return null;
    }

    private List<Debuggable> debuggables() {
        List<Debuggable> out = new ArrayList<>();
        var r = ctx.sim().runner();
        if (r == null) return out;
        for (var s : r.engine().slots()) {
            Debuggable d = adapt(s.component().id, s.model());
            if (d != null) out.add(d);
        }
        return out;
    }

    private Debuggable selectedBoard() {
        var r = ctx.sim().runner();
        if (r == null) return null;
        String id = boardBox.getValue();
        if (id != null) {
            Debuggable d = adapt(id, r.engine().model(id));
            if (d != null) return d;
        }
        List<Debuggable> all = debuggables();
        return all.isEmpty() ? null : all.get(0);
    }

    private void debugContinue() {
        Debuggable b = selectedBoard();
        if (b != null) b.resume();
        clearPaused();
        ctx.window().simControls().run();
    }

    private void debugPause() {
        Debuggable b = selectedBoard();
        if (b == null) { ctx.window().simControls().pause(); return; }
        b.requestPause();
    }

    private void debugStep(String how) {
        flush();
        if (!ctx.sim().active()) {
            // start debugging: stop at the first statement / instruction
            ctx.sim().buildIfNeeded();
            Debuggable b = selectedBoard();
            if (b != null) b.requestPause();
            ctx.window().simControls().run();
            return;
        }
        Debuggable b = selectedBoard();
        if (b == null) return;
        if (!b.paused()) { b.requestPause(); ctx.window().simControls().run(); return; }
        b.step(how);
        clearPaused();
        ctx.window().simControls().run();
    }

    private void onPaused() {
        Debuggable b = selectedBoard();
        for (Debuggable x : debuggables()) if (x.paused()) { b = x; break; }
        if (b == null || !b.paused()) return;
        boardBox.setValue(b.id());
        pausedFile = b.pausedFile();
        pausedLine = b.pausedLine();
        openAt(pausedFile, pausedLine);
        markLines(pausedFile);
        List<String> stack = new ArrayList<>();
        var r = ctx.sim().runner();
        Object model = r == null ? null : r.engine().model(b.id());
        if (model instanceof VmcuBoardModel v) {
            for (Interpreter.Frame f : v.runner().callStack()) stack.add(f.function.name + "()  line " + f.line);
        } else if (model instanceof IsaBoardModel ib && ib.machine() != null) {
            var m = ib.machine();
            stack.add(String.format(ib.is8051() ? "PC %04XH  %s" : "pc 0x%08X  %s", m.pc(), m.disassemble(m.pc()).text()));
        }
        stackList.getItems().setAll(stack);
        stackList.getSelectionModel().select(0);
        refreshVariables();
        status.setText(b.id() + " paused at " + pausedFile + ":" + pausedLine
                + (model instanceof IsaBoardModel ? " — Step runs one instruction; Continue runs on." : " — step with Into, Over, Out or Continue."));
    }

    private void clearPaused() {
        String f = pausedFile;
        pausedLine = -1;
        pausedFile = null;
        stackList.getItems().clear();
        varTable.getItems().clear();
        if (f != null) markLines(f);
    }

    private void refreshVariables() {
        varTable.getItems().clear();
        var r = ctx.sim().runner();
        Debuggable d = selectedBoard();
        if (r == null || d == null || !d.paused()) return;
        Object model = r.engine().model(d.id());
        int base = switch (baseBox.getValue()) { case "Hex" -> 16; case "Bin" -> 2; default -> 10; };
        if (model instanceof IsaBoardModel ib && ib.machine() != null) {
            for (var reg : ib.machine().registers()) {
                String v = base == 16 ? reg.hex() : base == 2 ? Long.toBinaryString(reg.value()) : String.valueOf(reg.value());
                varTable.getItems().add(new String[]{reg.name(), v, reg.description()});
            }
            return;
        }
        if (!(model instanceof VmcuBoardModel b)) return;
        List<Interpreter.Frame> frames = b.runner().callStack();
        Interpreter in = b.runner().interpreter();
        int idx = Math.max(0, stackList.getSelectionModel().getSelectedIndex());
        if (idx < frames.size()) {
            Interpreter.Frame f = frames.get(idx);
            for (Ast.Var v : f.function.locals) {
                if (!v.isParam && (v.line > f.line || f.line > v.scopeEndLine)) continue;
                varTable.getItems().add(new String[]{v.name, in.formatVar(v, f, base), v.type.name()});
            }
        }
        for (Ast.Var v : b.program().globals()) {
            varTable.getItems().add(new String[]{(v.isStatic ? "static " : "") + v.name, in.formatVar(v, null, base), v.type.name() + " (global)"});
        }
    }

    // ------------------------------------------------------------------ HAL explanation

    private static final Pattern CALL = Pattern.compile("\\b((?:Serial1?|Wire|SPI)\\.)?([A-Za-z_]\\w*)\\s*\\(");

    private void explainHal() {
        CodeArea a = current == null ? null : editors.get(current);
        if (a == null) return;
        int line = a.getCurrentParagraph() + 1;
        String text = a.getParagraph(line - 1).getText();
        Builtins builtins = VmcuHal.create();
        StringBuilder sb = new StringBuilder();
        var run = ctx.sim().runner();
        Debuggable sel = selectedBoard();
        VmcuBoardModel b = run != null && sel != null && run.engine().model(sel.id()) instanceof VmcuBoardModel v ? v : null;
        Map<String, List<String>> traces = b == null || b.runner() == null ? Map.of()
                : b.runner().interpreter().halTraces().getOrDefault(current + ":" + line, new LinkedHashMap<>());
        Matcher m = CALL.matcher(text);
        while (m.find()) {
            String obj = m.group(1) == null ? null : m.group(1).substring(0, m.group(1).length() - 1);
            Builtin bi = builtins.get(obj, m.group(2));
            if (bi == null) continue;
            sb.append(bi.signature()).append("\n  ").append(bi.doc()).append("\n  Cost ≈ ").append(bi.cycles()).append(" cycles + waiting.\n");
            List<String> tr = traces.get(bi.key());
            if (tr != null && !tr.isEmpty()) {
                sb.append("  Register writes the last time it ran:\n");
                for (String t : tr) sb.append("    ").append(t).append('\n');
            } else {
                sb.append("  (Run the program to see the actual register writes.)\n");
            }
            sb.append('\n');
        }
        if (sb.length() == 0) sb.append("Line ").append(line).append(" has no HAL call. Put the caret on a line with pinMode, digitalWrite, "
                + "delay, attachInterrupt, analogWrite, Serial.print …");
        TextArea ta = new TextArea(sb.toString());
        ta.setEditable(false);
        ta.setPrefSize(640, 320);
        ta.getStyleClass().add("mono");
        javafx.scene.control.Dialog<Void> d = new javafx.scene.control.Dialog<>();
        d.setTitle("What does this HAL call do?");
        d.setHeaderText("Line " + line + ": " + text.strip());
        d.getDialogPane().setContent(ta);
        d.getDialogPane().getButtonTypes().add(javafx.scene.control.ButtonType.CLOSE);
        d.initOwner(Dialogs.owner());
        d.showAndWait();
    }

    // ------------------------------------------------------------------ PracticalTab / EditTarget

    @Override public String name() { return PracticalView.CODE; }
    @Override public Node node() { return root; }

    @Override public void onSelected() {
        ctx.window().setEditTarget(this);
        String keep = current;
        files.setAll(p().sources.stream().map(s -> s.name).toList());
        refreshBoards();
        fileList.refresh();
        if (keep != null && files.contains(keep)) show(keep);
        else if (!files.isEmpty()) fileList.getSelectionModel().select(0);
    }

    @Override public void flush() {
        for (Map.Entry<String, CodeArea> e : editors.entrySet()) p().source(e.getKey()).ifPresent(s -> s.text = e.getValue().getText());
    }

    /** Select the file a board runs (board double-click). */
    public void showProgramOf(PlacedComponent board) {
        String f = board.props.get("program");
        boardBox.setValue(board.id);
        if (f != null && files.contains(f)) fileList.getSelectionModel().select(f);
    }

    @Override public void undo() { CodeArea a = current == null ? null : editors.get(current); if (a != null) a.undo(); }
    @Override public void redo() { CodeArea a = current == null ? null : editors.get(current); if (a != null) a.redo(); }
    @Override public void cut() { CodeArea a = current == null ? null : editors.get(current); if (a != null) a.cut(); }
    @Override public void copy() { CodeArea a = current == null ? null : editors.get(current); if (a != null) a.copy(); }
    @Override public void paste() { CodeArea a = current == null ? null : editors.get(current); if (a != null) a.paste(); }
    @Override public void selectAll() { CodeArea a = current == null ? null : editors.get(current); if (a != null) a.selectAll(); }
}
