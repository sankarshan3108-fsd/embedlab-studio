package com.embedlab.app.ui.instruments;

import com.embedlab.app.ui.Dialogs;
import com.embedlab.app.ui.practical.PracticalContext;
import com.embedlab.app.ui.practical.PracticalTab;
import com.embedlab.app.ui.practical.PracticalView;
import com.embedlab.instruments.graph.GraphData;
import com.embedlab.workspace.boards.IsaBoardModel;
import com.embedlab.workspace.boards.VmcuBoardModel;
import com.embedlab.workspace.model.PinnedRun;
import com.embedlab.workspace.sim.RunCapture;
import com.embedlab.workspace.sim.SimulationRunner;
import javafx.beans.property.SimpleStringProperty;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.CheckBox;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.control.ListView;
import javafx.scene.control.SplitPane;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableView;
import javafx.scene.control.TextArea;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Compare Runs: pin the measurements of the current simulation (every board: instructions, cycles, time, code size,
 * CPI, memory accesses), compare pinned runs in a table and in bar charts, and step several boards in lock-step
 * while watching them side by side. Generic: any boards, any programs.
 */
public final class CompareTab implements PracticalTab {

    private final PracticalContext ctx;
    private final BorderPane root = new BorderPane();
    private final ListView<PinnedRun> runs = new ListView<>();
    private final Set<PinnedRun> hidden = new HashSet<>();
    private final TableView<String> table = new TableView<>();
    private final TextArea assumptions = new TextArea();
    private final ComboBox<String> chartMode = new ComboBox<>();
    private final ComboBox<String> metric = new ComboBox<>();
    private final GraphCanvas chart = new GraphCanvas();
    private final TableView<String[]> sideBySide = new TableView<>();
    private final Label syncInfo = new Label();
    private GraphData current;

    public CompareTab(PracticalContext ctx) {
        this.ctx = ctx;
        Label banner = new Label("Pin a run when the boards have finished (or at any moment), change something — program, clock, board — "
                + "run again and pin again. Measurements are SIMULATED.");
        banner.getStyleClass().add("sim-badge");
        banner.setWrapText(true);

        Button pin = new Button("📌 Pin this run");
        pin.getStyleClass().add("accent");
        pin.setOnAction(e -> pinRun());
        Button rename = new Button("Rename"), del = new Button("Delete"), up = new Button("↑"), down = new Button("↓");
        rename.setOnAction(e -> renameRun());
        del.setOnAction(e -> deleteRun());
        up.setOnAction(e -> move(-1));
        down.setOnAction(e -> move(1));
        runs.setCellFactory(lv -> new ListCell<>() {
            @Override protected void updateItem(PinnedRun r, boolean empty) {
                super.updateItem(r, empty);
                if (empty || r == null) { setGraphic(null); setText(null); return; }
                CheckBox cb = new CheckBox(r.label);
                cb.setSelected(!hidden.contains(r));
                cb.setOnAction(e -> { if (cb.isSelected()) hidden.remove(r); else hidden.add(r); refresh(); });
                setGraphic(cb);
                setText(null);
            }
        });
        runs.setPlaceholder(new Label("No pinned runs yet.\nRun the simulation, then\npress 📌 Pin this run."));
        runs.getSelectionModel().selectedItemProperty().addListener((o, a, b) -> showAssumptions());
        VBox left = new VBox(6, pin, runs, new FlowPane(4, 4, rename, del, up, down));
        VBox.setVgrow(runs, Priority.ALWAYS);
        left.setPadding(new Insets(8));
        left.setMinWidth(190);

        table.setPlaceholder(new Label("Pinned measurements appear here."));
        table.getStyleClass().add("mono");
        assumptions.setEditable(false);
        assumptions.setWrapText(true);
        assumptions.setPrefRowCount(4);
        VBox mid = new VBox(6, new Label("Measurements (unticked runs are hidden)"), table, new Label("Assumptions of the selected run"), assumptions);
        VBox.setVgrow(table, Priority.ALWAYS);
        mid.setPadding(new Insets(8));

        chartMode.getItems().setAll("Boards side by side (one metric)", "One metric per run");
        chartMode.setValue(chartMode.getItems().get(0));
        chartMode.setOnAction(e -> fillMetrics());
        metric.setOnAction(e -> drawChart());
        Button toGraphs = new Button("Add chart to Graphs");
        toGraphs.setOnAction(e -> {
            if (current == null || current.series.isEmpty()) { Dialogs.info("No chart", "Pin at least one run first."); return; }
            ctx.addGraph(current);
            current = null;
            drawChart();
        });
        chart.setPrefHeight(300);
        HBox chartBar = new HBox(8, chartMode, metric, toGraphs);
        chartBar.setAlignment(Pos.CENTER_LEFT);
        VBox right = new VBox(6, new Label("Bar chart"), chartBar, chart);
        VBox.setVgrow(chart, Priority.ALWAYS);
        right.setPadding(new Insets(8));

        SplitPane top = new SplitPane(left, mid, right);
        top.setDividerPositions(0.18, 0.55);

        // ---- lock-step debugging
        Button pauseAll = new Button("⏸ Pause all"), stepAll = new Button("⏭ Step all boards"), runAll = new Button("▶ Run all");
        pauseAll.setOnAction(e -> ctx.window().simControls().pause());
        stepAll.setOnAction(e -> ctx.sim().step());
        runAll.setOnAction(e -> {
            SimulationRunner r = ctx.sim().runner();
            if (r != null) r.post(en -> {
                for (var s : en.slots()) {
                    if (s.model() instanceof IsaBoardModel b) b.resume();
                    if (s.model() instanceof VmcuBoardModel v && v.runner() != null) v.runner().resume();
                }
            });
            ctx.sim().run();
        });
        String[] heads = {"Board", "ISA", "State", "Next instruction", "Instructions", "CPU cycles", "Time"};
        List<TableColumn<String[], String>> cols = new ArrayList<>();
        for (int i = 0; i < heads.length; i++) {
            int k = i;
            TableColumn<String[], String> c = new TableColumn<>(heads[i]);
            c.setCellValueFactory(x -> new SimpleStringProperty(x.getValue()[k]));
            c.setPrefWidth(k == 3 ? 260 : 110);
            cols.add(c);
        }
        sideBySide.getColumns().setAll(cols);
        sideBySide.setPrefHeight(150);
        sideBySide.setPlaceholder(new Label("Boards appear here while the simulation runs. Step all boards executes one instruction "
                + "(assembly) or one statement (C) on every board."));
        syncInfo.getStyleClass().add("muted");
        HBox syncBar = new HBox(8, new Label("Lock-step"), pauseAll, stepAll, runAll, syncInfo);
        syncBar.setAlignment(Pos.CENTER_LEFT);
        VBox bottom = new VBox(6, syncBar, sideBySide);
        bottom.setPadding(new Insets(8));

        SplitPane main = new SplitPane(top, bottom);
        main.setOrientation(javafx.geometry.Orientation.VERTICAL);
        main.setDividerPositions(0.66);
        root.setTop(banner);
        BorderPane.setMargin(banner, new Insets(8, 8, 0, 8));
        root.setCenter(main);
        ctx.sim().onFrame(this::refreshSideBySide);
        ctx.sim().onPaused(this::refreshSideBySide);
        reload();
    }

    @Override public String name() { return PracticalView.COMPARE; }
    @Override public Node node() { return root; }
    @Override public void onSelected() { refresh(); refreshSideBySide(); }
    @Override public void reload() { runs.getItems().setAll(ctx.practical().pinnedRuns); hidden.clear(); refresh(); }

    private List<PinnedRun> visible() {
        return ctx.practical().pinnedRuns.stream().filter(r -> !hidden.contains(r)).toList();
    }

    // ------------------------------------------------------------------ pinning

    private void pinRun() {
        SimulationRunner r = ctx.sim().runner();
        if (r == null) { Dialogs.info("Nothing to pin", "Press Run (F5) first. Pin when the programs have finished (or whenever you like)."); return; }
        String label = Dialogs.prompt("Pin this run", "Name this run (e.g. \"8051 at 12 MHz\" or \"loop unrolled\")",
                "Run " + (ctx.practical().pinnedRuns.size() + 1)).orElse(null);
        if (label == null || label.isBlank()) return;
        PinnedRun[] out = new PinnedRun[1];
        java.util.concurrent.CountDownLatch done = new java.util.concurrent.CountDownLatch(1);
        r.post(e -> { try { out[0] = RunCapture.capture(e, label.trim()); } finally { done.countDown(); } });   // consistent snapshot
        try {
            if (!done.await(3, java.util.concurrent.TimeUnit.SECONDS)) throw new IllegalStateException("the simulation did not respond");
        } catch (Exception ex) {
            Dialogs.error("Pin failed", "Could not read the measurements: " + ex.getMessage(), ex);
            return;
        }
        if (out[0].metrics.size() <= 1) Dialogs.info("Only the time was pinned", "No programmable board is in this circuit, so only the simulated time was recorded.");
        ctx.practical().pinnedRuns.add(out[0]);
        ctx.changed();
        reload();
        runs.getSelectionModel().select(out[0]);
    }

    private void renameRun() {
        PinnedRun r = runs.getSelectionModel().getSelectedItem();
        if (r == null) return;
        Dialogs.prompt("Rename run", "New name", r.label).filter(s -> !s.isBlank()).ifPresent(s -> { r.label = s.trim(); ctx.changed(); reload(); });
    }

    private void deleteRun() {
        PinnedRun r = runs.getSelectionModel().getSelectedItem();
        if (r == null || !Dialogs.confirm("Delete run", "Delete the pinned run “" + r.label + "”?")) return;
        ctx.practical().pinnedRuns.remove(r);
        ctx.changed();
        reload();
    }

    private void move(int d) {
        PinnedRun r = runs.getSelectionModel().getSelectedItem();
        List<PinnedRun> l = ctx.practical().pinnedRuns;
        int i = l.indexOf(r), j = i + d;
        if (r == null || j < 0 || j >= l.size()) return;
        l.remove(i);
        l.add(j, r);
        ctx.changed();
        reload();
        runs.getSelectionModel().select(r);
    }

    // ------------------------------------------------------------------ table + chart

    private void refresh() {
        runs.refresh();
        List<PinnedRun> v = visible();
        List<String> keys = new ArrayList<>();
        for (PinnedRun r : v) for (String k : r.metrics.keySet()) if (!keys.contains(k)) keys.add(k);
        TableColumn<String, String> mc = new TableColumn<>("Metric");
        mc.setCellValueFactory(c -> {
            String k = c.getValue();
            String unit = v.stream().map(r -> r.units.get(k)).filter(u -> u != null && !u.isBlank()).findFirst().orElse("");
            return new SimpleStringProperty(unit.isBlank() ? k : k + " (" + unit + ")");
        });
        mc.setPrefWidth(250);
        List<TableColumn<String, String>> cols = new ArrayList<>(List.of(mc));
        for (PinnedRun r : v) {
            TableColumn<String, String> c = new TableColumn<>(r.label);
            c.setCellValueFactory(x -> {
                Double d = r.metrics.get(x.getValue());
                return new SimpleStringProperty(d == null ? "—" : fmt(d));
            });
            c.setPrefWidth(120);
            cols.add(c);
        }
        table.getColumns().setAll(cols);
        table.getItems().setAll(keys);
        fillMetrics();
        showAssumptions();
    }

    static String fmt(double d) {
        if (d == Math.rint(d) && Math.abs(d) < 1e15) return String.format(Locale.ROOT, "%,d", (long) d);
        return String.format(Locale.ROOT, Math.abs(d) >= 100 ? "%,.1f" : "%.4g", d);
    }

    private void showAssumptions() {
        PinnedRun r = runs.getSelectionModel().getSelectedItem();
        if (r == null && !visible().isEmpty()) r = visible().get(0);
        if (r == null) { assumptions.setText(""); return; }
        StringBuilder sb = new StringBuilder(r.label + " — pinned " + new java.text.SimpleDateFormat("dd MMM HH:mm").format(new java.util.Date(r.timestamp)) + "\n");
        r.assumptions.forEach((k, val) -> sb.append("• ").append(k).append(": ").append(val).append('\n'));
        assumptions.setText(sb.toString());
    }

    private void fillMetrics() {
        String keep = metric.getValue();
        List<PinnedRun> v = visible();
        boolean boards = chartMode.getValue().startsWith("Boards");
        List<String> items = new ArrayList<>();
        if (boards) {
            for (String k : RunCapture.kinds(v)) if (!k.equals("Simulated time")) items.add(k);
        } else {
            for (PinnedRun r : v) for (String k : r.metrics.keySet()) if (!items.contains(k)) items.add(k);
        }
        metric.getItems().setAll(items);
        if (keep != null && items.contains(keep)) metric.setValue(keep);
        else if (!items.isEmpty()) metric.setValue(items.contains(RunCapture.TIME) ? RunCapture.TIME : items.get(0));
        drawChart();
    }

    private void drawChart() {
        List<PinnedRun> v = visible();
        String m = metric.getValue();
        if (v.isEmpty() || m == null) { current = null; chart.setGraph(null); return; }
        current = chartMode.getValue().startsWith("Boards") ? RunCapture.boardsChart(v, m) : RunCapture.runsChart(v, m);
        chart.setGraph(current);
    }

    // ------------------------------------------------------------------ side by side

    private long lastSide;

    private void refreshSideBySide() {
        long now = System.currentTimeMillis();
        if (now - lastSide < 300 || root.getScene() == null) return;
        lastSide = now;
        SimulationRunner r = ctx.sim().runner();
        List<String[]> rows = new ArrayList<>();
        if (r != null) {
            for (var s : r.engine().slots()) {
                String id = s.component().id;
                if (s.model() instanceof IsaBoardModel b && b.machine() != null) {
                    var mc = b.machine();
                    var st = mc.stats();
                    rows.add(new String[]{id, b.is8051() ? "8051" : "RV32I", b.statusText(),
                            String.format(b.is8051() ? "%04X  %s" : "%08X  %s", mc.pc(), mc.disassemble(mc.pc()).text())
                                    + (b.currentLine() > 0 ? "   (line " + b.currentLine() + ")" : ""),
                            String.format(Locale.ROOT, "%,d", st.instructions), String.format(Locale.ROOT, "%,d", st.cpuCycles),
                            String.format(Locale.ROOT, "%.3f ms", mc.clocks() / mc.clockHz() * 1e3)});
                } else if (s.model() instanceof VmcuBoardModel vb && vb.runner() != null) {
                    rows.add(new String[]{id, "VMCU (C)", vb.statusText(), "line " + vb.runner().interpreter().currentLine(),
                            String.format(Locale.ROOT, "%,d statements", vb.runner().interpreter().statementsExecuted()),
                            String.format(Locale.ROOT, "%,d", vb.mcu().cycles()),
                            String.format(Locale.ROOT, "%.3f ms", vb.mcu().cycles() / (double) vb.mcu().clockHz() * 1e3)});
                }
            }
        }
        sideBySide.getItems().setAll(rows);
        syncInfo.setText(r == null ? "Not running." : rows.size() + " board(s). Simulated time " + com.embedlab.core.SimTime.format(r.simTime()) + ".");
    }
}
