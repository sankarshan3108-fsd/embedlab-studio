package com.embedlab.hdl;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Testbench for a VHDL design without writing a testbench file: clock generators on input ports and a stimulus table
 * ("time_ns  port=value …" per line). Runs event by event and records a {@link Waveform}; can also emit an equivalent
 * VHDL testbench for GHDL / EDA Playground.
 */
public final class VhdlTestbench {

    public record Clock(String port, long periodNs) {}
    public record Stimulus(long timeNs, String port, String value) {}

    private final VhdlSim sim;
    private final Waveform wave;
    private final List<Clock> clocks = new ArrayList<>();
    private final List<Stimulus> stimuli = new ArrayList<>();
    private long now;

    public VhdlTestbench(VhdlSim sim) {
        this.sim = sim;
        this.wave = Waveform.attach(sim);
    }

    public VhdlSim sim() { return sim; }
    public Waveform waveform() { return wave; }
    public long time() { return now; }

    public VhdlTestbench clock(String port, long periodNs) {
        if (periodNs < 2) throw new IllegalArgumentException("A clock period must be at least 2 ns.");
        clocks.add(new Clock(port.toLowerCase(Locale.ROOT), periodNs));
        return this;
    }

    public VhdlTestbench at(long timeNs, String port, String value) {
        stimuli.add(new Stimulus(timeNs, port.toLowerCase(Locale.ROOT), value));
        return this;
    }

    /**
     * Parse a stimulus table: one line per time, e.g. {@code 0 rst=1 car_sensor=0}, {@code 25 rst=0}. Values: 0/1 for
     * std_logic, binary digits ("0101") or x"A" for vectors. '#' or '--' start comments.
     */
    public VhdlTestbench table(String text) {
        int lineNo = 0;
        for (String raw : text.split("\n")) {
            lineNo++;
            String line = raw.replaceAll("(#|--).*", "").trim();
            if (line.isEmpty()) continue;
            String[] parts = line.split("[\\s,]+");
            long t;
            try { t = Long.parseLong(parts[0].replace("ns", "")); }
            catch (NumberFormatException e) { throw new VhdlException(lineNo, 1, "Stimulus line " + lineNo + " must start with a time in ns.", "e.g. 20 rst=0"); }
            for (int i = 1; i < parts.length; i++) {
                int eq = parts[i].indexOf('=');
                if (eq <= 0) throw new VhdlException(lineNo, 1, "Expected port=value, found '" + parts[i] + "'.", "");
                at(t, parts[i].substring(0, eq), parts[i].substring(eq + 1));
            }
        }
        return this;
    }

    /** Clocks start LOW at 0 ns and rise at half a period. */
    private long nextClockEdge(long after) {
        long best = Long.MAX_VALUE;
        for (Clock c : clocks) {
            long half = c.periodNs() / 2;
            long k = after / half + 1;
            best = Math.min(best, k * half);
        }
        return best;
    }

    /** Value of a port's clock at a time (LOW in the first half period). */
    private static boolean clockLevel(Clock c, long t) { return (t / (c.periodNs() / 2)) % 2 == 1; }

    private Value parse(String port, String v) {
        VhdlSim.Signal s = sim.signals().get(port);
        if (s == null) throw new VhdlException(0, 0, "The design has no port '" + port + "'.", "Ports: " + String.join(", ", sim.signals().keySet()));
        String t = v.trim().replace("'", "").replace("\"", "");
        if (s.type instanceof VType.Vec vt) {
            if (t.toLowerCase(Locale.ROOT).startsWith("x")) {
                String hex = t.substring(1);
                StringBuilder b = new StringBuilder();
                for (char ch : hex.toCharArray()) b.append(String.format("%4s", Integer.toBinaryString(Character.digit(ch, 16))).replace(' ', '0'));
                t = b.toString();
            } else if (t.matches("\\d+") && t.length() != vt.length()) {
                return Value.Vec.of(vt, new java.math.BigInteger(t));
            }
            if (t.length() != vt.length()) throw new VhdlException(0, 0, port + " is " + vt.length() + " bits; '" + v + "' has " + t.length() + ".", "");
            byte[] bits = new byte[t.length()];
            for (int i = 0; i < bits.length; i++) bits[i] = Logic.of(t.charAt(i));
            return new Value.Vec(vt, bits);
        }
        if (s.type instanceof VType.StdLogic) return new Value.Bit(Logic.of(t.charAt(0)));
        if (s.type instanceof VType.Int it) return new Value.Int(it, Long.parseLong(t));
        if (s.type instanceof VType.Bool) return new Value.Bool(t.equalsIgnoreCase("true") || t.equals("1"));
        throw new VhdlException(0, 0, "Cannot drive " + port + " (" + s.type.name() + ") from the testbench.", "");
    }

    /** Run until {@code endNs}: apply every stimulus and clock edge in time order, settling after each time step. */
    public void runUntil(long endNs) {
        stimuli.sort(Comparator.comparingLong(Stimulus::timeNs));
        if (now == 0) {
            for (Clock c : clocks) sim.drive(c.port(), new Value.Bit(Logic.L0));
            applyStimuli(0);
        }
        while (true) {
            long next = Math.min(nextClockEdge(now), nextStimulus(now));
            if (next > endNs || next == Long.MAX_VALUE) break;
            now = next;
            sim.setTime(now);
            applyStimuli(now);
            for (Clock c : clocks) if (now % (c.periodNs() / 2) == 0) sim.drive(c.port(), new Value.Bit(Logic.fromBool(clockLevel(c, now))));
        }
        now = endNs;
        wave.extendTo(endNs);
    }

    private long nextStimulus(long after) {
        for (Stimulus s : stimuli) if (s.timeNs() > after) return s.timeNs();
        return Long.MAX_VALUE;
    }

    private void applyStimuli(long t) {
        Map<String, Value> batch = new LinkedHashMap<>();
        for (Stimulus s : stimuli) if (s.timeNs() == t) batch.put(s.port(), parse(s.port(), s.value()));
        sim.setTime(t);
        for (Map.Entry<String, Value> e : batch.entrySet()) sim.drive(e.getKey(), e.getValue());
    }

    /** A VHDL-93 testbench equivalent to the clocks and stimulus table (for GHDL / EDA Playground). */
    public String toVhdl(long endNs) {
        StringBuilder sb = new StringBuilder();
        String ent = sim.entity();
        sb.append("-- Testbench generated by EmbedLab Studio for ").append(ent).append("\n");
        sb.append("-- ghdl -a ").append(ent).append(".vhd tb_").append(ent).append(".vhd && ghdl -e tb_").append(ent)
                .append(" && ghdl -r tb_").append(ent).append(" --vcd=wave.vcd --stop-time=").append(endNs).append("ns\n");
        sb.append("library IEEE;\nuse IEEE.STD_LOGIC_1164.ALL;\nuse IEEE.NUMERIC_STD.ALL;\n\n");
        sb.append("entity tb_").append(ent).append(" is\nend tb_").append(ent).append(";\n\n");
        sb.append("architecture sim of tb_").append(ent).append(" is\n");
        for (VhdlSim.PortInfo p : sim.ports()) {
            String init = p.type() instanceof VType.Vec ? " := (others => '0')" : p.type() instanceof VType.StdLogic ? " := '0'" : "";
            sb.append("    signal ").append(p.name()).append(" : ").append(p.type().name()).append(p.input() ? init : "").append(";\n");
        }
        sb.append("begin\n    uut: entity work.").append(ent).append(" port map (");
        List<String> maps = new ArrayList<>();
        for (VhdlSim.PortInfo p : sim.ports()) maps.add(p.name() + " => " + p.name());
        sb.append(String.join(", ", maps)).append(");\n");
        for (Clock c : clocks)
            sb.append("    ").append(c.port()).append(" <= not ").append(c.port()).append(" after ").append(c.periodNs() / 2).append(" ns when now < ")
                    .append(endNs).append(" ns else ").append(c.port()).append(";\n");
        sb.append("    stimulus: process\n    begin\n");
        long t = 0;
        stimuli.sort(Comparator.comparingLong(Stimulus::timeNs));
        for (Stimulus s : stimuli) {
            if (s.timeNs() > t) { sb.append("        wait for ").append(s.timeNs() - t).append(" ns;\n"); t = s.timeNs(); }
            Value v = parse(s.port(), s.value());
            String lit = v instanceof Value.Vec vv ? "\"" + vv.text() + "\"" : v instanceof Value.Bit ? "'" + v.text() + "'" : v.text();
            sb.append("        ").append(s.port()).append(" <= ").append(lit).append(";\n");
        }
        if (endNs > t) sb.append("        wait for ").append(endNs - t).append(" ns;\n");
        sb.append("        wait;\n    end process;\nend sim;\n");
        return sb.toString();
    }
}
