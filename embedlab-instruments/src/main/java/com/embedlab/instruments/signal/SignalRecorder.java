package com.embedlab.instruments.signal;

import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.ToDoubleFunction;

/**
 * Records named signals (e.g. "U1.PB3" or "R1.1") every time the simulation solves. The caller supplies how to
 * read a channel's current value.
 */
public final class SignalRecorder {

    private final Map<String, Trace> traces = new LinkedHashMap<>();
    private volatile boolean enabled = true;

    public synchronized Trace channel(String key, String unit) {
        return traces.computeIfAbsent(key, k -> new Trace(k, unit));
    }

    /** Keep exactly these channels (existing recordings of kept channels are preserved). */
    public synchronized void setChannels(List<String> keys, String unit) {
        traces.keySet().retainAll(keys);
        for (String k : keys) channel(k, unit);
    }

    public synchronized Trace get(String key) { return traces.get(key); }

    public synchronized Collection<Trace> traces() { return List.copyOf(traces.values()); }

    public synchronized List<String> keys() { return List.copyOf(traces.keySet()); }

    public void setEnabled(boolean e) { enabled = e; }
    public boolean enabled() { return enabled; }

    /** Sample every channel at simulated time {@code t}. */
    public void sample(long t, ToDoubleFunction<String> read) {
        if (!enabled) return;
        for (Trace tr : traces()) tr.add(t, read.applyAsDouble(tr.name()));
    }

    public synchronized void clear() { traces.values().forEach(Trace::clear); }
}
