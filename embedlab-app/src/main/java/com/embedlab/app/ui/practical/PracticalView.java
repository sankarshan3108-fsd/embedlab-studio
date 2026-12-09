package com.embedlab.app.ui.practical;

import com.embedlab.app.AppContext;
import com.embedlab.app.session.PracticalSession;
import com.embedlab.app.ui.Dock;
import com.embedlab.app.ui.MainWindow;
import com.embedlab.app.ui.code.CodeTab;
import com.embedlab.app.ui.workbench.WorkbenchTab;
import com.embedlab.circuit.model.Schematic.PlacedComponent;
import javafx.scene.Node;
import javafx.scene.control.Label;
import javafx.scene.control.Tab;
import javafx.scene.control.TabPane;
import javafx.scene.layout.StackPane;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** The open practical: seven tabs sharing one {@link PracticalContext}. */
public final class PracticalView {

    public static final String CIRCUIT = "Circuit";
    public static final String CODE = "Code";
    public static final String STIMULUS = "Stimulus";
    public static final String INSTRUMENTS = "Instruments";
    public static final String GRAPHS = "Graphs";
    public static final String COMPARE = "Compare";
    public static final String RECORD = "Record";

    private final TabPane tabs = new TabPane();
    private final Map<String, Tab> byName = new LinkedHashMap<>();
    private final List<PracticalTab> contents = new ArrayList<>();
    private final PracticalContext pctx;
    private final Runnable flusher;
    private final WorkbenchTab workbench;
    private final CodeTab code;

    public PracticalView(AppContext ctx, MainWindow window, PracticalSession session) {
        this.pctx = new PracticalContext(ctx, window, session, this);
        tabs.setTabClosingPolicy(TabPane.TabClosingPolicy.UNAVAILABLE);
        workbench = new WorkbenchTab(pctx);
        code = new CodeTab(pctx);
        Map<String, PracticalTab> made = new LinkedHashMap<>();
        made.put(CIRCUIT, workbench);
        made.put(CODE, code);
        made.put(STIMULUS, new StimulusTab(pctx));
        made.put(INSTRUMENTS, new com.embedlab.app.ui.instruments.InstrumentsTab(pctx));
        made.put(GRAPHS, new com.embedlab.app.ui.instruments.GraphsTab(pctx));
        made.put(COMPARE, new com.embedlab.app.ui.instruments.CompareTab(pctx));
        made.put(RECORD, new RecordTab(pctx, workbench::schematicPng));
        for (String name : List.of(CIRCUIT, CODE, STIMULUS, INSTRUMENTS, GRAPHS, COMPARE, RECORD)) {
            PracticalTab content = made.get(name);
            Tab t = new Tab(name, content != null ? content.node() : placeholder(name));
            if (content != null) {
                contents.add(content);
                t.setOnSelectionChanged(e -> { if (t.isSelected()) content.onSelected(); });
            }
            byName.put(name, t);
            tabs.getTabs().add(t);
        }
        flusher = () -> contents.forEach(PracticalTab::flush);
        window.fileActions().addBeforeSave(flusher);
        session.revisionProperty().addListener((o, a, b) -> contents.forEach(PracticalTab::reload));
        window.dock().setContent(Dock.REGISTERS, new RegistersPane(pctx));
        window.dock().setContent(Dock.MEMORY, new MemoryPane(pctx));
        var hub = pctx.instruments();
        window.dock().setContent(Dock.SERIAL, new com.embedlab.app.ui.instruments.SerialMonitorPane(pctx, hub));
        window.dock().setContent(Dock.LOGIC, new com.embedlab.app.ui.instruments.LogicAnalyzerPane(pctx, hub));
        window.dock().setContent(Dock.SCOPE, new com.embedlab.app.ui.instruments.OscilloscopePane(pctx, hub));
        window.dock().setContent(Dock.PLOTS, new com.embedlab.app.ui.instruments.PlotsPane(pctx, hub));
        window.dock().setContent(Dock.CPU, new com.embedlab.app.ui.instruments.CpuPane(pctx));
        pctx.start();
    }

    private static Node placeholder(String name) {
        Label l = new Label(name + " — available in a later version of EmbedLab.");
        l.getStyleClass().add("muted");
        return new StackPane(l);
    }

    public Node node() { return tabs; }

    public PracticalContext context() { return pctx; }

    public void select(String name) {
        Tab t = byName.get(name);
        if (t != null) tabs.getSelectionModel().select(t);
    }

    public String selectedName() {
        Tab t = tabs.getSelectionModel().getSelectedItem();
        return t == null ? "" : t.getText();
    }

    public void showTab(MainWindow.Nav nav) {
        switch (nav) {
            case WORKBENCH -> select(CIRCUIT);
            case CODE -> select(CODE);
            case INSTRUMENTS -> select(INSTRUMENTS);
            case COMPARE -> select(COMPARE);
            default -> { }
        }
    }

    /** Open a source file at a line in the Code tab (console and error links). */
    public void openCode(String file, int line) {
        pctx.window().navigate(MainWindow.Nav.CODE);
        code.openAt(file, line);
    }

    /** Board double-click: show its program. */
    public void showBoardCode(PlacedComponent board) {
        pctx.window().navigate(MainWindow.Nav.CODE);
        code.showProgramOf(board);
    }

    void codeTabClearProblems() { code.clearProblems(); }

    public WorkbenchTab workbench() { return workbench; }

    public CodeTab codeTab() { return code; }

    public void flushAll() { flusher.run(); }

    public void dispose() {
        pctx.window().fileActions().removeBeforeSave(flusher);
        pctx.dispose();
        contents.forEach(PracticalTab::dispose);
        pctx.window().dock().resetContent(Dock.REGISTERS);
        pctx.window().dock().resetContent(Dock.MEMORY);
        for (String d : List.of(Dock.SERIAL, Dock.LOGIC, Dock.SCOPE, Dock.PLOTS, Dock.CPU)) pctx.window().dock().resetContent(d);
    }
}
