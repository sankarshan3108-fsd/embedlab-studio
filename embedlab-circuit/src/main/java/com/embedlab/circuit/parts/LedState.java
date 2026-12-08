package com.embedlab.circuit.parts;

/** Read-only view of an LED model's light output (used by instruments, sweeps and tests). */
public interface LedState {
    /** Average forward current (A), exponentially averaged with τ = 20 ms (what the eye perceives). */
    double averageCurrent(long nowNs);

    /** Relative brightness 0..1 (average current / 20 mA, clamped). */
    double brightness(long nowNs);

    boolean burnt();
}
