package com.embedlab.workspace.boards;

import com.embedlab.circuit.api.ModelContext;
import com.embedlab.circuit.api.SolutionView;
import com.embedlab.circuit.api.Stamper;
import com.embedlab.circuit.model.Schematic.PlacedComponent;
import com.embedlab.core.EventLog;
import com.embedlab.core.SimEvent;
import com.embedlab.hdl.Logic;
import com.embedlab.hdl.VType;
import com.embedlab.hdl.Value;
import com.embedlab.hdl.VhdlException;
import com.embedlab.hdl.VhdlSim;
import com.embedlab.hdl.Waveform;
import com.embedlab.circuit.api.ComponentModel;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * The FPGA board in a running circuit: its logic is the VHDL design of the active program. Entity ports map to board
 * resources — CLK (on-board oscillator), SW0–SW3 (slide switches), LED0–LED7 and the IO0–IO15 header that can be wired
 * to a microcontroller (Exp 12: count_out → IO0–IO3, ovf_flag → IO4 → ESP32 GPIO16–19 and 23).
 */
public final class FpgaBoardModel implements ComponentModel {

    /** One port bit bound to a board resource. */
    public record Binding(String port, int index, boolean vector, String resource, boolean input) {
        public String label() { return vector ? port + "(" + index + ")" : port; }
    }

    private final String id, programFile, activeLabel;
    private final ModelContext ctx;
    private final EventLog log;
    private final PlacedComponent pc;
    private VhdlSim sim;
    private Waveform wave;
    private String buildError;
    private final List<Binding> bindings = new ArrayList<>();
    private final Map<String, Boolean> switches = new LinkedHashMap<>();
    private final boolean[] ioIn = new boolean[16];
    private final long halfPeriodNs;
    private final String clockLabel;
    private boolean clk;
    private long nextEdge;
    private volatile boolean dirty;
    private final List<String> warnings = new ArrayList<>();
    private long edges;

    public FpgaBoardModel(PlacedComponent pc, ModelContext ctx) {
        this.pc = pc;
        this.id = pc.id;
        this.ctx = ctx;
        this.log = ctx == null ? new EventLog() : ctx.eventLog();
        boolean dyn = pc.prop("active", "static").equals("dynamic");
        this.activeLabel = dyn ? "Dynamic" : "Static";
        this.programFile = pc.prop(dyn ? "programDynamic" : "program", "");
        this.clockLabel = pc.prop("clock", "1 Hz");
        double hz = FpgaBoard.clockHz(clockLabel);
        this.halfPeriodNs = Math.max(1, Math.round(0.5e9 / hz));
        this.nextEdge = halfPeriodNs;
        for (int i = 0; i < 4; i++) switches.put("SW" + i, Boolean.parseBoolean(pc.prop("sw" + i, "false")));
        build();
    }

    private void build() {
        if (programFile.isBlank()) { buildError = "No " + activeLabel.toLowerCase() + " design"; return; }
        String src = ctx == null ? null : ctx.source(programFile);
        if (src == null) { buildError = "Design file missing"; report(1, true, id + ": the design file '" + programFile + "' does not exist.", ""); return; }
        try {
            sim = VhdlSim.elaborate(src);
            map(pc.prop("pins", ""));
            sim.setTime(0);
            wave = Waveform.attach(sim);
            for (Binding b : bindings) if (b.input()) apply(b, level(b.resource()));
            for (String w : sim.drainWarnings()) report(1, false, id + ": " + w, "");
            log.add(0, id, SimEvent.Kind.RESET, "FPGA configured with " + sim.entity() + " (" + programFile + "), clock " + clockLabel);
        } catch (VhdlException e) {
            buildError = "VHDL error";
            report(Math.max(e.line, 1), true, id + ": " + e.getMessage(), e.hint);
            sim = null;
        }
    }

    private void report(int line, boolean error, String msg, String hint) {
        if (ctx != null) ctx.report(id, programFile, line, error, msg, hint);
        else warnings.add(msg);
    }

    // ================================================================== port mapping

    private static boolean isClock(String n) { return n.equals("clk") || n.equals("clock") || n.endsWith("_clk") || n.startsWith("clk_"); }
    private static boolean isReset(String n) { return n.equals("rst") || n.equals("reset") || n.equals("clr") || n.equals("rst_n") || n.equals("nreset"); }

    /** Explicit "port=RES, port(i)=RES" entries override the automatic mapping. */
    private void map(String explicit) {
        Map<String, String> ex = new LinkedHashMap<>();
        for (String part : explicit.split("[,;\\n]")) {
            int eq = part.indexOf('=');
            if (eq > 0) ex.put(part.substring(0, eq).trim().toLowerCase(Locale.ROOT).replace(" ", ""), part.substring(eq + 1).trim().toUpperCase(Locale.ROOT));
        }
        int nextSw = 1, nextIoIn = 8, nextOut = 0;
        for (VhdlSim.PortInfo p : sim.ports()) {
            boolean vec = p.type() instanceof VType.Vec;
            List<Long> idx = new ArrayList<>();
            if (p.type() instanceof VType.Vec v) {
                long lo = Math.min(v.left(), v.right()), hi = Math.max(v.left(), v.right());
                for (long i = lo; i <= hi; i++) idx.add(i);
            } else idx.add(0L);
            for (long i : idx) {
                String key = vec ? p.name() + "(" + i + ")" : p.name();
                String res = ex.get(key);
                if (res == null && !vec) res = ex.get(p.name());
                if (res == null) {
                    if (p.input()) {
                        if (isClock(p.name())) res = "CLK";
                        else if (isReset(p.name())) res = "SW0";
                        else if (nextSw <= 3) res = "SW" + nextSw++;
                        else res = "IO" + nextIoIn++;
                    } else res = "OUT" + nextOut++;                 // LEDn and IOn together
                }
                if (!FpgaBoard.validResource(res))
                    throw new VhdlException(1, 1, "Pin map: '" + res + "' is not a board resource.", "Use CLK, SW0–SW3, LED0–LED7 or IO0–IO15, e.g. pulse_in=IO8.");
                bindings.add(new Binding(p.name(), (int) i, vec, res, p.input()));
            }
        }
    }

    public List<Binding> bindings() { return bindings; }

    private boolean level(String res) {
        if (res.equals("CLK")) return clk;
        if (res.startsWith("SW")) return switches.getOrDefault(res, false);
        if (res.startsWith("IO")) return ioIn[Integer.parseInt(res.substring(2))];
        return false;
    }

    private void apply(Binding b, boolean high) {
        byte v = Logic.fromBool(high);
        if (b.vector()) sim.driveBit(b.port(), b.index(), v);
        else sim.drive(b.port(), new Value.Bit(v));
    }

    /** Output value (as a std_logic character) of a binding. */
    public char outChar(Binding b) {
        if (sim == null) return 'U';
        Value v = sim.value(b.port());
        if (v instanceof Value.Bit bit) return Logic.toChar(bit.v());
        if (v instanceof Value.Vec vec) return Logic.toChar(vec.bits()[vec.type().pos(b.index())]);
        return 'U';
    }

    /** LED n is on when the output bound to LEDn or OUTn is '1'. */
    public boolean led(int n) {
        for (Binding b : bindings) if (!b.input() && (b.resource().equals("LED" + n) || b.resource().equals("OUT" + n))) return Logic.isOne(Logic.of(outChar(b)));
        return false;
    }

    private Binding ioOut(int n) {
        for (Binding b : bindings) if (!b.input() && (b.resource().equals("IO" + n) || b.resource().equals("OUT" + n))) return b;
        return null;
    }

    public boolean switchOn(int n) { return switches.getOrDefault("SW" + n, false); }
    public boolean clockHigh() { return clk; }
    public VhdlSim sim() { return sim; }
    public Waveform waveform() { return wave; }
    public String buildError() { return buildError; }
    public String programFile() { return programFile; }

    public String statusText() {
        if (buildError != null) return buildError;
        return sim == null ? "" : sim.entity() + " · " + clockLabel;
    }

    public String statusToken() { return buildError != null ? "error" : "ok"; }

    // ================================================================== circuit model

    @Override public void stamp(Stamper s) {
        int gnd = s.node("GND");
        s.thevenin(s.node("3V3"), gnd, 3.3, 0.05);
        for (int n = 0; n < 16; n++) {
            Binding b = ioOut(n);
            if (b == null) continue;
            char c = outChar(b);
            int node = s.node("IO" + n);
            if (c == 'Z' || c == 'U') continue;
            double v = c == '1' || c == 'H' ? 3.3 : 0.0;
            s.thevenin(node, gnd, v, 50);
            s.markDriver(node, v);
        }
    }

    @Override public void commit(SolutionView sol, long tNs) {
        if (sim == null) return;
        double g = sol.v("GND");
        for (int n = 0; n < 16; n++) {
            boolean high = sol.v("IO" + n) - g >= 1.65;
            if (high == ioIn[n]) continue;
            ioIn[n] = high;
            for (Binding b : bindings) if (b.input() && b.resource().equals("IO" + n)) {
                sim.setTime(tNs);
                if (sameOutputsAfter(() -> apply(b, high))) continue;
                dirty = true;
            }
        }
    }

    /** Run a change and report whether every output stayed the same. */
    private boolean sameOutputsAfter(Runnable r) {
        List<Character> before = outputs();
        try {
            r.run();
        } catch (VhdlException e) {
            runtimeError(e);
        }
        return before.equals(outputs());
    }

    private void runtimeError(VhdlException e) {
        if (buildError == null) {
            buildError = "VHDL error";
            report(Math.max(e.line, 1), true, id + ": " + e.getMessage(), e.hint);
        }
    }

    private List<Character> outputs() {
        List<Character> o = new ArrayList<>();
        for (Binding b : bindings) if (!b.input()) o.add(outChar(b));
        return o;
    }

    @Override public boolean setProperty(String key, String value) {
        if (key.matches("sw[0-3]")) {
            String res = "SW" + key.charAt(2);
            boolean on = Boolean.parseBoolean(value);
            switches.put(res, on);
            if (sim != null) for (Binding b : bindings) if (b.input() && b.resource().equals(res)) {
                if (!sameOutputsAfter(() -> apply(b, on))) dirty = true;
            }
            return true;
        }
        return false;
    }

    @Override public boolean freeRunning() { return true; }

    @Override public long nextEvent(long now) {
        if (dirty) return now;
        if (sim == null || bindings.stream().noneMatch(b -> b.resource().equals("CLK"))) return Long.MAX_VALUE;
        return Math.max(now, nextEdge);
    }

    @Override public boolean onTime(long now) {
        if (dirty) { dirty = false; return true; }
        if (sim == null || now < nextEdge) return false;
        clk = !clk;
        edges++;
        nextEdge += halfPeriodNs;
        sim.setTime(now);
        boolean same = true;
        for (Binding b : bindings) if (b.resource().equals("CLK")) same &= sameOutputsAfter(() -> apply(b, clk));
        return !same;
    }

    @Override public List<String> drainWarnings() {
        List<String> out = new ArrayList<>(warnings);
        warnings.clear();
        if (sim != null) for (String w : sim.drainWarnings()) out.add(id + ": " + w);
        return out;
    }

    @Override public List<Readout> readouts(long now) {
        List<Readout> r = new ArrayList<>();
        r.add(new Readout("Design", sim == null ? (buildError == null ? "(none)" : buildError) : sim.entity() + " (" + activeLabel + ": " + programFile + ")"));
        r.add(new Readout("Clock", clockLabel + (edges > 0 ? String.format(" · %,d edges", edges) : "")));
        if (sim != null) {
            for (VhdlSim.PortInfo p : sim.ports()) r.add(new Readout(p.name() + " (" + p.mode() + ")", sim.text(p.name())));
            r.add(new Readout("Delta cycles", String.format("%,d", sim.deltaCycles())));
        }
        return r;
    }
}
