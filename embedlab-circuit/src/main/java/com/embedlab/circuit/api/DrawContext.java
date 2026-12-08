package com.embedlab.circuit.api;

import com.embedlab.circuit.model.Schematic.PlacedComponent;
import com.embedlab.core.Units;

/** What a symbol needs while drawing: its properties and (while simulating) its live model. */
public interface DrawContext {
    PlacedComponent component();

    /** Live model, or null when the simulation is not built. */
    ComponentModel model();

    /** Current simulated time in ns (0 when not simulating). */
    long now();

    /** Voltage of one of this component's pins, NaN if unknown. */
    double pinVoltage(String pin);

    default String id() { return component().id; }

    default String prop(String key, String def) { return component().prop(key, def); }

    default double num(String key, double def) {
        return Units.parseOr(component().props.get(key), def);
    }

    default boolean running() { return model() != null; }
}
