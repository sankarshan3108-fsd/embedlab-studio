package com.embedlab.workspace.sim;

import com.embedlab.circuit.registry.ComponentRegistry;
import com.embedlab.circuit.sim.CircuitEngine;
import com.embedlab.core.SimTime;
import com.embedlab.workspace.io.Json;
import com.embedlab.workspace.model.Practical;

import java.util.ArrayList;
import java.util.List;
import java.util.function.BooleanSupplier;

/**
 * Runs one board of a practical with its Static or its Dynamic program, headless and as fast as possible, on a copy of
 * the circuit (same parts, same sensor settings, same stimulus script). Used by the Compare view.
 */
public final class CompareRunner {
    private CompareRunner() {}

    /** Serial output, a sampled pin voltage (time in ms, volts) and problems reported while running. */
    public record Result(String label, String programFile, String serial, List<double[]> trace, List<String> problems, double seconds) {}

    public static Result run(Practical original, ComponentRegistry reg, String boardId, String active, double seconds,
                             String probe, BooleanSupplier cancelled) {
        Practical p;
        try {
            p = Json.MAPPER.readValue(Json.MAPPER.writeValueAsString(original), Practical.class);
        } catch (Exception e) {
            throw new IllegalStateException("could not copy the practical", e);
        }
        var board = p.schematic.component(boardId).orElseThrow(() -> new IllegalArgumentException("no board " + boardId));
        board.props.put("active", active);
        String file = board.props.get(active.equals("dynamic") ? "programDynamic" : "program");
        SimEnvironment env = new SimEnvironment(p);
        StringBuilder serial = new StringBuilder();
        List<String> problems = new ArrayList<>();
        env.serial().addListener(c -> { if (c.device().equals(boardId)) serial.append(c.text()); });
        env.onReport(r -> problems.add((r.error() ? "error: " : "warning: ") + r.message()));
        StimulusPlayer stim = StimulusPlayer.of(p.stimulus, env.serial());
        CircuitEngine e = new CircuitEngine(p.schematic, reg, env);
        List<double[]> trace = new ArrayList<>();
        String[] probeParts = probe == null || !probe.contains(".") ? null : probe.split("\\.", 2);
        long step = 200 * SimTime.US;
        long end = (long) (seconds * SimTime.S);
        try {
            e.solve();
            while (e.now() < end && !cancelled.getAsBoolean()) {
                long target = Math.min(end, e.now() + step);
                while (stim.nextTime() <= target) {
                    long t = stim.nextTime();
                    e.advanceTo(t);
                    stim.applyDue(e, e.now());
                }
                e.advanceTo(target);
                if (probeParts != null) trace.add(new double[]{e.now() / 1e6, e.pinVoltage(probeParts[0], probeParts[1])});
            }
            for (String w : e.drainWarnings()) if (!problems.contains(w)) problems.add(w);
        } finally {
            e.dispose();
        }
        return new Result(active.equals("dynamic") ? "Dynamic" : "Static", file, serial.toString().replace("\r", ""), trace, problems, seconds);
    }
}
