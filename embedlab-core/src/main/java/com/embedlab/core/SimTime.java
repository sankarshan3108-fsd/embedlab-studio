package com.embedlab.core;

/** Simulated time is kept as a {@code long} count of nanoseconds. */
public final class SimTime {
    public static final long NS = 1L;
    public static final long US = 1_000L;
    public static final long MS = 1_000_000L;
    public static final long S = 1_000_000_000L;

    private SimTime() {}

    public static long ofSeconds(double s) { return Math.round(s * S); }
    public static double toSeconds(long ns) { return ns / (double) S; }

    /** Compact human format such as "1.250 s", "35.000 ms", "58.30 µs". */
    public static String format(long ns) {
        double s = toSeconds(ns);
        double a = Math.abs(s);
        if (a >= 1) return String.format("%.3f s", s);
        if (a >= 1e-3) return String.format("%.3f ms", s * 1e3);
        if (a >= 1e-6) return String.format("%.2f µs", s * 1e6);
        return ns + " ns";
    }
}
