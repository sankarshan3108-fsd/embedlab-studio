package com.embedlab.circuit.sim;

import com.embedlab.circuit.api.ComponentDefinition;
import com.embedlab.circuit.api.ComponentModel;
import com.embedlab.circuit.api.ModelContext;
import com.embedlab.circuit.api.PinDef;
import com.embedlab.circuit.api.SolutionView;
import com.embedlab.circuit.api.Stamper;
import com.embedlab.circuit.model.Schematic;
import com.embedlab.circuit.model.Schematic.PlacedComponent;
import com.embedlab.circuit.netlist.Netlist;
import com.embedlab.circuit.netlist.NetlistBuilder;
import com.embedlab.circuit.registry.ComponentRegistry;
import com.embedlab.core.SimTime;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.function.LongConsumer;

/**
 * Simplified DC circuit simulator (modified nodal analysis) with piecewise-linear non-linear parts,
 * backward-Euler companion models for capacitors, and event-driven time stepping.
 * <p><b>Simplified DC model — not SPICE; no transient analog behaviour except where noted</b>
 * (capacitor charging uses a first-order backward-Euler step).</p>
 * Not thread-safe: use from the simulation thread only. Read accessors return immutable snapshots that the
 * UI thread may read at any time.
 */
public final class CircuitEngine {

    public static final String MODEL_NOTE = "Simplified DC model — not SPICE; no transient analog behaviour except where noted.";

    private static final double GMIN = 1e-12;
    private static final double ANCHOR_G = 1e-9;
    private static final int MAX_ITER = 60;

    /** One placed component with its model and pin-to-node mapping. */
    public final class Slot {
        final PlacedComponent pc;
        final ComponentDefinition def;
        final ComponentModel model;
        final Map<String, Integer> pins;
        final Map<String, Integer> internals = new HashMap<>();
        final BoundView view = new BoundView(this);

        Slot(PlacedComponent pc, ComponentDefinition def, ComponentModel model, Map<String, Integer> pins) {
            this.pc = pc; this.def = def; this.model = model; this.pins = pins;
        }

        public PlacedComponent component() { return pc; }
        public ComponentDefinition definition() { return def; }
        public ComponentModel model() { return model; }
    }

    private final Netlist netlist;
    private final List<Slot> slots = new ArrayList<>();
    private final Map<String, Slot> byId = new LinkedHashMap<>();
    private int nodeCount;

    private volatile double[] nodeV = new double[0];
    private volatile double[] branchI = new double[0];
    private volatile NetState[] netStates = new NetState[0];

    private long now;
    private long lastSolve = -1;
    private long analogStepNs = 100 * SimTime.US;
    private boolean dirty = true;
    private boolean singularReported;
    private long solveCount;
    private final Set<String> overVoltageReported = new HashSet<>();
    private final ConcurrentLinkedQueue<String> warnings = new ConcurrentLinkedQueue<>();
    private final List<LongConsumer> solveListeners = new java.util.concurrent.CopyOnWriteArrayList<>();   // added from the UI thread

    private final ModelContext.Services services;
    private long horizon;
    /** Minimum run-ahead granted to a model even when another component has an event right now (1 µs). */
    /** Boards may run ahead of each other by at most this much: under half a bit at 500 kbit/s CAN (1 µs). */
    private static final long MIN_QUANTUM = 500 * SimTime.NS;

    public CircuitEngine(Schematic schematic, ComponentRegistry registry) {
        this(schematic, registry, ModelContext.Services.NONE);
    }

    public CircuitEngine(Schematic schematic, ComponentRegistry registry, ModelContext.Services services) {
        this.services = services;
        this.netlist = NetlistBuilder.build(schematic, registry);
        this.nodeCount = Math.max(1, netlist.netCount());
        ModelContext ctx = new ModelContext() {
            @Override public String source(String f) { return services.source(f); }
            @Override public long horizon() { return horizon; }
            @Override public com.embedlab.core.EventLog eventLog() { return services.eventLog(); }
            @Override public void report(String c, String f, int l, boolean e, String m, String h) { services.report(c, f, l, e, m, h); }
            @Override public <T> T service(Class<T> t) { return services.service(t); }
        };
        for (PlacedComponent pc : schematic.components) {
            ComponentDefinition def = registry.find(pc.type).orElse(null);
            if (def == null) {
                warnings.add("Unknown component type '" + pc.type + "' (" + pc.id + ") was skipped.");
                continue;
            }
            Map<String, Integer> pins = new HashMap<>();
            for (PinDef p : def.pins(pc)) pins.put(p.name(), netlist.netOf(pc.id, p.name()));
            Slot s = new Slot(pc, def, def.createModel(pc, ctx), pins);
            slots.add(s);
            byId.put(pc.id, s);
        }
    }

    public ModelContext.Services services() { return services; }

    /** True once if any component asked the simulation to pause (breakpoint hit). */
    public boolean consumePauseRequest() {
        boolean p = false;
        for (Slot s : slots) p |= s.model.consumePauseRequest();
        return p;
    }

    /** Release model resources (CPU threads). The engine must not be used afterwards. */
    public void dispose() {
        for (Slot s : slots) {
            try {
                s.model.dispose();
            } catch (RuntimeException ignored) { /* best effort */ }
        }
    }

    // ------------------------------------------------------------------ accessors (any thread)

    public Netlist netlist() { return netlist; }
    public long now() { return now; }
    public long solveCount() { return solveCount; }
    public List<Slot> slots() { return Collections.unmodifiableList(slots); }

    public ComponentModel model(String componentId) {
        Slot s = byId.get(componentId);
        return s == null ? null : s.model;
    }

    public double netVoltage(int net) {
        double[] v = nodeV;
        return net >= 0 && net < v.length ? v[net] : Double.NaN;
    }

    public NetState netState(int net) {
        NetState[] st = netStates;
        return net >= 0 && net < st.length ? st[net] : NetState.UNKNOWN;
    }

    public double pinVoltage(String componentId, String pin) {
        return netVoltage(netlist.netOf(componentId, pin));
    }

    public NetState pinState(String componentId, String pin) {
        return netState(netlist.netOf(componentId, pin));
    }

    /** Warnings produced by the engine and by components since the last call. */
    public List<String> drainWarnings() {
        List<String> out = new ArrayList<>();
        String w;
        while ((w = warnings.poll()) != null) out.add(w);
        return out;
    }

    public void addSolveListener(LongConsumer l) { solveListeners.add(l); }

    public void setAnalogStep(long ns) { analogStepNs = Math.max(SimTime.US, ns); }

    // ------------------------------------------------------------------ simulation-thread API

    /** Request a re-solve at the current time (call after changing anything a model stamps). */
    public void markDirty() { dirty = true; }

    public void press(String componentId, boolean down) {
        Slot s = byId.get(componentId);
        if (s != null && s.model.press(down, now)) dirty = true;
    }

    public void setProperty(String componentId, String key, String value) {
        Slot s = byId.get(componentId);
        if (s == null) return;
        s.pc.props.put(key, value);
        if (s.model.setProperty(key, value)) dirty = true;
    }

    /** Earliest time something in the circuit needs attention. */
    public long nextEventTime() {
        long next = Long.MAX_VALUE;
        for (Slot s : slots) next = Math.min(next, s.model.nextEvent(now));
        if (needsAnalogTicks()) next = Math.min(next, Math.max(now, lastSolve) + analogStepNs);
        return next;
    }

    private boolean needsAnalogTicks() {
        for (Slot s : slots) if (s.model.dynamic() && !s.model.settled()) return true;
        return false;
    }

    /** Advance simulated time to {@code target}, handling component events and analog steps on the way. */
    public void advanceTo(long target) {
        // changes made since the last solve (button press, property edit) take effect *now*, not at the target
        if (dirty) solve();
        long[] nx = new long[slots.size()];
        while (true) {
            long next = Long.MAX_VALUE;
            for (int i = 0; i < nx.length; i++) {
                nx[i] = slots.get(i).model.nextEvent(now);
                next = Math.min(next, nx[i]);
            }
            long tickAt = needsAnalogTicks() ? Math.max(now, lastSolve) + analogStepNs : Long.MAX_VALUE;
            next = Math.min(next, tickAt);
            if (next > target) break;
            now = Math.max(now, next);
            boolean need = false;
            for (int i = 0; i < nx.length; i++) {
                if (nx[i] > now) continue;
                // a model may run ahead until anything else in the circuit can happen
                long h = Math.min(target, tickAt);
                boolean urgent = false;
                for (int j = 0; j < nx.length; j++) {
                    if (j == i) continue;
                    h = Math.min(h, nx[j]);
                    if (nx[j] <= now && !slots.get(j).model.freeRunning()) urgent = true;
                }
                // another part with an event due right now (e.g. a transceiver re-solving) must go first: no quantum
                horizon = urgent ? now : Math.max(h, now + MIN_QUANTUM);
                need |= slots.get(i).model.onTime(now);
                nx[i] = slots.get(i).model.nextEvent(now);
            }
            boolean tick = needsAnalogTicks() && now - Math.max(lastSolve, 0) >= analogStepNs;
            if (need || dirty || tick) solve();
            else if (next == now) {
                // guard against a model that keeps reporting an event at 'now' without consuming it
                now += 1;
            }
        }
        now = Math.max(now, target);
        if (dirty) solve();
    }

    /** Solve the circuit at the current time. */
    public void solve() {
        double dt = lastSolve < 0 ? 0 : SimTime.toSeconds(now - lastSolve);
        Assembly asm = null;
        double[] x = null;
        for (int iter = 0; iter < MAX_ITER; iter++) {
            asm = new Assembly(dt);
            for (Slot s : slots) {
                asm.slot = s;
                s.model.stamp(asm);
            }
            x = asm.solve();
            if (x == null) break;
            publish(asm, x);
            boolean changed = false;
            for (Slot s : slots) changed |= s.model.update(s.view);
            if (!changed) break;
        }
        if (x == null) {
            if (!singularReported) {
                warnings.add("The circuit cannot be solved: two ideal voltage sources are connected in parallel "
                        + "or a source is shorted. Check supplies, rails and outputs tied together.");
                singularReported = true;
            }
            dirty = false;
            return;
        }
        singularReported = false;
        computeNetStates(asm);
        for (Slot s : slots) {
            s.model.commit(s.view, now);
            for (String w : s.model.drainWarnings()) warnings.add(w);
        }
        checkPinLimits();
        lastSolve = now;
        dirty = false;
        solveCount++;
        for (LongConsumer l : solveListeners) l.accept(now);
    }

    private void publish(Assembly asm, double[] x) {
        int n = nodeCount;
        double[] v = new double[n];
        for (int i = 1; i < n; i++) v[i] = x[i - 1];
        double[] b = new double[asm.sources.size()];
        for (int k = 0; k < b.length; k++) b[k] = x[n - 1 + k];
        nodeV = v;
        branchI = b;
    }

    private void computeNetStates(Assembly asm) {
        int nets = netlist.netCount();
        NetState[] st = new NetState[nets];
        double[] v = nodeV;
        for (int i = 0; i < nets; i++) {
            boolean floating = asm.find(i) != asm.find(0) && !(i == 0);
            double min = Double.POSITIVE_INFINITY, max = Double.NEGATIVE_INFINITY;
            List<Double> d = asm.drivers.get(i);
            if (d != null) for (double dv : d) { min = Math.min(min, dv); max = Math.max(max, dv); }
            boolean conflict = d != null && d.size() > 1 && max - min > 0.5;
            st[i] = new NetState(i < v.length ? v[i] : Double.NaN, floating, conflict);
        }
        netStates = st;
    }

    private void checkPinLimits() {
        for (Slot s : slots) {
            for (Map.Entry<String, Integer> e : s.pins.entrySet()) {
                double max = s.def.pinMaxVoltage(s.pc, e.getKey());
                if (Double.isInfinite(max)) continue;
                double v = netVoltage(e.getValue());
                String key = s.pc.id + "." + e.getKey();
                if (v > max + 0.05 && overVoltageReported.add(key)) {
                    warnings.add(String.format("%s pin %s sees %.2f V but is rated for at most %.1f V. Use a level "
                            + "shifter or a voltage divider.", s.pc.id, e.getKey(), v, max));
                }
            }
        }
    }

    // ------------------------------------------------------------------ MNA assembly

    private final class Assembly implements Stamper {
        final double dt;
        Slot slot;
        final List<double[]> conductances = new ArrayList<>();   // {a, b, g}
        final List<double[]> currents = new ArrayList<>();       // {from, to, i}
        final List<double[]> sources = new ArrayList<>();        // {p, m, v}
        final Map<Integer, List<Double>> drivers = new HashMap<>();
        int[] uf;

        Assembly(double dt) { this.dt = dt; }

        @Override public int node(String pin) {
            Integer n = slot.pins.get(pin);
            if (n == null || n < 0) return internalNode("__unconnected_" + pin);
            return n;
        }

        @Override public int internalNode(String name) {
            return slot.internals.computeIfAbsent(name, k -> nodeCount++);
        }

        @Override public void conductance(int a, int b, double g) {
            if (a == b || g == 0 || Double.isNaN(g)) return;
            conductances.add(new double[]{a, b, g});
        }

        @Override public void currentSource(int from, int to, double amps) {
            if (from == to || amps == 0) return;
            currents.add(new double[]{from, to, amps});
        }

        @Override public int voltageSource(int plus, int minus, double volts) {
            sources.add(new double[]{plus, minus, volts});
            return sources.size() - 1;
        }

        @Override public void markDriver(int n, double volts) {
            drivers.computeIfAbsent(n, k -> new ArrayList<>()).add(volts);
        }

        @Override public double dt() { return dt; }

        int find(int i) {
            if (uf == null || i >= uf.length) return i;
            while (uf[i] != i) { uf[i] = uf[uf[i]]; i = uf[i]; }
            return i;
        }

        private void unite(int a, int b) {
            int ra = find(a), rb = find(b);
            if (ra != rb) uf[ra] = rb;
        }

        double[] solve() {
            int n = nodeCount;
            int m = sources.size();
            int size = (n - 1) + m;
            uf = new int[n];
            for (int i = 0; i < n; i++) uf[i] = i;
            if (size == 0) return new double[0];
            double[][] a = new double[size][size];
            double[] b = new double[size];
            for (int i = 0; i < n - 1; i++) a[i][i] += GMIN;
            for (double[] c : conductances) {
                int na = (int) c[0], nb = (int) c[1];
                double g = c[2];
                if (na > 0) a[na - 1][na - 1] += g;
                if (nb > 0) a[nb - 1][nb - 1] += g;
                if (na > 0 && nb > 0) { a[na - 1][nb - 1] -= g; a[nb - 1][na - 1] -= g; }
                if (g >= ANCHOR_G) unite(na, nb);
            }
            for (double[] c : currents) {
                int from = (int) c[0], to = (int) c[1];
                if (from > 0) b[from - 1] -= c[2];
                if (to > 0) b[to - 1] += c[2];
            }
            for (int k = 0; k < m; k++) {
                double[] s = sources.get(k);
                int p = (int) s[0], q = (int) s[1];
                int row = n - 1 + k;
                if (p > 0) { a[p - 1][row] += 1; a[row][p - 1] += 1; }
                if (q > 0) { a[q - 1][row] -= 1; a[row][q - 1] -= 1; }
                b[row] = s[2];
                unite(p, q);
            }
            return LinearSolver.solve(a, b);
        }
    }

    /** Solution access bound to one slot's pins. */
    private final class BoundView implements SolutionView {
        private final Slot slot;

        BoundView(Slot slot) { this.slot = slot; }

        @Override public double v(String pin) {
            Integer n = slot.pins.get(pin);
            if (n == null || n < 0) {
                Integer in = slot.internals.get("__unconnected_" + pin);
                return in == null ? Double.NaN : node(in);
            }
            return node(n);
        }

        @Override public double node(int node) {
            double[] v = nodeV;
            return node >= 0 && node < v.length ? v[node] : 0;
        }

        @Override public double branchCurrent(int branch) {
            double[] b = branchI;
            return branch >= 0 && branch < b.length ? b[branch] : 0;
        }

        @Override public double internal(String name) {
            Integer n = slot.internals.get(name);
            return n == null ? Double.NaN : node(n);
        }

        @Override public NetState state(String pin) {
            Integer n = slot.pins.get(pin);
            return n == null ? NetState.UNKNOWN : netState(n);
        }

        @Override public boolean connected(String pin) {
            Integer n = slot.pins.get(pin);
            if (n == null || n < 0 || n >= netlist.netCount()) return false;
            Netlist.Net net = netlist.net(n);
            return net.pins().size() > 1 || !net.wireIds().isEmpty() || net.named();
        }
    }
}
