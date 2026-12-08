package com.embedlab.circuit.parts;

import com.embedlab.circuit.api.SolutionView;
import com.embedlab.circuit.api.Stamper;

/**
 * Piecewise-linear diode: OFF = 0.1 nS leakage; ON = threshold voltage Vth in series with Rs,
 * so V = Vth + I·Rs. Used by diodes and LEDs.
 */
final class PwlDiode {
    final String anode, cathode;
    double vth, rs;
    boolean on;

    PwlDiode(String anode, String cathode, double vth, double rs) {
        this.anode = anode; this.cathode = cathode; this.vth = vth; this.rs = rs;
    }

    void stamp(Stamper s) {
        int a = s.node(anode), k = s.node(cathode);
        if (on) s.thevenin(a, k, vth, rs);
        else s.conductance(a, k, 1e-10);
    }

    /** Switch state if the solution contradicts it. Returns true if the state changed. */
    boolean update(SolutionView sol) {
        double vd = sol.v(anode) - sol.v(cathode);
        if (on && (vd - vth) / rs < -1e-9) { on = false; return true; }
        if (!on && vd > vth + 1e-9) { on = true; return true; }
        return false;
    }

    /** Forward current (A) for the given solution. */
    double current(SolutionView sol) {
        double vd = sol.v(anode) - sol.v(cathode);
        return on ? Math.max(0, (vd - vth) / rs) : vd * 1e-10;
    }
}
