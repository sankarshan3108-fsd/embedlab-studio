package com.embedlab.instruments.signal;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * A recorded signal: a piecewise-constant (sample-and-hold) series of (time ns, value) points, stored only when the
 * value changes — exactly how the circuit solver produces it. Bounded: the oldest half is dropped when full.
 */
public final class Trace {

    public record Edge(long time, boolean rising) {}

    private final String name;
    private final String unit;
    private long[] t;
    private double[] v;
    private int n;
    private final int capacity;

    public Trace(String name, String unit) { this(name, unit, 400_000); }

    public Trace(String name, String unit, int capacity) {
        this.name = name;
        this.unit = unit;
        this.capacity = capacity;
        t = new long[1024];
        v = new double[1024];
    }

    public String name() { return name; }
    public String unit() { return unit; }
    public synchronized int size() { return n; }
    public synchronized long time(int i) { return t[i]; }
    public synchronized double value(int i) { return v[i]; }
    public synchronized long firstTime() { return n == 0 ? 0 : t[0]; }
    public synchronized long lastTime() { return n == 0 ? 0 : t[n - 1]; }

    /** Append a sample; ignored if the value did not change (within 0.1 mV) or time went backwards. */
    public synchronized void add(long time, double value) {
        if (Double.isNaN(value)) value = 0;
        if (n > 0) {
            if (time < t[n - 1]) return;
            if (Math.abs(v[n - 1] - value) < 1e-4) return;
            if (time == t[n - 1]) { v[n - 1] = value; return; }
        }
        if (n == t.length) {
            if (n >= capacity) {
                int drop = n / 2;
                System.arraycopy(t, drop, t, 0, n - drop);
                System.arraycopy(v, drop, v, 0, n - drop);
                n -= drop;
            } else {
                t = Arrays.copyOf(t, Math.min(capacity, n * 2));
                v = Arrays.copyOf(v, t.length);
            }
        }
        t[n] = time;
        v[n] = value;
        n++;
    }

    public synchronized void clear() { n = 0; }

    /** Value held at {@code time} (the last sample at or before it). */
    public synchronized double valueAt(long time) {
        if (n == 0) return Double.NaN;
        int i = index(time);
        return i < 0 ? v[0] : v[i];
    }

    /** Index of the last sample at or before time, or -1. */
    private int index(long time) {
        int lo = 0, hi = n - 1, ans = -1;
        while (lo <= hi) {
            int mid = (lo + hi) >>> 1;
            if (t[mid] <= time) { ans = mid; lo = mid + 1; } else hi = mid - 1;
        }
        return ans;
    }

    /** Edges crossing {@code threshold} in [from, to]. */
    public synchronized List<Edge> edges(double threshold, long from, long to) {
        List<Edge> out = new ArrayList<>();
        if (n == 0) return out;
        int i = Math.max(0, index(from));
        boolean high = v[i] > threshold;
        for (int k = i + 1; k < n && t[k] <= to; k++) {
            boolean h = v[k] > threshold;
            if (h != high && t[k] >= from) out.add(new Edge(t[k], h));
            high = h;
        }
        return out;
    }

    /** Times of the samples in [from, to], starting with the one holding at {@code from}. */
    public synchronized long[] windowTimes(long from, long to) {
        int i = Math.max(0, index(from));
        int j = i;
        while (j < n && t[j] <= to) j++;
        return Arrays.copyOfRange(t, i, j);
    }

    /** Values matching {@link #windowTimes}. */
    public synchronized double[] windowValues(long from, long to) {
        int i = Math.max(0, index(from));
        int j = i;
        while (j < n && t[j] <= to) j++;
        return Arrays.copyOfRange(v, i, j);
    }
}
