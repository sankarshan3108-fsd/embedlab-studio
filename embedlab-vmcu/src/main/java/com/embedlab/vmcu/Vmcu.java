package com.embedlab.vmcu;

import com.embedlab.core.EventLog;
import com.embedlab.core.LogicFamily;
import com.embedlab.core.LogicLevel;
import com.embedlab.core.PinDrive;
import com.embedlab.core.SimEvent;

import java.util.ArrayList;
import java.util.List;

/**
 * The VMCU: a documented, teaching-oriented 32-bit virtual microcontroller. It is NOT a clone of any real chip.
 * <pre>
 * 0x0800_0000  Flash (256 KB, program/constant data — conceptual)
 * 0x2000_0000  SRAM  (64 KB: globals from the bottom, stack from the top)
 * 0x4000_0000  TIM0..TIM3 (0x400 apart)
 * 0x4001_0000  GPIOA, 0x4001_0400 GPIOB, 0x4001_0800 GPIOC
 * 0x4001_3C00  EXTI
 * 0x4002_1000  SYS (clock, cycle counter, I/O voltage, PRIMASK)
 * 0xE000_E100  NVIC
 * </pre>
 * Peripherals are evaluated lazily from the cycle counter, so they are cycle-exact without per-cycle work.
 */
public final class Vmcu implements Bus {

    public static final long FLASH_BASE = 0x0800_0000L, FLASH_SIZE = 256 * 1024;
    public static final long SRAM_BASE = 0x2000_0000L, SRAM_SIZE = 64 * 1024;
    public static final long TIM_BASE = 0x4000_0000L;
    public static final long GPIO_BASE = 0x4001_0000L;
    public static final long EXTI_BASE = 0x4001_3C00L;
    public static final long SYS_BASE = 0x4002_1000L;
    public static final long NVIC_BASE = 0xE000_E100L;

    public static final int PINS = 48;
    /** Timer channel-1 pins: TIM0→PA6, TIM1→PA7, TIM2→PB0, TIM3→PB1. */
    public static final int[] TIMER_PIN = {6, 7, 16, 17};

    /** Approximate cycle costs used by the HAL and the C interpreter (documented in the C topics). */
    public static final int IRQ_ENTRY_CYCLES = 12, IRQ_EXIT_CYCLES = 10;

    public interface PinListener { void pinChanged(int pin, long cycle); }

    final byte[] flash = new byte[(int) FLASH_SIZE];
    final byte[] sram = new byte[(int) SRAM_SIZE];
    private final long clockHz;
    private final double vdd;
    private final LogicFamily family;
    private long cycles;

    final Gpio[] gpio = {new Gpio(0), new Gpio(1), new Gpio(2)};
    final Timer[] tim = {new Timer(0), new Timer(1), new Timer(2), new Timer(3)};
    final Exti exti = new Exti();
    final Nvic nvic = new Nvic();
    int primask;   // bit0 = 1 → interrupts globally disabled

    private PinListener pinListener = (p, c) -> { };
    private final EventLog log;
    private final String name;
    private final List<String> warnings = new ArrayList<>();
    private final boolean[] floatWarned = new boolean[PINS];
    private final boolean[] floatingPin = new boolean[PINS];
    private final boolean[] connectedPin = new boolean[PINS];

    private boolean peeking;

    /** Read memory/registers for display (debugger, register view) without the side effects of a program read. */
    public synchronized long peek(long address, int size) {
        peeking = true;
        try {
            return read(address, size);
        } finally {
            peeking = false;
        }
    }

    /** Register value for display, without side effects. */
    public int peekRegister(long address) { return (int) peek(address, 4); }

    /** Called when the program reads GPIOx_IN: warn once per wired pin that is floating. */
    private void checkFloatingRead(int port) {
        if (peeking) return;
        for (int bit = 0; bit < 16; bit++) {
            int pin = port * 16 + bit;
            Gpio g = gpio[port];
            if (floatingPin[pin] && connectedPin[pin] && !floatWarned[pin] && !g.isOutput(bit) && g.pull(bit) == 0) {
                floatWarned[pin] = true;
                warnings.add(name + " reads " + pinName(pin) + ", but nothing drives it (floating input): on real hardware it "
                        + "reads random values. Enable a pull-up/pull-down (GPIO" + (char) ('A' + port) + "_PUPD, or pinMode(..., "
                        + "INPUT_PULLUP)) or add an external resistor.");
            }
        }
    }
    private int lfsr = 0xACE1;
    private int irqCount;

    public Vmcu(String name, long clockHz, double vdd, EventLog log) {
        if (clockHz < 1_000_000 || clockHz > 240_000_000) throw new IllegalArgumentException("VMCU clock must be 1–240 MHz");
        this.name = name;
        this.clockHz = clockHz;
        this.vdd = vdd;
        this.family = LogicFamily.forSupply(vdd);
        this.log = log == null ? new EventLog() : log;
    }

    // ------------------------------------------------------------------ basic properties

    public String name() { return name; }
    public long clockHz() { return clockHz; }
    public double vdd() { return vdd; }
    public long cycles() { return cycles; }
    public long timeNs() { return cyclesToNs(cycles); }
    public long cyclesToNs(long c) { return (long) Math.floor(c * 1e9 / clockHz); }
    public long nsToCycles(long ns) { return (long) Math.ceil(ns * (clockHz / 1e9)); }
    public EventLog log() { return log; }
    public int interruptCount() { return irqCount; }
    public void setPinListener(PinListener l) { pinListener = l == null ? (p, c) -> { } : l; }

    public static String pinName(int pin) { return "P" + (char) ('A' + pin / 16) + (pin % 16); }

    /** Pin index from "PA5", "pb12"; -1 if invalid. */
    public static int pinIndex(String n) {
        if (n == null || n.length() < 3 || Character.toUpperCase(n.charAt(0)) != 'P') return -1;
        int port = Character.toUpperCase(n.charAt(1)) - 'A';
        if (port < 0 || port > 2) return -1;
        try {
            int bit = Integer.parseInt(n.substring(2));
            return bit >= 0 && bit < 16 ? port * 16 + bit : -1;
        } catch (NumberFormatException e) {
            return -1;
        }
    }

    public List<String> drainWarnings() {
        List<String> w = List.copyOf(warnings);
        warnings.clear();
        return w;
    }

    // ------------------------------------------------------------------ time

    /** Advance the cycle counter, processing every peripheral event in time order. */
    public void advanceTo(long targetCycle) {
        while (true) {
            long next = Long.MAX_VALUE;
            Timer nt = null;
            for (Timer t : tim) {
                long e = t.nextEventCycle();
                if (e < next) { next = e; nt = t; }
            }
            if (nt == null || next > targetCycle) break;
            cycles = Math.max(cycles, next);
            nt.handleEvent(next);
        }
        cycles = Math.max(cycles, targetCycle);
    }

    public void tick(long n) { if (n > 0) advanceTo(cycles + n); }

    /** Cycle of the next internal peripheral event, or {@link Long#MAX_VALUE}. */
    public long nextPeripheralEventCycle() {
        long next = Long.MAX_VALUE;
        for (Timer t : tim) next = Math.min(next, t.nextEventCycle());
        return next;
    }

    // ------------------------------------------------------------------ pins

    /** Electrical behaviour of a pin for the circuit solver. */
    public PinDrive pinDrive(int pin) {
        Gpio g = gpio[pin / 16];
        int bit = pin % 16;
        for (Timer t : tim) {
            if (t.pin() == pin && t.pwmEnabled() && g.isOutput(bit)) return PinDrive.level(t.pwmLevel(cycles), vdd);
        }
        if (g.isOutput(bit)) return PinDrive.level((g.out >> bit & 1) == 1, vdd);
        return switch (g.pull(bit)) {
            case 1 -> PinDrive.pullUp(vdd);
            case 2 -> PinDrive.pullDown();
            default -> PinDrive.HIGHZ;
        };
    }

    /** Logic level the pin input buffer sees. */
    public boolean inputLevel(int pin) { return (gpio[pin / 16].in >> (pin % 16) & 1) == 1; }

    /**
     * Feed the pin voltage from the circuit (called after every circuit solve). Detects edges for EXTI and
     * timer input capture. A floating input reads unpredictable values (pseudo-random), like real CMOS inputs.
     */
    public void sampleInput(int pin, double volts, boolean floating) { sampleInput(pin, volts, floating, true); }

    /**
     * @param connected true if something is wired to the pin. Reading a floating pin that is wired (e.g. a button
     *                  without a pull-up) produces a one-time warning; unused pins stay silent.
     */
    public void sampleInput(int pin, double volts, boolean floating, boolean connected) {
        Gpio g = gpio[pin / 16];
        int bit = pin % 16;
        boolean old = (g.in >> bit & 1) == 1;
        boolean level;
        boolean isFloating = floating && !g.isOutput(bit) && g.pull(bit) == 0;
        floatingPin[pin] = isFloating;
        connectedPin[pin] = connected;
        if (isFloating) {
            lfsr = (lfsr >>> 1) ^ (-(lfsr & 1) & 0xB400);
            level = (lfsr & 1) == 1;
        } else {
            LogicLevel l = family.classify(volts);
            level = l == LogicLevel.X ? old : l == LogicLevel.HIGH;
        }
        if (level == old) return;
        if (level) g.in |= 1 << bit; else g.in &= ~(1 << bit);
        exti.edge(pin, level);
        for (Timer t : tim) if (t.pin() == pin) t.captureEdge(level);
    }

    void notifyPin(int pin) { pinListener.pinChanged(pin, cycles); }

    // ------------------------------------------------------------------ interrupts

    /** Highest-priority interrupt that should preempt now, or null. */
    public Irq pendingInterrupt() {
        if ((primask & 1) != 0) return null;
        return nvic.next();
    }

    public void enterInterrupt(Irq irq) {
        nvic.enter(irq);
        irqCount++;
        log.add(timeNs(), name, SimEvent.Kind.INTERRUPT, "Enter " + irq.name() + " handler");
    }

    public void exitInterrupt(Irq irq) {
        nvic.exit(irq);
        log.add(timeNs(), name, SimEvent.Kind.INTERRUPT, "Exit " + irq.name() + " handler");
    }

    public boolean inInterrupt() { return nvic.activeDepth() > 0; }

    public void setGlobalInterrupts(boolean enabled) { primask = enabled ? 0 : 1; }
    public boolean globalInterruptsEnabled() { return (primask & 1) == 0; }

    boolean peripheralPending(Irq irq) {
        return switch (irq) {
            case EXTI0, EXTI1, EXTI2, EXTI3, EXTI4_15 -> exti.pending(irq);
            case TIM0 -> tim[0].irqPending();
            case TIM1 -> tim[1].irqPending();
            case TIM2 -> tim[2].irqPending();
            case TIM3 -> tim[3].irqPending();
            default -> false;
        };
    }

    // ------------------------------------------------------------------ memory bus

    @Override public long read(long a, int size) {
        if (a >= SRAM_BASE && a + size <= SRAM_BASE + SRAM_SIZE) return readBytes(sram, (int) (a - SRAM_BASE), size);
        if (a >= FLASH_BASE && a + size <= FLASH_BASE + FLASH_SIZE) return readBytes(flash, (int) (a - FLASH_BASE), size);
        if (isRegister(a)) {
            long word = a & ~3L;
            int shift = (int) (a - word) * 8;
            long v = readRegister(word) & 0xFFFF_FFFFL;
            if (size == 8) return v | ((readRegister(word + 4) & 0xFFFF_FFFFL) << 32);
            long mask = size >= 4 ? 0xFFFF_FFFFL : (1L << (size * 8)) - 1;
            return (v >>> shift) & mask;
        }
        throw new BusFault(a, "nothing is mapped here (valid: SRAM 0x20000000–0x2000FFFF, peripherals 0x4000xxxx)");
    }

    @Override public void write(long a, int size, long value) {
        if (a >= SRAM_BASE && a + size <= SRAM_BASE + SRAM_SIZE) { writeBytes(sram, (int) (a - SRAM_BASE), size, value); return; }
        if (a >= FLASH_BASE && a + size <= FLASH_BASE + FLASH_SIZE) throw new BusFault(a, "Flash is read-only while the program runs");
        if (isRegister(a)) {
            long word = a & ~3L;
            int shift = (int) (a - word) * 8;
            int mask = size >= 4 ? -1 : (int) (((1L << (size * 8)) - 1) << shift);
            writeRegister(word, (int) (value << shift), mask);
            return;
        }
        throw new BusFault(a, "nothing is mapped here");
    }

    /** Loader access to Flash (string literals, constant tables). */
    public void loadFlash(long address, byte[] data) {
        System.arraycopy(data, 0, flash, (int) (address - FLASH_BASE), data.length);
    }

    private static long readBytes(byte[] m, int off, int size) {
        long v = 0;
        for (int i = size - 1; i >= 0; i--) v = (v << 8) | (m[off + i] & 0xFF);
        return v;
    }

    private static void writeBytes(byte[] m, int off, int size, long v) {
        for (int i = 0; i < size; i++) { m[off + i] = (byte) v; v >>>= 8; }
    }

    private static boolean isRegister(long a) {
        return (a >= TIM_BASE && a < TIM_BASE + 4 * 0x400) || (a >= GPIO_BASE && a < GPIO_BASE + 3 * 0x400)
                || (a >= EXTI_BASE && a < EXTI_BASE + 0x20) || (a >= SYS_BASE && a < SYS_BASE + 0x20)
                || (a >= NVIC_BASE && a < NVIC_BASE + 0x400);
    }

    /** Read a 32-bit register by absolute address. */
    public int readRegister(long a) {
        if (a >= GPIO_BASE && a < GPIO_BASE + 3 * 0x400) return gpio[(int) ((a - GPIO_BASE) / 0x400)].read((int) ((a - GPIO_BASE) % 0x400));
        if (a >= TIM_BASE && a < TIM_BASE + 4 * 0x400) return tim[(int) ((a - TIM_BASE) / 0x400)].read((int) ((a - TIM_BASE) % 0x400));
        if (a >= EXTI_BASE && a < EXTI_BASE + 0x20) return exti.read((int) (a - EXTI_BASE));
        if (a >= NVIC_BASE && a < NVIC_BASE + 0x400) return nvic.read((int) (a - NVIC_BASE));
        if (a >= SYS_BASE && a < SYS_BASE + 0x20) {
            return switch ((int) (a - SYS_BASE)) {
                case 0x00 -> (int) clockHz;
                case 0x04 -> (int) cycles;
                case 0x08 -> (int) (cycles >>> 32);
                case 0x0C -> (int) Math.round(vdd * 1000);
                case 0x10 -> primask;
                default -> 0;
            };
        }
        return 0;
    }

    /** Write a 32-bit register; {@code mask} selects the bytes actually written. */
    public void writeRegister(long a, int value, int mask) {
        if (a >= GPIO_BASE && a < GPIO_BASE + 3 * 0x400) gpio[(int) ((a - GPIO_BASE) / 0x400)].write((int) ((a - GPIO_BASE) % 0x400), value, mask);
        else if (a >= TIM_BASE && a < TIM_BASE + 4 * 0x400) tim[(int) ((a - TIM_BASE) / 0x400)].write((int) ((a - TIM_BASE) % 0x400), value, mask);
        else if (a >= EXTI_BASE && a < EXTI_BASE + 0x20) exti.write((int) (a - EXTI_BASE), value, mask);
        else if (a >= NVIC_BASE && a < NVIC_BASE + 0x400) nvic.write((int) (a - NVIC_BASE), value, mask);
        else if (a == SYS_BASE + 0x10) primask = merge(primask, value, mask) & 1;
    }

    static int merge(int old, int value, int mask) { return (old & ~mask) | (value & mask); }

    // ================================================================== GPIO

    final class Gpio {
        final int port;
        int dir, out, in, pupd;

        Gpio(int port) { this.port = port; }

        boolean isOutput(int bit) { return (dir >> bit & 1) == 1; }
        int pull(int bit) { return pupd >> (2 * bit) & 3; }

        int read(int off) {
            return switch (off) {
                case 0x00 -> dir;
                case 0x04 -> out;
                case 0x08 -> { checkFloatingRead(port); yield in; }
                case 0x0C -> pupd;
                default -> 0;
            };
        }

        void write(int off, int v, int mask) {
            int oldDir = dir, oldOut = out, oldPupd = pupd;
            switch (off) {
                case 0x00 -> dir = merge(dir, v, mask) & 0xFFFF;
                case 0x04 -> out = merge(out, v, mask) & 0xFFFF;
                case 0x0C -> pupd = merge(pupd, v, mask);
                case 0x10 -> out |= (v & mask) & 0xFFFF;          // SET: write 1 to set (atomic)
                case 0x14 -> out &= ~((v & mask) & 0xFFFF);       // CLR: write 1 to clear (atomic)
                default -> { }
            }
            int changed = (oldDir ^ dir) | ((oldOut ^ out) & dir);
            for (int b = 0; b < 16; b++) {
                boolean pullChanged = ((oldPupd ^ pupd) >> (2 * b) & 3) != 0;
                if ((changed >> b & 1) == 1 || (pullChanged && !isOutput(b))) notifyPin(port * 16 + b);
            }
        }
    }

    // ================================================================== EXTI

    final class Exti {
        int imr, rtsr, ftsr, pr, portsel;

        int read(int off) {
            return switch (off) {
                case 0x00 -> imr;
                case 0x04 -> rtsr;
                case 0x08 -> ftsr;
                case 0x0C -> pr;
                case 0x10 -> portsel;
                default -> 0;
            };
        }

        void write(int off, int v, int mask) {
            switch (off) {
                case 0x00 -> imr = merge(imr, v, mask) & 0xFFFF;
                case 0x04 -> rtsr = merge(rtsr, v, mask) & 0xFFFF;
                case 0x08 -> ftsr = merge(ftsr, v, mask) & 0xFFFF;
                case 0x0C -> pr &= ~(v & mask);                    // write 1 to clear
                case 0x10 -> portsel = merge(portsel, v, mask);
                default -> { }
            }
        }

        void edge(int pin, boolean rising) {
            int line = pin % 16, port = pin / 16;
            int sel = line < 16 ? (portsel >> (2 * line)) & 3 : 0;
            if (sel != port) return;
            boolean trig = rising ? (rtsr >> line & 1) == 1 : (ftsr >> line & 1) == 1;
            if (!trig) return;
            pr |= 1 << line;
            log.add(timeNs(), name, SimEvent.Kind.PERIPHERAL, "EXTI line " + line + " " + (rising ? "rising" : "falling")
                    + " edge on " + pinName(pin));
        }

        boolean pending(Irq irq) {
            int lines = switch (irq) {
                case EXTI0 -> 1;
                case EXTI1 -> 2;
                case EXTI2 -> 4;
                case EXTI3 -> 8;
                default -> 0xFFF0;
            };
            return (pr & imr & lines) != 0;
        }
    }

    // ================================================================== NVIC

    final class Nvic {
        int en, swPend;
        final int[] prio = new int[32];
        final java.util.ArrayDeque<Irq> active = new java.util.ArrayDeque<>();

        int read(int off) {
            if (off == 0x000) return en;
            if (off == 0x100) {                                    // NVIC_PEND (0xE000E200)
                int p = 0;
                for (Irq i : Irq.values()) if (isPending(i)) p |= 1 << i.number();
                return p;
            }
            if (off == 0x200) {                                    // NVIC_ACTIVE (0xE000E300)
                int a = 0;
                for (Irq i : active) a |= 1 << i.number();
                return a;
            }
            if (off >= 0x300 && off < 0x300 + 32) {                // NVIC_PRIn (0xE000E400 + 4n), 1 byte per IRQ
                int base = off - 0x300;
                return (prio[base] & 0xFF) | (prio[base + 1] & 0xFF) << 8 | (prio[base + 2] & 0xFF) << 16 | (prio[base + 3] & 0xFF) << 24;
            }
            return 0;
        }

        void write(int off, int v, int mask) {
            if (off == 0x000) en = merge(en, v, mask);
            else if (off == 0x100) swPend |= v & mask;             // write 1 to set pending (software trigger)
            else if (off == 0x180) swPend &= ~(v & mask);          // NVIC_CLRPEND (0xE000E280)
            else if (off >= 0x300 && off < 0x300 + 32) {
                int base = off - 0x300;
                for (int k = 0; k < 4; k++) {
                    if ((mask >>> (8 * k) & 0xFF) != 0) prio[base + k] = (v >>> (8 * k)) & 0x0F;
                }
            }
        }

        boolean isPending(Irq i) { return (swPend >> i.number() & 1) == 1 || peripheralPending(i); }

        int currentPriority() { return active.isEmpty() ? Integer.MAX_VALUE : prio[active.peek().number()]; }

        Irq next() {
            Irq best = null;
            int bp = currentPriority();
            for (Irq i : Irq.values()) {
                if ((en >> i.number() & 1) == 0 || !isPending(i) || active.contains(i)) continue;
                int p = prio[i.number()];
                if (p < bp) { best = i; bp = p; }
            }
            return best;
        }

        void enter(Irq i) {
            swPend &= ~(1 << i.number());
            active.push(i);
        }

        void exit(Irq i) { active.remove(i); }

        int activeDepth() { return active.size(); }
    }

    // ================================================================== Timers

    final class Timer {
        final int index;
        int ctrl, psc, arr = 0xFFFF, ccr1, sr;
        long baseCycle;     // cycle where counting (re)started at baseCount
        long baseCount;
        long lastEvent = -1;
        boolean lastPwm;

        Timer(int index) { this.index = index; }

        int pin() { return TIMER_PIN[index]; }
        boolean enabled() { return (ctrl & 1) != 0; }
        boolean pwmEnabled() { return enabled() && (ctrl & 0x8) != 0; }
        long period() { return (psc + 1L); }

        int count(long c) {
            if (!enabled()) return (int) baseCount;
            long ticks = (c - baseCycle) / period();
            return (int) ((baseCount + ticks) % (arr + 1L));
        }

        boolean pwmLevel(long c) {
            if (!pwmEnabled()) return false;
            return count(c) < ccr1;
        }

        void rebase() {
            baseCount = count(cycles);
            baseCycle = cycles;
            lastEvent = cycles;
        }

        int read(int off) {
            return switch (off) {
                case 0x00 -> ctrl;
                case 0x04 -> psc;
                case 0x08 -> arr;
                case 0x0C -> count(cycles);
                case 0x10 -> ccr1;
                case 0x14 -> sr;
                default -> 0;
            };
        }

        void write(int off, int v, int mask) {
            boolean wasPwm = pwmLevel(cycles);
            rebase();
            switch (off) {
                case 0x00 -> {
                    boolean wasOn = enabled();
                    ctrl = merge(ctrl, v, mask) & 0x7F;
                    if (enabled() && !wasOn) {
                        baseCycle = cycles;
                        lastEvent = cycles;
                        log.add(timeNs(), name, SimEvent.Kind.PERIPHERAL, "TIM" + index + " started");
                    }
                }
                case 0x04 -> psc = merge(psc, v, mask) & 0xFFFF;
                case 0x08 -> arr = merge(arr, v, mask) & 0xFFFF;
                case 0x0C -> baseCount = merge((int) baseCount, v, mask) & 0xFFFF;
                case 0x10 -> ccr1 = merge(ccr1, v, mask) & 0x1FFFF;
                case 0x14 -> sr &= ~(v & mask);                    // write 1 to clear
                default -> { }
            }
            if (baseCount > arr) baseCount = 0;
            boolean nowPwm = pwmLevel(cycles);
            if (nowPwm != wasPwm || off == 0x00) notifyPin(pin());
            lastPwm = nowPwm;
        }

        /** Cycle of the next overflow or compare event strictly after the last processed one. */
        long nextEventCycle() {
            if (!enabled()) return Long.MAX_VALUE;
            long p = period(), m = arr + 1L;
            // tick k (k ≥ 1) starts at baseCycle + k·p with count (baseCount + k) mod m
            long kMin = Math.max(1, Math.floorDiv(lastEvent - baseCycle, p) + 1);
            long c0 = (baseCount + kMin) % m;
            long toZero = (m - c0) % m;
            long toCompare = ccr1 < m ? (ccr1 - c0 + m) % m : Long.MAX_VALUE;
            return baseCycle + (kMin + Math.min(toZero, toCompare)) * p;
        }

        void handleEvent(long cycle) {
            lastEvent = cycle;
            int cnt = count(cycle);
            if (cnt == 0) {
                sr |= 1;   // UIF
            }
            if (ccr1 <= arr && cnt == ccr1 && (ctrl & 0x20) == 0) sr |= 2;   // CC1IF (compare mode)
            boolean lvl = pwmLevel(cycle);
            if (lvl != lastPwm) {
                lastPwm = lvl;
                notifyPin(pin());
            }
        }

        boolean irqPending() {
            return ((sr & 1) != 0 && (ctrl & 2) != 0) || ((sr & 2) != 0 && (ctrl & 4) != 0);
        }

        /** Input capture on the channel pin (CTRL.IC1EN = bit5, CTRL.ICPOL = bit6: 0 rising, 1 falling). */
        void captureEdge(boolean rising) {
            if (!enabled() || (ctrl & 0x20) == 0) return;
            boolean wantRising = (ctrl & 0x40) == 0;
            if (rising != wantRising) return;
            ccr1 = count(cycles);
            sr |= 2;
        }

    }
}
