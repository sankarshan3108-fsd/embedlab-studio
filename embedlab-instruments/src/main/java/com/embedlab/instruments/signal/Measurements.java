package com.embedlab.instruments.signal;

import java.util.List;

/**
 * Automatic measurements over a time window of a recorded (sample-and-hold) signal:
 * Vpp, Vmin, Vmax, time-weighted Vavg and Vrms, frequency, period, duty cycle and rise time.
 */
public final class Measurements {
    private Measurements() {}

    public record Result(double vmin, double vmax, double vpp, double vavg, double vrms, double frequency, double period,
                         double duty, double riseTime, int risingEdges) {
        public static final Result EMPTY = new Result(Double.NaN, Double.NaN, Double.NaN, Double.NaN, Double.NaN, Double.NaN,
                Double.NaN, Double.NaN, Double.NaN, 0);
    }

    /** Measure in [from, to] (ns). The logic threshold is the midpoint between min and max. */
    public static Result measure(Trace tr, long from, long to) {
        if (tr == null || tr.size() == 0 || to <= from) return Result.EMPTY;
        long[] t = tr.windowTimes(from, to);
        double[] v = tr.windowValues(from, to);
        if (t.length == 0) return Result.EMPTY;
        double min = Double.MAX_VALUE, max = -Double.MAX_VALUE, area = 0, sq = 0;
        for (int i = 0; i < t.length; i++) {
            long a = Math.max(from, t[i]);
            long b = i + 1 < t.length ? Math.min(to, t[i + 1]) : to;
            if (b <= a) continue;
            double dt = (b - a) / 1e9;
            min = Math.min(min, v[i]);
            max = Math.max(max, v[i]);
            area += v[i] * dt;
            sq += v[i] * v[i] * dt;
        }
        if (min == Double.MAX_VALUE) { min = max = v[v.length - 1]; }
        double span = (to - from) / 1e9;
        double avg = area / span, rms = Math.sqrt(sq / span);
        double th = (min + max) / 2;
        double freq = Double.NaN, period = Double.NaN, duty = Double.NaN, rise = Double.NaN;
        List<Trace.Edge> edges = tr.edges(th, from, to);
        int rising = 0;
        long firstRise = -1, lastRise = -1;
        for (Trace.Edge e : edges) {
            if (!e.rising()) continue;
            rising++;
            if (firstRise < 0) firstRise = e.time();
            lastRise = e.time();
        }
        if (rising >= 2 && max - min > 1e-3) {
            period = (lastRise - firstRise) / 1e9 / (rising - 1);
            freq = 1 / period;
            // duty over whole periods between the first and last rising edge
            long high = 0;
            boolean isHigh = true;
            long since = firstRise;
            for (Trace.Edge e : edges) {
                if (e.time() <= firstRise) continue;
                if (e.time() > lastRise) break;
                if (isHigh) high += e.time() - since;
                isHigh = e.rising();
                since = e.time();
            }
            duty = high / (double) (lastRise - firstRise);
        }
        // 10 %–90 % rise time of the first rising transition
        if (max - min > 1e-3) {
            double lo = min + 0.1 * (max - min), hi = min + 0.9 * (max - min);
            long tLo = -1;
            for (int i = 1; i < t.length; i++) {
                if (v[i - 1] <= lo && v[i] > lo && tLo < 0) tLo = t[i];
                if (tLo >= 0 && v[i] >= hi) { rise = (t[i] - tLo) / 1e9; break; }
            }
        }
        return new Result(min, max, max - min, avg, rms, freq, period, duty, rise, rising);
    }
}
