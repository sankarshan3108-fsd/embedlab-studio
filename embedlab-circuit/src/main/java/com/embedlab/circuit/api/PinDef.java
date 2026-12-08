package com.embedlab.circuit.api;

/**
 * A component pin in the component's local (unrotated) frame. Coordinates are world units and should be
 * multiples of {@link Grid#SIZE} so pins land on the grid.
 */
public record PinDef(String name, int x, int y, Kind kind, String function) {

    public enum Kind {
        /** Supplies power (regulator output, supply +). */
        POWER_OUT,
        /** Needs power (VCC/VDD of an IC or board). */
        POWER_IN,
        GROUND,
        /** Digital input (high impedance). */
        INPUT,
        /** Digital push-pull output. */
        OUTPUT,
        /** GPIO / bidirectional. */
        BIDIR,
        /** Resistor, LED, switch terminals... */
        PASSIVE,
        /** Analog input (ADC, sensor input). */
        ANALOG
    }

    public PinDef(String name, int x, int y, Kind kind) { this(name, x, y, kind, ""); }

    public static PinDef passive(String name, int x, int y) { return new PinDef(name, x, y, Kind.PASSIVE, ""); }
}
