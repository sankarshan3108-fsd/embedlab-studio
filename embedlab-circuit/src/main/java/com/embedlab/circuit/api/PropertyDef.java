package com.embedlab.circuit.api;

import java.util.List;

/**
 * An editable component property shown in the Properties panel.
 * {@code live} properties can be changed while the simulation runs (sliders for sensors, pot position...).
 */
public record PropertyDef(String key, String label, Type type, String defaultValue, String unit,
                          List<String> choices, boolean live, double min, double max, String help) {

    public enum Type { NUMBER, CHOICE, TEXT, BOOL, PROGRAM }

    public static PropertyDef number(String key, String label, String def, String unit, String help) {
        return new PropertyDef(key, label, Type.NUMBER, def, unit, List.of(), false, Double.NaN, Double.NaN, help);
    }

    /** A number with a slider while running. */
    public static PropertyDef live(String key, String label, String def, String unit, double min, double max, String help) {
        return new PropertyDef(key, label, Type.NUMBER, def, unit, List.of(), true, min, max, help);
    }

    public static PropertyDef choice(String key, String label, String def, List<String> choices, String help) {
        return new PropertyDef(key, label, Type.CHOICE, def, "", choices, false, Double.NaN, Double.NaN, help);
    }

    public static PropertyDef liveChoice(String key, String label, String def, List<String> choices, String help) {
        return new PropertyDef(key, label, Type.CHOICE, def, "", choices, true, Double.NaN, Double.NaN, help);
    }

    public static PropertyDef text(String key, String label, String def, String help) {
        return new PropertyDef(key, label, Type.TEXT, def, "", List.of(), false, Double.NaN, Double.NaN, help);
    }

    public static PropertyDef bool(String key, String label, boolean def, String help) {
        return new PropertyDef(key, label, Type.BOOL, Boolean.toString(def), "", List.of(), false, Double.NaN, Double.NaN, help);
    }

    public static PropertyDef liveBool(String key, String label, boolean def, String help) {
        return new PropertyDef(key, label, Type.BOOL, Boolean.toString(def), "", List.of(), true, Double.NaN, Double.NaN, help);
    }

    /** The source file a programmable board runs. */
    public static PropertyDef program() {
        return new PropertyDef("program", "Program", Type.PROGRAM, "", "", List.of(), false, Double.NaN, Double.NaN,
                "Which source file in this practical the board runs.");
    }
}
