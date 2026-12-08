package com.embedlab.core;

/** Four-valued digital logic state of a net or pin. */
public enum LogicLevel {
    LOW, HIGH,
    /** High impedance: nothing drives the net. */
    Z,
    /** Unknown / conflict / voltage in the forbidden zone. */
    X;

    public boolean isHigh() { return this == HIGH; }
    public boolean isLow() { return this == LOW; }
    public boolean isKnown() { return this == HIGH || this == LOW; }

    public static LogicLevel of(boolean b) { return b ? HIGH : LOW; }

    public char symbol() {
        return switch (this) { case LOW -> '0'; case HIGH -> '1'; case Z -> 'Z'; case X -> 'X'; };
    }
}
