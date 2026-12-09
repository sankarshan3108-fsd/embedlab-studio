package com.embedlab.workspace.sim;

import com.embedlab.circuit.api.ComponentModel;
import com.embedlab.circuit.model.Schematic;
import com.embedlab.circuit.parts.LedState;
import com.embedlab.circuit.registry.ComponentRegistry;
import com.embedlab.circuit.sim.CircuitEngine;
import com.embedlab.clang.ast.Ast;
import com.embedlab.clang.ast.CType;
import com.embedlab.core.SimTime;
import com.embedlab.core.Units;
import com.embedlab.instruments.graph.GraphData;
import com.embedlab.instruments.signal.Measurements;
import com.embedlab.instruments.signal.Trace;
import com.embedlab.workspace.boards.VmcuBoardModel;
import com.embedlab.workspace.model.Practical;

import java.util.Locale;
import java.util.function.BooleanSupplier;
import java.util.function.IntConsumer;

/**
 * Characteristic-graph generator: sweeps one property (pot position, lux, temperature, distance, supply voltage...)
 * and plots a measured response. Each point is a fresh simulation run for {@code settle} of simulated time,
 * including any board programs, so results are reproducible.
 */
public final class SweepRunner {
    private SweepRunner() {}

    public enum MeasureKind {
        VOLTAGE("Voltage at pin", "V"), AVERAGE_VOLTAGE("Average voltage at pin", "V"), FREQUENCY("Frequency at pin", "Hz"),
        DUTY("Duty cycle at pin", "%"), LED_CURRENT("LED average current", "mA"), VARIABLE("Board variable", "");

        public final String label, unit;
        MeasureKind(String l, String u) { label = l; unit = u; }
    }

    /**
     * @param target    for VOLTAGE/AVERAGE/FREQUENCY/DUTY: "COMP.PIN"; LED_CURRENT: LED id; VARIABLE: "BOARD.variable"
     */
    public record Spec(String component, String property, double from, double to, int points, long settleNs,
                       MeasureKind kind, String target, String xLabel, String xUnit) {}

    public static GraphData run(Practical p, ComponentRegistry reg, Spec spec, IntConsumer progress, BooleanSupplier cancelled) {
        if (spec.points < 2) throw new IllegalArgumentException("A sweep needs at least 2 points.");
        GraphData g = new GraphData(spec.kind.label + " vs " + spec.xLabel, spec.xLabel, spec.xUnit,
                spec.kind == MeasureKind.VARIABLE ? spec.target : spec.kind.label + " (" + spec.target + ")", spec.kind.unit);
        g.kind = GraphData.Kind.LINE;
        GraphData.Series series = g.addSeries(spec.target);
        g.notes = String.format(Locale.ROOT, "Sweep of %s.%s from %s to %s in %d points, %s per point. SIMULATED.",
                spec.component, spec.property, fmt(spec.from), fmt(spec.to), spec.points, SimTime.format(spec.settleNs));
        for (int i = 0; i < spec.points; i++) {
            if (cancelled != null && cancelled.getAsBoolean()) break;
            double x = spec.from + (spec.to - spec.from) * i / (spec.points - 1);
            double y = point(p, reg, spec, x);
            series.add(x, y);
            if (progress != null) progress.accept(i + 1);
        }
        return g;
    }

    private static String fmt(double v) { return v == Math.rint(v) ? String.valueOf((long) v) : String.format(Locale.ROOT, "%.4g", v); }

    static double point(Practical p, ComponentRegistry reg, Spec spec, double x) {
        Schematic s = p.schematic.deepCopy();
        s.component(spec.component).orElseThrow(() -> new IllegalArgumentException("No part named " + spec.component))
                .props.put(spec.property, fmt(x));
        SimEnvironment env = new SimEnvironment(p);
        CircuitEngine e = new CircuitEngine(s, reg, env);
        try {
            Trace trace = new Trace("m", "V");
            String[] cp = spec.target.split("\\.", 2);
            boolean needsTrace = spec.kind == MeasureKind.AVERAGE_VOLTAGE || spec.kind == MeasureKind.FREQUENCY || spec.kind == MeasureKind.DUTY;
            if (needsTrace) e.addSolveListener(t -> trace.add(t, e.pinVoltage(cp[0], cp[1])));
            e.solve();
            e.advanceTo(spec.settleNs);
            long half = spec.settleNs / 2;
            return switch (spec.kind) {
                case VOLTAGE -> e.pinVoltage(cp[0], cp[1]);
                case AVERAGE_VOLTAGE -> Measurements.measure(trace, half, spec.settleNs).vavg();
                case FREQUENCY -> Measurements.measure(trace, half, spec.settleNs).frequency();
                case DUTY -> Measurements.measure(trace, half, spec.settleNs).duty() * 100;
                case LED_CURRENT -> {
                    ComponentModel m = e.model(spec.target);
                    yield m instanceof LedState led ? led.averageCurrent(e.now()) * 1000 : Double.NaN;
                }
                case VARIABLE -> {
                    ComponentModel m = e.model(cp[0]);
                    if (!(m instanceof VmcuBoardModel b) || b.program() == null) yield Double.NaN;
                    Ast.Var v = b.program().globals().stream().filter(gv -> gv.name.equals(cp[1])).findFirst()
                            .orElseThrow(() -> new IllegalArgumentException(cp[0] + " has no global variable " + cp[1]));
                    long raw = b.mcu().peek(v.address, v.type.size());
                    if (v.type == CType.FLOAT) yield Float.intBitsToFloat((int) raw);
                    if (v.type == CType.DOUBLE) yield Double.longBitsToDouble(raw);
                    yield v.type instanceof CType.Int it ? it.normalize(raw) : raw;
                }
            };
        } finally {
            e.dispose();
        }
    }

    /** Parse "35", "4.7k" etc. for sweep limits typed in the UI. */
    public static double parse(String s) { return Units.parse(s); }
}
