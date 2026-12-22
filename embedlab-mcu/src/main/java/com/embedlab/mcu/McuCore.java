package com.embedlab.mcu;

import com.embedlab.core.EventLog;

import java.util.List;

/**
 * What the C interpreter needs from a microcontroller model: memory, a cycle clock that advances peripherals, and
 * interrupts. Implemented by {@link ArduinoMcu} (ESP32 DevKit, Arduino Uno) and the LPC2148 model.
 */
public interface McuCore extends Bus {

    String name();
    long clockHz();
    double vdd();
    MemoryMap memory();

    long cycles();
    default long timeNs() { return cyclesToNs(cycles()); }
    default long cyclesToNs(long c) { return (long) Math.floor(c * 1e9 / clockHz()); }
    default long nsToCycles(long ns) { return (long) Math.ceil(ns * (clockHz() / 1e9)); }

    /** Advance the cycle counter, processing every peripheral event in time order. */
    void advanceTo(long cycle);
    default void tick(long n) { if (n > 0) advanceTo(cycles() + n); }
    /** Cycle of the next internal peripheral event, or {@link Long#MAX_VALUE}. */
    long nextPeripheralEventCycle();

    /** Read memory or registers for display without side effects. */
    long peek(long address, int size);
    /** Loader access to the read-only data area (string literals, constant tables). */
    void loadFlash(long address, byte[] data);

    /** The interrupt that should run now (respecting priorities and the global enable), or null. */
    Irq pendingInterrupt();
    void enterInterrupt(Irq irq);
    void exitInterrupt(Irq irq);
    /** An interrupt fired but nothing handles it: switch it off so the program does not lock up. */
    void disableInterrupt(Irq irq);
    boolean inInterrupt();
    int interruptCount();
    void setGlobalInterrupts(boolean enabled);
    boolean globalInterruptsEnabled();
    /** Approximate CPU cycles to enter / leave an interrupt handler (shown as timing assumptions). */
    int irqEntryCycles();
    int irqExitCycles();

    /** Called when an output pin changes so the circuit can be solved at the exact time. Pin -1 = reset request. */
    interface PinListener { void pinChanged(int pin, long cycle); }
    void setPinListener(PinListener l);

    EventLog log();
    List<String> drainWarnings();

    /** Register description for a word address (register-level targets), or null. */
    default RegisterDef registerAt(long wordAddress) { return null; }
}
