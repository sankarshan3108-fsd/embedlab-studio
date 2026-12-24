package com.embedlab.hdl;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Recorded signal changes of a VHDL simulation (for the waveform viewer) and their VCD export (GTKWave / EDA Playground). */
public final class Waveform implements VhdlSim.Listener {

    public record Change(long timeNs, String value) {}

    /** One trace: name, width in bits and the value changes in time order. */
    public static final class Trace {
        public final String name;
        public final int width;
        public final boolean isEnum;
        public final List<Change> changes = new ArrayList<>();
        Trace(String name, int width, boolean isEnum) { this.name = name; this.width = width; this.isEnum = isEnum; }

        /** Value at a time (the last change at or before it), or null before the first change. */
        public String valueAt(long t) {
            String v = null;
            for (Change c : changes) { if (c.timeNs() > t) break; v = c.value(); }
            return v;
        }
    }

    private final Map<String, Trace> traces = new LinkedHashMap<>();
    private long end;

    /** Start recording every signal of a simulation, with its current values at the current time. */
    public static Waveform attach(VhdlSim sim) {
        Waveform w = new Waveform();
        for (VhdlSim.Signal s : sim.signals().values()) {
            int width = s.type instanceof VType.Vec v ? v.length() : 1;
            Trace t = new Trace(s.name, width, s.type instanceof VType.Enum || s.type instanceof VType.Int || s.type instanceof VType.Bool);
            t.changes.add(new Change(sim.time(), s.value().text()));
            w.traces.put(s.name, t);
        }
        sim.addListener(w);
        return w;
    }

    @Override public void changed(String signal, long timeNs, Value value) {
        Trace t = traces.get(signal);
        if (t == null) return;
        String v = value.text();
        List<Change> c = t.changes;
        if (!c.isEmpty() && c.get(c.size() - 1).timeNs() == timeNs) c.set(c.size() - 1, new Change(timeNs, v));     // delta changes at one time: keep the final value
        else c.add(new Change(timeNs, v));
        end = Math.max(end, timeNs);
    }

    public Map<String, Trace> traces() { return traces; }
    public long end() { return end; }
    public void extendTo(long t) { end = Math.max(end, t); }

    /** Value Change Dump (IEEE 1364): 1 ns timescale; std_logic U/X/W/- → x, Z → z, L → 0, H → 1; enumerations as strings. */
    public String toVcd(String module) {
        StringBuilder sb = new StringBuilder();
        sb.append("$date EmbedLab Studio $end\n$version EmbedLab VHDL simulator $end\n$timescale 1ns $end\n");
        sb.append("$scope module ").append(module).append(" $end\n");
        Map<String, String> ids = new LinkedHashMap<>();
        int n = 0;
        for (Trace t : traces.values()) {
            String id = vcdId(n++);
            ids.put(t.name, id);
            if (t.isEnum) sb.append("$var string 1 ").append(id).append(' ').append(t.name).append(" $end\n");
            else sb.append("$var wire ").append(t.width).append(' ').append(id).append(' ').append(t.name)
                    .append(t.width > 1 ? " [" + (t.width - 1) + ":0]" : "").append(" $end\n");
        }
        sb.append("$upscope $end\n$enddefinitions $end\n");
        java.util.TreeMap<Long, List<String>> byTime = new java.util.TreeMap<>();
        for (Trace t : traces.values()) for (Change c : t.changes) {
            String v = t.isEnum ? "s" + c.value() + " " + ids.get(t.name) : t.width == 1 ? vcdBit(c.value().charAt(0)) + ids.get(t.name)
                    : "b" + vcdBits(c.value()) + " " + ids.get(t.name);
            byTime.computeIfAbsent(c.timeNs(), k -> new ArrayList<>()).add(v);
        }
        boolean first = true;
        for (Map.Entry<Long, List<String>> e : byTime.entrySet()) {
            sb.append('#').append(e.getKey()).append('\n');
            if (first) { sb.append("$dumpvars\n"); }
            for (String v : e.getValue()) sb.append(v).append('\n');
            if (first) { sb.append("$end\n"); first = false; }
        }
        sb.append('#').append(end).append('\n');
        return sb.toString();
    }

    private static String vcdId(int n) {
        StringBuilder s = new StringBuilder();
        do { s.append((char) (33 + n % 94)); n /= 94; } while (n > 0);
        return s.toString();
    }

    private static char vcdBit(char c) {
        return switch (c) { case '0', 'L' -> '0'; case '1', 'H' -> '1'; case 'Z' -> 'z'; default -> 'x'; };
    }

    private static String vcdBits(String s) {
        StringBuilder b = new StringBuilder();
        for (char c : s.toCharArray()) b.append(vcdBit(c));
        return b.toString();
    }
}
