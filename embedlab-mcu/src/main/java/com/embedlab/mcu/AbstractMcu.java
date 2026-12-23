package com.embedlab.mcu;

import com.embedlab.core.EventLog;
import com.embedlab.core.SimEvent;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;

/**
 * Shared machinery of the MCU models: SRAM and flash arrays, the cycle counter with lazily evaluated peripherals,
 * warnings, the event log, the pin listener and interrupt bookkeeping.
 */
public abstract class AbstractMcu implements McuCore {

    /** A peripheral with timed events. */
    protected interface Periph {
        long nextEventCycle();
        void handleEvent(long cycle);
    }

    protected final String name;
    protected final long clockHz;
    protected final double vdd;
    protected final MemoryMap map;
    protected final EventLog log;
    protected final byte[] sram, flash;
    protected long cycles;
    protected final List<Periph> periphs = new ArrayList<>();
    protected final List<String> warnings = new ArrayList<>();
    protected PinListener pinListener = (p, c) -> { };
    protected final Deque<Irq> active = new ArrayDeque<>();
    protected boolean globalIrq = true;
    protected int irqCount;
    protected boolean peeking;

    protected AbstractMcu(String name, long clockHz, double vdd, MemoryMap map, EventLog log) {
        this.name = name;
        this.clockHz = clockHz;
        this.vdd = vdd;
        this.map = map;
        this.log = log == null ? new EventLog() : log;
        this.sram = new byte[(int) map.sramSize()];
        this.flash = new byte[(int) map.flashSize()];
    }

    @Override public String name() { return name; }
    @Override public long clockHz() { return clockHz; }
    @Override public double vdd() { return vdd; }
    @Override public MemoryMap memory() { return map; }
    @Override public long cycles() { return cycles; }
    @Override public EventLog log() { return log; }
    @Override public void setPinListener(PinListener l) { pinListener = l == null ? (p, c) -> { } : l; }
    @Override public int interruptCount() { return irqCount; }
    @Override public void setGlobalInterrupts(boolean enabled) { globalIrq = enabled; }
    @Override public boolean globalInterruptsEnabled() { return globalIrq; }
    @Override public boolean inInterrupt() { return !active.isEmpty(); }

    /** Cycle at which this MCU came out of reset (millis()/micros() count from here). */
    protected long bootCycle;

    /** After a reset the new MCU continues at the same point in time (its peripherals start from scratch). */
    public void continueAt(long cycle) { if (cycles == 0) { cycles = cycle; bootCycle = cycle; } }

    protected void warn(String msg) { if (!warnings.contains(msg)) warnings.add(msg); }

    @Override public List<String> drainWarnings() {
        List<String> w = List.copyOf(warnings);
        warnings.clear();
        return w;
    }

    protected void notifyPin(int pin) { pinListener.pinChanged(pin, cycles); }

    // ------------------------------------------------------------------ time

    @Override public void advanceTo(long target) {
        while (true) {
            long next = Long.MAX_VALUE;
            Periph np = null;
            for (Periph p : periphs) {
                long e = p.nextEventCycle();
                if (e < next) { next = e; np = p; }
            }
            if (np == null || next > target) break;
            cycles = Math.max(cycles, next);
            np.handleEvent(next);
        }
        cycles = Math.max(cycles, target);
    }

    @Override public long nextPeripheralEventCycle() {
        long next = Long.MAX_VALUE;
        for (Periph p : periphs) next = Math.min(next, p.nextEventCycle());
        return next;
    }

    // ------------------------------------------------------------------ interrupts

    @Override public void enterInterrupt(Irq irq) {
        active.push(irq);
        irqCount++;
        acknowledge(irq);
        log.add(timeNs(), name, SimEvent.Kind.INTERRUPT, "Enter " + irq.name() + " handler");
    }

    @Override public void exitInterrupt(Irq irq) {
        active.remove(irq);
        log.add(timeNs(), name, SimEvent.Kind.INTERRUPT, "Exit " + irq.name() + " handler");
    }

    /** Priority of the running handler (MAX_VALUE when none). */
    protected int currentPriority() { return active.isEmpty() ? Integer.MAX_VALUE : active.peek().priority(); }

    /** Clear the pending state of an interrupt when its handler starts (sources that auto-clear). */
    protected abstract void acknowledge(Irq irq);

    // ------------------------------------------------------------------ memory

    @Override public synchronized long peek(long address, int size) {
        peeking = true;
        try {
            return read(address, size);
        } finally {
            peeking = false;
        }
    }

    @Override public long read(long a, int size) {
        if (map.inSram(a, size)) return readBytes(sram, (int) (a - map.sramBase()), size);
        if (map.inFlash(a, size)) return readBytes(flash, (int) (a - map.flashBase()), size);
        return readPeripheral(a, size);
    }

    @Override public void write(long a, int size, long value) {
        if (map.inSram(a, size)) { writeBytes(sram, (int) (a - map.sramBase()), size, value); return; }
        if (map.inFlash(a, size)) throw new BusFault(a, "the read-only (flash) area cannot be written while the program runs");
        writePeripheral(a, size, value);
    }

    @Override public void loadFlash(long address, byte[] data) {
        System.arraycopy(data, 0, flash, (int) (address - map.flashBase()), Math.min(data.length, flash.length));
    }

    protected long readPeripheral(long a, int size) {
        throw new BusFault(a, "nothing is mapped here (" + mapDescription() + ")");
    }

    protected void writePeripheral(long a, int size, long value) {
        throw new BusFault(a, "nothing is mapped here (" + mapDescription() + ")");
    }

    protected String mapDescription() {
        return String.format("SRAM 0x%08X–0x%08X", map.sramBase(), map.sramEnd() - 1);
    }

    protected static long readBytes(byte[] m, int off, int size) {
        long v = 0;
        for (int i = size - 1; i >= 0; i--) v = (v << 8) | (m[off + i] & 0xFF);
        return v;
    }

    protected static void writeBytes(byte[] m, int off, int size, long v) {
        for (int i = 0; i < size; i++) { m[off + i] = (byte) v; v >>>= 8; }
    }
}
