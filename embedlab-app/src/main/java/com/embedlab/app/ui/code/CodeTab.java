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
import com.embedlab.clang.interp.Interpreter;
import com.embedlab.clang.interp.ProgramRunner;
import com.embedlab.clang.rt.Builtin;
import com.embedlab.clang.rt.Builtins;
import com.embedlab.circuit.model.Schematic.PlacedComponent;
import com.embedlab.core.Units;
import com.embedlab.workspace.boards.ProgrammableModel;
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
        com.embedlab.app.DebugScript.register("compare", arg -> compareRuns());   // UI checks
        com.embedlab.app.DebugScript.register("program", arg -> setActive(arg)); // program:static | program:dynamic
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
        boardBox.setTooltip(new Tooltip("Which board the Static/Dynamic switch and the debugger control"));
        staticBtn.setToggleGroup(programGroup);
        dynamicBtn.setToggleGroup(programGroup);
        staticBtn.getStyleClass().add("first");
        dynamicBtn.getStyleClass().add("last");
        staticBtn.setTooltip(new Tooltip("Run the board's Static program (the manual's fixed test)"));
        dynamicBtn.setTooltip(new Tooltip("Run the board's Dynamic program (sensor-driven / interactive)"));
        javafx.scene.layout.HBox seg = new javafx.scene.layout.HBox(staticBtn, dynamicBtn);
        seg.getStyleClass().add("segmented");
        staticBtn.setOnAction(e -> setActive("static"));
        dynamicBtn.setOnAction(e -> setActive("dynamic"));
        boardBox.valueProperty().addListener((o, a, v) -> syncActive());
        Button compare = small(org.kordamp.ikonli.feather.Feather.COLUMNS, "Compare", "Run the Static and the Dynamic program and show their outputs side by side",
                this::compareRuns);
        javafx.scene.control.MenuButton arm = new javafx.scene.control.MenuButton("ARM");
        Icons.on(arm, Icons.CHIP);
        arm.setTooltip(new Tooltip("Assembly tools for the open .s file: listing, call harness, export"));
        javafx.scene.control.MenuItem listing = new javafx.scene.control.MenuItem("Listing (addresses + machine code)");
        javafx.scene.control.MenuItem call = new javafx.scene.control.MenuItem("Call routine… (set R0–R3, run until BX LR)");
        javafx.scene.control.MenuItem export = new javafx.scene.control.MenuItem("Export for arm-none-eabi-as / QEMU…");
        listing.setOnAction(e -> withAsm(ArmTools::listing));
        call.setOnAction(e -> withAsm(ArmTools::callHarness));
        export.setOnAction(e -> withAsm(ArmTools::export));
        arm.getItems().addAll(listing, call, export);
        javafx.scene.control.MenuButton vhdl = new javafx.scene.control.MenuButton("VHDL");
        Icons.on(vhdl, Icons.WAVE);
        vhdl.setTooltip(new Tooltip("VHDL tools: testbench & waveforms, FPGA board waveforms, export for GHDL"));
        javafx.scene.control.MenuItem tb = new javafx.scene.control.MenuItem("Testbench & waveforms… (open .vhd file)");
        javafx.scene.control.MenuItem live = new javafx.scene.control.MenuItem("Waveforms of the running FPGA board");
        tb.setOnAction(e -> withVhdl());
        live.setOnAction(e -> VhdlTools.boardWaveforms(ctx));
        vhdl.getItems().addAll(tb, live);
        com.embedlab.app.DebugScript.register("vhdltb", x -> withVhdl());
        com.embedlab.app.DebugScript.register("armlisting", x -> withAsm(ArmTools::listing));
        com.embedlab.app.DebugScript.register("armcall", x -> withAsm(ArmTools::callHarness));
        return new ToolBar(new Label("Board"), boardBox, seg, compare, new Separator(), build, new Separator(), cont, pause, into, over, out,
                new Separator(), hal, arm, vhdl);
    }

    private interface AsmAction { void run(PracticalContext ctx, String file, String source); }

    /** Run an assembly tool on the open file (with the editor's current text). */
    private void withAsm(AsmAction action) {
        if (current == null || !ArmTools.isAssembly(current)) {
            Dialogs.info("ARM tools", "Open an ARM assembly file (.s) first — e.g. the ARM7TDMI core board's Static program.");
            return;
        }
        CodeArea a = editors.get(current);
        action.run(ctx, current, a == null ? p().source(current).map(x -> x.text).orElse("") : a.getText());
    }

    private void withVhdl() {
        if (current == null || !VhdlTools.isVhdl(current)) {
            Dialogs.info("VHDL tools", "Open a VHDL file (.vhd) first — e.g. the FPGA board's Static design.");
            return;
        }
        CodeArea a = editors.get(current);
        VhdlTools.testbench(ctx, current, a == null ? p().source(current).map(x -> x.text).orElse("") : a.getText());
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
        for (PlacedComponent c : p().schematic.components) {
            if (file.equals(c.props.get("program"))) ids.add(c.id + " (Static)");
            else if (file.equals(c.props.get("programDynamic"))) ids.add(c.id + " (Dynamic)");
        }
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

    private final javafx.scene.control.ToggleGroup programGroup = new javafx.scene.control.ToggleGroup();
    private final javafx.scene.control.ToggleButton staticBtn = new javafx.scene.control.ToggleButton("Static");
    private final javafx.scene.control.ToggleButton dynamicBtn = new javafx.scene.control.ToggleButton("Dynamic");

    private PlacedComponent selectedBoardComponent() {
        String id = boardBox.getValue();
        return id == null ? null : p().schematic.component(id).orElse(null);
    }

    /** Reflect the selected board's active program in the segmented switch. */
    private void syncActive() {
        PlacedComponent c = selectedBoardComponent();
        boolean has = c != null && c.props.containsKey("programDynamic");
        staticBtn.setDisable(!has);
        dynamicBtn.setDisable(!has);
        if (!has) { programGroup.selectToggle(null); return; }
        (c.prop("active", "static").equals("dynamic") ? dynamicBtn : staticBtn).setSelected(true);
    }

    /** Switch the board between its Static and Dynamic program and open that file. */
    private void setActive(String which) {
        PlacedComponent c = selectedBoardComponent();
        if (c == null) return;
        if (!which.equals(c.prop("active", "static"))) {
            c.props.put("active", which);
            ctx.changed();
            ctx.app().console(AppContext.ConsoleLevel.INFO, "Code", c.id + " now runs its " + (which.equals("dynamic") ? "Dynamic" : "Static")
                    + " program. Press Run to start it.");
        }
        String f = c.props.get(which.equals("dynamic") ? "programDynamic" : "program");
        if (f != null && files.contains(f)) fileList.getSelectionModel().select(f);
        syncActive();
    }

    private void compareRuns() {
        PlacedComponent c = selectedBoardComponent();
        if (c == null || !c.props.containsKey("programDynamic")) {
            Dialogs.info("Compare Static and Dynamic", "Select a board that has a Static and a Dynamic program first.");
            return;
        }
        flush();
        CompareView.show(ctx, c);
    }

    private void refreshBoards() {
        String sel = boardBox.getValue();
        List<String> ids = new ArrayList<>();
        for (PlacedComponent c : p().schematic.components) if (c.props.containsKey("program")) ids.add(c.id);
        boardBox.getItems().setAll(ids);
        if (sel != null && ids.contains(sel)) boardBox.setValue(sel);
        else if (!ids.isEmpty()) boardBox.setValue(ids.get(0));
        syncActive();
    }

    private String languageOf(String file) {
        return p().source(file).map(s -> s.language).orElse(file.endsWith(".s") || file.endsWith(".S") ? "arm-asm"
                : file.endsWith(".vhd") || file.endsWith(".vhdl") ? "vhdl" : file.endsWith(".py") ? "python"
                : file.endsWith(".ino") || file.endsWith(".cpp") ? "cpp" : "c");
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

    /** The timing assumption depends on the board that runs the file. */
    private void setTimingNote(String lang) {
        switch (lang) {
            default -> {
                var t = targetFor(current == null ? "" : current);
                timing.setText(t.displayName() + ": approximate timing (cycle-cost model) · SIMULATED — not real hardware");
                timing.setTooltip(new Tooltip(t.costs().description()));
            }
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
        Optional<String> n = Dialogs.prompt("New source file", "File name (e.g. sketch_static.ino, helpers.h, main.c, kernel.s, design.vhd)", "sketch.ino");
        if (n.isEmpty() || n.get().isBlank()) return;
        String name = NewPracticals.uniqueName(p(), n.get().trim());
        String lang = name.endsWith(".s") || name.endsWith(".S") ? "arm-asm" : name.endsWith(".vhd") || name.endsWith(".vhdl") ? "vhdl"
                : name.endsWith(".ino") || name.endsWith(".cpp") ? "cpp" : "c";
        String text = name.endsWith(".ino") ? NewPracticals.template(NewPracticals.Board.ESP32, "New") : "";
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
        if (!lang.equals("c") && !lang.equals("cpp")) {
            // ARM assembly and VHDL get their own build tools in later phases of v2.0
            status.setText("This file type is built by its board's own tool.");
            return;
        }
        com.embedlab.clang.Target target = targetFor(current);
        try {
            Program prog = Compiler.compile(current, n -> p().source(n).map(s -> s.text).orElse(null), target);
            List<Diagnostic> w = new ArrayList<>(prog.warnings());
            problems.put(current, w);
            status.setText("Build OK for " + target.displayName() + ": ~" + prog.codeSizeBytes() + " bytes of code (estimate), " + prog.globalsBytes() + " bytes of globals"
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

    /** The toolchain of the board that runs this file (ESP32 if no board uses it yet). */
    private com.embedlab.clang.Target targetFor(String file) {
        for (PlacedComponent c : p().schematic.components) {
            if (file.equals(c.props.get("program")) || file.equals(c.props.get("programDynamic"))) {
                if (c.type.equals(com.embedlab.workspace.boards.ArduinoBoard.TYPE_UNO))
                    return com.embedlab.clang.Targets.arduino(com.embedlab.mcu.BoardProfile.UNO);
                if (c.type.equals(com.embedlab.workspace.boards.ArduinoBoard.TYPE_ESP32))
                    return com.embedlab.clang.Targets.arduino(com.embedlab.mcu.BoardProfile.ESP32);
            }
        }
        return com.embedlab.clang.Targets.arduino(com.embedlab.mcu.BoardProfile.ESP32);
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
        for (ProgrammableModel b : boards()) {
            if (b.runner() != null) b.runner().setBreakpoints(all);
            if (b instanceof com.embedlab.workspace.boards.Lpc2148BoardModel arm && arm.core() != null)
                arm.setAsmBreakpointLines(breakpoints.getOrDefault(arm.programFile(), Set.of()));
        }
        Map<String, Set<Integer>> copy = new HashMap<>();
        breakpoints.forEach((f, l) -> copy.put(f, Set.copyOf(l)));
    }

    private List<ProgrammableModel> boards() {
        List<ProgrammableModel> out = new ArrayList<>();
        var r = ctx.sim().runner();
        if (r == null) return out;
        for (var s : r.engine().slots()) if (s.model() instanceof ProgrammableModel b) out.add(b);
        return out;
    }

    /** What the debugger needs from a board (C boards now; the ARM7 core in assembly later). */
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
        if (model instanceof com.embedlab.workspace.boards.Lpc2148BoardModel arm && arm.core() != null) return new Debuggable() {
            public String id() { return id; }
            public boolean paused() { return arm.asmPaused(); }
            public String pausedFile() { return arm.programFile(); }
            public int pausedLine() { return arm.asmPausedLine(); }
            public void requestPause() { arm.asmRequestPause(); }
            public void resume() { arm.asmResume(); }
            public void step(String how) { arm.asmStep(); }                 // one instruction
        };
        if (model instanceof ProgrammableModel b && b.runner() != null) return new Debuggable() {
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
        if (model instanceof ProgrammableModel v) {
            for (Interpreter.Frame f : v.runner().callStack()) stack.add(f.function.name + "()  line " + f.line);
        }
        stackList.getItems().setAll(stack);
        stackList.getSelectionModel().select(0);
        refreshVariables();
        status.setText(b.id() + " paused at " + pausedFile + ":" + pausedLine
                + " — step with Into, Over, Out or Continue.");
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
        if (!(model instanceof ProgrammableModel b)) return;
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
        Builtins builtins = targetFor(current).builtins().get();
        StringBuilder sb = new StringBuilder();
        var run = ctx.sim().runner();
        Debuggable sel = selectedBoard();
        ProgrammableModel b = run != null && sel != null && run.engine().model(sel.id()) instanceof ProgrammableModel v ? v : null;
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
                sb.append(b != null && b.mcu().registerAt(0) == null && !(b.mcu() instanceof com.embedlab.mcu.ArduinoMcu) ? "  (Run the program to see the actual register writes.)\n"
                        : "  (On this board the call acts directly on the simulated hardware.)\n");
            }
            sb.append('\n');
        }
        if (sb.length() == 0) sb.append("Line ").append(line).append(" has no library call. Put the caret on a line with pinMode, digitalWrite, "
                + "delay, attachInterrupt, analogWrite, Serial.print …");
        TextArea ta = new TextArea(sb.toString());
        ta.setEditable(false);
        ta.setPrefSize(640, 320);
        ta.getStyleClass().add("mono");
        javafx.scene.control.Dialog<Void> d = new javafx.scene.control.Dialog<>();
        d.setTitle("What does this call do?");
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
        String f = board.props.get(board.prop("active", "static").equals("dynamic") ? "programDynamic" : "program");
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
