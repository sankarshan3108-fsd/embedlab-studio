package com.embedlab.app.ui.code;

import com.embedlab.app.ui.Dialogs;
import com.embedlab.app.ui.Theme;
import com.embedlab.app.ui.Toasts;
import com.embedlab.app.ui.practical.PracticalContext;
import com.embedlab.hdl.VhdlException;
import com.embedlab.hdl.VhdlSim;
import com.embedlab.hdl.VhdlTestbench;
import com.embedlab.hdl.Waveform;
import com.embedlab.workspace.boards.FpgaBoardModel;
import javafx.animation.AnimationTimer;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.CheckBox;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.SplitPane;
import javafx.scene.control.TextArea;
import javafx.scene.control.TextField;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.stage.FileChooser;
import javafx.stage.Stage;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** VHDL tools of the Code tab: testbench + waveform viewer, live board waveforms, VCD and GHDL export. */
final class VhdlTools {
    private VhdlTools() {}

    static boolean isVhdl(String file) {
        String l = file == null ? "" : file.toLowerCase(Locale.ROOT);
        return l.endsWith(".vhd") || l.endsWith(".vhdl");
    }

    private static Stage window(PracticalContext ctx, String title, javafx.scene.Parent root, double w, double h) {
        Stage st = new Stage();
        st.initOwner(ctx.window().stage());
        st.setTitle(title);
        Scene sc = new Scene(root, w, h);
        Theme.style(sc);
        st.setScene(sc);
        st.show();
        return st;
    }

    private static VhdlSim elaborate(String file, String source) {
        try {
            return VhdlSim.elaborate(source);
        } catch (VhdlException e) {
            Dialogs.info("VHDL error in " + file, "Line " + e.line + ": " + e.getMessage() + (e.hint.isEmpty() ? "" : "\n\n" + e.hint));
            return null;
        }
    }

    /** Signals in display order: ports first (inputs, then outputs), then internal signals. */
    private static List<String> order(VhdlSim sim) {
        List<String> o = new ArrayList<>();
        for (VhdlSim.PortInfo p : sim.ports()) if (p.input()) o.add(p.name());
        for (VhdlSim.PortInfo p : sim.ports()) if (!p.input()) o.add(p.name());
        for (String s : sim.signals().keySet()) if (!o.contains(s)) o.add(s);
        return o;
    }

    private static HBox viewerBar(WaveformCanvas wc, Label status, Runnable vcd) {
        Button in = new Button("Zoom in"), out = new Button("Zoom out"), fit = new Button("Fit");
        in.setOnAction(e -> wc.zoom(0.5));
        out.setOnAction(e -> wc.zoom(2));
        fit.setOnAction(e -> wc.fit());
        ComboBox<WaveformCanvas.Radix> radix = new ComboBox<>();
        radix.getItems().setAll(WaveformCanvas.Radix.values());
        radix.setValue(WaveformCanvas.Radix.BIN);
        radix.valueProperty().addListener((o, a, b) -> wc.setRadix(b));
        Button exp = new Button("Export VCD…");
        exp.setOnAction(e -> vcd.run());
        HBox bar = new HBox(8, in, out, fit, new Label("Buses"), radix, exp);
        bar.setAlignment(Pos.CENTER_LEFT);
        status.getStyleClass().add("muted");
        status.setWrapText(true);
        wc.setStatus(status::setText);
        return bar;
    }

    private static void saveVcd(PracticalContext ctx, Waveform w, String module) {
        FileChooser fc = new FileChooser();
        fc.setTitle("Export waveforms (VCD)");
        fc.setInitialFileName(module + ".vcd");
        fc.getExtensionFilters().add(new FileChooser.ExtensionFilter("Value Change Dump (*.vcd)", "*.vcd"));
        File f = fc.showSaveDialog(ctx.window().stage());
        if (f == null) return;
        try {
            Files.writeString(f.toPath(), w.toVcd(module), StandardCharsets.UTF_8);
            Toasts.ok("Saved " + f.getName() + " — open it in GTKWave");
        } catch (java.io.IOException e) {
            Dialogs.error("Export failed", e.getMessage());
        }
    }

    // ================================================================== testbench

    static void testbench(PracticalContext ctx, String file, String source) {
        VhdlSim probe = elaborate(file, source);
        if (probe == null) return;
        GridPane inputs = new GridPane();
        inputs.setHgap(8);
        inputs.setVgap(6);
        Map<String, CheckBox> clocks = new LinkedHashMap<>();
        Map<String, TextField> periods = new LinkedHashMap<>();
        Map<String, TextField> initial = new LinkedHashMap<>();
        int row = 0;
        inputs.addRow(row++, new Label("Input"), new Label("Start value"), new Label("Clock"), new Label("Period (ns)"));
        for (VhdlSim.PortInfo p : probe.ports()) {
            if (!p.input()) continue;
            boolean clk = p.name().contains("clk") || p.name().contains("clock") || p.name().contains("pulse");
            TextField init = new TextField(p.width() == 1 ? "0" : "0".repeat(p.width()));
            init.setPrefColumnCount(Math.max(3, p.width()));
            CheckBox ck = new CheckBox();
            ck.setSelected(clk && p.width() == 1);
            ck.setDisable(p.width() != 1);
            TextField per = new TextField("20");
            per.setPrefColumnCount(5);
            initial.put(p.name(), init);
            clocks.put(p.name(), ck);
            periods.put(p.name(), per);
            inputs.addRow(row++, new Label(p.name() + (p.width() > 1 ? " [" + p.width() + "]" : "")), init, ck, per);
        }
        TextArea table = new TextArea(defaultTable(probe));
        table.setPrefRowCount(8);
        table.getStyleClass().add("mono");
        TextField until = new TextField("200");
        until.setPrefColumnCount(7);
        Button run = new Button("Run");
        run.setMinWidth(Region.USE_PREF_SIZE);
        run.setDefaultButton(true);
        Button exportTb = new Button("Export for GHDL…");
        exportTb.setMinWidth(Region.USE_PREF_SIZE);
        exportTb.setTooltip(new javafx.scene.control.Tooltip("Writes the design and an equivalent VHDL testbench (tb_<entity>.vhd) for GHDL or EDA Playground"));
        Label message = new Label("Stimulus table: one line per time in ns, e.g. \"40 rst=0 car_sensor=1\". Vectors in binary or x\"A\".");
        message.setWrapText(true);
        WaveformCanvas wc = new WaveformCanvas();
        Label cursor = new Label();
        String[] last = {null};
        VhdlTestbench[] tbHolder = new VhdlTestbench[1];
        Runnable doRun = () -> {
            try {
                VhdlSim sim = VhdlSim.elaborate(source);
                VhdlTestbench tb = new VhdlTestbench(sim);
                StringBuilder init = new StringBuilder("0");
                for (var e : initial.entrySet()) if (!clocks.get(e.getKey()).isSelected()) init.append(' ').append(e.getKey()).append('=').append(e.getValue().getText().trim());
                tb.table(init + "\n" + table.getText());
                for (var e : clocks.entrySet()) if (e.getValue().isSelected()) tb.clock(e.getKey(), Long.parseLong(periods.get(e.getKey()).getText().trim()));
                long end = Long.parseLong(until.getText().trim());
                tb.runUntil(end);
                tbHolder[0] = tb;
                wc.show(tb.waveform(), order(sim));
                List<String> w = sim.drainWarnings();
                message.setText(String.format("%s: %,d delta cycles in %s.", sim.entity(), sim.deltaCycles(), WaveformCanvas.timeLabel(end))
                        + (w.isEmpty() ? "" : "  Warnings: " + String.join("  ", w)));
                last[0] = sim.entity();
            } catch (VhdlException ex) {
                message.setText("Line " + ex.line + ": " + ex.getMessage() + (ex.hint.isEmpty() ? "" : " — " + ex.hint));
            } catch (RuntimeException ex) {
                message.setText("Cannot run: " + ex.getMessage());
            }
        };
        run.setOnAction(e -> doRun.run());
        exportTb.setOnAction(e -> {
            if (tbHolder[0] == null) doRun.run();
            if (tbHolder[0] != null) exportGhdl(ctx, file, source, tbHolder[0], Long.parseLong(until.getText().trim()));
        });
        Label untilLabel = new Label("Until (ns)");
        untilLabel.setMinWidth(Region.USE_PREF_SIZE);
        HBox runRow = new HBox(8, untilLabel, until, run, exportTb);
        runRow.setAlignment(Pos.CENTER_LEFT);
        VBox left = new VBox(8, new Label("Inputs"), inputs, new Label("Stimulus table"), table, runRow, message);
        left.setPadding(new Insets(10));
        VBox.setVgrow(table, Priority.ALWAYS);
        ScrollPane scroll = new ScrollPane(wc);
        scroll.setFitToWidth(true);
        VBox right = new VBox(6, viewerBar(wc, cursor, () -> { if (tbHolder[0] != null) saveVcd(ctx, tbHolder[0].waveform(), last[0]); }), scroll, cursor);
        right.setPadding(new Insets(10));
        VBox.setVgrow(scroll, Priority.ALWAYS);
        SplitPane split = new SplitPane(left, right);
        split.setDividerPositions(0.36);
        window(ctx, "Testbench — " + file + " (" + probe.entity() + ")", new BorderPane(split), 1250, 680);
        doRun.run();
    }

    /** A starting stimulus table: reset pulse, then other inputs high. */
    private static String defaultTable(VhdlSim sim) {
        StringBuilder sb = new StringBuilder("# time_ns  port=value …\n");
        boolean rst = sim.ports().stream().anyMatch(p -> p.name().equals("rst") || p.name().equals("reset"));
        if (rst) sb.append("0  ").append(sim.ports().stream().filter(p -> p.name().equals("rst") || p.name().equals("reset")).findFirst().get().name()).append("=1\n");
        if (rst) sb.append("25 ").append(sim.ports().stream().filter(p -> p.name().equals("rst") || p.name().equals("reset")).findFirst().get().name()).append("=0\n");
        for (VhdlSim.PortInfo p : sim.ports()) {
            if (!p.input() || p.name().contains("clk") || p.name().contains("clock") || p.name().contains("pulse") || p.name().equals("rst") || p.name().equals("reset")) continue;
            if (p.width() == 1) sb.append("50 ").append(p.name()).append("=1\n");
            else for (int k = 0; k < Math.min(4, 1 << p.width()); k++)
                sb.append(40 + 40 * k).append(' ').append(p.name()).append('=').append(String.format("%" + p.width() + "s", Integer.toBinaryString(k)).replace(' ', '0')).append('\n');
        }
        return sb.toString();
    }

    private static void exportGhdl(PracticalContext ctx, String file, String source, VhdlTestbench tb, long endNs) {
        javafx.stage.DirectoryChooser dc = new javafx.stage.DirectoryChooser();
        dc.setTitle("Folder for " + file + " and its testbench (GHDL / EDA Playground)");
        File dir = dc.showDialog(ctx.window().stage());
        if (dir == null) return;
        String ent = tb.sim().entity();
        try {
            Files.writeString(new File(dir, ent + ".vhd").toPath(), "-- " + file + " exported from EmbedLab Studio\n" + source, StandardCharsets.UTF_8);
            Files.writeString(new File(dir, "tb_" + ent + ".vhd").toPath(), tb.toVhdl(endNs), StandardCharsets.UTF_8);
            Toasts.ok("Saved " + ent + ".vhd and tb_" + ent + ".vhd");
        } catch (java.io.IOException e) {
            Dialogs.error("Export failed", e.getMessage());
        }
    }

    // ================================================================== live board waveforms

    static void boardWaveforms(PracticalContext ctx) {
        var r = ctx.sim().runner();
        FpgaBoardModel m = null;
        if (r != null) for (var s : r.engine().slots()) if (s.model() instanceof FpgaBoardModel f && f.sim() != null) { m = f; break; }
        if (m == null) { Dialogs.info("FPGA waveforms", "Run a practical with an FPGA board first: the waveforms of its design are recorded while it runs."); return; }
        FpgaBoardModel board = m;
        WaveformCanvas wc = new WaveformCanvas();
        Label cursor = new Label();
        ScrollPane scroll = new ScrollPane(wc);
        scroll.setFitToWidth(true);
        CheckBox follow = new CheckBox("Follow live");
        follow.setSelected(true);
        HBox bar = viewerBar(wc, cursor, () -> saveVcd(ctx, board.waveform(), board.sim().entity()));
        bar.getChildren().add(follow);
        VBox root = new VBox(6, bar, scroll, cursor);
        root.setPadding(new Insets(10));
        VBox.setVgrow(scroll, Priority.ALWAYS);
        wc.show(board.waveform(), order(board.sim()));
        Stage st = window(ctx, "Waveforms — " + board.sim().entity() + " on the FPGA board", root, 1100, 520);
        AnimationTimer t = new AnimationTimer() {
            long last;
            @Override public void handle(long now) {
                if (now - last < 300_000_000L || !follow.isSelected()) return;
                last = now;
                var run = ctx.sim().runner();
                if (run != null) board.waveform().extendTo(run.simTime());
                wc.fit();
            }
        };
        t.start();
        st.setOnHidden(e -> t.stop());
    }
}
