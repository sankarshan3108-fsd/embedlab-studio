package com.embedlab.isa;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.TreeMap;

/** Execution statistics of a machine since reset. Cycles are CPU cycles (8051 machine cycles, RV32I pipeline cycles). */
public final class IsaStats {
    public long instructions;
    public long cpuCycles;
    public long memReads;
    public long memWrites;
    public long branches;
    public long branchesTaken;
    public long interrupts;
    public long stalls;
    public long flushes;
    /** Instruction class → count (e.g. "Data transfer", "Arithmetic", "Logic", "Branch", "Bit"). */
    public final Map<String, Long> byClass = new LinkedHashMap<>();
    /** Mnemonic → count. */
    public final Map<String, Long> byMnemonic = new TreeMap<>();

    public void count(String mnemonic, String cls) {
        instructions++;
        byMnemonic.merge(mnemonic, 1L, Long::sum);
        byClass.merge(cls, 1L, Long::sum);
    }

    public double cpi() { return instructions == 0 ? 0 : cpuCycles / (double) instructions; }

    public void clear() {
        instructions = cpuCycles = memReads = memWrites = branches = branchesTaken = interrupts = stalls = flushes = 0;
        byClass.clear();
        byMnemonic.clear();
    }

    public IsaStats copy() {
        IsaStats s = new IsaStats();
        s.instructions = instructions; s.cpuCycles = cpuCycles; s.memReads = memReads; s.memWrites = memWrites;
        s.branches = branches; s.branchesTaken = branchesTaken; s.interrupts = interrupts; s.stalls = stalls; s.flushes = flushes;
        s.byClass.putAll(byClass);
        s.byMnemonic.putAll(byMnemonic);
        return s;
    }
}
