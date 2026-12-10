package com.embedlab.isa.rv32;

import com.embedlab.core.PinDrive;
import com.embedlab.isa.IsaStats;
import com.embedlab.isa.Machine;
import com.embedlab.isa.RegisterView;
import com.embedlab.isa.UartLine;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * RV32I microcontroller: 128 KB RAM (code from 0x00000000, data from 0x00010000, stack from the top), memory-mapped
 * GPIO (16 pins), UART (TX/RX pins, 8N1) and a machine timer (mtime / mtimecmp), machine-mode CSRs with timer and
 * external (UART RX) interrupts, {@code ecall} console services (RARS-style a7 codes) and a classic 5-stage pipeline
 * timing model: 1 cycle per instruction once the pipeline is full, +1 stall for a load-use hazard (full forwarding
 * otherwise), +2 cycles flush for every taken branch or jump (resolved in EX). One CPU cycle = one clock.
 */
public final class Rv32Machine implements Machine {

    public static final int MEM_SIZE = 0x20000;
    public static final long GPIO_BASE = 0x4000_0000L, UART_BASE = 0x4000_1000L, TIMER_BASE = 0x4000_2000L;
    public static final int GPIO_PINS = 16, PIN_TX = 16, PIN_RX = 17;

    /** One row of the pipeline diagram: an instruction (or a flushed fetch) and the cycle it was fetched. */
    public record PipeRecord(long pc, String text, long fetchCycle, int stalls, boolean flushed, String note) {}

    private final double clockHz, vdd;
    private final byte[] mem = new byte[MEM_SIZE];
    private final byte[] image;
    private final long entry;
    private final long codeEnd;
    private final int[] x = new int[32];
    private int pc;
    private long cycles;
    private boolean filled;
    /** Pipeline-fill cycles already charged: fetch cycle of an instruction = cycles before it − this. */
    private long fetchShift;
    private int lastLoadRd = -1;
    private final ArrayDeque<PipeRecord> history = new ArrayDeque<>();
    private int gpioDir, gpioOut, gpioPull, gpioIn;
    private final UartLine uart = new UartLine();
    private long baudDiv;
    private int uartCtrl;
    private final ArrayDeque<Integer> rxFifo = new ArrayDeque<>();
    private final ArrayDeque<long[]> txDone = new ArrayDeque<>();
    private long lastFrameEnd;
    private long mtimecmp = -1L;
    private int mstatus, mie, mtvec, mepc, mcause, mscratch;
    private boolean halted, sleeping;
    private String fault;
    private Set<Long> breakpoints = Set.of();
    private long ignoreBreakAt = -1;
    private boolean portsChanged, lastTx = true;
    private final IsaStats stats = new IsaStats();
    private final List<String> warnings = new ArrayList<>();
    private SerialListener serial = (p, v, c) -> { };
    private boolean warnedEnd, warnedSyscall, warnedRxOverflow;
    private int exitCode;
    private IsaStats endStats;
    private long endClocks = -1;
    private boolean inTrap;

    public Rv32Machine(byte[] image, long entry, long codeEnd, double clockHz, double vdd) {
        this.image = image.clone();
        this.entry = entry;
        this.codeEnd = codeEnd;
        this.clockHz = clockHz;
        this.vdd = vdd;
        reset();
    }

    @Override public String isa() { return "RV32I"; }
    @Override public double clockHz() { return clockHz; }
    @Override public long clocks() { return cycles; }
    @Override public long pc() { return pc & 0xFFFFFFFFL; }
    @Override public boolean halted() { return halted; }
    @Override public String fault() { return fault; }
    @Override public IsaStats stats() { return stats; }
    @Override public IsaStats endStats() { return endStats; }
    @Override public long endClocks() { return endClocks; }
    @Override public void setBreakpoints(Set<Long> a) { breakpoints = new HashSet<>(a); }
    @Override public void setSerialListener(SerialListener l) { serial = l == null ? (p, v, c) -> { } : l; }
    public int exitCode() { return exitCode; }
    public int reg(int i) { return x[i]; }
    public List<PipeRecord> pipelineHistory() { synchronized (history) { return List.copyOf(history); } }

    @Override public void reset() {
        java.util.Arrays.fill(mem, (byte) 0);
        System.arraycopy(image, 0, mem, 0, Math.min(image.length, MEM_SIZE));
        java.util.Arrays.fill(x, 0);
        x[2] = MEM_SIZE;                       // sp: top of RAM
        x[3] = (int) Rv32Asm.DATA_BASE;        // gp
        pc = (int) entry;
        cycles = 0;
        filled = false;
        fetchShift = 0;
        lastLoadRd = -1;
        synchronized (history) { history.clear(); }
        gpioDir = gpioOut = gpioPull = 0;
        baudDiv = Math.max(1, Math.round(clockHz / 115200));
        uart.setBitClocks(baudDiv);
        mtimecmp = -1L;
        mstatus = mie = mtvec = mepc = mcause = mscratch = 0;
        halted = sleeping = false;
        fault = null;
        stats.clear();
        endStats = null;
        endClocks = -1;
    }

    // ------------------------------------------------------------------ memory

    private void fail(String msg) { if (fault == null) fault = msg; }

    private boolean inRam(long a, int n) { return a >= 0 && a + n <= MEM_SIZE; }

    private int load(long a, int n, boolean signed) {
        a &= 0xFFFFFFFFL;
        if (a % n != 0) { fail(String.format("misaligned %d-byte load from 0x%08X (RV32I needs aligned addresses)", n, a)); return 0; }
        stats.memReads++;
        if (inRam(a, n)) {
            int v = 0;
            for (int i = 0; i < n; i++) v |= (mem[(int) a + i] & 0xFF) << (8 * i);
            if (signed && n < 4) v = (v << (32 - 8 * n)) >> (32 - 8 * n);
            return v;
        }
        if (a >= GPIO_BASE && a < TIMER_BASE + 0x100) return mmioRead(a & ~3L) >>> (8 * (int) (a & 3));
        fail(String.format("load from unmapped address 0x%08X (RAM is 0x00000000–0x%08X, I/O at 0x40000000)", a, MEM_SIZE - 1));
        return 0;
    }

    private void store(long a, int n, int v) {
        a &= 0xFFFFFFFFL;
        if (a % n != 0) { fail(String.format("misaligned %d-byte store to 0x%08X", n, a)); return; }
        stats.memWrites++;
        if (inRam(a, n)) { for (int i = 0; i < n; i++) mem[(int) a + i] = (byte) (v >> (8 * i)); return; }
        if (a >= GPIO_BASE && a < TIMER_BASE + 0x100) { mmioWrite(a & ~3L, v); return; }
        fail(String.format("store to unmapped address 0x%08X (RAM is 0x00000000–0x%08X, I/O at 0x40000000)", a, MEM_SIZE - 1));
    }

    private int mmioRead(long a) {
        if (a == GPIO_BASE) return gpioDir;
        if (a == GPIO_BASE + 4) return gpioOut;
        if (a == GPIO_BASE + 8) return gpioIn;
        if (a == GPIO_BASE + 0x18) return gpioPull;
        if (a == UART_BASE + 4) { Integer b = rxFifo.poll(); return b == null ? -1 : b; }
        if (a == UART_BASE + 8) return (uart.txBusy() ? 1 : 0) | (rxFifo.isEmpty() ? 0 : 2);
        if (a == UART_BASE + 0xC) return (int) baudDiv;
        if (a == UART_BASE + 0x10) return uartCtrl;
        if (a == TIMER_BASE) return (int) cycles;
        if (a == TIMER_BASE + 4) return (int) (cycles >>> 32);
        if (a == TIMER_BASE + 8) return (int) mtimecmp;
        if (a == TIMER_BASE + 0xC) return (int) (mtimecmp >>> 32);
        return 0;
    }

    private void mmioWrite(long a, int v) {
        int dir = gpioDir, out = gpioOut, pull = gpioPull;
        if (a == GPIO_BASE) gpioDir = v & 0xFFFF;
        else if (a == GPIO_BASE + 4) gpioOut = v & 0xFFFF;
        else if (a == GPIO_BASE + 0xC) gpioOut |= v & 0xFFFF;
        else if (a == GPIO_BASE + 0x10) gpioOut &= ~v;
        else if (a == GPIO_BASE + 0x14) gpioOut ^= v & 0xFFFF;
        else if (a == GPIO_BASE + 0x18) gpioPull = v & 0xFFFF;
        else if (a == UART_BASE) transmit(v & 0xFF);
        else if (a == UART_BASE + 0xC) { baudDiv = Math.max(1, v & 0xFFFFFFFFL); uart.setBitClocks(baudDiv); }
        else if (a == UART_BASE + 0x10) uartCtrl = v;
        else if (a == TIMER_BASE + 8) mtimecmp = (mtimecmp & 0xFFFFFFFF00000000L) | (v & 0xFFFFFFFFL);
        else if (a == TIMER_BASE + 0xC) mtimecmp = (mtimecmp & 0xFFFFFFFFL) | ((long) v << 32);
        if (dir != gpioDir || out != gpioOut || pull != gpioPull) portsChanged = true;
    }

    private void transmit(int b) {
        long start = Math.max(cycles, lastFrameEnd);
        lastFrameEnd = start + 10 * baudDiv;
        txDone.add(new long[]{lastFrameEnd, b});
        uart.send(b, cycles);
    }

    @Override public double uartBaud(int port) { return port == 0 ? clockHz / baudDiv : 0; }

    @Override public void uartReceive(int port, byte[] data) { uart.inject(data, cycles); }

    private void received(int value, boolean ok) {
        if (rxFifo.size() >= 16) {
            if (!warnedRxOverflow) { warnedRxOverflow = true; warnings.add("RV32I UART receive FIFO (16 bytes) overflowed — read UART_RX faster."); }
            return;
        }
        rxFifo.add(value);
    }

    // ------------------------------------------------------------------ CSRs

    private int csrRead(int n) {
        return switch (n) {
            case 0x300 -> mstatus;
            case 0x304 -> mie;
            case 0x305 -> mtvec;
            case 0x340 -> mscratch;
            case 0x341 -> mepc;
            case 0x342 -> mcause;
            case 0x344 -> mip();
            case 0xB00, 0xC00 -> (int) cycles;
            case 0xB80, 0xC80 -> (int) (cycles >>> 32);
            case 0xB02, 0xC02 -> (int) stats.instructions;
            case 0xF14 -> 0;
            default -> 0;
        };
    }

    private void csrWrite(int n, int v) {
        switch (n) {
            case 0x300 -> mstatus = v & 0x1888;
            case 0x304 -> mie = v & 0x888;
            case 0x305 -> mtvec = v & ~3;
            case 0x340 -> mscratch = v;
            case 0x341 -> mepc = v & ~3;
            case 0x342 -> mcause = v;
            default -> { }
        }
    }

    private int mip() {
        int p = 0;
        if (Long.compareUnsigned(cycles, mtimecmp) >= 0) p |= 0x80;
        if ((uartCtrl & 1) != 0 && !rxFifo.isEmpty()) p |= 0x800;
        return p;
    }

    private boolean takeInterrupt() {
        if ((mstatus & 0x8) == 0) return false;
        int pend = mip() & mie;
        if (pend == 0) return false;
        int cause = (pend & 0x800) != 0 ? 11 : 7;
        mepc = pc;
        mcause = 0x80000000 | cause;
        mstatus = (mstatus & ~0x88) | ((mstatus & 0x8) << 4);   // MPIE = MIE, MIE = 0
        inTrap = true;
        pc = mtvec;
        cycles += 2;                                           // pipeline flush
        stats.cpuCycles += 2;
        stats.flushes++;
        stats.interrupts++;
        lastLoadRd = -1;
        record(pc, "⚡ " + (cause == 7 ? "timer" : "external") + " interrupt → mtvec", 0, true, "trap");
        return true;
    }

    // ------------------------------------------------------------------ execution

    @Override public Stop run(long limit) {
        while (cycles < limit) {
            if (fault != null) return Stop.FAULT;
            if (halted) return Stop.HALTED;
            if (sleeping) {
                long wake = limit;
                if ((mie & 0x80) != 0 && Long.compareUnsigned(mtimecmp, wake) < 0) wake = Math.max(cycles, mtimecmp);
                wake = Math.min(wake, Math.max(cycles, uart.nextRxEvent()));
                stats.cpuCycles += wake - cycles;
                cycles = wake;
                peripherals();
                if ((mip() & mie) != 0) { sleeping = false; takeInterrupt(); }
                Stop s = outputs();
                if (s != null) return s;
                continue;
            }
            if (!breakpoints.isEmpty() && breakpoints.contains(pc & 0xFFFFFFFFL)) {
                if (pc != ignoreBreakAt) { ignoreBreakAt = pc; return Stop.BREAKPOINT; }
            }
            ignoreBreakAt = -1;
            Stop s = stepInternal();
            if (s != null) return s;
        }
        return Stop.LIMIT;
    }

    @Override public Stop step() {
        if (fault != null) return Stop.FAULT;
        if (halted) return Stop.HALTED;
        ignoreBreakAt = -1;
        Stop s = stepInternal();
        return s == null ? Stop.LIMIT : s;
    }

    private Stop stepInternal() {
        if (takeInterrupt()) return outputs();
        Stop s = execute();
        peripherals();
        if (s != null) return s;
        if (fault != null) return Stop.FAULT;
        return outputs();
    }

    private void peripherals() {
        uart.advanceTx(cycles);
        while (!txDone.isEmpty() && txDone.peek()[0] <= cycles) {
            long[] t = txDone.poll();
            serial.transmitted(0, (int) t[1], t[0]);
        }
        if (cycles >= uart.nextRxEvent()) uart.advanceRx(cycles, this::received);
    }

    private Stop outputs() {
        if (portsChanged) { portsChanged = false; return Stop.PIN_CHANGE; }
        boolean tx = uart.txLevel(cycles);
        if (tx != lastTx) { lastTx = tx; return Stop.PIN_CHANGE; }
        return null;
    }

    private void record(long at, String text, int stalls, boolean flushed, String note) {
        synchronized (history) {
            history.add(new PipeRecord(at & 0xFFFFFFFFL, text, cycles - fetchShift, stalls, flushed, note));
            while (history.size() > 40) history.poll();
        }
    }

    private void set(int rd, int v) { if (rd != 0) x[rd] = v; }

    private Stop execute() {
        long at = pc & 0xFFFFFFFFL;
        if ((at & 3) != 0 || !inRam(at, 4)) { fail(String.format("PC 0x%08X is outside program memory or misaligned", at)); return Stop.FAULT; }
        if (at >= codeEnd && !warnedEnd) {
            warnedEnd = true;
            warnings.add(String.format("RV32I PC ran past the end of the code (0x%08X). Zero words are illegal instructions. End the "
                    + "program with an endless loop ( j . ) or an exit ecall (li a7, 10; ecall).", at));
        }
        int w = (mem[(int) at] & 0xFF) | (mem[(int) at + 1] & 0xFF) << 8 | (mem[(int) at + 2] & 0xFF) << 16 | (mem[(int) at + 3] & 0xFF) << 24;
        String[] cls = Rv32Isa.classify(w);
        if (cls[0] == null) {
            fail(String.format("illegal instruction 0x%08X at 0x%08X", w, at) + (w == 0 ? " (empty memory — did the program run off its end?)" : ""));
            return Stop.FAULT;
        }
        if (endStats == null && (w == 0x0000006F || w == 0x00000073 && (x[17] == 10 || x[17] == 93)) && !inTrap) {
            endStats = stats.copy();                   // reached "j ." or the exit ecall
            endClocks = cycles;
        }
        stats.count(cls[0], cls[1]);
        int op = w & 0x7F, rd = Rv32Isa.rd(w), rs1 = Rv32Isa.rs1(w), rs2 = Rv32Isa.rs2(w), f3 = Rv32Isa.f3(w);
        // ---- pipeline timing
        int cost = 1, stall = 0;
        if (!filled) { filled = true; cost += 4; }
        boolean usesRs1 = op != 0x37 && op != 0x17 && op != 0x6F && !(op == 0x73 && f3 >= 5);
        boolean usesRs2 = op == 0x33 || op == 0x23 || op == 0x63;
        if (lastLoadRd > 0 && (usesRs1 && rs1 == lastLoadRd || usesRs2 && rs2 == lastLoadRd)) { stall = 1; stats.stalls++; }
        cost += stall;
        int next = pc + 4;
        boolean redirect = false;
        Stop stop = null;
        switch (op) {
            case 0x37 -> set(rd, Rv32Isa.immU(w));
            case 0x17 -> set(rd, pc + Rv32Isa.immU(w));
            case 0x6F -> { set(rd, pc + 4); next = pc + Rv32Isa.immJ(w); redirect = true; }
            case 0x67 -> { int t = (x[rs1] + Rv32Isa.immI(w)) & ~1; set(rd, pc + 4); next = t; redirect = true; }
            case 0x63 -> {
                int a = x[rs1], b = x[rs2];
                boolean take = switch (f3) {
                    case 0 -> a == b; case 1 -> a != b; case 4 -> a < b; case 5 -> a >= b;
                    case 6 -> Integer.compareUnsigned(a, b) < 0; default -> Integer.compareUnsigned(a, b) >= 0;
                };
                stats.branches++;
                if (take) { stats.branchesTaken++; next = pc + Rv32Isa.immB(w); redirect = true; }
            }
            case 0x03 -> {
                long a = (x[rs1] + Rv32Isa.immI(w)) & 0xFFFFFFFFL;
                int v = switch (f3) { case 0 -> load(a, 1, true); case 1 -> load(a, 2, true); case 2 -> load(a, 4, true);
                    case 4 -> load(a, 1, false); default -> load(a, 2, false); };
                set(rd, v);
            }
            case 0x23 -> {
                long a = (x[rs1] + Rv32Isa.immS(w)) & 0xFFFFFFFFL;
                store(a, f3 == 0 ? 1 : f3 == 1 ? 2 : 4, x[rs2]);
            }
            case 0x13 -> {
                int a = x[rs1], imm = Rv32Isa.immI(w), sh = rs2;
                set(rd, switch (f3) {
                    case 0 -> a + imm; case 2 -> a < imm ? 1 : 0; case 3 -> Integer.compareUnsigned(a, imm) < 0 ? 1 : 0;
                    case 4 -> a ^ imm; case 6 -> a | imm; case 7 -> a & imm; case 1 -> a << sh;
                    default -> Rv32Isa.f7(w) == 0x20 ? a >> sh : a >>> sh;
                });
            }
            case 0x33 -> {
                int a = x[rs1], b = x[rs2];
                boolean alt = Rv32Isa.f7(w) == 0x20;
                set(rd, switch (f3) {
                    case 0 -> alt ? a - b : a + b; case 1 -> a << (b & 31); case 2 -> a < b ? 1 : 0;
                    case 3 -> Integer.compareUnsigned(a, b) < 0 ? 1 : 0; case 4 -> a ^ b;
                    case 5 -> alt ? a >> (b & 31) : a >>> (b & 31); case 6 -> a | b; default -> a & b;
                });
            }
            case 0x0F -> { }
            case 0x73 -> {
                if (f3 == 0) {
                    switch (w) {
                        case 0x00000073 -> stop = ecall();
                        case 0x00100073 -> { stop = Stop.BREAKPOINT; }
                        case 0x30200073 -> {
                            next = mepc;
                            inTrap = false;
                            mstatus = (mstatus & ~0x8) | ((mstatus >> 4) & 0x8) | 0x80;   // MIE = MPIE, MPIE = 1
                            redirect = true;
                        }
                        default -> { if ((mip() & mie) == 0) sleeping = true; }       // wfi
                    }
                } else {
                    int csr = w >>> 20;
                    int old = csrRead(csr);
                    int src = f3 >= 5 ? rs1 : x[rs1];
                    switch (f3 & 3) {
                        case 1 -> csrWrite(csr, src);
                        case 2 -> { if (rs1 != 0) csrWrite(csr, old | src); }
                        case 3 -> { if (rs1 != 0) csrWrite(csr, old & ~src); }
                        default -> { }
                    }
                    set(rd, old);
                }
            }
            default -> { }
        }
        record(at, Rv32Isa.disassemble(w, at), stall, false, stall > 0 ? "load-use stall" : "");
        if (redirect) {
            cost += 2;
            stats.flushes++;
            for (int k = 1; k <= 2; k++) {
                long fa = at + 4L * k;
                String t = inRam(fa, 4) ? Rv32Isa.disassemble(load32Quiet(fa), fa) : "?";
                synchronized (history) { history.add(new PipeRecord(fa, t, cycles - fetchShift + stall + k, 0, true, "flushed")); }
            }
            synchronized (history) { while (history.size() > 40) history.poll(); }
        }
        lastLoadRd = op == 0x03 ? rd : -1;
        cycles += cost;
        stats.cpuCycles += cost;
        if (filled) fetchShift = 4;
        if (fault == null) pc = next;
        return stop;
    }

    private int load32Quiet(long a) {
        int i = (int) a;
        return (mem[i] & 0xFF) | (mem[i + 1] & 0xFF) << 8 | (mem[i + 2] & 0xFF) << 16 | (mem[i + 3] & 0xFF) << 24;
    }

    private void console(String s) { for (char c : s.toCharArray()) serial.transmitted(1, c & 0xFF, cycles); }

    private Stop ecall() {
        int a7 = x[17], a0 = x[10];
        switch (a7) {
            case 1 -> console(Integer.toString(a0));
            case 4 -> {
                StringBuilder sb = new StringBuilder();
                long a = a0 & 0xFFFFFFFFL;
                for (int i = 0; i < 1024 && inRam(a + i, 1) && mem[(int) a + i] != 0; i++) sb.append((char) (mem[(int) a + i] & 0xFF));
                console(sb.toString());
            }
            case 11 -> console(String.valueOf((char) (a0 & 0xFF)));
            case 34 -> console(String.format("0x%08x", a0));
            case 10 -> { halted = true; exitCode = 0; return Stop.HALTED; }
            case 93 -> { halted = true; exitCode = a0; return Stop.HALTED; }
            default -> {
                if (!warnedSyscall) {
                    warnedSyscall = true;
                    warnings.add("ecall with a7 = " + a7 + " is not a known service. Supported: 1 print int, 4 print string, 11 print char, "
                            + "34 print hex, 10 exit, 93 exit(a0).");
                }
            }
        }
        return null;
    }

    // ------------------------------------------------------------------ pins

    @Override public int pinCount() { return GPIO_PINS + 2; }

    @Override public String pinName(int i) { return i == PIN_TX ? "TX" : i == PIN_RX ? "RX" : "GPIO" + i; }

    @Override public PinDrive pinDrive(int i) {
        if (i == PIN_TX) return PinDrive.level(uart.txLevel(cycles), vdd);
        if (i == PIN_RX) return PinDrive.pullUp(vdd);
        if ((gpioDir >> i & 1) != 0) return PinDrive.level((gpioOut >> i & 1) != 0, vdd);
        return (gpioPull >> i & 1) != 0 ? PinDrive.pullUp(vdd) : PinDrive.HIGHZ;
    }

    @Override public void sampleInput(int i, double volts, boolean floating) {
        boolean high = floating ? (i < GPIO_PINS && (gpioPull >> i & 1) != 0) : volts > vdd / 2;
        if (i == PIN_RX) { uart.rxPin(floating || high, cycles, this::received); return; }
        if (i < GPIO_PINS) gpioIn = high ? gpioIn | (1 << i) : gpioIn & ~(1 << i);
    }

    // ------------------------------------------------------------------ inspection

    @Override public List<RegisterView> registers() {
        List<RegisterView> r = new ArrayList<>();
        r.add(new RegisterView("pc", pc & 0xFFFFFFFFL, 32, ""));
        for (int i = 1; i < 32; i++) r.add(new RegisterView("x" + i + " " + Rv32Isa.ABI[i], x[i] & 0xFFFFFFFFL, 32, String.valueOf(x[i])));
        r.add(new RegisterView("mstatus", mstatus & 0xFFFFFFFFL, 32, "MIE=" + (mstatus >> 3 & 1) + " MPIE=" + (mstatus >> 7 & 1)));
        r.add(new RegisterView("mie", mie & 0xFFFFFFFFL, 32, "MTIE=" + (mie >> 7 & 1) + " MEIE=" + (mie >> 11 & 1)));
        r.add(new RegisterView("mip", mip() & 0xFFFFFFFFL, 32, ""));
        r.add(new RegisterView("mtvec", mtvec & 0xFFFFFFFFL, 32, ""));
        r.add(new RegisterView("mepc", mepc & 0xFFFFFFFFL, 32, ""));
        r.add(new RegisterView("mcause", mcause & 0xFFFFFFFFL, 32, mcause == 0 ? "" : (mcause < 0 ? "interrupt " : "exception ") + (mcause & 0x7FFFFFFF)));
        r.add(new RegisterView("GPIO_DIR", gpioDir, 16, ""));
        r.add(new RegisterView("GPIO_OUT", gpioOut, 16, ""));
        r.add(new RegisterView("GPIO_IN", gpioIn, 16, ""));
        r.add(new RegisterView("mtime", cycles, 64, ""));
        r.add(new RegisterView("mtimecmp", mtimecmp, 64, mtimecmp == -1L ? "off (all ones)" : ""));
        return r;
    }

    @Override public List<String> memorySpaces() { return List.of("MEM"); }

    @Override public int peek(String space, long a) { return inRam(a, 1) ? mem[(int) a] & 0xFF : 0; }

    public int word(long a) { return inRam(a, 4) ? load32Quiet(a) : 0; }

    @Override public Disassembly disassemble(long a) {
        if (!inRam(a, 4) || (a & 3) != 0) return new Disassembly("?", 4);
        return new Disassembly(Rv32Isa.disassemble(load32Quiet(a), a), 4);
    }

    @Override public List<String> drainWarnings() {
        List<String> out = new ArrayList<>(warnings);
        warnings.clear();
        return out;
    }
}
