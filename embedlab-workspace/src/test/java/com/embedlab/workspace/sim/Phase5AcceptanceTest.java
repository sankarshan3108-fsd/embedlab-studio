package com.embedlab.workspace.sim;

import com.embedlab.circuit.model.Schematic.PlacedComponent;
import com.embedlab.circuit.registry.ComponentRegistry;
import com.embedlab.circuit.sim.CircuitEngine;
import com.embedlab.core.SimTime;
import com.embedlab.instruments.graph.GraphData;
import com.embedlab.workspace.boards.IsaBoardModel;
import com.embedlab.workspace.io.PracticalIO;
import com.embedlab.workspace.model.PinnedRun;
import com.embedlab.workspace.model.Practical;
import com.embedlab.isa.mcs51.Mcs51;
import com.embedlab.isa.rv32.Rv32Machine;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Phase 5 acceptance: an 8051 board and an RV32I board in one practical compute the same sum; two pinned runs
 * (the second with a faster 8051 crystal) are compared in a bar chart, saved and reloaded.
 */
@Timeout(value = 60, unit = TimeUnit.SECONDS)
class Phase5AcceptanceTest {

    private final ComponentRegistry reg = ComponentRegistry.loadDefault();

    static final String SUM_8051 = """
            ; sum of 1..100 into 31H:30H (16-bit)
                    ORG 0
                    MOV R2,#100
                    MOV R0,#0
                    MOV R1,#0
            LOOP:   MOV A,R0
                    ADD A,R2
                    MOV R0,A
                    MOV A,R1
                    ADDC A,#0
                    MOV R1,A
                    DJNZ R2,LOOP
                    MOV 30H,R0
                    MOV 31H,R1
            DONE:   SJMP DONE
            """;

    static final String SUM_RV32I = """
            # sum of 1..100 into result
                .text
            main:
                li   t0, 100
                li   a0, 0
            loop:
                add  a0, a0, t0
                addi t0, t0, -1
                bnez t0, loop
                la   t1, result
                sw   a0, 0(t1)
            done:
                j    done
                .data
            result: .word 0
            """;

    private static PlacedComponent comp(String id, String type, int x, int y, String... kv) {
        PlacedComponent c = new PlacedComponent(id, type, x, y);
        for (int i = 0; i + 1 < kv.length; i += 2) c.props.put(kv[i], kv[i + 1]);
        return c;
    }

    private PinnedRun runAndPin(Practical p, String label) {
        CircuitEngine e = new CircuitEngine(p.schematic, reg, new SimEnvironment(p));
        try {
            e.solve();
            e.advanceTo(5 * SimTime.MS);
            Mcs51 m51 = (Mcs51) ((IsaBoardModel) e.model("U1")).machine();
            Rv32Machine rv = (Rv32Machine) ((IsaBoardModel) e.model("U2")).machine();
            assertEquals(5050, m51.direct(0x31) << 8 | m51.direct(0x30));
            assertEquals(5050, rv.word(0x10000));
            return RunCapture.capture(e, label);
        } finally {
            e.dispose();
        }
    }

    @Test void twoBoardsTwoRunsOneBarChart() throws Exception {
        Practical p = new Practical();
        p.title = "Sum 1..100 on two instruction sets";
        p.sources.add(new Practical.SourceFile("sum.asm", "asm8051", SUM_8051));
        p.sources.add(new Practical.SourceFile("sum.s", "rv32i", SUM_RV32I));
        p.schematic.components.add(comp("U1", "I8051_BOARD", 0, 0, "program", "sum.asm"));
        p.schematic.components.add(comp("U2", "RV32I_BOARD", 600, 0, "program", "sum.s"));
        p.schematic.components.add(comp("G1", "GROUND", 20, -260));
        p.schematic.components.add(comp("G2", "GROUND", 620, -260));
        p.schematic.wires.add(new com.embedlab.circuit.model.Schematic.Wire("w1",
                List.of(new com.embedlab.circuit.model.Schematic.Pt(20, -190), new com.embedlab.circuit.model.Schematic.Pt(20, -260))));
        p.schematic.wires.add(new com.embedlab.circuit.model.Schematic.Wire("w2",
                List.of(new com.embedlab.circuit.model.Schematic.Pt(620, -190), new com.embedlab.circuit.model.Schematic.Pt(620, -260))));

        PinnedRun r1 = runAndPin(p, "11.0592 MHz");
        p.schematic.component("U1").orElseThrow().props.put("clock", "22.1184");
        PinnedRun r2 = runAndPin(p, "22.1184 MHz");
        p.pinnedRuns.add(r1);
        p.pinnedRuns.add(r2);

        // 8051: 3 MOVs (1 each) + 100 × (6 × 1 + DJNZ 2) + 2 × MOV dir,Rn (2 each) = 807 machine cycles, measured to SJMP $
        assertEquals(3 + 100 * 8 + 4, r1.metrics.get("U1 · CPU cycles"));
        assertEquals(r1.metrics.get("U1 · CPU cycles"), r2.metrics.get("U1 · CPU cycles"), "same program, same cycles");
        assertEquals(r1.metrics.get("U1 · time") / 2, r2.metrics.get("U1 · time"), 1e-9, "twice the crystal, half the time");
        assertEquals(r1.metrics.get("U2 · time"), r2.metrics.get("U2 · time"), "RV32I unchanged");
        // RV32I: 2 li + 100 × 3 + la (2) + sw = 305 instructions; pipeline: +4 fill, +99 × 2 flush
        assertEquals(305, r1.metrics.get("U2 · instructions"));
        assertEquals(305 + 4 + 99 * 2, r1.metrics.get("U2 · CPU cycles"));
        assertTrue(r1.metrics.get("U2 · code size") > r1.metrics.get("U1 · code size") * 0.9, "32-bit instructions vs 1–3 byte 8051 code");
        assertTrue(r1.assumptions.get("U1 measured").startsWith("until the end of the program"));

        GraphData chart = RunCapture.boardsChart(p.pinnedRuns, RunCapture.TIME);
        assertEquals(GraphData.Kind.BAR, chart.kind);
        assertEquals(List.of("U1", "U2"), chart.categories);
        assertEquals(2, chart.series.size());
        assertEquals("ms", chart.yUnit);
        assertTrue(chart.notes.contains("U1 = 8051 at 11.0592 MHz") && chart.notes.contains("U2 = RV32I at 50 MHz"), chart.notes);
        GraphData perRun = RunCapture.runsChart(p.pinnedRuns, "U1 · time");
        assertEquals(List.of("11.0592 MHz", "22.1184 MHz"), perRun.categories);
        p.graphs.add(chart);
        assertTrue(RunCapture.table(p.pinnedRuns).contains("U2 · CPU cycles"));

        Path file = Path.of("target", "test-practicals", "phase5-compare.embl");
        PracticalIO.save(p, file, null);
        Practical back = PracticalIO.load(file).practical();
        assertEquals(2, back.pinnedRuns.size());
        assertEquals(r2.metrics.get("U1 · time"), back.pinnedRuns.get(1).metrics.get("U1 · time"));
        assertEquals(GraphData.Kind.BAR, back.graphs.get(0).kind);
    }
}
