package com.embedlab.app.ui.instruments;

import com.embedlab.app.ui.Theme;
import com.embedlab.isa.rv32.Rv32Machine;
import javafx.geometry.VPos;
import javafx.scene.canvas.GraphicsContext;
import javafx.scene.paint.Color;
import javafx.scene.text.Font;

import java.util.ArrayList;
import java.util.List;

/**
 * Classic pipeline chart (instructions down, clock cycles across) of RV32I {@link Rv32Machine.PipeRecord}s:
 * IF ID [stall…] EX MEM WB per instruction, flushed fetches greyed. Used by the CPU dock pane and the
 * Architecture Explorer's pipeline lab.
 */
public final class PipelineDiagram {
    private PipelineDiagram() {}

    public static final int ROW_H = 16, TOP = 20, LEFT = 170, CELL_W = 30;

    /** Stage names of one record in order (one per cycle from its fetch cycle). */
    public static List<String> stages(Rv32Machine.PipeRecord r) {
        List<String> s = new ArrayList<>();
        if (r.flushed()) { s.add("IF"); s.add("✕"); return s; }
        s.add("IF");
        s.add("ID");
        for (int k = 0; k < r.stalls(); k++) s.add("stall");
        s.add("EX");
        s.add("MEM");
        s.add("WB");
        return s;
    }

    /** Draws {@code recs} (oldest first) into the area w × h; the legend goes on the last line. */
    public static void draw(GraphicsContext g, double w, double h, List<Rv32Machine.PipeRecord> recs) {
        g.setFont(Font.font(11));
        g.setTextBaseline(VPos.CENTER);
        Color fg = Color.web(Theme.fg()), muted = Color.web(Theme.muted()), grid = Color.web(Theme.grid());
        if (recs.isEmpty()) return;
        long c0 = recs.get(0).fetchCycle();
        int cols = (int) Math.max(1, (w - LEFT - 4) / CELL_W);
        g.setFill(muted);
        g.fillText("Instruction", 4, 10);
        for (int c = 0; c < cols; c++) g.fillText("c" + (c0 + c), LEFT + c * CELL_W + 2, 10);
        for (int i = 0; i < recs.size(); i++) {
            Rv32Machine.PipeRecord r = recs.get(i);
            double y = TOP + i * ROW_H;
            if (y + ROW_H > h - 14) break;
            g.setFill(r.flushed() ? muted : fg);
            String t = r.text().length() > 24 ? r.text().substring(0, 23) + "…" : r.text();
            g.fillText(t, 4, y + ROW_H / 2.0);
            long start = r.fetchCycle() - c0;
            List<String> stages = stages(r);
            for (int k = 0; k < stages.size(); k++) {
                long col = start + k;
                if (col < 0 || col >= cols) continue;
                double x = LEFT + col * CELL_W;
                String st = stages.get(k);
                Color c = switch (st) {
                    case "IF" -> Color.web("#0969DA"); case "ID" -> Color.web("#8250DF"); case "EX" -> Color.web("#1A7F37");
                    case "MEM" -> Color.web("#BC4C00"); case "WB" -> Color.web("#0E7490"); default -> Color.web("#CF222E");
                };
                g.setFill(c.deriveColor(0, 1, 1, r.flushed() ? 0.35 : 0.85));
                g.fillRect(x + 1, y + 1, CELL_W - 2, ROW_H - 2);
                g.setFill(Color.WHITE);
                g.setFont(Font.font(9));
                g.fillText(st.equals("stall") ? "—" : st, x + 4, y + ROW_H / 2.0);
                g.setFont(Font.font(11));
            }
            g.setStroke(grid);
            g.strokeLine(LEFT, y + ROW_H, w, y + ROW_H);
        }
        g.setFill(muted);
        g.fillText("— = load-use stall   ✕ = fetched but flushed (taken branch/jump)", 4, h - 8);
    }
}
