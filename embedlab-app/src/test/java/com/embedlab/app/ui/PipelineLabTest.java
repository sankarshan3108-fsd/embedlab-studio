package com.embedlab.app.ui;

import com.embedlab.app.ui.explorer.PipelineLab;
import com.embedlab.isa.rv32.Rv32Machine;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/** The pipeline lab presets assemble, run to their end loop and show the hazard each one is about. */
class PipelineLabTest {

    private static PipelineLab.Result run(String preset) {
        String key = PipelineLab.PRESETS.keySet().stream().filter(k -> k.startsWith(preset)).findFirst().orElseThrow();
        PipelineLab.Result r = PipelineLab.execute(PipelineLab.PRESETS.get(key));
        assertNull(r.error(), key);
        assertFalse(r.records().isEmpty(), key);
        return r;
    }

    @Test void forwardingNeedsNoStalls() {
        PipelineLab.Result r = run("Forwarding");
        assertEquals(0, r.stats().stalls);
    }

    @Test void loadUseStallsOnceAndTheIndependentInstructionHidesTheSecond() {
        PipelineLab.Result r = run("Load-use");
        assertEquals(1, r.stats().stalls);
        Rv32Machine.PipeRecord stalled = r.records().stream().filter(x -> x.stalls() > 0).findFirst().orElseThrow();
        assertTrue(stalled.text().startsWith("add"), stalled.text());
    }

    @Test void takenBranchesFlush() {
        PipelineLab.Result r = run("Loop");
        assertEquals(2, r.stats().flushes);
        assertEquals(4, r.records().stream().filter(Rv32Machine.PipeRecord::flushed).count());
    }

    @Test void independentInstructionsReachCpiNearOne() {
        PipelineLab.Result r = run("Independent");
        assertEquals(0, r.stats().stalls);
        assertEquals(0, r.stats().flushes);
        // one fetch per cycle from cycle 0; the 4 fill cycles do not shift later fetches
        for (int i = 0; i < 5; i++) assertEquals(i, r.records().get(i).fetchCycle(), r.records().get(i).text());
        assertEquals(5 + 4, r.stats().cpuCycles);
    }

    @Test void syntaxErrorsAreReported() {
        PipelineLab.Result r = PipelineLab.execute("addx t0, t1\n");
        assertNotNull(r.error());
    }
}
