package com.embedlab.circuit.api;

/** Schematic grid constants. */
public final class Grid {
    private Grid() {}

    public static final int SIZE = 20;

    public static int snap(double v) { return (int) Math.round(v / SIZE) * SIZE; }
}
