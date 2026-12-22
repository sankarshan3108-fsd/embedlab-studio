package com.embedlab.core;

/**
 * How a device pin presents itself electrically to the circuit.
 * Boards (ESP32, Uno, LPC2148, FPGA) and digital ICs report one of these per pin so the DC solver can model them.
 */
public record PinDrive(Mode mode, double voltage, double resistance) {

    public enum Mode {
        /** Push-pull output driving {@code voltage} through {@code resistance}. */
        DRIVE,
        /** Input / tri-state: very high impedance. */
        HIGH_Z,
        /** Input with an internal pull-up of {@code resistance} to {@code voltage}. */
        PULL_UP,
        /** Input with an internal pull-down of {@code resistance} to ground. */
        PULL_DOWN,
        /** Open-drain output currently pulling low through {@code resistance}. */
        OPEN_DRAIN_LOW
    }

    /** Typical MCU output resistance (~25 Ω: about 0.5 V drop at 20 mA). */
    public static final double OUTPUT_R = 25.0;
    /** Typical internal pull resistor (~40 kΩ). */
    public static final double PULL_R = 40_000.0;

    public static final PinDrive HIGHZ = new PinDrive(Mode.HIGH_Z, 0, Double.POSITIVE_INFINITY);

    public static PinDrive high(double vdd) { return new PinDrive(Mode.DRIVE, vdd, OUTPUT_R); }
    public static PinDrive low() { return new PinDrive(Mode.DRIVE, 0, OUTPUT_R); }
    public static PinDrive level(boolean high, double vdd) { return high ? high(vdd) : low(); }
    public static PinDrive analog(double v) { return new PinDrive(Mode.DRIVE, v, OUTPUT_R); }
    public static PinDrive pullUp(double vdd) { return new PinDrive(Mode.PULL_UP, vdd, PULL_R); }
    public static PinDrive pullUp(double vdd, double r) { return new PinDrive(Mode.PULL_UP, vdd, r); }
    public static PinDrive pullDown() { return new PinDrive(Mode.PULL_DOWN, 0, PULL_R); }
    public static PinDrive openDrainLow() { return new PinDrive(Mode.OPEN_DRAIN_LOW, 0, OUTPUT_R); }

    public boolean isDriving() { return mode == Mode.DRIVE || mode == Mode.OPEN_DRAIN_LOW; }
}
