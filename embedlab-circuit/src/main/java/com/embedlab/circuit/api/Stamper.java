package com.embedlab.circuit.api;

import com.embedlab.core.PinDrive;

/**
 * Modified-nodal-analysis stamping interface given to {@link ComponentModel#stamp}. Node 0 is ground.
 * Pins are addressed by name; the engine resolves them to nodes.
 */
public interface Stamper {

    /** Node index of one of this component's pins (0 = ground). */
    int node(String pin);

    /** A private internal node of this component (stable across solves). */
    int internalNode(String name);

    /** Conductance g (siemens) between nodes a and b. */
    void conductance(int a, int b, double g);

    default void resistor(int a, int b, double ohms) {
        conductance(a, b, 1.0 / Math.max(ohms, 1e-6));
    }

    default void resistor(String a, String b, double ohms) { resistor(node(a), node(b), ohms); }

    /** Independent current source: {@code amps} flow out of node {@code from}, through the source, into node {@code to}. */
    void currentSource(int from, int to, double amps);

    /** Ideal voltage source V(plus) − V(minus) = volts. Returns a branch handle for {@link SolutionView#branchCurrent}. */
    int voltageSource(int plus, int minus, double volts);

    /** Real voltage source (volts in series with ohms), stamped as its Norton equivalent. */
    default void thevenin(int plus, int minus, double volts, double ohms) {
        double g = 1.0 / Math.max(ohms, 1e-6);
        conductance(plus, minus, g);
        currentSource(minus, plus, volts * g);
    }

    /** Stamp a device pin drive (output, pull-up, pull-down, high-Z) relative to ground. */
    default void pinDrive(String pin, PinDrive d) {
        int n = node(pin);
        switch (d.mode()) {
            case DRIVE -> { thevenin(n, 0, d.voltage(), d.resistance()); markDriver(n, d.voltage()); }
            case PULL_UP -> thevenin(n, 0, d.voltage(), d.resistance());
            case PULL_DOWN -> resistor(n, 0, d.resistance());
            case OPEN_DRAIN_LOW -> { resistor(n, 0, d.resistance()); markDriver(n, 0); }
            case HIGH_Z -> { }
        }
    }

    /** Record that a push-pull driver tries to hold node n at volts (used for output-conflict detection). */
    void markDriver(int n, double volts);

    /** Seconds since the previous accepted solve (0 if time did not advance). Used by companion models. */
    double dt();
}
