package com.embedlab.app.ui.instruments;

import com.embedlab.app.ui.Theme;
import com.embedlab.app.ui.practical.PracticalContext;
import com.embedlab.isa.IsaStats;
import com.embedlab.isa.Machine;
import com.embedlab.isa.RegisterView;
import com.embedlab.isa.rv32.Rv32Machine;
import com.embedlab.workspace.boards.IsaBoard;
import com.embedlab.workspace.boards.IsaBoardModel;
import com.embedlab.workspace.sim.SimulationRunner;
import javafx.beans.property.SimpleStringProperty;
import javafx.geometry.Insets;
import javafx.geometry.VPos;
import javafx.scene.canvas.Canvas;
import javafx.scene.canvas.GraphicsContext;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.ListView;
import javafx.scene.control.SplitPane;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableView;
import javafx.scene.control.TextArea;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Pane;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;
import javafx.scene.paint.Color;
import javafx.scene.text.Font;
import javafx.scene.text.TextAlignment;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Bottom-dock CPU view for instruction-set boards: registers, disassembly around the PC, execution statistics and
 * — for RV32I — a pipeline diagram of the most recent instructions (stalls and flushed fetches shown).
 */
public final class CpuPane extends BorderPane {

    private final PracticalContext ctx;
    private final ComboBox<String> board = new ComboBox<>();
    private final Label info = new Label();
    private final TableView<RegisterView> regs = new TableView<>();
    private final ListView<String> disasm = new ListView<>();
    private final TextArea stats = new TextArea();
    private final Canvas pipe = new Canvas();
    private final Pane pipeHolder = new Pane(pipe);
    private final SplitPane split;
    private long lastRefresh;

    public CpuPane(PracticalContext ctx) {
        this.ctx = ctx;
        board.setOnShowing(e -> fillBoards());
        board.setOnAction(e -> { lastRefresh = 0; refresh(); });
        info.getStyleClass().add("muted");
        HBox top = new HBox(8, new Label("Board"), board, info);
        top.setPadding(new Insets(4));
        TableColumn<RegisterView, String> n = new TableColumn<>("Register"), h = new TableColumn<>("Hex"), d = new TableColumn<>("Meaning");
        n.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().name()));
        h.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().hex()));
        d.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().description()));
        n.setPrefWidth(90);
        h.setPrefWidth(95);
        d.setPrefWidth(260);
        regs.getColumns().setAll(List.of(n, h, d));
        regs.setPlaceholder(new Label("Add an 8051 or RV32I board and press Run."));
        disasm.getStyleClass().add("mono");
        disasm.setPlaceholder(new Label("Disassembly appears while running."));
        stats.setEditable(false);
        stats.getStyleClass().add("mono");
        pipe.widthProperty().bind(pipeHolder.widthProperty());
        pipe.heightProperty().bind(pipeHolder.heightProperty());
        pipe.widthProperty().addListener(o -> { lastRefresh = 0; refresh(); });
        pipe.heightProperty().addListener(o -> { lastRefresh = 0; refresh(); });
        pipeHolder.setMinSize(120, 80);
        VBox mid = new VBox(4, new Label("Next instructions"), disasm, new Label("Statistics"), stats);
        VBox.setVgrow(disasm, Priority.ALWAYS);
        VBox.setVgrow(stats, Priority.ALWAYS);
        mid.setPadding(new Insets(0, 4, 0, 4));
        split = new SplitPane(regs, mid, pipeHolder);
        split.setDividerPositions(0.33, 0.6);
        setTop(top);
        setCenter(split);
        ctx.sim().onFrame(this::refresh);
        ctx.sim().onPaused(() -> { lastRefresh = 0; refresh(); });
        ctx.sim().onActiveChanged(a -> { fillBoards(); lastRefresh = 0; refresh(); });
        fillBoards();
    }

    private void fillBoards() {
        String keep = board.getValue();
        List<String> ids = ctx.practical().schematic.components.stream()
                .filter(c -> c.type.equals(IsaBoard.TYPE_8051) || c.type.equals(IsaBoard.TYPE_RV32I)).map(c -> c.id).toList();
        board.getItems().setAll(ids);
        board.setValue(keep != null && ids.contains(keep) ? keep : ids.isEmpty() ? null : ids.get(0));
    }

    private IsaBoardModel model() {
        SimulationRunner r = ctx.sim().runner();
        if (r == null || board.getValue() == null) return null;
        return r.engine().model(board.getValue()) instanceof IsaBoardModel m && m.machine() != null ? m : null;
    }

    private void refresh() {
        long now = System.currentTimeMillis();
        if (now - lastRefresh < 250 || getScene() == null || !isVisible()) return;
        lastRefresh = now;
        IsaBoardModel m = model();
        if (m == null) {
            info.setText(board.getItems().isEmpty() ? "No 8051 or RV32I board in this circuit (the VMCU's registers are on the Registers tab)."
                    : "Press Run ▶ or Step to inspect " + board.getValue() + ".");
            regs.getItems().clear();
            disasm.getItems().clear();
            stats.setText("");
            drawPipeline(null);
            return;
        }
        Machine mc = m.machine();
        info.setText(m.statusText() + " · " + (m.is8051() ? "8051, cycle-counted" : "RV32I, 5-stage pipeline model") + " · SIMULATED");
        // the simulation thread owns the machine; these reads are snapshots and may be a few instructions apart
        regs.getItems().setAll(mc.registers());
        List<String> lines = new ArrayList<>();
        long a = mc.pc();
        for (int i = 0; i < 14; i++) {
            Machine.Disassembly d = mc.disassemble(a);
            int src = m.program() == null ? -1 : m.program().lineAt(a);
            lines.add((i == 0 ? "▶ " : "  ") + String.format(m.is8051() ? "%04X" : "%08X", a) + "  " + d.text()
                    + (src > 0 ? "   ; line " + src : ""));
            a += Math.max(1, d.length());
        }
        disasm.getItems().setAll(lines);
        stats.setText(describe(m.stats(), m.is8051(), mc.clocks(), mc.clockHz()));
        drawPipeline(mc instanceof Rv32Machine rv ? rv : null);
    }

    static String describe(IsaStats s, boolean m51, long clocks, double hz) {
        StringBuilder sb = new StringBuilder();
        sb.append(String.format(Locale.ROOT, "Instructions     %,d%n", s.instructions));
        sb.append(String.format(Locale.ROOT, "%-16s %,d%n", m51 ? "Machine cycles" : "CPU cycles", s.cpuCycles));
        sb.append(String.format(Locale.ROOT, "Clocks           %,d  (%.3f ms)%n", clocks, clocks / hz * 1e3));
        sb.append(String.format(Locale.ROOT, "%-16s %.2f%n", m51 ? "Clocks / instr." : "CPI", s.instructions == 0 ? 0 : clocks / (double) s.instructions));
        if (m51) sb.append(String.format(Locale.ROOT, "Machine cyc/instr %.2f%n", s.cpi()));
        else sb.append(String.format(Locale.ROOT, "Stalls %,d · flushes %,d%n", s.stalls, s.flushes));
        sb.append(String.format(Locale.ROOT, "Branches %,d (taken %,d) · interrupts %,d%n", s.branches, s.branchesTaken, s.interrupts));
        sb.append(String.format(Locale.ROOT, "Data memory reads %,d · writes %,d%n", s.memReads, s.memWrites));
        if (m51) sb.append("  (8051 registers R0–R7 and SFRs are in on-chip RAM, so they count)\n");
        sb.append("By class:");
        for (Map.Entry<String, Long> e : s.byClass.entrySet())
            sb.append(String.format(Locale.ROOT, "  %s %.0f%%", e.getKey(), 100.0 * e.getValue() / Math.max(1, s.instructions)));
        return sb.toString();
    }

    private void drawPipeline(Rv32Machine rv) {
        double w = pipe.getWidth(), h = pipe.getHeight();
        if (w < 20 || h < 20) return;
        GraphicsContext g = pipe.getGraphicsContext2D();
        g.setFill(Color.web(Theme.bg()));
        g.fillRect(0, 0, w, h);
        g.setFont(Font.font(11));
        Color fg = Color.web(Theme.fg()), muted = Color.web(Theme.muted()), grid = Color.web(Theme.grid());
        if (rv == null) {
            g.setFill(muted);
            g.setTextAlign(TextAlignment.CENTER);
            g.setTextBaseline(VPos.CENTER);
            g.fillText(model() != null ? "The 8051 is not pipelined: each instruction takes\n1, 2 or 4 machine cycles of 12 clocks."
                    : "Pipeline diagram (RV32I boards)", w / 2, h / 2);
            g.setTextAlign(TextAlignment.LEFT);
            return;
        }
        List<Rv32Machine.PipeRecord> all = rv.pipelineHistory();
        int rowH = 16, top = 20, left = 170;
        int rows = Math.max(1, Math.min(all.size(), (int) ((h - top - 4) / rowH)));
        List<Rv32Machine.PipeRecord> recs = all.subList(all.size() - rows, all.size());
        if (recs.isEmpty()) return;
        long c0 = recs.get(0).fetchCycle();
        int cellW = 30;
        int cols = (int) Math.max(1, (w - left - 4) / cellW);
        g.setFill(muted);
        g.setTextBaseline(VPos.CENTER);
        g.fillText("Instruction", 4, 10);
        for (int c = 0; c < cols; c++) g.fillText("c" + (c0 + c), left + c * cellW + 2, 10);
        for (int i = 0; i < recs.size(); i++) {
            Rv32Machine.PipeRecord r = recs.get(i);
            double y = top + i * rowH;
            g.setFill(r.flushed() ? muted : fg);
            String t = r.text().length() > 24 ? r.text().substring(0, 23) + "…" : r.text();
            g.fillText(t, 4, y + rowH / 2.0);
            long start = r.fetchCycle() - c0;
            List<String> stages = new ArrayList<>();
            if (r.flushed()) { stages.add("IF"); stages.add("✕"); }
            else {
                stages.add("IF");
                stages.add("ID");
                for (int k = 0; k < r.stalls(); k++) stages.add("stall");
                stages.add("EX");
                stages.add("MEM");
                stages.add("WB");
            }
            for (int k = 0; k < stages.size(); k++) {
                long col = start + k;
                if (col < 0 || col >= cols) continue;
                double x = left + col * cellW;
                String st = stages.get(k);
                Color c = switch (st) {
                    case "IF" -> Color.web("#0969DA"); case "ID" -> Color.web("#8250DF"); case "EX" -> Color.web("#1A7F37");
                    case "MEM" -> Color.web("#BC4C00"); case "WB" -> Color.web("#0E7490"); default -> Color.web("#CF222E");
                };
                g.setFill(c.deriveColor(0, 1, 1, r.flushed() ? 0.35 : 0.85));
                g.fillRect(x + 1, y + 1, cellW - 2, rowH - 2);
                g.setFill(Color.WHITE);
                g.setFont(Font.font(9));
                g.fillText(st.equals("stall") ? "—" : st, x + 4, y + rowH / 2.0);
                g.setFont(Font.font(11));
            }
            g.setStroke(grid);
            g.strokeLine(left, y + rowH, w, y + rowH);
        }
        g.setFill(muted);
        g.fillText("— = load-use stall   ✕ = fetched but flushed (taken branch/jump)", 4, h - 8);
    }
}
