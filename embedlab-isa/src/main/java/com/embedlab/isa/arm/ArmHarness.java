package com.embedlab.isa.arm;

import com.embedlab.mcu.lpc.Lpc2148Mcu;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Call harness: assembles a source file, calls one label with R0–R3 and input memory set, runs until the routine
 * returns (BX LR to a sentinel) or the program reaches a "B ." loop, and reports registers and memory before/after.
 * Runs headless on an LPC2148 memory map (flash at 0, SRAM at 0x40000000).
 */
public final class ArmHarness {

    /** Memory block to initialise (word values from {@code address} upwards). */
    public record MemInit(long address, int[] words) {}

    public record Outcome(ArmCore.Stop stop, String fault, int[] before, int[] after, long cycles, long instructions,
                          Map<Long, int[]> memoryBefore, Map<Long, int[]> memoryAfter, List<String> trace, ArmCore core,
                          Lpc2148Mcu mcu, ArmAssembler.Result asm) {
        public int reg(int n) { return after[n]; }
        public int cpsr() { return after[16]; }
        public boolean returned() { return stop == ArmCore.Stop.RETURNED; }
    }

    private ArmHarness() {}

    public static ArmAssembler.Result assemble(String file, String source, boolean autoVectorTable) {
        return ArmAssembler.assemble(file, source, new ArmAssembler.Options(autoVectorTable));
    }

    /** Load an assembled program into a fresh LPC2148 + core: image in flash, .data in SRAM, stacks preset. */
    public static ArmCore load(ArmAssembler.Result asm, Lpc2148Mcu mcu) {
        mcu.loadImage(0, asm.asm.image);
        for (int i = 0; i < asm.data.length; i++) mcu.write(asm.dataBase + i, 1, asm.data[i]);
        ArmCore core = new ArmCore(mcu);
        core.presetStacks((int) (Lpc2148Mcu.MAP.sramEnd() - 0x20));
        core.setIrqLine(() -> { mcu.setCpuIrqDisabled(false); return mcu.irqLine(); }, mcu::acknowledgeIrq);
        return core;
    }

    /**
     * Call {@code label} (or the program entry when null) and run at most {@code maxInstructions}.
     * With a label, LR holds the return sentinel and the core starts in the reset mode (SVC, IRQs off).
     */
    public static Outcome call(ArmAssembler.Result asm, String label, int[] args, List<MemInit> memory, List<long[]> watch, long maxInstructions) {
        Lpc2148Mcu mcu = new Lpc2148Mcu("ARM7", null);
        ArmCore core = load(asm, mcu);
        long start;
        if (label != null) {
            Long a = asm.symbol(label);
            if (a == null) throw new IllegalArgumentException("No label '" + label + "' in the program.");
            start = a;
            core.setReg(14, ArmCore.RETURN_SENTINEL);
        } else start = 0;                                        // the reset vector (auto table or the program's own)
        core.setPc((int) start);
        if (args != null) for (int i = 0; i < args.length && i < 4; i++) core.setReg(i, args[i]);
        if (memory != null) for (MemInit m : memory) for (int i = 0; i < m.words().length; i++) mcu.write(m.address() + 4L * i, 4, m.words()[i]);
        Map<Long, int[]> memBefore = snapshot(mcu, watch), memAfter;
        int[] before = core.snapshot();
        List<String> trace = new ArrayList<>();
        ArmCore.Stop stop = ArmCore.Stop.LIMIT;
        long n = 0;
        while (n < maxInstructions) {
            long executed = core.stats().instructions;
            stop = core.step();
            n++;
            if (core.stats().instructions > executed && trace.size() < 400)
                trace.add(String.format("%08X  %s", core.lastPc(), ArmDisassembler.disassemble((int) mcu.peek(core.lastPc() & 0xFFFFFFFFL, 4), core.lastPc())));
            if (stop == ArmCore.Stop.IDLE || stop == ArmCore.Stop.RETURNED || stop == ArmCore.Stop.FAULT || stop == ArmCore.Stop.HALTED) break;
        }
        memAfter = snapshot(mcu, watch);
        return new Outcome(stop, core.fault(), before, core.snapshot(), core.cycles(), core.stats().instructions, memBefore, memAfter, trace, core, mcu, asm);
    }

    private static Map<Long, int[]> snapshot(Lpc2148Mcu mcu, List<long[]> watch) {
        Map<Long, int[]> m = new LinkedHashMap<>();
        if (watch == null) return m;
        for (long[] w : watch) {
            int[] v = new int[(int) w[1]];
            for (int i = 0; i < v.length; i++) v[i] = (int) mcu.peek(w[0] + 4L * i, 4);
            m.put(w[0], v);
        }
        return m;
    }
}
