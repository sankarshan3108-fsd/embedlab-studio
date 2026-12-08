package com.embedlab.circuit.sim;

import com.embedlab.core.LogicFamily;
import com.embedlab.core.LogicLevel;

/** Solved state of a net: its voltage, whether anything defines it, and whether drivers fight. */
public record NetState(double voltage, boolean floating, boolean conflict) {

    public static final NetState UNKNOWN = new NetState(Double.NaN, true, false);

    /** Logic interpretation using the given family's thresholds (Z if floating, X if conflicting/undefined). */
    public LogicLevel logic(LogicFamily f) {
        if (conflict) return LogicLevel.X;
        if (floating || Double.isNaN(voltage)) return LogicLevel.Z;
        return f.classify(voltage);
    }

    /** Display category for wire colouring. */
    public enum Kind { HIGH, LOW, ANALOG, HIGH_Z, CONFLICT, UNKNOWN }

    public Kind kind() {
        if (Double.isNaN(voltage)) return Kind.UNKNOWN;
        if (conflict) return Kind.CONFLICT;
        if (floating) return Kind.HIGH_Z;
        if (voltage <= 0.8) return Kind.LOW;
        if (voltage >= 2.0 && voltage <= 5.5) return Kind.HIGH;
        return Kind.ANALOG;
    }
}
