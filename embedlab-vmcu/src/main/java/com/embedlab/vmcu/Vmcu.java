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
    public static final long ADC_BASE = 0x4001_2000L, DAC_BASE = 0x4000_7400L;
    public static final long[] UART_BASE = {0x4001_1000L, 0x4000_4400L};
    /** ADC channel pins: CH0–CH3 = PA0–PA3, CH4–CH7 = PC0–PC3. */
    public static final int[] ADC_PIN = {0, 1, 2, 3, 32, 33, 34, 35};
    public static final int DAC_PIN = 4;
    /** UART pins: UART0 TX PA9 / RX PA10, UART1 TX PB6 / RX PB7. */
    public static final int[] UART_TX_PIN = {9, 22}, UART_RX_PIN = {10, 23};
    /** ADC conversion: 14 ADC clocks at f_clk / 8. */
    public static final int ADC_CONVERSION_CYCLES = 112;

    /** Receives every byte a UART finishes transmitting (8N1 frame complete). */
    public interface UartListener { void transmitted(int port, int value, long cycle); }

    /** A peripheral with timed events. */
    interface Periph {
        long nextEventCycle();
        void handleEvent(long cycle);
    }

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
    final Adc adc = new Adc();
    final Dac dac = new Dac();
    final Uart[] uart = {new Uart(0), new Uart(1)};
    final Spi spi;
    final I2c i2c;
    final Can can;
    final Dma dma;
    final Wdt wdt;
    private final List<Periph> periphs;
    public static final int RESET_POR = 1, RESET_WDT = 2, RESET_SW = 4;
    private int resetCause;
    private int pendingReset;
    private final double[] pinVolts = new double[PINS];
    private UartListener uartListener = (p, v, c) -> { };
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

    public Vmcu(String name, long clockHz, double vdd, EventLog log) { this(name, clockHz, vdd, log, RESET_POR); }

    /** @param resetCause SYS_RSTCAUSE after this reset ({@link #RESET_POR}, {@link #RESET_WDT}, {@link #RESET_SW}). */
    public Vmcu(String name, long clockHz, double vdd, EventLog log, int resetCause) {
        if (clockHz < 1_000_000 || clockHz > 240_000_000) throw new IllegalArgumentException("VMCU clock must be 1–240 MHz");
        this.name = name;
        this.clockHz = clockHz;
        this.vdd = vdd;
        this.family = LogicFamily.forSupply(vdd);
        this.log = log == null ? new EventLog() : log;
        this.resetCause = resetCause;
        spi = new Spi(this);
        i2c = new I2c(this);
        can = new Can(this);
        dma = new Dma(this);
        wdt = new Wdt(this);
        periphs = List.of(tim[0], tim[1], tim[2], tim[3], adc, uart[0], uart[1], spi, i2c, can, dma, wdt);
    }

    // ------------------------------------------------------------------ helpers for the bus peripherals

    long cyc() { return cycles; }

    private long inputCycle = -1;

    /** The circuit solve that delivers the next sampleInput() calls happened at this cycle (may be earlier than now). */
    public void setInputTime(long cycle) { inputCycle = cycle; }

    /** Cycle at which the input edge being processed actually happened. */
    long edgeCycle() { return inputCycle >= 0 ? Math.min(inputCycle, cycles) : cycles; }
    boolean peeking() { return peeking; }
    void warn(String msg) { if (!warnings.contains(msg)) warnings.add(msg); }
    String mcuName() { return name; }
    boolean isFloating(int pin) { return floatingPin[pin]; }
    boolean uartTxSpace(int port) { return uart[port].txActive() && uart[port].txFifo.size() < 16; }
    boolean adcEocForDma() { return (adc.read(4) & 1) != 0; }
    boolean spiBusy() { return !spi.enabled() || spi.busy(); }

    /** A watchdog timeout or software reset: the board model restarts the MCU. The CPU yields at once. */
    void requestReset(int cause) {
        pendingReset = cause;
        pinListener.pinChanged(-1, cycles);
    }

    /** Non-zero (the cause) when a reset was requested and not yet performed by the board. */
    public int pendingReset() { return pendingReset; }

    public boolean watchdogRunning() { return wdt.running(); }

    /** After a reset the new MCU continues at the same point in time (its peripherals start from scratch). */
    public void continueAt(long cycle) { if (cycles == 0) cycles = cycle; }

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
            Periph np = null;
            for (Periph p : periphs) {
                long e = p.nextEventCycle();
                if (e < next) { next = e; np = p; }
            }
            if (np == null || next > targetCycle) break;
            cycles = Math.max(cycles, next);
            np.handleEvent(next);
        }
        cycles = Math.max(cycles, targetCycle);
    }

    public void tick(long n) { if (n > 0) advanceTo(cycles + n); }

    /** Cycle of the next internal peripheral event, or {@link Long#MAX_VALUE}. */
    public long nextPeripheralEventCycle() {
        long next = Long.MAX_VALUE;
        for (Periph p : periphs) next = Math.min(next, p.nextEventCycle());
        return next;
    }

    // ------------------------------------------------------------------ UART access

    public void setUartListener(UartListener l) { uartListener = l == null ? (p, v, c) -> { } : l; }

    /** Actual baud rate of a UART (0 if disabled): f_clk / (16 · (BAUD + 1)). */
    public double uartBaud(int port) {
        Uart u = uart[port];
        return (u.ctrl & 1) == 0 ? 0 : clockHz / (16.0 * (u.baud + 1));
    }

    /** Deliver bytes from outside (Serial Monitor, stimulus) to a UART's receiver, one frame time apart. */
    public void uartReceive(int port, byte[] data) { uart[port].inject(data); }

    // ------------------------------------------------------------------ pins

    /** Electrical behaviour of a pin for the circuit solver. */
    public PinDrive pinDrive(int pin) {
        Gpio g = gpio[pin / 16];
        int bit = pin % 16;
        for (Uart u : uart) {
            if (u.txPin == pin && u.txActive()) return PinDrive.level(u.txLevel(cycles), vdd);
            // an enabled receiver keeps its RX pin idle-high with an internal pull-up (no noise on an open input)
            if (u.rxPin == pin && u.rxActive() && !g.isOutput(bit)) return PinDrive.pullUp(vdd);
        }
        if (spi.enabled() && (pin == Spi.SCK || pin == Spi.MOSI)) return PinDrive.level(pin == Spi.SCK ? spi.sckLevel() : spi.mosiLevel(), vdd);
        if (i2c.enabled() && (pin == I2c.SCL || pin == I2c.SDA)) {
            boolean low = pin == I2c.SCL ? i2c.sclPulledLow() : i2c.sdaPulledLow();
            if (low) return PinDrive.openDrainLow();
            return g.pull(bit) == 1 ? PinDrive.pullUp(vdd) : PinDrive.HIGHZ;   // open drain: released = high impedance
        }
        if (can.enabled() && pin == Can.TX) return PinDrive.level(can.txPinLevel(), vdd);
        if (pin == DAC_PIN && (dac.ctrl & 1) != 0) return new PinDrive(PinDrive.Mode.DRIVE, dac.data / 1024.0 * vdd, 100);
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
        pinVolts[pin] = floating ? Double.NaN : volts;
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
        for (Uart u : uart) if (u.rxPin == pin) u.rxEdge(level);
        if (pin == Can.RX) can.rxEdge(level);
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
            case ADC -> adc.irqPending();
            case UART0 -> uart[0].irqPending();
            case UART1 -> uart[1].irqPending();
            case SPI0 -> spi.irqPending();
            case I2C0 -> i2c.irqPending();
            case CAN0 -> can.irqPending();
            case DMA -> dma.irqPending();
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
                || (a >= NVIC_BASE && a < NVIC_BASE + 0x400) || (a >= ADC_BASE && a < ADC_BASE + 0x20)
                || (a >= DAC_BASE && a < DAC_BASE + 0x10) || uartIndex(a) >= 0
                || (a >= Spi.BASE && a < Spi.BASE + 0x10) || (a >= I2c.BASE && a < I2c.BASE + 0x10)
                || (a >= Can.BASE && a < Can.BASE + 0x40) || (a >= Dma.BASE && a < Dma.BASE + 0x44) || (a >= Wdt.BASE && a < Wdt.BASE + 0x10);
    }

    private static int uartIndex(long a) {
        for (int i = 0; i < UART_BASE.length; i++) if (a >= UART_BASE[i] && a < UART_BASE[i] + 0x20) return i;
        return -1;
    }

    /** Read a 32-bit register by absolute address. */
    public int readRegister(long a) {
        if (a >= GPIO_BASE && a < GPIO_BASE + 3 * 0x400) return gpio[(int) ((a - GPIO_BASE) / 0x400)].read((int) ((a - GPIO_BASE) % 0x400));
        if (a >= TIM_BASE && a < TIM_BASE + 4 * 0x400) return tim[(int) ((a - TIM_BASE) / 0x400)].read((int) ((a - TIM_BASE) % 0x400));
        if (a >= EXTI_BASE && a < EXTI_BASE + 0x20) return exti.read((int) (a - EXTI_BASE));
        if (a >= NVIC_BASE && a < NVIC_BASE + 0x400) return nvic.read((int) (a - NVIC_BASE));
        if (a >= ADC_BASE && a < ADC_BASE + 0x20) return adc.read((int) (a - ADC_BASE));
        if (a >= DAC_BASE && a < DAC_BASE + 0x10) return a == DAC_BASE ? dac.ctrl : a == DAC_BASE + 4 ? dac.data : 0;
        int ui = uartIndex(a);
        if (ui >= 0) return uart[ui].read((int) (a - UART_BASE[ui]));
        if (a >= Spi.BASE && a < Spi.BASE + 0x10) return spi.read((int) (a - Spi.BASE));
        if (a >= I2c.BASE && a < I2c.BASE + 0x10) return i2c.read((int) (a - I2c.BASE));
        if (a >= Can.BASE && a < Can.BASE + 0x40) return can.read((int) (a - Can.BASE));
        if (a >= Dma.BASE && a < Dma.BASE + 0x44) return dma.read((int) (a - Dma.BASE));
        if (a >= Wdt.BASE && a < Wdt.BASE + 0x10) return wdt.read((int) (a - Wdt.BASE));
        if (a >= SYS_BASE && a < SYS_BASE + 0x20) {
            return switch ((int) (a - SYS_BASE)) {
                case 0x00 -> (int) clockHz;
                case 0x04 -> (int) cycles;
                case 0x08 -> (int) (cycles >>> 32);
                case 0x0C -> (int) Math.round(vdd * 1000);
                case 0x10 -> primask;
                case 0x14 -> resetCause;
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
        else if (a == SYS_BASE + 0x14) resetCause &= ~(value & mask);
        else if (a == SYS_BASE + 0x18) { if ((value & mask & 0xFFFF) == 0x5FA) requestReset(RESET_SW); }
        else if (a >= Spi.BASE && a < Spi.BASE + 0x10) spi.write((int) (a - Spi.BASE), value, mask);
        else if (a >= I2c.BASE && a < I2c.BASE + 0x10) i2c.write((int) (a - I2c.BASE), value, mask);
        else if (a >= Can.BASE && a < Can.BASE + 0x40) can.write((int) (a - Can.BASE), value, mask);
        else if (a >= Dma.BASE && a < Dma.BASE + 0x44) dma.write((int) (a - Dma.BASE), value, mask);
        else if (a >= Wdt.BASE && a < Wdt.BASE + 0x10) wdt.write((int) (a - Wdt.BASE), value, mask);
        else if (a >= ADC_BASE && a < ADC_BASE + 0x20) adc.write((int) (a - ADC_BASE), value, mask);
        else if (a == DAC_BASE) { dac.ctrl = merge(dac.ctrl, value, mask) & 1; notifyPin(DAC_PIN); }
        else if (a == DAC_BASE + 4) { dac.data = merge(dac.data, value, mask) & 0x3FF; notifyPin(DAC_PIN); }
        else {
            int ui = uartIndex(a);
            if (ui >= 0) uart[ui].write((int) (a - UART_BASE[ui]), value, mask);
        }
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

    final class Timer implements Periph {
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
        @Override public long nextEventCycle() {
            if (!enabled()) return Long.MAX_VALUE;
            long p = period(), m = arr + 1L;
            // tick k (k ≥ 1) starts at baseCycle + k·p with count (baseCount + k) mod m
            long kMin = Math.max(1, Math.floorDiv(lastEvent - baseCycle, p) + 1);
            long c0 = (baseCount + kMin) % m;
            long toZero = (m - c0) % m;
            long toCompare = ccr1 < m ? (ccr1 - c0 + m) % m : Long.MAX_VALUE;
            return baseCycle + (kMin + Math.min(toZero, toCompare)) * p;
        }

        @Override public void handleEvent(long cycle) {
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

    // ================================================================== ADC

    /** 12-bit SAR ADC: samples on START, result after {@link #ADC_CONVERSION_CYCLES}. */
    final class Adc implements Periph {
        int ctrl, stat, data;
        long doneAt = -1;
        double sampled;

        int read(int off) {
            return switch (off) {
                case 0x00 -> ctrl | (doneAt >= 0 ? 2 : 0);
                case 0x04 -> stat | (doneAt >= 0 ? 2 : 0);
                case 0x08 -> data;
                default -> 0;
            };
        }

        void write(int off, int v, int mask) {
            switch (off) {
                case 0x00 -> {
                    ctrl = merge(ctrl, v, mask) & 0x1FD;       // START (bit 1) is self-clearing
                    if ((v & mask & 2) != 0 && (ctrl & 1) != 0) start(cycles);
                }
                case 0x04 -> stat &= ~(v & mask & 1);           // EOC: write 1 to clear
                default -> { }
            }
        }

        void start(long at) {
            int ch = (ctrl >> 4) & 7;
            double v = pinVolts[ADC_PIN[ch]];
            if (Double.isNaN(v)) {                           // floating input: noise
                lfsr = (lfsr >>> 1) ^ (-(lfsr & 1) & 0xB400);
                v = (lfsr & 0xFFF) / 4096.0 * vdd;
            }
            sampled = v;
            doneAt = at + ADC_CONVERSION_CYCLES;
        }

        double vref() { return (ctrl & 0x100) != 0 ? 2.5 : vdd; }

        @Override public long nextEventCycle() { return doneAt >= 0 ? doneAt : Long.MAX_VALUE; }

        @Override public void handleEvent(long cycle) {
            long code = (long) Math.floor(sampled / vref() * 4096);
            data = (int) Math.max(0, Math.min(4095, code));
            stat |= 1;
            doneAt = -1;
            if ((ctrl & 4) != 0 && (ctrl & 1) != 0) start(cycle);   // continuous mode
        }

        boolean irqPending() { return (stat & 1) != 0 && (ctrl & 8) != 0; }
    }

    // ================================================================== DAC

    final class Dac {
        int ctrl, data;
    }

    // ================================================================== UART

    /**
     * UART with 16-byte FIFOs and 8N1 frames. Bit time = 16 · (BAUD + 1) cycles (baud = f_clk / (16 · (BAUD + 1))).
     * The TX pin shows the real waveform; the RX pin is decoded bit by bit, and bytes can also be injected.
     */
    final class Uart implements Periph {
        final int port, txPin, rxPin;
        int baud = 103, ctrl;
        boolean ore, fe;
        final java.util.ArrayDeque<Integer> txFifo = new java.util.ArrayDeque<>(), rxFifo = new java.util.ArrayDeque<>();
        int shifting = -1;
        long frameStart;
        int txBit;               // next bit boundary index 1..10
        boolean lastTx = true;
        final java.util.ArrayDeque<long[]> injected = new java.util.ArrayDeque<>();
        long lastArrival;
        boolean rxBusy;
        long rxStart;
        int rxIndex, rxByte;

        Uart(int port) {
            this.port = port;
            txPin = UART_TX_PIN[port];
            rxPin = UART_RX_PIN[port];
        }

        long bit() { return 16L * (baud + 1); }
        boolean txActive() { return (ctrl & 3) == 3; }
        boolean rxActive() { return (ctrl & 5) == 5; }

        boolean txLevel(long c) {
            if (shifting < 0) return true;
            long k = (c - frameStart) / bit();
            if (k <= 0) return false;
            if (k <= 8) return ((shifting >> (k - 1)) & 1) == 1;
            return true;
        }

        int read(int off) {
            return switch (off) {
                case 0x00 -> baud;
                case 0x04 -> ctrl;
                case 0x08 -> (txFifo.size() < 16 ? 1 : 0) | (shifting < 0 && txFifo.isEmpty() ? 2 : 0)
                        | (rxFifo.isEmpty() ? 0 : 4) | (ore ? 8 : 0) | (fe ? 16 : 0);
                case 0x0C -> rxFifo.isEmpty() || peeking ? (rxFifo.isEmpty() ? 0 : rxFifo.peek()) : rxFifo.poll();
                case 0x10 -> rxFifo.size() | (txFifo.size() << 8);
                default -> 0;
            };
        }

        void write(int off, int v, int mask) {
            switch (off) {
                case 0x00 -> baud = merge(baud, v, mask) & 0xFFFF;
                case 0x04 -> { ctrl = merge(ctrl, v, mask) & 0x1F; notifyPin(txPin); }
                case 0x08 -> { if ((v & mask & 8) != 0) ore = false; if ((v & mask & 16) != 0) fe = false; }
                case 0x0C -> {
                    if (!txActive()) {
                        warnings.add(name + " wrote UART" + port + "_DATA while the transmitter is off. Set EN and TXEN in UART"
                                + port + "_CTRL first (Serial.begin does this).");
                        return;
                    }
                    if (txFifo.size() >= 16) return;            // FIFO full: byte lost (software should check TXE)
                    txFifo.add(v & 0xFF);
                    if (shifting < 0) startNext(cycles);
                }
                default -> { }
            }
        }

        void startNext(long at) {
            Integer b = txFifo.poll();
            if (b == null) { shifting = -1; return; }
            shifting = b;
            frameStart = at;
            txBit = 1;
            changeTx(at);
        }

        private void changeTx(long at) {
            boolean lvl = txLevel(at);
            if (lvl != lastTx) { lastTx = lvl; notifyPin(txPin); }
        }

        void inject(byte[] data) {
            if (!rxActive()) {
                warnings.add(name + " UART" + port + " received data but its receiver is off (call Serial.begin or set EN|RXEN).");
                return;
            }
            for (byte d : data) {
                long arrival = Math.max(cycles, lastArrival) + 10 * bit();
                lastArrival = arrival;
                injected.add(new long[]{arrival, d & 0xFF});
            }
        }

        void rxEdge(boolean level) {
            if (!rxActive() || rxBusy || level) return;
            rxBusy = true;                                    // falling edge = start bit
            rxStart = edgeCycle();
            rxIndex = 0;
            rxByte = 0;
        }

        private long nextTx() { return shifting >= 0 ? frameStart + txBit * bit() : Long.MAX_VALUE; }
        private long nextRx() { return rxBusy ? rxStart + bit() / 2 + rxIndex * bit() : Long.MAX_VALUE; }
        private long nextInjected() { return injected.isEmpty() ? Long.MAX_VALUE : injected.peek()[0]; }

        @Override public long nextEventCycle() { return Math.min(nextTx(), Math.min(nextRx(), nextInjected())); }

        @Override public void handleEvent(long c) {
            if (nextTx() == c) {
                if (txBit >= 10) {
                    uartListener.transmitted(port, shifting, c);
                    shifting = -1;
                    startNext(c);
                    if (shifting < 0) changeTx(c);
                } else {
                    txBit++;
                    changeTx(c);
                }
            }
            if (nextInjected() == c) push((int) injected.poll()[1]);
            if (nextRx() == c) {
                boolean s = inputLevel(rxPin);
                if (rxIndex == 0) {
                    if (s) rxBusy = false;                    // glitch, not a start bit
                } else if (rxIndex <= 8) {
                    if (s) rxByte |= 1 << (rxIndex - 1);
                } else {
                    if (!s) fe = true; else push(rxByte);
                    rxBusy = false;
                }
                rxIndex++;
            }
        }

        private void push(int b) {
            if (rxFifo.size() >= 16) ore = true;
            else rxFifo.add(b);
        }

        boolean irqPending() {
            boolean rxne = !rxFifo.isEmpty() && (ctrl & 8) != 0;
            boolean txe = txFifo.size() < 16 && (ctrl & 16) != 0 && txActive();
            return rxne || txe;
        }
    }
}
