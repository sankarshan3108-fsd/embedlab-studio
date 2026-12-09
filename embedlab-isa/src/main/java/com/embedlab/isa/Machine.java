package com.embedlab.isa;

import com.embedlab.core.PinDrive;

import java.util.List;
import java.util.Set;

/**
 * A complete instruction-set simulator board core: CPU, memories, on-chip peripherals and I/O pins. Runs on the
 * simulation thread only; the board model calls {@link #run} up to the circuit's next event and re-solves the
 * circuit whenever an output pin changes.
 */
public interface Machine {

    enum Stop { LIMIT, PIN_CHANGE, BREAKPOINT, HALTED, FAULT }

    /** "8051" or "RV32I". */
    String isa();

    double clockHz();

    /** Oscillator clock periods since reset. */
    long clocks();

    default long timeNs() { return (long) Math.floor(clocks() * 1e9 / clockHz()); }

    default long nsToClocks(long ns) { return (long) Math.ceil(ns * clockHz() / 1e9); }

    void reset();

    // ---- pins

    int pinCount();

    String pinName(int i);

    PinDrive pinDrive(int i);

    /** Input level of a pin as the circuit sees it now. */
    void sampleInput(int i, double volts, boolean floating);

    // ---- execution

    /** Execute instructions until {@code clocks() >= limit}, an output pin changes, a breakpoint or a halt. */
    Stop run(long clockLimit);

    /** Execute exactly one instruction (or service one interrupt entry). */
    Stop step();

    void setBreakpoints(Set<Long> addresses);

    /** Program counter of the next instruction. */
    long pc();

    boolean halted();

    /** Why the machine stopped with {@link Stop#FAULT} (null otherwise). */
    String fault();

    IsaStats stats();

    // ---- inspection (UI)

    /** Registers worth showing, in display order. */
    List<RegisterView> registers();

    /** Named memory spaces (e.g. "CODE", "IRAM", "XRAM", "SFR" or "MEM"). */
    List<String> memorySpaces();

    int peek(String space, long address);

    /** Disassembly of the instruction at an address: text and length in bytes. */
    Disassembly disassemble(long address);

    record Disassembly(String text, int length) {}

    // ---- serial

    interface SerialListener { void transmitted(int port, int value, long clock); }

    void setSerialListener(SerialListener l);

    /** Actual baud rate of a serial port (0 if not set up). */
    double uartBaud(int port);

    /** Bytes arriving at a serial port from outside (Serial Monitor / stimulus), one frame apart. */
    void uartReceive(int port, byte[] data);

    /**
     * Statistics frozen when the program first reached its end (an endless self-loop such as SJMP $ or j ., or an exit
     * call) outside any interrupt handler; null while it has not. Used to compare runs fairly.
     */
    default IsaStats endStats() { return null; }

    /** Clocks at {@link #endStats()} time, or -1. */
    default long endClocks() { return -1; }

    /** Warnings produced since the last call (bad configuration, unsupported features). */
    List<String> drainWarnings();
}
