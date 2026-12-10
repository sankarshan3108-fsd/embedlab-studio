package com.embedlab.app.ui.explorer;

import com.embedlab.app.ui.Theme;
import com.embedlab.app.ui.instruments.PipelineDiagram;
import com.embedlab.isa.IsaStats;
import com.embedlab.isa.asm.AsmResult;
import com.embedlab.isa.rv32.Rv32Asm;
import com.embedlab.isa.rv32.Rv32Machine;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.canvas.Canvas;
import javafx.scene.control.Button;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.SplitPane;
import javafx.scene.control.TextArea;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Pane;
import javafx.scene.layout.VBox;
import javafx.scene.paint.Color;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Runs a short RV32I program on the real simulator and draws its pipeline chart, so students can see forwarding,
 * load-use stalls and branch flushes — and change the code to remove them.
 */
public final class PipelineLab extends BorderPane {

    /** Ready-made programs; each ends in an endless loop ("done: j done") where the run stops. */
    public static final Map<String, String> PRESETS = new LinkedHashMap<>();
    static {
        PRESETS.put("Forwarding: dependent ALU instructions", """
                # Each instruction uses the result of the one before.
                # Forwarding passes results straight to EX: no stalls.
                        addi t0, zero, 5
                        add  t1, t0, t0
                        add  t2, t1, t0
                        sub  t3, t2, t1
                done:   j done
                """);
        PRESETS.put("Load-use hazard (and how to hide it)", """
                # add needs t0 one cycle too early -> 1 stall.
                # In the second pair an independent addi fills the gap.
                        li   a0, 0x10000
                        lw   t0, 0(a0)
                        add  t1, t0, t0
                        lw   t2, 4(a0)
                        addi t3, zero, 1
                        add  t4, t2, t3
                done:   j done
                        .data
                        .word 5, 7
                """);
        PRESETS.put("Loop: taken branches flush 2 instructions", """
                # bne is taken twice: each time the two instructions
                # fetched after it are flushed (+2 cycles).
                        li   t0, 3
                loop:   addi t0, t0, -1
                        bne  t0, zero, loop
                        addi t1, zero, 9
                done:   j done
                """);
        PRESETS.put("Independent instructions (ideal CPI)", """
                # No dependencies, no branches: one instruction
                # completes every cycle once the pipeline is full.
                        addi t0, zero, 1
                        addi t1, zero, 2
                        addi t2, zero, 3
                        addi t3, zero, 4
                        addi t4, zero, 5
                done:   j done
                """);
    }

    private final TextArea code = new TextArea();
    private final Canvas canvas = new Canvas(600, 300);
    private final Label stats = new Label();
    private List<Rv32Machine.PipeRecord> records = List.of();

    public PipelineLab() {
        ComboBox<String> presets = new ComboBox<>();
        presets.getItems().setAll(PRESETS.keySet());
        presets.setOnAction(e -> { code.setText(PRESETS.get(presets.getValue())); run(); });
        Button runBtn = new Button("▶ Run on the RV32I simulator");
        runBtn.setDefaultButton(true);
        runBtn.setOnAction(e -> run());
        Label badge = new Label("SIMULATED — not real hardware");
        badge.getStyleClass().add("sim-badge");
        HBox bar = new HBox(8, new Label("Example:"), presets, runBtn, badge);
        bar.setAlignment(Pos.CENTER_LEFT);
        bar.setPadding(new Insets(8, 12, 6, 12));

        code.setStyle("-fx-font-family: 'JetBrains Mono', monospace; -fx-font-size: 12px;");
        code.setPrefColumnCount(40);
        Label help = new Label("Edit the code and run again. The run stops at the final  j done  (or after "
                + MAX_STEPS + " instructions). Up to 40 most recent instructions are shown.");
        help.setWrapText(true);
        help.getStyleClass().add("page-subtitle");
        VBox left = new VBox(6, code, help);
        left.setPadding(new Insets(0, 6, 8, 12));
        javafx.scene.layout.VBox.setVgrow(code, javafx.scene.layout.Priority.ALWAYS);

        Pane holder = new Pane(canvas);
        canvas.widthProperty().bind(holder.widthProperty());
        canvas.heightProperty().bind(holder.heightProperty());
        canvas.widthProperty().addListener(o -> draw());
        canvas.heightProperty().addListener(o -> draw());
        Theme.darkProperty().addListener(o -> draw());
        stats.setWrapText(true);
        stats.setStyle("-fx-font-family: 'JetBrains Mono', monospace; -fx-font-size: 12px;");
        BorderPane right = new BorderPane(holder);
        right.setBottom(stats);
        BorderPane.setMargin(stats, new Insets(6, 8, 8, 8));

        SplitPane sp = new SplitPane(left, right);
        sp.setDividerPositions(0.38);
        setTop(bar);
        setCenter(sp);
        presets.getSelectionModel().select(0);
        code.setText(PRESETS.get(presets.getValue()));
        run();
    }

    static final int MAX_STEPS = 60;

    /** Result of one lab run (also used by tests). */
    public record Result(List<Rv32Machine.PipeRecord> records, IsaStats stats, String error) {}

    public static Result execute(String source) {
        AsmResult r = Rv32Asm.assemble("pipeline.s", source);
        if (!r.ok()) return new Result(List.of(), null, r.errors().get(0).toString());
        Rv32Machine m = new Rv32Machine(r.image, r.entry, r.codeSize, 50e6, 3.3);
        for (int i = 0; i < MAX_STEPS && m.endStats() == null && !m.halted() && m.fault() == null; i++) m.step();
        if (m.fault() != null) return new Result(m.pipelineHistory(), m.stats(), m.fault());
        // Stop the chart at the first "j done", where the statistics stop too.
        List<Rv32Machine.PipeRecord> h = new ArrayList<>(m.pipelineHistory());
        if (m.endStats() != null) {
            long endPc = m.pc();
            int first = -1;
            for (int i = 0; i < h.size(); i++) if (h.get(i).pc() == endPc && !h.get(i).flushed()) { first = i; break; }
            if (first >= 0) h = h.subList(0, first + 1);   // statistics also stop at the end loop
        }
        return new Result(h, m.endStats() != null ? m.endStats() : m.stats(), null);
    }

    private void run() {
        Result res = execute(code.getText());
        records = res.records();
        if (res.error() != null) {
            stats.setText("Error: " + res.error());
        } else {
            IsaStats s = res.stats();
            stats.setText(String.format(Locale.ROOT,
                    "Instructions %d · cycles %d · CPI %.2f (%.2f without the 4 pipeline-fill cycles) · load-use stalls %d · flushes %d (2 cycles each)",
                    s.instructions, s.cpuCycles, s.cpi(), s.instructions == 0 ? 0.0 : (s.cpuCycles - 4) / (double) s.instructions, s.stalls, s.flushes));
        }
        draw();
    }

    private void draw() {
        double w = canvas.getWidth(), h = canvas.getHeight();
        if (w < 20 || h < 20) return;
        var g = canvas.getGraphicsContext2D();
        g.setFill(Color.web(Theme.bg()));
        g.fillRect(0, 0, w, h);
        PipelineDiagram.draw(g, w, h, records);
    }
}
