package com.embedlab.workspace.sim;

import com.embedlab.circuit.sim.CircuitEngine;
import com.embedlab.core.Units;
import com.embedlab.instruments.graph.GraphData;
import com.embedlab.isa.IsaStats;
import com.embedlab.isa.Machine;
import com.embedlab.workspace.boards.IsaBoardModel;
import com.embedlab.workspace.boards.VmcuBoardModel;
import com.embedlab.workspace.model.PinnedRun;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Turns the current state of a simulation into a {@link PinnedRun} for Compare Runs, and builds bar charts from
 * pinned runs. Instruction-set boards are measured up to the end of their program (the first SJMP $ / j . / exit)
 * when it has been reached, otherwise up to now. Metric keys are "BOARD · metric".
 */
public final class RunCapture {
    private RunCapture() {}

    public static final String SEP = " · ";
    public static final String INSTRUCTIONS = "instructions", CPU_CYCLES = "CPU cycles", CLOCKS = "clocks", TIME = "time",
            CODE = "code size", CPI = "clocks per instruction", MEMORY = "data memory accesses", INTERRUPTS = "interrupts";

    public static PinnedRun capture(CircuitEngine e, String label) {
        PinnedRun r = new PinnedRun(label);
        r.put("Simulated time", e.now() / 1e6, "ms");
        for (var slot : e.slots()) {
            String id = slot.component().id;
            if (slot.model() instanceof IsaBoardModel b && b.machine() != null) {
                Machine m = b.machine();
                IsaStats s = m.endStats() != null ? m.endStats() : m.stats();
                long clocks = m.endClocks() >= 0 ? m.endClocks() : m.clocks();
                r.put(id + SEP + INSTRUCTIONS, s.instructions, "");
                r.put(id + SEP + CPU_CYCLES, s.cpuCycles, b.is8051() ? "machine cycles" : "cycles");
                r.put(id + SEP + CLOCKS, clocks, "clocks");
                r.put(id + SEP + TIME, clocks / m.clockHz() * 1e3, "ms");
                r.put(id + SEP + CODE, b.program().codeSize, "bytes");
                r.put(id + SEP + CPI, s.instructions == 0 ? 0 : clocks / (double) s.instructions, "clocks");
                r.put(id + SEP + MEMORY, s.memReads + s.memWrites, "");
                r.put(id + SEP + INTERRUPTS, s.interrupts, "");
                r.assumptions.put(id + " board", (b.is8051() ? "8051" : "RV32I") + " at " + mhz(m.clockHz()));
                r.assumptions.put(id + " timing", b.is8051() ? "cycle-exact: 12 clocks per machine cycle"
                        : "5-stage pipeline: 1 cycle/instruction + load-use stalls + 2-cycle flush per taken branch/jump");
                r.assumptions.put(id + " measured", m.endStats() != null ? "until the end of the program (" + b.programFile() + ")"
                        : "until pinned — the program had not reached its end loop");
                if (b.is8051()) r.assumptions.put(id + " memory accesses", "include R0–R7 and SFRs (they are in on-chip RAM)");
            } else if (slot.model() instanceof VmcuBoardModel v && v.runner() != null) {
                long cyc = v.mcu().cycles();
                r.put(id + SEP + CPU_CYCLES, cyc, "cycles");
                r.put(id + SEP + CLOCKS, cyc, "clocks");
                r.put(id + SEP + TIME, cyc / (double) v.mcu().clockHz() * 1e3, "ms");
                r.put(id + SEP + INSTRUCTIONS, v.runner().interpreter().statementsExecuted(), "statements");
                if (v.program() != null) r.put(id + SEP + CODE, v.program().codeSizeBytes(), "bytes (estimate)");
                r.assumptions.put(id + " board", "VMCU at " + mhz(v.mcu().clockHz()));
                r.assumptions.put(id + " timing", "approximate (C interpreter cycle-cost model); 'instructions' are C statements");
                r.assumptions.put(id + " measured", "until pinned");
            }
        }
        return r;
    }

    /** Clock with full precision (11.0592 MHz matters for baud rates). */
    static String mhz(double hz) {
        return java.math.BigDecimal.valueOf(hz / 1e6).setScale(4, java.math.RoundingMode.HALF_UP).stripTrailingZeros().toPlainString() + " MHz";
    }

    /** Board ids found in the runs' metric keys, in first-seen order. */
    public static List<String> boards(List<PinnedRun> runs) {
        Set<String> out = new LinkedHashSet<>();
        for (PinnedRun r : runs) for (String k : r.metrics.keySet()) if (k.contains(SEP)) out.add(k.substring(0, k.indexOf(SEP)));
        return new ArrayList<>(out);
    }

    /** Metric kinds ("time", "CPU cycles"...) found in the runs. */
    public static List<String> kinds(List<PinnedRun> runs) {
        Set<String> out = new LinkedHashSet<>();
        for (PinnedRun r : runs) for (String k : r.metrics.keySet()) out.add(k.contains(SEP) ? k.substring(k.indexOf(SEP) + SEP.length()) : k);
        return new ArrayList<>(out);
    }

    private static String unitOf(List<PinnedRun> runs, String key) {
        for (PinnedRun r : runs) if (r.units.containsKey(key)) return r.units.get(key);
        return "";
    }

    /** One bar per run for a single metric key (e.g. "U1 · time"). */
    public static GraphData runsChart(List<PinnedRun> runs, String metricKey) {
        String unit = unitOf(runs, metricKey);
        GraphData g = new GraphData(metricKey + " per run", "Run", "", metricKey, unit);
        g.kind = GraphData.Kind.BAR;
        GraphData.Series s = g.addSeries(metricKey);
        for (int i = 0; i < runs.size(); i++) {
            g.categories.add(runs.get(i).label);
            Double v = runs.get(i).metrics.get(metricKey);
            s.add(i, v == null ? Double.NaN : v);
        }
        g.notes = notes(runs);
        return g;
    }

    /** Boards side by side for one metric kind: categories = boards, one series per run. */
    public static GraphData boardsChart(List<PinnedRun> runs, String kind) {
        List<String> boards = boards(runs);
        String unit = boards.isEmpty() ? "" : unitOf(runs, boards.get(0) + SEP + kind);
        GraphData g = new GraphData(capital(kind) + " by board", "Board", "", capital(kind), unit);
        g.kind = GraphData.Kind.BAR;
        g.categories.addAll(boards);
        for (PinnedRun r : runs) {
            GraphData.Series s = g.addSeries(r.label);
            for (int i = 0; i < boards.size(); i++) {
                Double v = r.metrics.get(boards.get(i) + SEP + kind);
                s.add(i, v == null ? 0 : v);
            }
        }
        g.notes = notes(runs);
        return g;
    }

    private static String capital(String s) { return s.isEmpty() ? s : Character.toUpperCase(s.charAt(0)) + s.substring(1); }

    private static String notes(List<PinnedRun> runs) {
        StringBuilder sb = new StringBuilder();
        for (PinnedRun r : runs) {
            List<String> a = new ArrayList<>();
            r.assumptions.forEach((k, v) -> { if (k.endsWith(" board")) a.add(k.replace(" board", "") + " = " + v); });
            sb.append(r.label).append(": ").append(String.join(", ", a)).append(". ");
        }
        return (sb + "SIMULATED — not real hardware.").trim();
    }

    /** Text table (metric rows × run columns) for the record and for tests. */
    public static String table(List<PinnedRun> runs) {
        List<String> keys = new ArrayList<>();
        for (PinnedRun r : runs) for (String k : r.metrics.keySet()) if (!keys.contains(k)) keys.add(k);
        StringBuilder sb = new StringBuilder(String.format("%-36s", "Metric"));
        for (PinnedRun r : runs) sb.append(String.format("%18s", r.label));
        sb.append('\n');
        for (String k : keys) {
            sb.append(String.format("%-36s", k));
            for (PinnedRun r : runs) {
                Double v = r.metrics.get(k);
                sb.append(String.format(Locale.ROOT, "%18s", v == null ? "—" : v == Math.rint(v) && Math.abs(v) < 1e15 ? String.format("%,d", v.longValue())
                        : String.format(Locale.ROOT, "%.3f", v)));
            }
            sb.append('\n');
        }
        return sb.toString();
    }
}
