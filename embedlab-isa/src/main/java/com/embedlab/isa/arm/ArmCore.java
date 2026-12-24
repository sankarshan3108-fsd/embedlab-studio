package com.embedlab.isa.arm;

import com.embedlab.isa.IsaStats;
import com.embedlab.isa.RegisterView;
import com.embedlab.mcu.Bus;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.function.BooleanSupplier;

/**
 * ARM7TDMI(-S) core, ARMv4T in ARM state: 16 visible registers with the FIQ/IRQ/SVC/Abort/Undef banks, CPSR and the
 * SPSRs, all seven exceptions with the standard vectors at 0x00–0x1C, and ARM7TDMI cycle counts (S/N/I cycles with a
 * zero-wait-state memory, i.e. the LPC2148 MAM fully enabled). Memory and peripherals are reached through a {@link Bus}.
 */
public final class ArmCore {

    public static final int USR = 0x10, FIQ = 0x11, IRQ = 0x12, SVC = 0x13, ABT = 0x17, UND = 0x1B, SYS = 0x1F;
    public static final int N = 1 << 31, Z = 1 << 30, C = 1 << 29, V = 1 << 28, I_BIT = 1 << 7, F_BIT = 1 << 6, T_BIT = 1 << 5;
    /** LR value given to a called routine: returning to it ends the run ("call harness"). */
    public static final int RETURN_SENTINEL = 0xFFFF_FFF0;

    public enum Stop { LIMIT, BREAKPOINT, HALTED, RETURNED, FAULT, IDLE }

    private final Bus bus;
    private final int[] r = new int[16];
    private int cpsr = SVC | I_BIT | F_BIT;
    // banked copies: index 0 = USR/SYS, 1 = FIQ, 2 = IRQ, 3 = SVC, 4 = ABT, 5 = UND
    private final int[][] bankR13R14 = new int[6][2];
    private final int[] fiqR8R12 = new int[5], usrR8R12 = new int[5];
    private final int[] spsr = new int[6];
    private long cycles;
    private String fault;
    private boolean halted;
    private int lastPc;
    private BooleanSupplier irqLine = () -> false, fiqLine = () -> false;
    private Runnable irqAcknowledge = () -> { };
    private Set<Long> breakpoints = Set.of();
    private boolean skipBreakpointOnce;
    private final IsaStats stats = new IsaStats();
    /** Abort/undefined exceptions stop the run with a clear message unless the program installed its own handlers. */
    private boolean takeAborts;
    private final List<String> warnings = new ArrayList<>();
    private int[] before = new int[18];

    public ArmCore(Bus bus) {
        this.bus = bus;
        reset();
    }

    public void reset() {
        java.util.Arrays.fill(r, 0);
        cpsr = SVC | I_BIT | F_BIT;
        for (int[] b : bankR13R14) java.util.Arrays.fill(b, 0);
        java.util.Arrays.fill(spsr, 0);
        halted = false;
        fault = null;
        stats.clear();
    }

    // ================================================================== configuration

    public void setIrqLine(BooleanSupplier line, Runnable acknowledge) { irqLine = line; irqAcknowledge = acknowledge; }
    public void setFiqLine(BooleanSupplier line) { fiqLine = line; }
    public void setBreakpoints(Set<Long> addresses) { breakpoints = addresses; }
    public void setTakeAborts(boolean b) { takeAborts = b; }

    /** Stack pointers of every mode, as a startup file (Keil Startup.s) sets them. */
    public void presetStacks(int top) {
        setBanked(SVC, 13, top);
        setBanked(IRQ, 13, top - 0x100);
        setBanked(FIQ, 13, top - 0x180);
        setBanked(ABT, 13, top - 0x200);
        setBanked(UND, 13, top - 0x280);
        setBanked(USR, 13, top - 0x300);
    }

    // ================================================================== state access

    public int reg(int n) { return r[n]; }
    public void setReg(int n, int v) { r[n] = v; }
    public int pc() { return r[15]; }
    public void setPc(int a) { r[15] = a; }
    public int cpsr() { return cpsr; }
    public void setCpsr(int v) { switchMode(v & 0x1F); cpsr = v; }
    public int mode() { return cpsr & 0x1F; }
    public long cycles() { return cycles; }
    public void setCycles(long c) { cycles = c; }
    public void addCycles(long c) { cycles += c; }
    public boolean halted() { return halted; }
    public String fault() { return fault; }
    public IsaStats stats() { return stats; }
    public int lastPc() { return lastPc; }

    public List<String> drainWarnings() {
        List<String> w = List.copyOf(warnings);
        warnings.clear();
        return w;
    }

    private static int bank(int mode) {
        return switch (mode) {
            case FIQ -> 1;
            case IRQ -> 2;
            case SVC -> 3;
            case ABT -> 4;
            case UND -> 5;
            default -> 0;
        };
    }

    public static boolean validMode(int m) { return m == USR || m == FIQ || m == IRQ || m == SVC || m == ABT || m == UND || m == SYS; }

    public static String modeName(int m) {
        return switch (m) {
            case USR -> "User";
            case FIQ -> "FIQ";
            case IRQ -> "IRQ";
            case SVC -> "Supervisor (SVC)";
            case ABT -> "Abort";
            case UND -> "Undefined";
            case SYS -> "System";
            default -> String.format("invalid (0x%02X)", m);
        };
    }

    public static String shortModeName(int m) {
        return switch (m) {
            case USR -> "usr";
            case FIQ -> "fiq";
            case IRQ -> "irq";
            case SVC -> "svc";
            case ABT -> "abt";
            case UND -> "und";
            case SYS -> "sys";
            default -> "?";
        };
    }

    /** SPSR of a privileged mode (0 for User/System, which have none). */
    public int spsr(int mode) { return bank(mode) == 0 ? 0 : spsr[bank(mode)]; }
    public int spsr() { return spsr(mode()); }

    /** A register as seen in another mode (banked view). */
    public int banked(int mode, int n) {
        int cur = bank(mode()), b = bank(mode);
        if (n < 8 || n == 15) return r[n];
        if (n <= 12) {
            boolean wantFiq = b == 1, curFiq = cur == 1;
            if (wantFiq == curFiq) return r[n];
            return wantFiq ? fiqR8R12[n - 8] : usrR8R12[n - 8];
        }
        return b == cur ? r[n] : bankR13R14[b][n - 13];
    }

    public void setBanked(int mode, int n, int v) {
        int cur = bank(mode()), b = bank(mode);
        if (n >= 13 && n <= 14 && b != cur) { bankR13R14[b][n - 13] = v; return; }
        if (n >= 8 && n <= 12 && ((b == 1) != (cur == 1))) { if (b == 1) fiqR8R12[n - 8] = v; else usrR8R12[n - 8] = v; return; }
        r[n] = v;
    }

    private void switchMode(int newMode) {
        int oldB = bank(mode()), newB = bank(newMode);
        if (oldB == newB) return;
        bankR13R14[oldB][0] = r[13];
        bankR13R14[oldB][1] = r[14];
        if (oldB == 1 || newB == 1) {                             // FIQ banks R8–R12 too
            int[] save = oldB == 1 ? fiqR8R12 : usrR8R12, load = newB == 1 ? fiqR8R12 : usrR8R12;
            for (int i = 0; i < 5; i++) { save[i] = r[8 + i]; r[8 + i] = load[i]; }
        }
        r[13] = bankR13R14[newB][0];
        r[14] = bankR13R14[newB][1];
    }

    private void writeCpsr(int v) {
        int m = v & 0x1F;
        if (!validMode(m)) {
            warnings.add(String.format("CPSR mode bits 0x%02X are not a valid ARM mode (0x10 usr, 0x11 fiq, 0x12 irq, 0x13 svc, 0x17 abt, 0x1B und, 0x1F sys).", m));
            v = (v & ~0x1F) | mode();
        }
        if ((v & T_BIT) != 0) {
            warnings.add("The T bit (Thumb state) was set; EmbedLab simulates ARM state only, so it stays 0.");
            v &= ~T_BIT;
        }
        switchMode(v & 0x1F);
        cpsr = v;
    }

    // ================================================================== exceptions

    private void exception(int newMode, int vector, int lr, boolean disableFiq) {
        int old = cpsr;
        switchMode(newMode);
        spsr[bank(newMode)] = old;
        cpsr = (old & ~(0x1F | T_BIT)) | newMode | I_BIT | (disableFiq ? F_BIT : 0);
        r[14] = lr;
        r[15] = vector;
        cycles += 3;                                              // 2S + 1N
        stats.interrupts++;
    }

    // ================================================================== execution

    /** Run until {@code cycleLimit}, a breakpoint, a halt, a return to the sentinel or a fault. */
    public Stop run(long cycleLimit) {
        while (cycles < cycleLimit) {
            Stop s = step();
            if (s != Stop.LIMIT) return s;
        }
        return Stop.LIMIT;
    }

    /** Execute one instruction (or take one pending exception). */
    public Stop step() {
        if (fault != null) return Stop.FAULT;
        if (halted) return Stop.HALTED;
        if ((cpsr & F_BIT) == 0 && fiqLine.getAsBoolean()) { exception(FIQ, 0x1C, r[15] + 4, true); return Stop.LIMIT; }
        if ((cpsr & I_BIT) == 0 && irqLine.getAsBoolean()) {
            irqAcknowledge.run();
            exception(IRQ, 0x18, r[15] + 4, false);
            return Stop.LIMIT;
        }
        int pc = r[15];
        if (pc == RETURN_SENTINEL) return Stop.RETURNED;
        if (!skipBreakpointOnce && breakpoints.contains(pc & 0xFFFFFFFFL)) { skipBreakpointOnce = true; return Stop.BREAKPOINT; }
        skipBreakpointOnce = false;
        if ((pc & 3) != 0) return fault(String.format("PC 0x%08X is not word-aligned (ARM state needs 4-byte alignment).", pc));
        int ins;
        try {
            ins = (int) bus.read(pc & 0xFFFFFFFFL, 4);
        } catch (Bus.BusFault e) {
            if (takeAborts) { exception(ABT, 0x0C, pc + 4, false); return Stop.LIMIT; }
            return fault(String.format("Prefetch abort: no code at 0x%08X — ", pc) + e.getMessage());
        }
        lastPc = pc;
        r[15] = pc + 4;
        if (!condition(ins >>> 28)) {
            cycles += 1;
            stats.count(condName(ins), "Skipped (condition false)");
            return Stop.LIMIT;
        }
        try {
            execute(ins, pc);
        } catch (Bus.BusFault e) {
            r[15] = pc;
            if (takeAborts) { exception(ABT, 0x10, pc + 8, false); return Stop.LIMIT; }
            return fault(String.format("Data abort at 0x%08X: ", pc) + e.getMessage());
        }
        if (r[15] == pc && (ins & 0x0F000000) == 0x0A000000 && (ins >>> 28) == 0xE) return Stop.IDLE;     // B . (wait loop)
        return Stop.LIMIT;
    }

    private Stop fault(String msg) {
        fault = msg;
        return Stop.FAULT;
    }

    /** True while the core sits in a "B ." loop with interrupts able to wake it. */
    public boolean inWaitLoop() {
        try {
            int ins = (int) bus.read(r[15] & 0xFFFFFFFFL, 4);
            return (ins & 0xFFFFFFFF) == 0xEAFFFFFE;
        } catch (Bus.BusFault e) {
            return false;
        }
    }

    private boolean condition(int c) {
        boolean n = (cpsr & N) != 0, z = (cpsr & Z) != 0, cf = (cpsr & C) != 0, v = (cpsr & V) != 0;
        return switch (c) {
            case 0x0 -> z;
            case 0x1 -> !z;
            case 0x2 -> cf;
            case 0x3 -> !cf;
            case 0x4 -> n;
            case 0x5 -> !n;
            case 0x6 -> v;
            case 0x7 -> !v;
            case 0x8 -> cf && !z;
            case 0x9 -> !cf || z;
            case 0xA -> n == v;
            case 0xB -> n != v;
            case 0xC -> !z && n == v;
            case 0xD -> z || n != v;
            case 0xE -> true;
            default -> false;                                     // NV: never (ARMv4)
        };
    }

    /** Operand register read: R15 reads as the instruction address + 8. */
    private int rd(int n, int pc) { return n == 15 ? pc + 8 : r[n]; }

    private void writeReg(int n, int v) {
        if (n == 15) { r[15] = v & ~3; cycles += 2; } else r[n] = v;
    }

    private void execute(int i, int pc) {
        if ((i & 0x0FFFFFF0) == 0x012FFF10) {                    // BX Rm
            int t = rd(i & 0xF, pc);
            if ((t & 1) != 0) warnings.add(String.format("BX to 0x%08X has bit 0 set (Thumb state): EmbedLab runs ARM state only.", t));
            r[15] = t & ~3;
            cycles += 3;
            stats.count("BX", "Branch");
            stats.branches++;
            stats.branchesTaken++;
            return;
        }
        if ((i & 0x0FC000F0) == 0x00000090) { multiply(i, pc); return; }
        if ((i & 0x0F8000F0) == 0x00800090) { multiplyLong(i, pc); return; }
        if ((i & 0x0FB00FF0) == 0x01000090) { swap(i, pc); return; }
        if ((i & 0x0E000090) == 0x00000090 && (i & 0x60) != 0) { halfword(i, pc); return; }
        if ((i & 0x0FBF0FFF) == 0x010F0000) {                    // MRS
            int v = (i & (1 << 22)) != 0 ? spsr() : cpsr;
            if ((i & (1 << 22)) != 0 && bank(mode()) == 0) warnings.add("MRS Rd, SPSR in User/System mode: those modes have no SPSR.");
            r[(i >>> 12) & 0xF] = v;
            cycles += 1;
            stats.count("MRS", "Status register");
            return;
        }
        if ((i & 0x0FB0FFF0) == 0x0120F000 || (i & 0x0FB0F000) == 0x0320F000) { msr(i, pc); return; }
        switch ((i >>> 25) & 7) {
            case 0, 1 -> dataProcessing(i, pc);
            case 2, 3 -> {
                if ((i & 0x02000010) == 0x02000010) undefined(pc, i);
                else singleTransfer(i, pc);
            }
            case 4 -> blockTransfer(i, pc);
            case 5 -> {                                          // B / BL
                int off = (i << 8) >> 6;
                if ((i & (1 << 24)) != 0) r[14] = pc + 4;
                r[15] = pc + 8 + off;
                cycles += 3;
                stats.count((i & (1 << 24)) != 0 ? "BL" : "B", "Branch");
                stats.branches++;
                stats.branchesTaken++;
            }
            case 7 -> {
                if ((i & 0x0F000000) == 0x0F000000) {           // SWI
                    stats.count("SWI", "Exception");
                    exception(SVC, 0x08, pc + 4, false);
                } else undefined(pc, i);
            }
            default -> undefined(pc, i);
        }
    }

    private void undefined(int pc, int i) {
        if (takeAborts) { exception(UND, 0x04, pc + 4, false); return; }
        throw new Bus.BusFault(pc, String.format("undefined instruction 0x%08X (coprocessor or unsupported encoding)", i));
    }

    // ------------------------------------------------------------------ data processing

    private int shifterCarry;

    private int operand2(int i, int pc) {
        int carry = (cpsr & C) != 0 ? 1 : 0;
        if ((i & (1 << 25)) != 0) {                              // rotated immediate
            int imm = i & 0xFF, rot = ((i >>> 8) & 0xF) * 2;
            int v = Integer.rotateRight(imm, rot);
            shifterCarry = rot == 0 ? carry : v >>> 31;
            return v;
        }
        int rm = i & 0xF;
        int type = (i >>> 5) & 3;
        int amount;
        int val;
        if ((i & 0x10) != 0) {                                   // shift by register
            int rs = (i >>> 8) & 0xF;
            amount = r[rs] & 0xFF;
            val = rm == 15 ? pc + 12 : r[rm];
            cycles += 1;                                         // +1 I cycle
            if (amount == 0) { shifterCarry = carry; return val; }
            return shiftReg(val, type, amount, carry);
        }
        amount = (i >>> 7) & 0x1F;
        val = rd(rm, pc);
        return shiftImm(val, type, amount, carry);
    }

    private int shiftImm(int val, int type, int amount, int carry) {
        switch (type) {
            case 0 -> {                                          // LSL
                if (amount == 0) { shifterCarry = carry; return val; }
                shifterCarry = (val >>> (32 - amount)) & 1;
                return val << amount;
            }
            case 1 -> {                                          // LSR (#0 means #32)
                if (amount == 0) { shifterCarry = val >>> 31; return 0; }
                shifterCarry = (val >>> (amount - 1)) & 1;
                return val >>> amount;
            }
            case 2 -> {                                          // ASR (#0 means #32)
                if (amount == 0) { shifterCarry = val >>> 31; return val >> 31; }
                shifterCarry = (val >> (amount - 1)) & 1;
                return val >> amount;
            }
            default -> {                                         // ROR / RRX
                if (amount == 0) { shifterCarry = val & 1; return (carry << 31) | (val >>> 1); }
                shifterCarry = (val >>> (amount - 1)) & 1;
                return Integer.rotateRight(val, amount);
            }
        }
    }

    private int shiftReg(int val, int type, int amount, int carry) {
        switch (type) {
            case 0 -> {
                if (amount < 32) { shifterCarry = (val >>> (32 - amount)) & 1; return val << amount; }
                shifterCarry = amount == 32 ? val & 1 : 0;
                return 0;
            }
            case 1 -> {
                if (amount < 32) { shifterCarry = (val >>> (amount - 1)) & 1; return val >>> amount; }
                shifterCarry = amount == 32 ? val >>> 31 : 0;
                return 0;
            }
            case 2 -> {
                if (amount < 32) { shifterCarry = (val >> (amount - 1)) & 1; return val >> amount; }
                shifterCarry = val >>> 31;
                return val >> 31;
            }
            default -> {
                int a = amount & 31;
                if (a == 0) { shifterCarry = val >>> 31; return val; }
                shifterCarry = (val >>> (a - 1)) & 1;
                return Integer.rotateRight(val, a);
            }
        }
    }

    static final String[] DP = {"AND", "EOR", "SUB", "RSB", "ADD", "ADC", "SBC", "RSC", "TST", "TEQ", "CMP", "CMN", "ORR", "MOV", "BIC", "MVN"};

    private void dataProcessing(int i, int pc) {
        int op = (i >>> 21) & 0xF;
        boolean s = (i & (1 << 20)) != 0;
        int rn = (i >>> 16) & 0xF, rdn = (i >>> 12) & 0xF;
        int b = operand2(i, pc);
        int a = (i & 0x10) != 0 && (i & (1 << 25)) == 0 && rn == 15 ? pc + 12 : rd(rn, pc);
        int carryIn = (cpsr & C) != 0 ? 1 : 0;
        long res;
        int result;
        boolean logical = false, write = true;
        int cOut = 0, vOut = 0;
        switch (op) {
            case 0x0 -> { result = a & b; logical = true; }
            case 0x1 -> { result = a ^ b; logical = true; }
            case 0x2 -> { res = (a & 0xFFFFFFFFL) - (b & 0xFFFFFFFFL); result = (int) res; cOut = res >= 0 ? 1 : 0; vOut = (((a ^ b) & (a ^ result)) >>> 31); }
            case 0x3 -> { res = (b & 0xFFFFFFFFL) - (a & 0xFFFFFFFFL); result = (int) res; cOut = res >= 0 ? 1 : 0; vOut = (((b ^ a) & (b ^ result)) >>> 31); }
            case 0x4 -> { res = (a & 0xFFFFFFFFL) + (b & 0xFFFFFFFFL); result = (int) res; cOut = (int) (res >>> 32) & 1; vOut = ((~(a ^ b) & (a ^ result)) >>> 31); }
            case 0x5 -> { res = (a & 0xFFFFFFFFL) + (b & 0xFFFFFFFFL) + carryIn; result = (int) res; cOut = (int) (res >>> 32) & 1; vOut = ((~(a ^ b) & (a ^ result)) >>> 31); }
            case 0x6 -> { res = (a & 0xFFFFFFFFL) - (b & 0xFFFFFFFFL) - (1 - carryIn); result = (int) res; cOut = res >= 0 ? 1 : 0; vOut = (((a ^ b) & (a ^ result)) >>> 31); }
            case 0x7 -> { res = (b & 0xFFFFFFFFL) - (a & 0xFFFFFFFFL) - (1 - carryIn); result = (int) res; cOut = res >= 0 ? 1 : 0; vOut = (((b ^ a) & (b ^ result)) >>> 31); }
            case 0x8 -> { result = a & b; logical = true; write = false; }
            case 0x9 -> { result = a ^ b; logical = true; write = false; }
            case 0xA -> { res = (a & 0xFFFFFFFFL) - (b & 0xFFFFFFFFL); result = (int) res; cOut = res >= 0 ? 1 : 0; vOut = (((a ^ b) & (a ^ result)) >>> 31); write = false; }
            case 0xB -> { res = (a & 0xFFFFFFFFL) + (b & 0xFFFFFFFFL); result = (int) res; cOut = (int) (res >>> 32) & 1; vOut = ((~(a ^ b) & (a ^ result)) >>> 31); write = false; }
            case 0xC -> { result = a | b; logical = true; }
            case 0xD -> { result = b; logical = true; }
            case 0xE -> { result = a & ~b; logical = true; }
            default -> { result = ~b; logical = true; }
        }
        cycles += 1;
        stats.count(DP[op] + (s && write ? "S" : ""), op >= 8 && op <= 0xB ? "Compare" : logical ? "Logic / move" : "Arithmetic");
        if (write) {
            if (rdn == 15) {
                r[15] = result & ~3;
                cycles += 2;
                stats.branches++;
                stats.branchesTaken++;
                if (s) {                                         // MOVS PC, LR / SUBS PC, LR, #4: return from exception
                    if (bank(mode()) == 0) warnings.add("MOVS/SUBS PC in User/System mode: there is no SPSR to restore.");
                    else writeCpsr(spsr());
                }
                return;
            }
            r[rdn] = result;
        }
        if (s) {
            int f = cpsr & ~(N | Z | C | V);
            if (result < 0) f |= N;
            if (result == 0) f |= Z;
            if (logical) { if (shifterCarry != 0) f |= C; f |= cpsr & V; }
            else { if (cOut != 0) f |= C; if (vOut != 0) f |= V; }
            cpsr = f;
        }
    }

    private void msr(int i, int pc) {
        boolean toSpsr = (i & (1 << 22)) != 0;
        int fields = (i >>> 16) & 0xF;
        int v = (i & (1 << 25)) != 0 ? Integer.rotateRight(i & 0xFF, ((i >>> 8) & 0xF) * 2) : r[i & 0xF];
        int mask = 0;
        if ((fields & 1) != 0) mask |= 0x000000FF;
        if ((fields & 2) != 0) mask |= 0x0000FF00;
        if ((fields & 4) != 0) mask |= 0x00FF0000;
        if ((fields & 8) != 0) mask |= 0xFF000000;
        cycles += 1;
        stats.count("MSR", "Status register");
        if (toSpsr) {
            if (bank(mode()) == 0) { warnings.add("MSR SPSR in User/System mode: those modes have no SPSR."); return; }
            spsr[bank(mode())] = (spsr() & ~mask) | (v & mask);
            return;
        }
        if (mode() == USR && (mask & 0xFF) != 0) {
            warnings.add("MSR CPSR_c in User mode is ignored: User mode cannot change mode or interrupt bits (use SWI to enter SVC).");
            mask &= ~0xFF;
        }
        writeCpsr((cpsr & ~mask) | (v & mask));
    }

    // ------------------------------------------------------------------ multiply

    /** ARM7TDMI multiplier early termination: m = 1…4 cycles depending on the significant bytes of Rs. */
    private static int mCycles(int rs) {
        if ((rs & 0xFFFFFF00) == 0 || (rs & 0xFFFFFF00) == 0xFFFFFF00) return 1;
        if ((rs & 0xFFFF0000) == 0 || (rs & 0xFFFF0000) == 0xFFFF0000) return 2;
        if ((rs & 0xFF000000) == 0 || (rs & 0xFF000000) == 0xFF000000) return 3;
        return 4;
    }

    private void multiply(int i, int pc) {
        int rdn = (i >>> 16) & 0xF, rn = (i >>> 12) & 0xF, rs = (i >>> 8) & 0xF, rm = i & 0xF;
        boolean acc = (i & (1 << 21)) != 0, s = (i & (1 << 20)) != 0;
        int res = r[rm] * r[rs] + (acc ? r[rn] : 0);
        r[rdn] = res;
        cycles += 1 + mCycles(r[rs]) + (acc ? 1 : 0);
        stats.count((acc ? "MLA" : "MUL") + (s ? "S" : ""), "Multiply");
        if (s) {
            int f = cpsr & ~(N | Z);
            if (res < 0) f |= N;
            if (res == 0) f |= Z;
            cpsr = f;                                            // C is unpredictable on ARMv4 (left unchanged), V unchanged
        }
    }

    private void multiplyLong(int i, int pc) {
        int hi = (i >>> 16) & 0xF, lo = (i >>> 12) & 0xF, rs = (i >>> 8) & 0xF, rm = i & 0xF;
        boolean signed = (i & (1 << 22)) != 0, acc = (i & (1 << 21)) != 0, s = (i & (1 << 20)) != 0;
        long a = signed ? r[rm] : r[rm] & 0xFFFFFFFFL, b = signed ? r[rs] : r[rs] & 0xFFFFFFFFL;
        long res = a * b;
        if (acc) res += ((long) r[hi] << 32) | (r[lo] & 0xFFFFFFFFL);
        r[lo] = (int) res;
        r[hi] = (int) (res >>> 32);
        cycles += 2 + mCycles(r[rs]) + (acc ? 1 : 0);
        stats.count((signed ? "S" : "U") + (acc ? "MLAL" : "MULL"), "Multiply");
        if (s) {
            int f = cpsr & ~(N | Z);
            if (res < 0) f |= N;
            if (res == 0) f |= Z;
            cpsr = f;
        }
    }

    private void swap(int i, int pc) {
        boolean bytes = (i & (1 << 22)) != 0;
        int rn = (i >>> 16) & 0xF, rdn = (i >>> 12) & 0xF, rm = i & 0xF;
        long addr = r[rn] & 0xFFFFFFFFL;
        int old = (int) bus.read(addr, bytes ? 1 : 4);
        bus.write(addr, bytes ? 1 : 4, r[rm]);
        r[rdn] = old;
        cycles += 4;
        stats.count(bytes ? "SWPB" : "SWP", "Load / store");
        stats.memReads++;
        stats.memWrites++;
    }

    // ------------------------------------------------------------------ loads and stores

    private void singleTransfer(int i, int pc) {
        boolean imm = (i & (1 << 25)) == 0, pre = (i & (1 << 24)) != 0, up = (i & (1 << 23)) != 0,
                bytes = (i & (1 << 22)) != 0, wb = (i & (1 << 21)) != 0, load = (i & (1 << 20)) != 0;
        int rn = (i >>> 16) & 0xF, rdn = (i >>> 12) & 0xF;
        int off;
        if (imm) off = i & 0xFFF;
        else off = shiftImm(r[i & 0xF], (i >>> 5) & 3, (i >>> 7) & 0x1F, (cpsr & C) != 0 ? 1 : 0);
        int base = rd(rn, pc);
        int addr = pre ? (up ? base + off : base - off) : base;
        long a = addr & 0xFFFFFFFFL;
        if (load) {
            int v;
            if (bytes) v = (int) bus.read(a, 1);
            else {
                v = (int) bus.read(a & ~3L, 4);
                if ((a & 3) != 0) v = Integer.rotateRight(v, (int) (a & 3) * 8);   // ARMv4 unaligned LDR rotates
            }
            stats.memReads++;
            cycles += 3;                                          // 1S + 1N + 1I
            writeBackBase(pre, wb, up, rn, base, off, rdn, true);
            writeReg(rdn, v);
            stats.count(bytes ? "LDRB" : "LDR", "Load / store");
        } else {
            int v = rdn == 15 ? pc + 12 : r[rdn];
            if (bytes) bus.write(a, 1, v & 0xFF);
            else bus.write(a & ~3L, 4, v);
            stats.memWrites++;
            cycles += 2;                                          // 2N
            writeBackBase(pre, wb, up, rn, base, off, -1, false);
            stats.count(bytes ? "STRB" : "STR", "Load / store");
        }
    }

    private void writeBackBase(boolean pre, boolean wb, boolean up, int rn, int base, int off, int rdn, boolean load) {
        if (pre && !wb) return;
        if (load && rn == rdn) return;                           // the loaded value wins
        r[rn] = up ? base + off : base - off;
    }

    private void halfword(int i, int pc) {
        boolean pre = (i & (1 << 24)) != 0, up = (i & (1 << 23)) != 0, immOff = (i & (1 << 22)) != 0,
                wb = (i & (1 << 21)) != 0, load = (i & (1 << 20)) != 0;
        int rn = (i >>> 16) & 0xF, rdn = (i >>> 12) & 0xF, sh = (i >>> 5) & 3;
        int off = immOff ? ((i >>> 4) & 0xF0) | (i & 0xF) : r[i & 0xF];
        int base = rd(rn, pc);
        int addr = pre ? (up ? base + off : base - off) : base;
        long a = addr & 0xFFFFFFFFL;
        String name;
        if (load) {
            int v = switch (sh) {
                case 1 -> (int) bus.read(a, 2);                    // LDRH
                case 2 -> (byte) bus.read(a, 1);                   // LDRSB
                default -> (short) bus.read(a, 2);                 // LDRSH
            };
            name = sh == 1 ? "LDRH" : sh == 2 ? "LDRSB" : "LDRSH";
            stats.memReads++;
            cycles += 3;
            writeBackBase(pre, wb, up, rn, base, off, rdn, true);
            writeReg(rdn, v);
        } else {
            bus.write(a, 2, r[rdn] & 0xFFFF);
            name = "STRH";
            stats.memWrites++;
            cycles += 2;
            writeBackBase(pre, wb, up, rn, base, off, -1, false);
        }
        stats.count(name, "Load / store");
    }

    private void blockTransfer(int i, int pc) {
        boolean pre = (i & (1 << 24)) != 0, up = (i & (1 << 23)) != 0, sBit = (i & (1 << 22)) != 0,
                wb = (i & (1 << 21)) != 0, load = (i & (1 << 20)) != 0;
        int rn = (i >>> 16) & 0xF;
        int list = i & 0xFFFF;
        int n = Integer.bitCount(list);
        if (n == 0) throw new Bus.BusFault(pc, "LDM/STM with an empty register list");
        int base = r[rn];
        int start = up ? (pre ? base + 4 : base) : (pre ? base - 4 * n : base - 4 * n + 4);
        int newBase = up ? base + 4 * n : base - 4 * n;
        boolean userBank = sBit && !(load && (list & 0x8000) != 0);
        int a = start;
        boolean pcLoaded = false;
        for (int reg = 0; reg < 16; reg++) {
            if ((list & (1 << reg)) == 0) continue;
            long addr = a & 0xFFFFFFFFL;
            if (load) {
                int v = (int) bus.read(addr & ~3L, 4);
                if (userBank) setBanked(USR, reg, v);
                else if (reg == 15) { r[15] = v & ~3; pcLoaded = true; }
                else r[reg] = v;
                stats.memReads++;
            } else {
                int v = reg == 15 ? pc + 12 : userBank ? banked(USR, reg) : r[reg];
                bus.write(addr & ~3L, 4, v);
                stats.memWrites++;
            }
            a += 4;
        }
        if (wb && !(load && (list & (1 << rn)) != 0)) r[rn] = newBase;
        cycles += load ? n + 2 + (pcLoaded ? 2 : 0) : n + 1;
        if (pcLoaded && sBit) writeCpsr(spsr());                 // LDMFD SP!, {…, PC}^ : exception return
        stats.count(load ? "LDM" : "STM", "Load / store");
    }

    private static String condName(int ins) { return "(skipped)"; }

    // ================================================================== inspection

    /** Snapshot R0–R15, CPSR, SPSR (to highlight what an instruction or a run changed). */
    public int[] snapshot() {
        int[] s = new int[18];
        System.arraycopy(r, 0, s, 0, 16);
        s[16] = cpsr;
        s[17] = spsr();
        return s;
    }

    public void markBefore() { before = snapshot(); }
    public int[] before() { return before; }

    public static String flags(int cpsr) {
        return "N" + ((cpsr >>> 31) & 1) + " Z" + ((cpsr >>> 30) & 1) + " C" + ((cpsr >>> 29) & 1) + " V" + ((cpsr >>> 28) & 1)
                + " I" + ((cpsr >>> 7) & 1) + " F" + ((cpsr >>> 6) & 1) + " T" + ((cpsr >>> 5) & 1);
    }

    public static String describePsr(int v) {
        return flags(v) + "  mode " + String.format("0x%02X", v & 0x1F) + " " + modeName(v & 0x1F);
    }

    public List<RegisterView> registers() {
        List<RegisterView> out = new ArrayList<>();
        for (int n = 0; n < 13; n++) out.add(new RegisterView("R" + n, r[n] & 0xFFFFFFFFL, 32, Integer.toString(r[n])));
        out.add(new RegisterView("SP (R13)", r[13] & 0xFFFFFFFFL, 32, "stack pointer, " + shortModeName(mode()) + " bank"));
        out.add(new RegisterView("LR (R14)", r[14] & 0xFFFFFFFFL, 32, "link register, " + shortModeName(mode()) + " bank"));
        out.add(new RegisterView("PC (R15)", r[15] & 0xFFFFFFFFL, 32, "next instruction"));
        out.add(new RegisterView("CPSR", cpsr & 0xFFFFFFFFL, 32, describePsr(cpsr)));
        out.add(new RegisterView("SPSR", spsr() & 0xFFFFFFFFL, 32, bank(mode()) == 0 ? "(none in " + modeName(mode()) + " mode)" : describePsr(spsr())));
        return out;
    }
}
