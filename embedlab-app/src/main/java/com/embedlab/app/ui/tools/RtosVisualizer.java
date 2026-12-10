package com.embedlab.app.ui.tools;

import com.embedlab.app.AppContext;
import com.embedlab.app.ui.MainWindow;
import com.embedlab.app.ui.Theme;
import com.embedlab.core.rtos.RtosSim;
import com.embedlab.core.rtos.RtosSim.State;
import javafx.beans.property.SimpleStringProperty;
import javafx.beans.property.StringProperty;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.geometry.VPos;
import javafx.scene.Scene;
import javafx.scene.canvas.Canvas;
import javafx.scene.canvas.GraphicsContext;
import javafx.scene.control.Button;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.ListView;
import javafx.scene.control.SplitPane;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableView;
import javafx.scene.control.TextArea;
import javafx.scene.control.TextField;
import javafx.scene.control.cell.TextFieldTableCell;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Pane;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;
import javafx.scene.paint.Color;
import javafx.scene.text.Font;
import javafx.stage.Stage;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;

/**
 * RTOS scheduler visualizer (Tools menu): edit a periodic task set, choose RM / fixed priority / EDF and a mutex
 * protocol, and see the schedule as a Gantt chart with releases, deadlines, misses, blocking and priority inheritance.
 */
public final class RtosVisualizer {

    private static RtosVisualizer instance;

    /** Editable table row (text cells, validated when the schedule is computed). */
    public static final class Row {
        final StringProperty name = new SimpleStringProperty(), priority = new SimpleStringProperty(), offset = new SimpleStringProperty(),
                c = new SimpleStringProperty(), t = new SimpleStringProperty(), d = new SimpleStringProperty(),
                mutex = new SimpleStringProperty(), csStart = new SimpleStringProperty(), csLength = new SimpleStringProperty();

        Row(RtosSim.Task k) {
            name.set(k.name()); priority.set("" + k.priority()); offset.set("" + k.offset()); c.set("" + k.wcet());
            t.set("" + k.period()); d.set("" + k.deadline()); mutex.set(k.mutex());
            csStart.set(k.hasCs() ? "" + k.csStart() : ""); csLength.set(k.hasCs() ? "" + k.csLength() : "");
        }

        RtosSim.Task toTask() {
            return new RtosSim.Task(name.get().isBlank() ? "T" : name.get().trim(), num(priority, "priority", 1), num(offset, "offset", 0),
                    num(c, "C", 1), num(t, "T", 1), num(d, "D", 0), mutex.get() == null ? "" : mutex.get().trim(),
                    num(csStart, "CS start", 0), num(csLength, "CS length", 0));
        }

        private int num(StringProperty p, String what, int blank) {
            String s = p.get() == null ? "" : p.get().trim();
            if (s.isEmpty()) return blank;
            try { return Integer.parseInt(s); }
            catch (NumberFormatException e) { throw new IllegalArgumentException(name.get() + ": " + what + " must be a whole number, not '" + s + "'."); }
        }
    }

    private final Stage stage = new Stage();
    private final TableView<Row> table = new TableView<>();
    private final ComboBox<RtosSim.Preset> presets = new ComboBox<>();
    private final ComboBox<RtosSim.Policy> policy = new ComboBox<>();
    private final ComboBox<RtosSim.Protocol> protocol = new ComboBox<>();
    private final TextField horizon = new TextField("40");
    private final Canvas gantt = new Canvas(800, 300);
    private final TextArea analysis = new TextArea();
    private final ListView<String> events = new ListView<>();
    private final Label explanation = new Label();
    private final Label error = new Label();
    private RtosSim.Result result;

    public static void show(AppContext ctx, MainWindow window) {
        if (instance == null) instance = new RtosVisualizer(ctx, window);
        instance.stage.show();
        instance.stage.toFront();
    }

    private RtosVisualizer(AppContext ctx, MainWindow window) {
        presets.getItems().setAll(RtosSim.presets());
        policy.getItems().setAll(RtosSim.Policy.values());
        protocol.getItems().setAll(RtosSim.Protocol.values());
        presets.setOnAction(e -> load(presets.getValue()));
        policy.setOnAction(e -> recompute());
        protocol.setOnAction(e -> recompute());
        horizon.setPrefColumnCount(4);
        horizon.textProperty().addListener(o -> recompute());
        Button add = new Button("+ Task");
        add.setOnAction(e -> { table.getItems().add(new Row(RtosSim.Task.of("T" + (table.getItems().size() + 1), table.getItems().size() + 1, 1, 10))); recompute(); });
        Button remove = new Button("− Remove");
        remove.setOnAction(e -> { Row r = table.getSelectionModel().getSelectedItem(); if (r != null) { table.getItems().remove(r); recompute(); } });
        Button hyper = new Button("Horizon = hyperperiod");
        hyper.setOnAction(e -> {
            try { horizon.setText("" + RtosSim.hyperperiod(tasks(), 400)); } catch (RuntimeException ex) { error.setText(ex.getMessage()); }
        });
        Label badge = new Label("SIMULATED scheduling model");
        badge.getStyleClass().add("sim-badge");
        HBox bar1 = new HBox(8, new Label("Example:"), presets, new Label("Scheduler:"), policy, badge);
        HBox bar2 = new HBox(8, new Label("Mutex:"), protocol, new Label("Horizon (ticks):"), horizon, hyper, add, remove);
        for (HBox b : List.of(bar1, bar2)) b.setAlignment(Pos.CENTER_LEFT);
        explanation.setWrapText(true);
        explanation.getStyleClass().add("page-subtitle");
        error.setStyle("-fx-text-fill: #CF222E; -fx-font-weight: bold;");
        VBox top = new VBox(6, bar1, bar2, explanation, error);
        top.setPadding(new Insets(10, 12, 6, 12));

        table.setEditable(true);
        table.setPrefHeight(150);
        col("Task", r -> r.name, 90);
        col("Priority (1 = high)", r -> r.priority, 110);
        col("Offset", r -> r.offset, 60);
        col("C (exec)", r -> r.c, 70);
        col("T (period)", r -> r.t, 75);
        col("D (deadline)", r -> r.d, 85);
        col("Mutex", r -> r.mutex, 60);
        col("CS start", r -> r.csStart, 65);
        col("CS length", r -> r.csLength, 70);

        Pane holder = new Pane(gantt);
        gantt.widthProperty().bind(holder.widthProperty());
        gantt.heightProperty().bind(holder.heightProperty());
        gantt.widthProperty().addListener(o -> draw());
        gantt.heightProperty().addListener(o -> draw());
        Theme.darkProperty().addListener(o -> draw());
        VBox left = new VBox(6, table, holder);
        VBox.setVgrow(holder, Priority.ALWAYS);
        left.setPadding(new Insets(0, 6, 8, 12));

        analysis.setEditable(false);
        analysis.setWrapText(true);
        analysis.setStyle("-fx-font-family: 'JetBrains Mono', monospace; -fx-font-size: 11.5px;");
        analysis.setPrefRowCount(10);
        events.setStyle("-fx-font-family: 'JetBrains Mono', monospace; -fx-font-size: 11.5px;");
        Label al = new Label("Analysis");
        Label el = new Label("What happened");
        al.setStyle("-fx-font-weight: bold;");
        el.setStyle("-fx-font-weight: bold;");
        VBox right = new VBox(6, al, analysis, el, events);
        VBox.setVgrow(events, Priority.ALWAYS);
        right.setPadding(new Insets(0, 12, 8, 6));

        SplitPane split = new SplitPane(left, right);
        split.setDividerPositions(0.66);
        BorderPane root = new BorderPane(split);
        root.setTop(top);
        root.getStyleClass().add("page");
        root.setPadding(Insets.EMPTY);
        Scene scene = new Scene(root, 1180, 720);
        Theme.install(scene, ctx.settings());
        Theme.darkProperty().addListener(o -> Theme.applyDarkClass(root));
        stage.setScene(scene);
        stage.setTitle("RTOS Scheduler Visualizer — EmbedLab Studio");
        stage.initOwner(window.stage());
        stage.getIcons().setAll(window.stage().getIcons());
        presets.getSelectionModel().select(0);
        load(presets.getValue());
        com.embedlab.app.DebugScript.register("rtos", arg -> {
            if (arg.startsWith("preset=")) presets.getSelectionModel().select(Integer.parseInt(arg.substring(7)));
            else if (arg.equals("inherit")) protocol.setValue(RtosSim.Protocol.PRIORITY_INHERITANCE);
            else if (arg.equals("edf")) policy.setValue(RtosSim.Policy.EDF);
        });
    }

    private void col(String title, Function<Row, StringProperty> f, double w) {
        TableColumn<Row, String> c = new TableColumn<>(title);
        c.setCellValueFactory(d -> f.apply(d.getValue()));
        c.setCellFactory(TextFieldTableCell.forTableColumn());
        c.setOnEditCommit(e -> { f.apply(e.getRowValue()).set(e.getNewValue()); recompute(); });
        c.setPrefWidth(w);
        c.setSortable(false);
        table.getColumns().add(c);
    }

    private void load(RtosSim.Preset p) {
        if (p == null) return;
        table.getItems().setAll(p.tasks().stream().map(Row::new).toList());
        policy.setValue(p.policy());
        protocol.setValue(p.protocol());
        horizon.setText("" + p.horizon());
        explanation.setText(p.explanation());
        recompute();
    }

    private List<RtosSim.Task> tasks() {
        List<RtosSim.Task> l = new ArrayList<>();
        for (Row r : table.getItems()) l.add(r.toTask());
        return l;
    }

    private void recompute() {
        if (policy.getValue() == null || protocol.getValue() == null) return;
        try {
            List<RtosSim.Task> ts = tasks();
            int h;
            try { h = Integer.parseInt(horizon.getText().trim()); }
            catch (NumberFormatException e) { throw new IllegalArgumentException("Horizon must be a whole number of ticks."); }
            result = RtosSim.run(ts, policy.getValue(), protocol.getValue(), h);
            error.setText("");
            StringBuilder a = new StringBuilder(RtosSim.analysis(ts, policy.getValue(), protocol.getValue()));
            a.append("\nSimulated ").append(h).append(" ticks: CPU busy ").append(Math.round(100 * result.busy())).append(" %, ")
                    .append(result.misses().size()).append(result.misses().size() == 1 ? " deadline miss" : " deadline misses").append(".\n");
            for (int i = 0; i < ts.size(); i++)
                a.append("  ").append(ts.get(i).name()).append(": ").append(result.jobsDone()[i]).append(" jobs done, worst response ")
                        .append(result.worstResponse()[i]).append('\n');
            analysis.setText(a.toString());
            events.getItems().setAll(result.events().stream().map(e -> String.format("t=%-4d %s", e.time(), e.text())).toList());
        } catch (RuntimeException ex) {
            result = null;
            error.setText(ex.getMessage());
        }
        draw();
    }

    private void draw() {
        double w = gantt.getWidth(), h = gantt.getHeight();
        if (w < 20 || h < 20) return;
        GraphicsContext g = gantt.getGraphicsContext2D();
        g.setFill(Color.web(Theme.bg()));
        g.fillRect(0, 0, w, h);
        if (result == null) return;
        Color fg = Color.web(Theme.fg()), muted = Color.web(Theme.muted()), grid = Color.web(Theme.grid());
        int n = result.tasks().size(), hz = result.horizon();
        double left = 80, top = 14, legend = 34;
        double rowH = Math.min(46, (h - top - legend - 22) / Math.max(1, n));
        double tw = (w - left - 10) / hz;
        g.setFont(Font.font(11));
        g.setTextBaseline(VPos.CENTER);
        for (int i = 0; i < n; i++) {
            double y = top + i * rowH;
            g.setFill(fg);
            g.fillText(result.tasks().get(i).name(), 6, y + rowH / 2);
            for (int t = 0; t < hz; t++) {
                State s = result.timeline()[i][t];
                double x = left + t * tw;
                switch (s) {
                    case RUNNING -> { g.setFill(Color.web("#2F81F7")); g.fillRect(x, y + 6, tw, rowH - 12); }
                    case CRITICAL -> { g.setFill(Color.web("#D4762C")); g.fillRect(x, y + 6, tw, rowH - 12); }
                    case BLOCKED -> {
                        g.setStroke(Color.web("#CF222E"));
                        g.setLineWidth(1.2);
                        g.strokeRect(x + 0.5, y + 10, tw - 1, rowH - 20);
                        g.strokeLine(x, y + rowH - 10, x + tw, y + 10);
                    }
                    case READY -> { g.setFill(muted.deriveColor(0, 1, 1, 0.25)); g.fillRect(x, y + rowH / 2 - 2, tw, 4); }
                    default -> { }
                }
            }
            g.setStroke(grid);
            g.setLineWidth(1);
            g.strokeLine(left, y + rowH, w - 10, y + rowH);
        }
        // releases (↑) and deadline misses (✕)
        g.setLineWidth(1.5);
        for (int[] r : result.releases()) {
            double x = left + r[1] * tw, y = top + r[0] * rowH;
            g.setStroke(fg);
            g.strokeLine(x, y + rowH - 2, x, y + 2);
            g.strokeLine(x, y + 2, x - 3, y + 7);
            g.strokeLine(x, y + 2, x + 3, y + 7);
        }
        for (int[] m : result.misses()) {
            double x = left + m[1] * tw, y = top + m[0] * rowH;
            if (m[1] > hz) continue;
            g.setFill(Color.web("#CF222E"));
            g.setFont(Font.font(16));
            g.fillText("✕", x - 5, y + rowH / 2);
            g.setFont(Font.font(11));
        }
        // time axis
        double ay = top + n * rowH + 12;
        int step = tw >= 18 ? 1 : tw >= 8 ? 2 : tw >= 4 ? 5 : 10;
        g.setFill(muted);
        for (int t = 0; t <= hz; t += step) {
            double x = left + t * tw;
            g.setStroke(grid);
            g.strokeLine(x, top, x, top + n * rowH);
            g.fillText("" + t, x - 4, ay);
        }
        // legend
        double ly = h - legend / 2;
        double lx = left;
        lx = legendItem(g, lx, ly, Color.web("#2F81F7"), "running");
        lx = legendItem(g, lx, ly, Color.web("#D4762C"), "running, holds mutex");
        lx = legendItem(g, lx, ly, Color.web("#CF222E"), "blocked on mutex");
        lx = legendItem(g, lx, ly, muted.deriveColor(0, 1, 1, 0.5), "ready (pre-empted)");
        g.setFill(fg);
        g.fillText("↑ release   ✕ deadline missed", lx + 8, ly);
    }

    private static double legendItem(GraphicsContext g, double x, double y, Color c, String text) {
        g.setFill(c);
        g.fillRect(x, y - 6, 14, 12);
        g.setFill(Color.web(Theme.fg()));
        g.fillText(text, x + 18, y);
        return x + 26 + text.length() * 6.2;
    }
}
