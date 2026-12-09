package com.embedlab.isa.mcs51;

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
 * Cycle-counted 8051 (MCS-51): all 255 opcodes, 12 oscillator clocks per machine cycle, register banks, 256 B internal
 * RAM (indirect access to 80H–FFH as on the 8052), 64 KB external RAM (MOVX), Timers 0/1 (modes 0–3, timer/counter,
 * GATE), the serial port in mode 1 (baud from Timer 1 in mode 2, SMOD), five interrupt sources with two priority
 * levels, and ports P0–P3: P1–P3 quasi-bidirectional with weak internal pull-ups, P0 open-drain.
 * Not simulated: serial modes 0/2/3, power-down, ALE/PSEN, the transient strong pull-up.
 */
public final class Mcs51 implements Machine {

    public static final int PINS = 32;
    public static final double WEAK_PULLUP_R = 50_000;

    // SFR addresses
    static final int P0 = 0x80, SP = 0x81, DPL = 0x82, DPH = 0x83, PCON = 0x87, TCON = 0x88, TMOD = 0x89, TL0 = 0x8A, TL1 = 0x8B,
            TH0 = 0x8C, TH1 = 0x8D, P1 = 0x90, SCON = 0x98, SBUF = 0x99, P2 = 0xA0, IE = 0xA8, P3 = 0xB0, IP = 0xB8, PSW = 0xD0,
            ACC = 0xE0, B = 0xF0;

    private final double clockHz;
    private final double vdd;
    private final byte[] code = new byte[0x10000];
    private final int imageEnd;
    private final int[] iram = new int[256];
    private final int[] sfr = new int[128];
    private final byte[] xram = new byte[0x10000];
    private int pc;
    private long clocks;
    private final boolean[] pinIn = new boolean[PINS];
    private final IsaStats stats = new IsaStats();
    private final List<String> warnings = new ArrayList<>();
    private Set<Long> breakpoints = Set.of();
    private long ignoreBreakAt = -1;
    private String fault;
    private boolean portsChanged;
    private boolean lastTx = true;
    private boolean noIrqNext;
    private final ArrayDeque<Integer> inService = new ArrayDeque<>();
    private final UartLine uart = new UartLine();
    private final ArrayDeque<long[]> tiQueue = new ArrayDeque<>();   // {clock when TI is set, byte}
    private long lastFrameEnd;
    private int sbufRx;
    private SerialListener serialListener = (p, v, c) -> { };
    private boolean warnedPastEnd, warnedSerialMode, warnedBaudTimer, warnedSbufBusy;
    private IsaStats endStats;
    private long endClocks = -1;

    public Mcs51(byte[] image, double clockHz, double vdd) {
        this.clockHz = clockHz;
        this.vdd = vdd;
        System.arraycopy(image, 0, code, 0, Math.min(image.length, code.length));
        for (int i = image.length; i < code.length; i++) code[i] = (byte) 0xFF;    // erased flash
        imageEnd = image.length;
        reset();
    }

    @Override public String isa() { return "8051"; }
    @Override public double clockHz() { return clockHz; }
    @Override public long clocks() { return clocks; }
    @Override public long pc() { return pc; }
    @Override public boolean halted() { return false; }
    @Override public String fault() { return fault; }
    @Override public IsaStats stats() { return stats; }
    @Override public IsaStats endStats() { return endStats; }
    @Override public long endClocks() { return endClocks; }
    @Override public void setBreakpoints(Set<Long> a) { breakpoints = new HashSet<>(a); }
    @Override public void setSerialListener(SerialListener l) { serialListener = l == null ? (p, v, c) -> { } : l; }

    @Override public void reset() {
        java.util.Arrays.fill(sfr, 0);
        sfr[P0 - 0x80] = sfr[P1 - 0x80] = sfr[P2 - 0x80] = sfr[P3 - 0x80] = 0xFF;
        sfr[SP - 0x80] = 0x07;
        java.util.Arrays.fill(pinIn, true);
        pc = 0;
        clocks = 0;
        stats.clear();
        inService.clear();
        endStats = null;
        endClocks = -1;
        tiQueue.clear();
        fault = null;
        lastTx = true;
    }

    // ------------------------------------------------------------------ memory

    private int s(int a) { return sfr[a - 0x80]; }
    private void sset(int a, int v) { sfr[a - 0x80] = v & 0xFF; }
    private int acc() { return s(ACC); }
    private void setAcc(int v) { sset(ACC, v); }
    private int psw() { return s(PSW); }
    private boolean cy() { return (s(PSW) & 0x80) != 0; }
    private void setCy(boolean c) { sset(PSW, c ? s(PSW) | 0x80 : s(PSW) & ~0x80); }
    private void setFlag(int mask, boolean on) { sset(PSW, on ? s(PSW) | mask : s(PSW) & ~mask); }
    private int dptr() { return (s(DPH) << 8) | s(DPL); }
    private void setDptr(int v) { sset(DPH, v >> 8); sset(DPL, v); }
    private int bank() { return (s(PSW) >> 3) & 3; }
    private int rAddr(int n) { return bank() * 8 + n; }
    private int reg(int n) { stats.memReads++; return iram[rAddr(n)]; }
    private void setReg(int n, int v) { stats.memWrites++; iram[rAddr(n)] = v & 0xFF; }

    private static boolean isPort(int a) { return a == P0 || a == P1 || a == P2 || a == P3; }

    /** Pin levels of a port as read by the CPU. */
    private int pins(int port) {
        int v = 0;
        for (int b = 0; b < 8; b++) if (pinIn[port * 8 + b]) v |= 1 << b;
        return v;
    }

    /** Direct read; read-modify-write instructions read port latches instead of pins. */
    private int dirRead(int a, boolean latch) {
        stats.memReads++;
        if (a < 0x80) return iram[a];
        if (isPort(a) && !latch) return pins((a - 0x80) >> 4);
        return switch (a) {
            case SBUF -> sbufRx;
            case PSW -> (s(PSW) & 0xFE) | (Integer.bitCount(acc()) & 1);
            default -> s(a);
        };
    }

    private void dirWrite(int a, int v) {
        stats.memWrites++;
        v &= 0xFF;
        if (a < 0x80) { iram[a] = v; return; }
        switch (a) {
            case P0, P1, P2, P3 -> { if (s(a) != v) portsChanged = true; sset(a, v); }
            case SBUF -> transmit(v);
            case IE, IP -> { sset(a, v); noIrqNext = true; }
            case SCON -> {
                sset(a, v);
                int mode = v >> 6;
                if (mode != 1 && (v & 0x10) != 0 || mode != 1 && mode != 0) warnOnce(0, "SCON mode " + mode
                        + " is not simulated; only mode 1 (8-bit UART, variable baud) is. Use MOV SCON,#50H.");
            }
            default -> sset(a, v);
        }
    }

    private int indRead(int ri) { stats.memReads++; return iram[reg(ri)]; }
    private void indWrite(int ri, int v) { stats.memWrites++; iram[reg(ri)] = v & 0xFF; }

    private int bitRead(int b, boolean latch) { return (dirRead(Mcs51Isa.bitByte(b), latch) >> (b & 7)) & 1; }

    private void bitWrite(int b, boolean on) {
        int a = Mcs51Isa.bitByte(b);
        int v = dirRead(a, true);
        dirWrite(a, on ? v | (1 << (b & 7)) : v & ~(1 << (b & 7)));
    }

    private void push(int v) {
        int sp = (s(SP) + 1) & 0xFF;
        sset(SP, sp);
        iram[sp] = v & 0xFF;
        stats.memWrites++;
    }

    private int pop() {
        int sp = s(SP);
        int v = iram[sp];
        sset(SP, sp - 1);
        stats.memReads++;
        return v;
    }

    private int fetch() {
        int b = code[pc] & 0xFF;
        pc = (pc + 1) & 0xFFFF;
        return b;
    }

    // ------------------------------------------------------------------ ALU

    private void add(int b, boolean withCarry) {
        int a = acc(), c = withCarry && cy() ? 1 : 0;
        int r = a + b + c;
        setCy(r > 0xFF);
        setFlag(0x40, (a & 0xF) + (b & 0xF) + c > 0xF);
        setFlag(0x04, ((a ^ r) & (b ^ r) & 0x80) != 0);
        setAcc(r);
    }

    private void subb(int b) {
        int a = acc(), c = cy() ? 1 : 0;
        int r = a - b - c;
        setCy(r < 0);
        setFlag(0x40, (a & 0xF) - (b & 0xF) - c < 0);
        setFlag(0x04, ((a ^ b) & (a ^ r) & 0x80) != 0);
        setAcc(r);
    }

    private void jumpRel(int rel, boolean cond) {
        stats.branches++;
        if (cond) { stats.branchesTaken++; pc = (pc + (byte) rel) & 0xFFFF; }
    }

    private void cjne(int x, int y, int rel) {
        setCy(x < y);
        jumpRel(rel, x != y);
    }

    // ------------------------------------------------------------------ execution

    @Override public Stop run(long clockLimit) {
        if (fault != null) return Stop.FAULT;
        while (clocks < clockLimit) {
            if (!breakpoints.isEmpty() && breakpoints.contains((long) pc)) {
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
        ignoreBreakAt = -1;
        Stop s = stepInternal();
        return s == null ? Stop.LIMIT : s;
    }

    private Stop stepInternal() {
        if ((s(PCON) & 1) != 0) {             // IDLE: CPU stopped, peripherals run until an interrupt
            peripherals(1);
            if (interrupts()) sset(PCON, s(PCON) & ~1);
            return outputsChanged();
        }
        if (pc >= imageEnd && !warnedPastEnd) {
            warnedPastEnd = true;
            warnings.add(String.format("8051 PC ran past the end of the program (address %04XH). Erased code memory (FFH) runs as "
                    + "MOV R7,A over and over. End the main program with an endless loop such as  SJMP $ .", pc));
        }
        int cyc = execute();
        if (fault != null) return Stop.FAULT;
        peripherals(cyc);
        if (!noIrqNext) interrupts();
        noIrqNext = false;
        return outputsChanged();
    }

    private Stop outputsChanged() {
        if (portsChanged) { portsChanged = false; return Stop.PIN_CHANGE; }
        boolean tx = uart.txLevel(clocks);
        if (tx != lastTx) { lastTx = tx; return Stop.PIN_CHANGE; }
        return null;
    }

    /** Executes one instruction; returns machine cycles. */
    private int execute() {
        int at = pc;
        int opc = fetch();
        Mcs51Isa.Op op = Mcs51Isa.BY_OPCODE[opc];
        if (op == null) {
            fault = String.format("undefined opcode %02XH at %04XH", opc, at);
            pc = at;
            return 1;
        }
        if (endStats == null && inService.isEmpty() && (opc == 0x80 && (code[pc] & 0xFF) == 0xFE
                || opc == 0x02 && (((code[pc] & 0xFF) << 8) | (code[(pc + 1) & 0xFFFF] & 0xFF)) == at)) {
            endStats = stats.copy();                   // the program reached its end loop (SJMP $)
            endClocks = clocks;
        }
        stats.count(op.mnemonic(), op.cls());
        int lo = opc & 0x0F;
        if (lo >= 8 || lo == 6 || lo == 7) executeRegister(opc, lo);
        else executeOther(opc);
        return op.cycles();
    }

    /** Columns 6–F: @Ri and Rn operand forms (regular part of the opcode map). */
    private void executeRegister(int opc, int lo) {
        boolean ind = lo < 8;
        int n = ind ? lo - 6 : lo - 8;
        java.util.function.IntSupplier get = () -> ind ? indRead(n) : reg(n);
        java.util.function.IntConsumer set = v -> { if (ind) indWrite(n, v); else setReg(n, v); };
        switch (opc >> 4) {
            case 0x0 -> set.accept(get.getAsInt() + 1);
            case 0x1 -> set.accept(get.getAsInt() - 1);
            case 0x2 -> add(get.getAsInt(), false);
            case 0x3 -> add(get.getAsInt(), true);
            case 0x4 -> setAcc(acc() | get.getAsInt());
            case 0x5 -> setAcc(acc() & get.getAsInt());
            case 0x6 -> setAcc(acc() ^ get.getAsInt());
            case 0x7 -> set.accept(fetch());
            case 0x8 -> dirWrite(fetch(), get.getAsInt());
            case 0x9 -> subb(get.getAsInt());
            case 0xA -> set.accept(dirRead(fetch(), false));
            case 0xB -> { int d = fetch(), rel = fetch(); cjne(get.getAsInt(), d, rel); }
            case 0xC -> { int v = get.getAsInt(); set.accept(acc()); setAcc(v); }
            case 0xD -> {
                if (ind) { int v = get.getAsInt(); set.accept((v & 0xF0) | (acc() & 0x0F)); setAcc((acc() & 0xF0) | (v & 0x0F)); }
                else { int rel = fetch(); int v = (get.getAsInt() - 1) & 0xFF; set.accept(v); jumpRel(rel, v != 0); }
            }
            case 0xE -> setAcc(get.getAsInt());
            case 0xF -> set.accept(acc());
            default -> { }
        }
    }

    private void executeOther(int opc) {
        switch (opc) {
            case 0x00 -> { }
            case 0x02 -> { int h = fetch(), l = fetch(); pc = (h << 8) | l; }
            case 0x12 -> { int h = fetch(), l = fetch(); push(pc); push(pc >> 8); pc = (h << 8) | l; }
            case 0x22 -> { int h = pop(), l = pop(); pc = (h << 8) | l; }
            case 0x32 -> { int h = pop(), l = pop(); pc = (h << 8) | l; if (!inService.isEmpty()) inService.pop(); noIrqNext = true; }
            case 0x42 -> { int d = fetch(); dirWrite(d, dirRead(d, true) | acc()); }
            case 0x52 -> { int d = fetch(); dirWrite(d, dirRead(d, true) & acc()); }
            case 0x62 -> { int d = fetch(); dirWrite(d, dirRead(d, true) ^ acc()); }
            case 0x72 -> setCy(cy() | bitRead(fetch(), false) == 1);
            case 0x82 -> setCy(cy() & bitRead(fetch(), false) == 1);
            case 0x92 -> bitWrite(fetch(), cy());
            case 0xA2 -> setCy(bitRead(fetch(), false) == 1);
            case 0xB2 -> { int b = fetch(); bitWrite(b, bitRead(b, true) == 0); }
            case 0xC2 -> bitWrite(fetch(), false);
            case 0xD2 -> bitWrite(fetch(), true);
            case 0xE2, 0xE3 -> { stats.memReads++; setAcc(xram[(s(P2) << 8) | reg(opc & 1)]); }
            case 0xF2, 0xF3 -> { stats.memWrites++; xram[(s(P2) << 8) | reg(opc & 1)] = (byte) acc(); }
            case 0x03 -> { int a = acc(); setAcc((a >> 1) | (a << 7)); }
            case 0x13 -> { int a = acc(); boolean c = (a & 1) != 0; setAcc((a >> 1) | (cy() ? 0x80 : 0)); setCy(c); }
            case 0x23 -> { int a = acc(); setAcc((a << 1) | (a >> 7)); }
            case 0x33 -> { int a = acc(); boolean c = (a & 0x80) != 0; setAcc((a << 1) | (cy() ? 1 : 0)); setCy(c); }
            case 0x43 -> { int d = fetch(), i = fetch(); dirWrite(d, dirRead(d, true) | i); }
            case 0x53 -> { int d = fetch(), i = fetch(); dirWrite(d, dirRead(d, true) & i); }
            case 0x63 -> { int d = fetch(), i = fetch(); dirWrite(d, dirRead(d, true) ^ i); }
            case 0x73 -> { stats.branches++; stats.branchesTaken++; pc = (acc() + dptr()) & 0xFFFF; }
            case 0x83 -> { stats.memReads++; setAcc(code[(acc() + pc) & 0xFFFF]); }
            case 0x93 -> { stats.memReads++; setAcc(code[(acc() + dptr()) & 0xFFFF]); }
            case 0xA3 -> setDptr((dptr() + 1) & 0xFFFF);
            case 0xB3 -> setCy(!cy());
            case 0xC3 -> setCy(false);
            case 0xD3 -> setCy(true);
            case 0x04 -> setAcc(acc() + 1);
            case 0x14 -> setAcc(acc() - 1);
            case 0x24 -> add(fetch(), false);
            case 0x34 -> add(fetch(), true);
            case 0x44 -> setAcc(acc() | fetch());
            case 0x54 -> setAcc(acc() & fetch());
            case 0x64 -> setAcc(acc() ^ fetch());
            case 0x74 -> setAcc(fetch());
            case 0x84 -> {
                int a = acc(), b = s(B);
                setCy(false);
                if (b == 0) setFlag(0x04, true);
                else { setAcc(a / b); sset(B, a % b); setFlag(0x04, false); }
            }
            case 0x94 -> subb(fetch());
            case 0xA4 -> { int r = acc() * s(B); setAcc(r); sset(B, r >> 8); setCy(false); setFlag(0x04, r > 0xFF); }
            case 0xB4 -> { int d = fetch(), rel = fetch(); cjne(acc(), d, rel); }
            case 0xC4 -> { int a = acc(); setAcc((a << 4) | (a >> 4)); }
            case 0xD4 -> {
                int a = acc();
                if ((a & 0x0F) > 9 || (psw() & 0x40) != 0) { a += 6; if (a > 0xFF) setCy(true); }
                if (((a >> 4) & 0x1F) > 9 || cy()) { a += 0x60; if (a > 0xFF) setCy(true); }
                setAcc(a);
            }
            case 0xE4 -> setAcc(0);
            case 0xF4 -> setAcc(~acc());
            case 0x05 -> { int d = fetch(); dirWrite(d, dirRead(d, true) + 1); }
            case 0x15 -> { int d = fetch(); dirWrite(d, dirRead(d, true) - 1); }
            case 0x25 -> add(dirRead(fetch(), false), false);
            case 0x35 -> add(dirRead(fetch(), false), true);
            case 0x45 -> setAcc(acc() | dirRead(fetch(), false));
            case 0x55 -> setAcc(acc() & dirRead(fetch(), false));
            case 0x65 -> setAcc(acc() ^ dirRead(fetch(), false));
            case 0x75 -> { int d = fetch(), i = fetch(); dirWrite(d, i); }
            case 0x85 -> { int src = fetch(), dst = fetch(); dirWrite(dst, dirRead(src, false)); }
            case 0x95 -> subb(dirRead(fetch(), false));
            case 0xB5 -> { int d = fetch(), rel = fetch(); cjne(acc(), dirRead(d, false), rel); }
            case 0xC5 -> { int d = fetch(); int v = dirRead(d, false); dirWrite(d, acc()); setAcc(v); }
            case 0xD5 -> { int d = fetch(), rel = fetch(); int v = (dirRead(d, true) - 1) & 0xFF; dirWrite(d, v); jumpRel(rel, v != 0); }
            case 0xE5 -> setAcc(dirRead(fetch(), false));
            case 0xF5 -> dirWrite(fetch(), acc());
            case 0x10 -> { int b = fetch(), rel = fetch(); boolean set = bitRead(b, true) == 1; if (set) bitWrite(b, false); jumpRel(rel, set); }
            case 0x20 -> { int b = fetch(), rel = fetch(); jumpRel(rel, bitRead(b, false) == 1); }
            case 0x30 -> { int b = fetch(), rel = fetch(); jumpRel(rel, bitRead(b, false) == 0); }
            case 0x40 -> jumpRel(fetch(), cy());
            case 0x50 -> jumpRel(fetch(), !cy());
            case 0x60 -> jumpRel(fetch(), acc() == 0);
            case 0x70 -> jumpRel(fetch(), acc() != 0);
            case 0x80 -> { int rel = fetch(); pc = (pc + (byte) rel) & 0xFFFF; }
            case 0x90 -> { int h = fetch(), l = fetch(); setDptr((h << 8) | l); }
            case 0xA0 -> setCy(cy() | bitRead(fetch(), false) == 0);
            case 0xB0 -> setCy(cy() & bitRead(fetch(), false) == 0);
            case 0xC0 -> push(dirRead(fetch(), false));
            case 0xD0 -> { int d = fetch(); dirWrite(d, pop()); }
            case 0xE0 -> { stats.memReads++; setAcc(xram[dptr()]); }
            case 0xF0 -> { stats.memWrites++; xram[dptr()] = (byte) acc(); }
            default -> {
                if ((opc & 0x1F) == 0x01 || (opc & 0x1F) == 0x11) {          // AJMP / ACALL
                    int l = fetch();
                    int target = (pc & 0xF800) | ((opc >> 5) << 8) | l;
                    if ((opc & 0x10) != 0) { push(pc); push(pc >> 8); }
                    pc = target;
                }
            }
        }
    }

    // ------------------------------------------------------------------ timers and serial port

    private void peripherals(int machineCycles) {
        clocks += 12L * machineCycles;
        stats.cpuCycles += machineCycles;
        timers(machineCycles);
        while (!tiQueue.isEmpty() && tiQueue.peek()[0] <= clocks) {
            long[] t = tiQueue.poll();
            sset(SCON, s(SCON) | 0x02);
            serialListener.transmitted(0, (int) t[1], t[0]);
        }
        uart.advanceTx(clocks);
        if (clocks >= uart.nextRxEvent()) uart.advanceRx(clocks, this::received);
    }

    private void timers(int n) {
        int tmod = s(TMOD), tcon = s(TCON);
        for (int t = 0; t < 2; t++) {
            int nib = (tmod >> (4 * t)) & 0xF, mode = nib & 3;
            boolean tr = (tcon & (0x10 << (2 * t))) != 0;
            if (t == 1 && mode == 3) continue;                 // T1 in mode 3 is stopped
            if (t == 0 && mode == 3) {                         // split: TL0 with TR0, TH0 with TR1
                if (tr && gateOk(0, nib) && (nib & 4) == 0) count8(TL0, n, 0x20);
                if ((tcon & 0x40) != 0) count8(TH0, n, 0x80);
                continue;
            }
            if (!tr || !gateOk(t, nib) || (nib & 4) != 0) continue;   // counters count pin edges instead
            countTimer(t, mode, n);
        }
    }

    private boolean gateOk(int t, int nib) { return (nib & 8) == 0 || pinIn[24 + 2 + t]; }

    private void count8(int reg, int n, int tfMask) {
        int v = s(reg) + n;
        if (v > 0xFF) sset(TCON, s(TCON) | tfMask);
        sset(reg, v);
    }

    private void countTimer(int t, int mode, long n) {
        int tl = t == 0 ? TL0 : TL1, th = t == 0 ? TH0 : TH1, tf = t == 0 ? 0x20 : 0x80;
        switch (mode) {
            case 0 -> {
                long v = ((long) s(th) << 5 | (s(tl) & 0x1F)) + n;
                if (v > 0x1FFF) sset(TCON, s(TCON) | tf);
                v &= 0x1FFF;
                sset(th, (int) (v >> 5));
                sset(tl, (s(tl) & 0xE0) | (int) (v & 0x1F));
            }
            case 1 -> {
                long v = ((long) s(th) << 8 | s(tl)) + n;
                if (v > 0xFFFF) sset(TCON, s(TCON) | tf);
                v &= 0xFFFF;
                sset(th, (int) (v >> 8));
                sset(tl, (int) v);
            }
            case 2 -> {
                long v = s(tl) + n;
                if (v > 0xFF) {
                    sset(TCON, s(TCON) | tf);
                    long period = 256 - s(th);
                    long rem = v - 256;
                    sset(tl, (int) (s(th) + rem % period));
                } else sset(tl, (int) v);
            }
            default -> { }
        }
    }

    /** Oscillator clocks per serial bit in mode 1: Timer 1 (mode 2) overflow × 32 / 2^SMOD. */
    private long bitClocks() {
        int t1mode = (s(TMOD) >> 4) & 3;
        if (t1mode != 2 && !warnedBaudTimer) {
            warnedBaudTimer = true;
            warnings.add("8051 serial: Timer 1 should run in mode 2 (auto-reload) to make the baud rate, e.g. MOV TMOD,#20H and "
                    + "MOV TH1,#0FDH (9600 baud at 11.0592 MHz).");
        }
        boolean smod = (s(PCON) & 0x80) != 0;
        return (256 - s(TH1)) * 12L * (smod ? 16 : 32);
    }

    @Override public double uartBaud(int port) {
        if (port != 0 || (s(SCON) >> 6) != 1 || (s(TCON) & 0x40) == 0) return 0;
        return clockHz / bitClocks();
    }

    private void transmit(int v) {
        if ((s(SCON) >> 6) != 1) warnOnce(1, "SBUF written but the serial port is not in mode 1. Set SCON = 50H (mode 1, receiver on).");
        if ((s(TCON) & 0x40) == 0) warnOnce(2, "SBUF written but Timer 1 is not running (TR1 = 0), so no baud rate clock exists. SETB TR1 first.");
        long bit = bitClocks();
        uart.setBitClocks(bit);
        if (uart.txBusy() && !warnedSbufBusy) {
            warnedSbufBusy = true;
            warnings.add("SBUF was written while the previous byte was still being sent. Wait for TI (JNB TI,$ then CLR TI) before writing SBUF.");
        }
        long start = Math.max(clocks, lastFrameEnd);
        lastFrameEnd = start + 10 * bit;
        tiQueue.add(new long[]{start + 9 * bit, v});
        uart.send(v, clocks);
    }

    private void received(int value, boolean stopOk) {
        int scon = s(SCON);
        if ((scon & 0x10) == 0) return;                 // REN = 0: receiver off
        if ((scon & 0x01) != 0) return;                 // RI still set: byte lost (as on a real 8051)
        sbufRx = value;
        sset(SCON, (scon & ~0x04) | (stopOk ? 0x04 : 0) | 0x01);
    }

    @Override public void uartReceive(int port, byte[] data) {
        uart.setBitClocks(bitClocks());
        uart.inject(data, clocks);
    }

    // ------------------------------------------------------------------ interrupts

    private static final int[] VECTOR = {0x03, 0x0B, 0x13, 0x1B, 0x23};

    /** Vector to the highest-priority pending enabled interrupt; returns true if one was taken. */
    private boolean interrupts() {
        int ie = s(IE);
        if ((ie & 0x80) == 0) return false;
        int tcon = s(TCON);
        if ((tcon & 0x01) == 0) tcon = pinIn[26] ? tcon & ~0x02 : tcon | 0x02;   // INT0 level-triggered
        if ((tcon & 0x04) == 0) tcon = pinIn[27] ? tcon & ~0x08 : tcon | 0x08;   // INT1 level-triggered
        sset(TCON, tcon);
        boolean[] pending = {(tcon & 0x02) != 0, (tcon & 0x20) != 0, (tcon & 0x08) != 0, (tcon & 0x80) != 0, (s(SCON) & 0x03) != 0};
        int ip = s(IP);
        int current = inService.isEmpty() ? -1 : inService.peek();
        for (int level = 1; level >= 0; level--) {
            if (level <= current) break;
            for (int src = 0; src < 5; src++) {
                if (!pending[src] || (ie & (1 << src)) == 0 || ((ip >> src) & 1) != level) continue;
                push(pc);
                push(pc >> 8);
                pc = VECTOR[src];
                if (src == 1) sset(TCON, s(TCON) & ~0x20);
                if (src == 3) sset(TCON, s(TCON) & ~0x80);
                if (src == 0 && (tcon & 0x01) != 0) sset(TCON, s(TCON) & ~0x02);
                if (src == 2 && (tcon & 0x04) != 0) sset(TCON, s(TCON) & ~0x08);
                inService.push(level);
                stats.interrupts++;
                clocks += 24;                  // the hardware LCALL takes 2 machine cycles
                stats.cpuCycles += 2;
                timers(2);
                return true;
            }
        }
        return false;
    }

    // ------------------------------------------------------------------ pins

    @Override public int pinCount() { return PINS; }

    @Override public String pinName(int i) { return "P" + (i / 8) + "." + (i % 8); }

    public static int pinIndex(String name) {
        if (!name.matches("P[0-3]\\.[0-7]")) return -1;
        return (name.charAt(1) - '0') * 8 + (name.charAt(3) - '0');
    }

    @Override public PinDrive pinDrive(int i) {
        int port = i / 8, bit = i % 8;
        if (i == 25 && uart.txBusy()) return PinDrive.level(uart.txLevel(clocks), vdd);   // TXD
        boolean latch = ((sfr[(port << 4)] >> bit) & 1) != 0;
        if (port == 0) return latch ? PinDrive.HIGHZ : PinDrive.openDrainLow();
        return latch ? PinDrive.pullUp(vdd, WEAK_PULLUP_R) : PinDrive.low();
    }

    @Override public void sampleInput(int i, double volts, boolean floating) {
        boolean high = floating ? true : volts > 0.4 * vdd;
        boolean was = pinIn[i];
        pinIn[i] = high;
        if (was == high) return;
        if (i == 24) uart.rxPin(high, clocks, this::received);                  // RXD
        if (!high) {
            if (i == 26 && (s(TCON) & 0x01) != 0) sset(TCON, s(TCON) | 0x02);   // INT0 falling edge
            if (i == 27 && (s(TCON) & 0x04) != 0) sset(TCON, s(TCON) | 0x08);   // INT1 falling edge
            for (int t = 0; t < 2; t++) {                                        // T0 / T1 counter inputs
                int nib = (s(TMOD) >> (4 * t)) & 0xF;
                if (i == 28 + t && (nib & 4) != 0 && (s(TCON) & (0x10 << (2 * t))) != 0) countTimer(t, nib & 3, 1);
            }
        }
    }

    // ------------------------------------------------------------------ inspection

    @Override public List<RegisterView> registers() {
        int p = direct(PSW);
        List<RegisterView> r = new ArrayList<>();
        r.add(new RegisterView("A", acc(), 8, "Accumulator = " + acc()));
        r.add(new RegisterView("B", s(B), 8, ""));
        r.add(new RegisterView("PSW", p, 8, String.format("CY=%d AC=%d F0=%d RS=%d%d (bank %d) OV=%d P=%d", p >> 7 & 1, p >> 6 & 1,
                p >> 5 & 1, p >> 4 & 1, p >> 3 & 1, bank(), p >> 2 & 1, p & 1)));
        r.add(new RegisterView("SP", s(SP), 8, "stack top at IRAM " + String.format("%02XH", s(SP))));
        r.add(new RegisterView("DPTR", dptr(), 16, ""));
        r.add(new RegisterView("PC", pc, 16, ""));
        for (int n = 0; n < 8; n++) r.add(new RegisterView("R" + n, iram[rAddr(n)], 8, String.format("IRAM %02XH", rAddr(n))));
        for (int port = 0; port < 4; port++)
            r.add(new RegisterView("P" + port, s(0x80 + port * 0x10), 8, String.format("latch; pins read %02XH", pins(port))));
        int tcon = s(TCON);
        r.add(new RegisterView("TCON", tcon, 8, String.format("TF1=%d TR1=%d TF0=%d TR0=%d IE1=%d IT1=%d IE0=%d IT0=%d", tcon >> 7 & 1,
                tcon >> 6 & 1, tcon >> 5 & 1, tcon >> 4 & 1, tcon >> 3 & 1, tcon >> 2 & 1, tcon >> 1 & 1, tcon & 1)));
        r.add(new RegisterView("TMOD", s(TMOD), 8, String.format("T1 mode %d, T0 mode %d", s(TMOD) >> 4 & 3, s(TMOD) & 3)));
        r.add(new RegisterView("TH0", s(TH0), 8, ""));
        r.add(new RegisterView("TL0", s(TL0), 8, ""));
        r.add(new RegisterView("TH1", s(TH1), 8, uartBaud(0) > 0 ? String.format("baud %.0f", uartBaud(0)) : ""));
        r.add(new RegisterView("TL1", s(TL1), 8, ""));
        int scon = s(SCON);
        r.add(new RegisterView("SCON", scon, 8, String.format("mode %d REN=%d TI=%d RI=%d", scon >> 6, scon >> 4 & 1, scon >> 1 & 1, scon & 1)));
        r.add(new RegisterView("SBUF", sbufRx, 8, "last byte received"));
        int ie = s(IE);
        r.add(new RegisterView("IE", ie, 8, String.format("EA=%d ES=%d ET1=%d EX1=%d ET0=%d EX0=%d", ie >> 7 & 1, ie >> 4 & 1, ie >> 3 & 1,
                ie >> 2 & 1, ie >> 1 & 1, ie & 1)));
        r.add(new RegisterView("IP", s(IP), 8, ""));
        r.add(new RegisterView("PCON", s(PCON), 8, (s(PCON) & 0x80) != 0 ? "SMOD=1 (double baud)" : ""));
        return r;
    }

    @Override public List<String> memorySpaces() { return List.of("CODE", "IRAM", "SFR", "XRAM"); }

    @Override public int peek(String space, long a) {
        int x = (int) a;
        return switch (space) {
            case "CODE" -> code[x & 0xFFFF] & 0xFF;
            case "IRAM" -> iram[x & 0xFF];
            case "SFR" -> x >= 0x80 && x <= 0xFF ? sfr[x - 0x80] : 0;
            case "XRAM" -> xram[x & 0xFFFF] & 0xFF;
            default -> 0;
        };
    }

    @Override public Disassembly disassemble(long address) {
        String[] d = Mcs51Isa.disassemble(a -> code[a & 0xFFFF], (int) address);
        return new Disassembly(d[0], Integer.parseInt(d[1]));
    }

    private final boolean[] warned = new boolean[8];

    private void warnOnce(int k, String msg) {
        if (warned[k]) return;
        warned[k] = true;
        warnings.add(msg);
    }

    @Override public List<String> drainWarnings() {
        List<String> out = new ArrayList<>(warnings);
        warnings.clear();
        return out;
    }

    /** Direct SFR/IRAM read for tests and UI (no side effects). */
    public int direct(int a) { return a < 0x80 ? iram[a] : a == PSW ? (s(PSW) & 0xFE) | (Integer.bitCount(acc()) & 1) : s(a); }

    public int xram(int a) { return xram[a & 0xFFFF] & 0xFF; }
}
