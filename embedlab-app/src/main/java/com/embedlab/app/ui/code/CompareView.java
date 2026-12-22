package com.embedlab.app.ui.code;

import com.embedlab.app.ui.Icons;
import com.embedlab.app.ui.Theme;
import com.embedlab.app.ui.Toasts;
import com.embedlab.app.ui.practical.PracticalContext;
import com.embedlab.circuit.api.PinDef;
import com.embedlab.circuit.model.Schematic.PlacedComponent;
import com.embedlab.workspace.sim.CompareRunner;
import javafx.concurrent.Task;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Scene;
import javafx.scene.canvas.Canvas;
import javafx.scene.canvas.GraphicsContext;
import javafx.scene.control.Button;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.ProgressIndicator;
import javafx.scene.control.Spinner;
import javafx.scene.control.TextArea;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;
import javafx.scene.paint.Color;
import javafx.stage.Stage;

import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Compare: the board's Static and Dynamic programs run on the same circuit (headless, as fast as possible) and their
 * Serial output and one pin's waveform are shown side by side.
 */
public final class CompareView {
    private CompareView() {}

    public static void show(PracticalContext ctx, PlacedComponent board) {
        Stage st = new Stage();
        st.initOwner(ctx.window().stage());
        st.setTitle("Compare Static and Dynamic — " + board.id);

        Spinner<Integer> seconds = new Spinner<>(1, 60, 6);
        seconds.setEditable(true);
        seconds.setPrefWidth(80);
        ComboBox<String> probe = new ComboBox<>();
        probe.getItems().add("(no waveform)");
        var def = ctx.registry().find(board.type).orElse(null);
        if (def != null) for (PinDef pd : def.pins(board))
            if (pd.kind() == PinDef.Kind.BIDIR || pd.kind() == PinDef.Kind.INPUT) probe.getItems().add(board.id + "." + pd.name());
        // default: the first board pin that something is wired to
        String wired = null;
        if (def != null) for (PinDef pd : def.pins(board)) {
            if (!(pd.kind() == PinDef.Kind.BIDIR || pd.kind() == PinDef.Kind.INPUT)) continue;
            var at = com.embedlab.circuit.netlist.Geometry.pinWorld(board, pd);
            boolean used = ctx.practical().schematic.wires.stream().anyMatch(w -> w.points.stream().anyMatch(q -> q.x == at.x && q.y == at.y))
                    || ctx.practical().schematic.labels.stream().anyMatch(l -> l.x == at.x && l.y == at.y);
            if (used) { wired = board.id + "." + pd.name(); break; }
        }
        probe.setValue(wired != null ? wired : "(no waveform)");
        Button run = Icons.on(new Button("Run both"), Icons.RUN);
        run.getStyleClass().add("accent");
        ProgressIndicator busy = new ProgressIndicator();
        busy.setPrefSize(18, 18);
        busy.setVisible(false);
        Label note = new Label("SIMULATED — both programs run on a copy of this circuit with the current sensor settings and stimulus.");
        note.getStyleClass().addAll("muted", "t-12");
        HBox bar = new HBox(8, new Label("Simulated time"), seconds, new Label("s"), new Label("Waveform of"), probe, run, busy);
        bar.setAlignment(Pos.CENTER_LEFT);

        Column left = new Column("Static", board.props.getOrDefault("program", "")), right = new Column("Dynamic", board.props.getOrDefault("programDynamic", ""));
        GridPane grid = new GridPane();
        grid.setHgap(12);
        javafx.scene.layout.ColumnConstraints cc = new javafx.scene.layout.ColumnConstraints();
        cc.setPercentWidth(50);
        grid.getColumnConstraints().addAll(cc, cc);
        grid.add(left.box, 0, 0);
        grid.add(right.box, 1, 0);
        VBox.setVgrow(grid, Priority.ALWAYS);

        AtomicBoolean cancel = new AtomicBoolean();
        run.setOnAction(e -> {
            String pr = probe.getValue().startsWith("(") ? null : probe.getValue();
            double secs = seconds.getValue();
            run.setDisable(true);
            busy.setVisible(true);
            left.clear("Running…");
            right.clear("Running…");
            Task<List<CompareRunner.Result>> t = new Task<>() {
                @Override protected List<CompareRunner.Result> call() {
                    var p = ctx.practical();
                    return List.of(CompareRunner.run(p, ctx.registry(), board.id, "static", secs, pr, cancel::get),
                            CompareRunner.run(p, ctx.registry(), board.id, "dynamic", secs, pr, cancel::get));
                }
            };
            t.setOnSucceeded(ev -> {
                left.show(t.getValue().get(0));
                right.show(t.getValue().get(1));
                run.setDisable(false);
                busy.setVisible(false);
            });
            t.setOnFailed(ev -> {
                run.setDisable(false);
                busy.setVisible(false);
                Toasts.error("Compare failed: " + t.getException().getMessage());
            });
            Thread th = new Thread(t, "compare-runs");
            th.setDaemon(true);
            th.start();
        });
        st.setOnHidden(e -> cancel.set(true));

        VBox root = new VBox(10, bar, note, grid);
        root.setPadding(new Insets(12));
        root.getStyleClass().add("page");
        Scene sc = new Scene(new BorderPane(root), 1100, 680);
        Theme.style(sc);
        st.setScene(sc);
        st.show();
        run.fire();
    }

    /** One side: title, problems, Serial output and the waveform. */
    private static final class Column {
        final VBox box = new VBox(6);
        final Label status = new Label();
        final TextArea serial = new TextArea();
        final Canvas wave = new Canvas(500, 140);
        List<double[]> trace = List.of();

        Column(String label, String file) {
            Label t = new Label(label + " program");
            t.getStyleClass().add("section-title");
            Label f = new Label(file.isBlank() ? "(no file)" : file);
            f.getStyleClass().addAll("mono", "muted");
            serial.setEditable(false);
            serial.getStyleClass().add("mono");
            serial.setWrapText(false);
            VBox.setVgrow(serial, Priority.ALWAYS);
            status.getStyleClass().add("muted");
            status.setWrapText(true);
            Label wl = new Label("Waveform");
            wl.getStyleClass().add("eyebrow");
            box.getChildren().addAll(t, f, status, serial, wl, wave);
            box.widthProperty().addListener((o, a, b) -> { wave.setWidth(Math.max(100, b.doubleValue())); paint(); });
        }

        void clear(String msg) { status.setText(msg); serial.clear(); trace = List.of(); paint(); }

        void show(CompareRunner.Result r) {
            int lines = r.serial().isEmpty() ? 0 : r.serial().split("\n").length;
            status.setText(String.format("%.0f s simulated · %d line(s) of Serial output%s", r.seconds(), lines,
                    r.problems().isEmpty() ? "" : " · " + r.problems().size() + " problem(s): " + r.problems().get(0)));
            serial.setText(r.serial().isEmpty() ? "(no Serial output)" : r.serial());
            trace = r.trace();
            paint();
        }

        void paint() {
            GraphicsContext g = wave.getGraphicsContext2D();
            double w = wave.getWidth(), h = wave.getHeight();
            g.setFill(Color.web(Theme.c("canvas")));
            g.fillRect(0, 0, w, h);
            g.setStroke(Color.web(Theme.c("border")));
            g.strokeRect(0.5, 0.5, w - 1, h - 1);
            if (trace.isEmpty()) return;
            double tMax = trace.get(trace.size() - 1)[0], vMax = 0.1;
            for (double[] p : trace) if (!Double.isNaN(p[1])) vMax = Math.max(vMax, p[1]);
            vMax *= 1.1;
            g.setStroke(Color.web(Theme.c("wire-high")));
            g.setLineWidth(1.2);
            double px = -1, py = 0;
            for (double[] p : trace) {
                if (Double.isNaN(p[1])) continue;
                double x = 4 + (w - 8) * p[0] / Math.max(1e-9, tMax), y = h - 6 - (h - 12) * p[1] / vMax;
                if (px >= 0) g.strokeLine(px, py, x, y);
                px = x;
                py = y;
            }
            g.setFill(Color.web(Theme.c("text-muted")));
            g.fillText(String.format("0 … %.1f s   ·   0 … %.2f V", tMax / 1000, vMax), 8, 14);
        }
    }
}
