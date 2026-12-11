package com.embedlab.circuit.api;

import java.util.List;

/**
 * Simulation behaviour of one placed component. Called only from the simulation thread.
 * <ol>
 *   <li>{@link #stamp} adds the component to the MNA system for the current state.</li>
 *   <li>For non-linear parts, {@link #update} checks the solution and switches piecewise-linear state;
 *       returning true triggers another iteration.</li>
 *   <li>{@link #commit} is called once per accepted solve at simulated time {@code tNs}.</li>
 * </ol>
 */
public interface ComponentModel {

    void stamp(Stamper s);

    default boolean update(SolutionView sol) { return false; }

    default void commit(SolutionView sol, long tNs) {}

    /** True if the part has time-dependent state (capacitor...) and needs periodic solves. */
    default boolean dynamic() { return false; }

    /** True once a dynamic part has settled (no longer changing). */
    default boolean settled() { return true; }

    /** Next time (ns) this part needs {@link #onTime}; {@link Long#MAX_VALUE} if none. */
    default long nextEvent(long now) { return Long.MAX_VALUE; }

    /**
     * True for CPUs that always have "an event now" while running (boards). Other parts with an event due now are
     * urgent: boards must not run ahead of them.
     */
    default boolean freeRunning() { return false; }

    /** Handle a scheduled event. Return true if the circuit must be re-solved. */
    default boolean onTime(long now) { return false; }

    /** User pressed (down=true) or released the component while running. Return true if a re-solve is needed. */
    default boolean press(boolean down, long now) { return false; }

    /** A live property changed while running. Return true if a re-solve is needed. */
    default boolean setProperty(String key, String value) { return false; }

    /** Values shown in the Properties panel and pin tooltips while running. */
    default List<Readout> readouts(long now) { return List.of(); }

    /** Messages (warnings) produced since the last call, e.g. "LED D1 burnt out: 60 mA > 30 mA". */
    default List<String> drainWarnings() { return List.of(); }

    /** True once when the model wants the whole simulation to pause (e.g. a breakpoint was hit). */
    default boolean consumePauseRequest() { return false; }

    /** Called when the simulation is discarded (stop threads, release resources). */
    default void dispose() {}

    record Readout(String label, String value) {}

    /** A measured number (motor speed, meter reading, part current…) that instruments can plot and sweeps can measure. */
    record Quantity(String name, String unit, double value) {
        public String label() { return unit.isBlank() ? name : name + " (" + unit + ")"; }
    }

    /**
     * Numeric measurements of this part. The default derives them from {@link #readouts} that start with a number and a
     * unit (e.g. "8.67 mA" → Current 0.00867 A); parts with signed or extra values override it.
     */
    default List<Quantity> quantities(long now) { return Quantities.fromReadouts(readouts(now)); }
}
