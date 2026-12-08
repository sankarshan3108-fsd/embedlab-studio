package com.embedlab.workspace.model;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * A run the student pinned for Compare Runs: a label they typed, numeric metrics, and the assumptions the
 * numbers depend on (clock, timing model). Nothing here is tied to a particular topic.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public class PinnedRun {
    public String label = "Run";
    public long timestamp = System.currentTimeMillis();
    /** Metric name → value, e.g. "U1 cycles" → 1234. Units are part of {@link #units}. */
    public Map<String, Double> metrics = new LinkedHashMap<>();
    public Map<String, String> units = new LinkedHashMap<>();
    /** e.g. "U1 clock" → "12 MHz", "U1 timing model" → "8051 cycle-counted (12 clocks / machine cycle)". */
    public Map<String, String> assumptions = new LinkedHashMap<>();

    public PinnedRun() {}
    public PinnedRun(String label) { this.label = label; }

    public void put(String metric, double value, String unit) {
        metrics.put(metric, value);
        if (unit != null) units.put(metric, unit);
    }
}
