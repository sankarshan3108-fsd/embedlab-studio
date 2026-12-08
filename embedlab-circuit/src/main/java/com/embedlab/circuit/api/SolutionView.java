package com.embedlab.circuit.api;

/** Read access to a solved operating point, bound to one component's pins. */
public interface SolutionView {
    /** Voltage of a pin of this component relative to ground. */
    double v(String pin);

    /** Voltage of a node. */
    double node(int node);

    /** Current through a voltage-source branch returned by {@link Stamper#voltageSource}, flowing + → − inside the source. */
    double branchCurrent(int branch);

    /** Voltage of an internal node of this component. */
    double internal(String name);

    /** Net state (voltage, floating, conflict) of a pin; valid in {@link ComponentModel#commit}. */
    com.embedlab.circuit.sim.NetState state(String pin);

    /** True if anything else (wire, label or another pin) is connected to this pin. */
    boolean connected(String pin);
}
