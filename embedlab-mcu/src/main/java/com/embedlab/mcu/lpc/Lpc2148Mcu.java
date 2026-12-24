package com.embedlab.mcu.lpc;

import com.embedlab.core.EventLog;
import com.embedlab.core.PinDrive;
import com.embedlab.core.SimEvent;
import com.embedlab.mcu.AbstractMcu;
import com.embedlab.mcu.Irq;
import com.embedlab.mcu.MemoryMap;
import com.embedlab.mcu.RegisterDef;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * NXP LPC2148 (ARM7TDMI-S) peripherals as the 25CS211 experiments use them, at the addresses of UM10139:
 * pin connect block (PINSEL0/1/2), legacy GPIO ports 0 and 1 (IOPIN/IOSET/IODIR/IOCLR), external interrupts
 * (EXTINT/EXTMODE/EXTPOLAR, EINT0 on P0.1 or P0.16) and the vectored interrupt controller (VIC). UART0 (U0THR/U0LSR)
 * carries printf output. The same model serves register-level C (interpreter) and ARM assembly (ARM7TDMI core).
 */
public final class Lpc2148Mcu extends AbstractMcu {

    public static final long CCLK = 60_000_000L;                       // 12 MHz crystal × PLL 5 (Keil startup default)
    public static final MemoryMap MAP = new MemoryMap(0x4000_0000L, 32 * 1024, 0x0000_0000L, 512 * 1024, 0xE000_0000L);

    // ---- register addresses (UM10139)
    public static final long PINSEL0 = 0xE002C000L, PINSEL1 = 0xE002C004L, PINSEL2 = 0xE002C014L;
    public static final long IOPIN0 = 0xE0028000L, IOSET0 = 0xE0028004L, IODIR0 = 0xE0028008L, IOCLR0 = 0xE002800CL;
    public static final long IOPIN1 = 0xE0028010L, IOSET1 = 0xE0028014L, IODIR1 = 0xE0028018L, IOCLR1 = 0xE002801CL;
    public static final long EXTINT = 0xE01FC140L, INTWAKE = 0xE01FC144L, EXTMODE = 0xE01FC148L, EXTPOLAR = 0xE01FC14CL;
    public static final long VIC = 0xFFFFF000L;
    public static final long VICIRQStatus = VIC, VICFIQStatus = VIC + 0x4, VICRawIntr = VIC + 0x8, VICIntSelect = VIC + 0xC,
            VICIntEnable = VIC + 0x10, VICIntEnClr = VIC + 0x14, VICSoftInt = VIC + 0x18, VICSoftIntClear = VIC + 0x1C,
            VICProtection = VIC + 0x20, VICVectAddr = VIC + 0x30, VICDefVectAddr = VIC + 0x34, VICVectAddr0 = VIC + 0x100,
            VICVectCntl0 = VIC + 0x200;
    public static final long U0RBR = 0xE000C000L, U0THR = 0xE000C000L, U0LSR = 0xE000C014L;
    public static final int CH_EINT0 = 14, CH_EINT1 = 15, CH_EINT2 = 16, CH_EINT3 = 17;

    /** Pin index = port × 32 + bit (P0.0 … P0.31 → 0 … 31, P1.16 … P1.31 → 48 … 63). */
    public static boolean exists(int pin) { return (pin >= 0 && pin <= 31 && pin != 24) || (pin >= 48 && pin <= 63); }
    public static String pinName(int pin) { return "P" + (pin / 32) + "." + (pin % 32); }

    private final int[] pinsel = new int[3];
    private final int[] dir = new int[2], out = new int[2];
    private final double[] inVolts = new double[64];
    private final boolean[] inFloating = new boolean[64];
    private int extint, extmode, extpolar;
    private final boolean[] eintLevelPrev = {true, true, true, true};
    private int vicSelect, vicEnable, vicSoft, vicDefVect, vicProtection;
    private final int[] vectAddr = new int[16], vectCntl = new int[16];
    /** VIC slots (or -1 = default vector) currently being serviced, innermost last; popped by a write to VICVectAddr. */
    private final List<Integer> inService = new ArrayList<>();
    private int currentVectAddr;
    private boolean irqDisabledByCpu;
    /** Function addresses → handler names (register-level C: VICVectAddrN = (unsigned)handler). */
    private final Map<Long, String> handlerNames = new HashMap<>();
    private UartListener uartListener;
    private long ackWarnings;

    public interface UartListener { void transmitted(int value, long cycle); }

    public Lpc2148Mcu(String name, EventLog log) {
        super(name, CCLK, 3.3, MAP, log);
        for (int i = 0; i < 64; i++) { inVolts[i] = 3.3; inFloating[i] = true; }
    }

    public void setUartListener(UartListener l) { uartListener = l; }
    public void setHandlerNames(Map<Long, String> m) { handlerNames.clear(); handlerNames.putAll(m); }

    /** The ARM core's I bit (CPSR): IRQs are held off while it is set. */
    public void setCpuIrqDisabled(boolean disabled) { irqDisabledByCpu = disabled; }

    // ================================================================== pins

    /** Function of a pin selected in PINSEL: 0 = GPIO. */
    public int pinFunction(int pin) {
        if (pin < 16) return (pinsel[0] >>> (pin * 2)) & 3;
        if (pin < 32) return (pinsel[1] >>> ((pin - 16) * 2)) & 3;
        // P1.16–P1.25: GPIO unless PINSEL2 bit 2 (trace) / bit 3 (debug) are set — always GPIO here
        return 0;
    }

    private boolean isGpio(int pin) { return pinFunction(pin) == 0; }
    private boolean isOutput(int pin) { return ((dir[pin / 32] >>> (pin % 32)) & 1) == 1; }
    private boolean latch(int pin) { return ((out[pin / 32] >>> (pin % 32)) & 1) == 1; }

    /** How the chip drives a pin now (GPIO outputs drive; inputs have the weak internal pull-up, except P0.2/P0.3 (I2C) and P0.31). */
    public PinDrive pinDrive(int pin) {
        if (!exists(pin)) return PinDrive.HIGHZ;
        if (isGpio(pin) && isOutput(pin)) return new PinDrive(PinDrive.Mode.DRIVE, latch(pin) ? 3.3 : 0.0, 60);
        if (pin == 2 || pin == 3 || pin == 31) return PinDrive.HIGHZ;
        return PinDrive.pullUp(3.3, 60_000);
    }

    public void sampleInput(int pin, double volts, boolean floating) {
        if (!exists(pin)) return;
        inVolts[pin] = volts;
        inFloating[pin] = floating;
        updateExternalInterrupts();
    }

    /** Logic level the chip reads (VIH 2.0 V, VIL 0.8 V; floating inputs read their pull-up). */
    public boolean inputHigh(int pin) {
        if (isGpio(pin) && isOutput(pin)) return latch(pin);
        return inFloating[pin] ? pin != 2 && pin != 3 : inVolts[pin] >= 1.65;
    }

    private int portPins(int port) {
        int v = 0;
        for (int b = 0; b < 32; b++) {
            int p = port * 32 + b;
            if (exists(p) && inputHigh(p)) v |= 1 << b;
        }
        return v;
    }

    // ================================================================== external interrupts

    /** EINT0 is on P0.1 (PINSEL0[3:2] = 11) or P0.16 (PINSEL1[1:0] = 01). */
    private int eint0Pin() {
        if (pinFunction(16) == 1) return 16;
        if (pinFunction(1) == 3) return 1;
        return -1;
    }

    private void updateExternalInterrupts() {
        int p = eint0Pin();
        if (p < 0) return;
        boolean high = inFloating[p] ? true : inVolts[p] >= 1.65;
        boolean edge = (extmode & 1) != 0, rising = (extpolar & 1) != 0;
        boolean prev = eintLevelPrev[0];
        eintLevelPrev[0] = high;
        boolean fire = edge ? (rising ? !prev && high : prev && !high) : (rising == high);
        if (fire && (extint & 1) == 0) {
            extint |= 1;
            log.add(timeNs(), name, SimEvent.Kind.INTERRUPT, "EINT0 flag set (" + pinName(p) + (edge ? (rising ? " rising edge" : " falling edge") : (rising ? " HIGH level" : " LOW level")) + ")");
            notifyPin(-2);                                // wake an idle CPU
        }
    }

    /** Level-sensitive EINT: the flag cannot be cleared while the level is still asserted. */
    private boolean eintLevelAsserted(int ch) {
        if (ch != 0 || (extmode & 1) != 0) return false;
        int p = eint0Pin();
        if (p < 0) return false;
        boolean high = inFloating[p] || inVolts[p] >= 1.65;
        return ((extpolar & 1) != 0) == high;
    }

    // ================================================================== VIC

    private int rawIntr() {
        int raw = vicSoft;
        if ((extint & 1) != 0) raw |= 1 << CH_EINT0;
        if ((extint & 2) != 0) raw |= 1 << CH_EINT1;
        if ((extint & 4) != 0) raw |= 1 << CH_EINT2;
        if ((extint & 8) != 0) raw |= 1 << CH_EINT3;
        return raw;
    }

    private int irqStatus() { return rawIntr() & vicEnable & ~vicSelect; }

    /** Highest-priority vectored slot (0 = highest) whose channel is pending, or -1 for the default vector, or -2 for none. */
    private int activeSlot() {
        int st = irqStatus();
        if (st == 0) return -2;
        for (int s = 0; s < 16; s++) {
            int c = vectCntl[s];
            if ((c & 0x20) != 0 && (st & (1 << (c & 0x1F))) != 0) return s;
        }
        return -1;
    }

    private static int prio(int slot) { return slot == -1 ? 16 : slot; }

    /** True when the VIC asserts nIRQ to the core (a pending source with higher priority than the one in service). */
    public boolean irqLine() {
        int s = activeSlot();
        if (s == -2) return false;
        return inService.isEmpty() || prio(s) < prio(inService.get(inService.size() - 1));
    }

    /** What reading VICVectAddr returns: the active slot's handler address (latched for the ISR). */
    public int vectorAddress() {
        int s = activeSlot();
        return s >= 0 ? vectAddr[s] : vicDefVect;
    }

    /** IRQ entry: latch the vector and mark the slot in service (the core reads VICVectAddr at its IRQ vector). */
    public int acknowledgeIrq() {
        int s = activeSlot();
        if (s == -2) return vicDefVect;
        inService.add(s);
        currentVectAddr = s >= 0 ? vectAddr[s] : vicDefVect;
        irqCount++;
        return currentVectAddr;
    }

    /** The slot in service has finished (software wrote VICVectAddr). */
    private void endOfInterrupt() {
        if (!inService.isEmpty()) inService.remove(inService.size() - 1);
        currentVectAddr = 0;
    }

    public boolean vicInService() { return !inService.isEmpty(); }

    // ---- interpreter interrupt interface (register-level C)

    @Override public Irq pendingInterrupt() {
        if (!globalIrq || irqDisabledByCpu || !irqLine()) return null;
        int s = activeSlot();
        int addr = s >= 0 ? vectAddr[s] : vicDefVect;
        String handler = handlerNames.get((long) addr);
        int ch = s >= 0 ? vectCntl[s] & 0x1F : -1;
        String src = ch == CH_EINT0 ? "EINT0" : ch >= 0 ? "VIC channel " + ch : "default vector";
        return new Irq(s >= 0 ? s : 16, src + " → " + (handler == null ? String.format("0x%08X", addr) : handler), prio(s), null,
                handler == null ? "?" + addr : handler, -1);
    }

    @Override protected void acknowledge(Irq irq) { acknowledgeIrq(); }

    @Override public void exitInterrupt(Irq irq) {
        super.exitInterrupt(irq);
        if (!inService.isEmpty() && inService.size() > active.size()) {
            if (ackWarnings++ == 0)
                warn(name + ": the IRQ handler returned without writing VICVectAddr = 0 — the VIC now blocks every IRQ of equal or lower "
                        + "priority. End each handler with VICVectAddr = 0x00;");
        }
    }

    @Override public void disableInterrupt(Irq irq) {
        if (irq.id() < 16) vicEnable &= ~(1 << (vectCntl[irq.id()] & 0x1F));
        endOfInterrupt();
    }

    @Override public int irqEntryCycles() { return 30; }              // exception entry + LDR PC,[PC,#-0xFF0] + register stacking
    @Override public int irqExitCycles() { return 20; }

    /**
     * Auto vector table (teaching aid): installs a handler for EINT0 as a startup file / the student's setup code would —
     * P0.16 = EINT0, slot 0 = channel 14, VICIntEnable bit 14.
     */
    public void autoVectorEint0(long handlerAddress) {
        pinsel[1] = (pinsel[1] & ~3) | 1;
        vectAddr[0] = (int) handlerAddress;
        vectCntl[0] = 0x20 | CH_EINT0;
        vicEnable |= 1 << CH_EINT0;
        log.add(timeNs(), name, SimEvent.Kind.PERIPHERAL, "Auto vector table: P0.16 = EINT0, VICVectAddr0 = handler, VICVectCntl0 = 0x2E, VICIntEnable |= 1<<14");
    }

    // ================================================================== memory-mapped registers

    @Override protected long readPeripheral(long a, int size) {
        long w = a & ~3L;
        int sh = (int) (a - w) * 8;
        long v = readWord(w) & 0xFFFFFFFFL;
        long mask = size >= 4 ? 0xFFFFFFFFL : (1L << (size * 8)) - 1;
        return (v >>> sh) & mask;
    }

    private int readWord(long a) {
        if (a == PINSEL0) return pinsel[0];
        if (a == PINSEL1) return pinsel[1];
        if (a == PINSEL2) return pinsel[2];
        if (a == IOPIN0) return portPins(0);
        if (a == IOSET0) return out[0];
        if (a == IODIR0) return dir[0];
        if (a == IOCLR0) return 0;
        if (a == IOPIN1) return portPins(1);
        if (a == IOSET1) return out[1];
        if (a == IODIR1) return dir[1];
        if (a == IOCLR1) return 0;
        if (a == EXTINT) return extint;
        if (a == INTWAKE) return 0;
        if (a == EXTMODE) return extmode;
        if (a == EXTPOLAR) return extpolar;
        if (a == VICIRQStatus) return irqStatus();
        if (a == VICFIQStatus) return rawIntr() & vicEnable & vicSelect;
        if (a == VICRawIntr) return rawIntr();
        if (a == VICIntSelect) return vicSelect;
        if (a == VICIntEnable) return vicEnable;
        if (a == VICSoftInt) return vicSoft;
        if (a == VICProtection) return vicProtection;
        if (a == VICVectAddr) return inService.isEmpty() ? vectorAddress() : currentVectAddr;
        if (a == VICDefVectAddr) return vicDefVect;
        if (a >= VICVectAddr0 && a < VICVectAddr0 + 64) return vectAddr[(int) (a - VICVectAddr0) / 4];
        if (a >= VICVectCntl0 && a < VICVectCntl0 + 64) return vectCntl[(int) (a - VICVectCntl0) / 4];
        if (a == U0LSR) return 0x60;                                       // THRE | TEMT: transmitter always ready
        if (a == U0RBR) return 0;
        if (a >= 0xE0000000L && a < 0xE0200000L) return 0;               // other APB peripherals: read as zero
        throw new BusFault(a, "nothing is mapped here (" + mapDescription() + ")");
    }

    @Override protected void writePeripheral(long a, int size, long value) {
        long w = a & ~3L;
        int v;
        if (size < 4) {                                                   // byte/half-word writes merge into the word
            int sh = (int) (a - w) * 8;
            int mask = (int) (((1L << (size * 8)) - 1) << sh);
            int old = (w == IOSET0 || w == IOCLR0 || w == IOSET1 || w == IOCLR1 || w == EXTINT) ? 0 : readWord(w);
            v = (old & ~mask) | ((int) (value << sh) & mask);
        } else v = (int) value;
        writeWord(w, v);
    }

    private void writeWord(long a, int v) {
        if (a == PINSEL0) { pinsel[0] = v; outputsChanged(); updateExternalInterrupts(); return; }
        if (a == PINSEL1) { pinsel[1] = v; outputsChanged(); updateExternalInterrupts(); return; }
        if (a == PINSEL2) { pinsel[2] = v; return; }
        if (a == IOSET0) { setOut(0, out[0] | v); return; }
        if (a == IOCLR0) { setOut(0, out[0] & ~v); return; }
        if (a == IODIR0) { dir[0] = v; outputsChanged(); return; }
        if (a == IOPIN0) { setOut(0, v); return; }
        if (a == IOSET1) { setOut(1, out[1] | v); return; }
        if (a == IOCLR1) { setOut(1, out[1] & ~v); return; }
        if (a == IODIR1) { dir[1] = v; outputsChanged(); return; }
        if (a == IOPIN1) { setOut(1, v); return; }
        if (a == EXTINT) {
            for (int ch = 0; ch < 4; ch++) if ((v & (1 << ch)) != 0 && !eintLevelAsserted(ch)) extint &= ~(1 << ch);
            return;
        }
        if (a == INTWAKE) return;
        if (a == EXTMODE) { extmode = v & 0xF; return; }
        if (a == EXTPOLAR) { extpolar = v & 0xF; return; }
        if (a == VICIntSelect) { vicSelect = v; return; }
        if (a == VICIntEnable) { vicEnable |= v; notifyPin(-2); return; }
        if (a == VICIntEnClr) { vicEnable &= ~v; return; }
        if (a == VICSoftInt) { vicSoft |= v; notifyPin(-2); return; }
        if (a == VICSoftIntClear) { vicSoft &= ~v; return; }
        if (a == VICProtection) { vicProtection = v & 1; return; }
        if (a == VICVectAddr) { endOfInterrupt(); return; }
        if (a == VICDefVectAddr) { vicDefVect = v; return; }
        if (a >= VICVectAddr0 && a < VICVectAddr0 + 64) { vectAddr[(int) (a - VICVectAddr0) / 4] = v; return; }
        if (a >= VICVectCntl0 && a < VICVectCntl0 + 64) { vectCntl[(int) (a - VICVectCntl0) / 4] = v & 0x3F; return; }
        if (a == U0THR) { uartTransmit(v & 0xFF); return; }
        if (a >= 0xE0000000L && a < 0xE0200000L) {
            warn(String.format("%s: write to 0x%08X — that peripheral is not simulated (EmbedLab models GPIO, PINSEL, EXTINT, VIC and UART0 output).", name, a));
            return;
        }
        throw new BusFault(a, "nothing is mapped here (" + mapDescription() + ")");
    }

    private void setOut(int port, int v) {
        int changed = out[port] ^ v;
        out[port] = v;
        if ((changed & dir[port]) != 0) notifyPin(port * 32 + Integer.numberOfTrailingZeros(changed & dir[port]));
    }

    private void outputsChanged() { notifyPin(0); }

    public void uartTransmit(int b) {
        if (uartListener != null) uartListener.transmitted(b, cycles);
    }

    @Override protected String mapDescription() {
        return "LPC2148: flash 0x00000000–0x0007FFFF, SRAM 0x40000000–0x40007FFF, peripherals 0xE0000000–0xE01FFFFF, VIC 0xFFFFF000";
    }

    @Override public long read(long a, int size) {
        if (a >= VIC && a < VIC + 0x1000) return readPeripheral(a, size);
        return super.read(a, size);
    }

    @Override public void write(long a, int size, long value) {
        if (a >= VIC && a < VIC + 0x1000) { writePeripheral(a, size, value); return; }
        if (map.inFlash(a, size)) throw new BusFault(a, "flash (0x00000000–0x0007FFFF) is read-only while the program runs — put variables in SRAM at 0x40000000");
        super.write(a, size, value);
    }

    /** Loader / assembler access: code and constant data into flash. */
    public void loadImage(long address, byte[] data) {
        System.arraycopy(data, 0, flash, (int) address, Math.min(data.length, flash.length - (int) address));
    }

    // ================================================================== documentation

    @Override public RegisterDef registerAt(long wordAddress) {
        for (RegisterDef d : REGISTERS) if (d.address() == wordAddress) return d;
        if (wordAddress >= VICVectAddr0 && wordAddress < VICVectAddr0 + 64)
            return new RegisterDef("VICVectAddr" + (wordAddress - VICVectAddr0) / 4, wordAddress, RegisterDef.Access.RW, 0, "Handler address of vectored slot", List.of(), "VIC");
        if (wordAddress >= VICVectCntl0 && wordAddress < VICVectCntl0 + 64)
            return new RegisterDef("VICVectCntl" + (wordAddress - VICVectCntl0) / 4, wordAddress, RegisterDef.Access.RW, 0, "Slot control: bit 5 enable, bits 4:0 channel", List.of(), "VIC");
        return null;
    }

    public static final List<RegisterDef> REGISTERS = List.of(
            reg("PINSEL0", PINSEL0, RegisterDef.Access.RW, "Pin function select P0.0–P0.15 (2 bits per pin, 00 = GPIO)", "PINSEL"),
            reg("PINSEL1", PINSEL1, RegisterDef.Access.RW, "Pin function select P0.16–P0.31 (P0.16: 01 = EINT0)", "PINSEL"),
            reg("PINSEL2", PINSEL2, RegisterDef.Access.RW, "Port 1 debug/trace pins", "PINSEL"),
            reg("IOPIN0", IOPIN0, RegisterDef.Access.RW, "Port 0 pin levels (read) / output latch (write)", "GPIO"),
            reg("IOSET0", IOSET0, RegisterDef.Access.RW, "Port 0: write 1 → output HIGH; read = output latch", "GPIO"),
            reg("IODIR0", IODIR0, RegisterDef.Access.RW, "Port 0 direction, 1 = output", "GPIO"),
            reg("IOCLR0", IOCLR0, RegisterDef.Access.WO, "Port 0: write 1 → output LOW", "GPIO"),
            reg("IOPIN1", IOPIN1, RegisterDef.Access.RW, "Port 1 pin levels (P1.16–P1.31)", "GPIO"),
            reg("IOSET1", IOSET1, RegisterDef.Access.RW, "Port 1: write 1 → output HIGH", "GPIO"),
            reg("IODIR1", IODIR1, RegisterDef.Access.RW, "Port 1 direction, 1 = output", "GPIO"),
            reg("IOCLR1", IOCLR1, RegisterDef.Access.WO, "Port 1: write 1 → output LOW", "GPIO"),
            reg("EXTINT", EXTINT, RegisterDef.Access.W1C, "External interrupt flags EINT0–3 (write 1 to clear)", "SCB"),
            reg("INTWAKE", INTWAKE, RegisterDef.Access.RW, "Wake-up from power-down enables", "SCB"),
            reg("EXTMODE", EXTMODE, RegisterDef.Access.RW, "EINTn sensitivity: 0 = level, 1 = edge", "SCB"),
            reg("EXTPOLAR", EXTPOLAR, RegisterDef.Access.RW, "EINTn polarity: 0 = LOW level / falling, 1 = HIGH / rising", "SCB"),
            reg("VICIRQStatus", VICIRQStatus, RegisterDef.Access.RO, "Enabled IRQ sources that are pending", "VIC"),
            reg("VICFIQStatus", VICFIQStatus, RegisterDef.Access.RO, "Enabled FIQ sources that are pending", "VIC"),
            reg("VICRawIntr", VICRawIntr, RegisterDef.Access.RO, "All 32 interrupt request lines", "VIC"),
            reg("VICIntSelect", VICIntSelect, RegisterDef.Access.RW, "1 = FIQ, 0 = IRQ", "VIC"),
            reg("VICIntEnable", VICIntEnable, RegisterDef.Access.RW, "Write 1 to enable a channel (EINT0 = bit 14)", "VIC"),
            reg("VICIntEnClr", VICIntEnClr, RegisterDef.Access.WO, "Write 1 to disable a channel", "VIC"),
            reg("VICSoftInt", VICSoftInt, RegisterDef.Access.RW, "Force interrupt requests by software", "VIC"),
            reg("VICSoftIntClear", VICSoftIntClear, RegisterDef.Access.WO, "Clear software interrupt requests", "VIC"),
            reg("VICProtection", VICProtection, RegisterDef.Access.RW, "1 = VIC registers only in privileged modes", "VIC"),
            reg("VICVectAddr", VICVectAddr, RegisterDef.Access.RW, "Address of the active ISR (read in the IRQ vector); write 0 at the end of an ISR", "VIC"),
            reg("VICDefVectAddr", VICDefVectAddr, RegisterDef.Access.RW, "Handler for non-vectored IRQs", "VIC"),
            reg("U0THR", U0THR, RegisterDef.Access.WO, "UART0 transmit holding register", "UART0"),
            reg("U0LSR", U0LSR, RegisterDef.Access.RO, "UART0 line status (bit 5 THRE)", "UART0"));

    private static RegisterDef reg(String n, long a, RegisterDef.Access acc, String d, String periph) {
        return new RegisterDef(n, a, acc, 0, d, List.of(), periph);
    }

    /** lpc214x.h for register-level C: every register as a volatile 32-bit lvalue at its UM10139 address. */
    public static String header() {
        StringBuilder h = new StringBuilder("/* lpc214x.h — LPC2141/2/4/6/8 registers (NXP UM10139), as simulated by EmbedLab */\n#ifndef __LPC214x_H\n#define __LPC214x_H\n");
        for (RegisterDef d : REGISTERS) h.append(String.format("#define %-16s (*((volatile unsigned long *) 0x%08X))\n", d.name(), d.address()));
        for (int i = 0; i < 16; i++) {
            h.append(String.format("#define VICVectAddr%-5d (*((volatile unsigned long *) 0x%08X))\n", i, VICVectAddr0 + 4L * i));
            h.append(String.format("#define VICVectCntl%-5d (*((volatile unsigned long *) 0x%08X))\n", i, VICVectCntl0 + 4L * i));
        }
        h.append("#endif\n");
        return h.toString();
    }
}
