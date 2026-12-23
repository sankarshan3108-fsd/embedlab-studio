package com.embedlab.circuit.parts;

import com.embedlab.circuit.api.ComponentModel;
import com.embedlab.circuit.api.SolutionView;
import com.embedlab.circuit.api.Stamper;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Base for digital ICs and modules (bus devices, drivers, displays): CMOS inputs with hysteresis (VIL 0.3·VCC,
 * VIH 0.7·VCC), push-pull or open-drain outputs, a supply check, and an immediate re-solve whenever an output changes
 * so that a device answers within the same instant (an I2C slave acknowledging, a shift register latching).
 */
public abstract class DigitalModel implements ComponentModel {

    /** RELEASED = high impedance; WEAK_HIGH = only a weak internal pull-up (about 50 kΩ, like a PCF8574 or 8051 port). */
    public enum Out { LOW, HIGH, RELEASED, WEAK_HIGH }

    protected final String id;
    protected final String vccPin;
    protected double vcc;
    private final Map<String, Boolean> in = new HashMap<>(), prev = new HashMap<>();
    private final Map<String, Out> out = new HashMap<>();
    private final Set<String> openDrain = new HashSet<>();
    private final List<String> inputs;
    private boolean pending;
    protected final List<String> warnings = new ArrayList<>();
    private boolean warnedPower;
    protected long now;

    protected DigitalModel(String id, String vccPin, List<String> inputs) {
        this.id = id;
        this.vccPin = vccPin;
        this.inputs = inputs;
        for (String p : inputs) in.put(p, false);
    }

    /** Declare an output pin. Open-drain outputs can only pull low (RELEASED otherwise). */
    protected void output(String pin, boolean isOpenDrain, Out initial) {
        out.put(pin, initial);
        if (isOpenDrain) openDrain.add(pin);
    }

    protected void set(String pin, Out level) {
        if (openDrain.contains(pin) && level == Out.HIGH) level = Out.RELEASED;
        if (out.put(pin, level) != level) pending = true;
    }

    protected void set(String pin, boolean high) { set(pin, high ? Out.HIGH : Out.LOW); }

    protected Out output(String pin) { return out.get(pin); }

    /** Re-solve the circuit now (an analog part of the model changed, e.g. a transceiver switching its bus drivers). */
    protected void forceSolve() { pending = true; }

    protected boolean in(String pin) { return in.getOrDefault(pin, false); }
    protected boolean rose(String pin) { return in(pin) && !prev.getOrDefault(pin, false); }
    protected boolean fell(String pin) { return !in(pin) && prev.getOrDefault(pin, false); }
    protected boolean powered() { return vcc > 1.8; }
    long nowNs() { return now; }

    /** Inputs changed (edges available through rose/fell). */
    protected abstract void inputsChanged(long t);

    /** Input HIGH threshold (default CMOS 0.7·VCC). */
    protected double vih() { return 0.7 * vcc; }

    /** Input LOW threshold (default CMOS 0.3·VCC). */
    protected double vil() { return 0.3 * vcc; }

    /** Output drive resistance (Ω). */
    protected double outputResistance() { return 50; }

    /** Supply current drawn (A). */
    protected double supplyCurrent() { return 1e-3; }

    @Override public void stamp(Stamper s) {
        int gnd = s.node("GND");
        if (vccPin != null) s.resistor(s.node(vccPin), gnd, Math.max(1, Math.max(vcc, 3.3) / supplyCurrent()));
        for (var e : out.entrySet()) {
            int n = s.node(e.getKey());
            if (!powered()) continue;
            switch (e.getValue()) {
                case LOW -> { if (openDrain.contains(e.getKey())) s.resistor(n, gnd, 30); else s.thevenin(n, gnd, 0, outputResistance()); s.markDriver(n, 0); }
                case HIGH -> { s.thevenin(n, gnd, vcc, outputResistance()); s.markDriver(n, vcc); }
                case RELEASED -> { }
                case WEAK_HIGH -> s.thevenin(n, gnd, vcc, 50_000);
            }
        }
    }

    @Override public boolean update(SolutionView sol) {
        if (vccPin == null) return false;
        double v = sol.v(vccPin) - sol.v("GND");
        boolean changed = Math.abs(v - vcc) > 0.05 && out.values().stream().anyMatch(o -> o == Out.HIGH);
        vcc = v;
        return changed;
    }

    @Override public void commit(SolutionView sol, long t) {
        now = t;
        if (vccPin != null) vcc = sol.v(vccPin) - sol.v("GND");
        if (!powered()) {
            if (!warnedPower && vccPin != null && sol.connected(vccPin)) {
                warnedPower = true;
                warnings.add(id + " has no supply on " + vccPin + " (" + String.format("%.2f V", vcc) + "). Connect it to 3V3 or 5V.");
            }
            return;
        }
        double g = sol.v("GND");
        boolean any = false;
        prev.clear();
        prev.putAll(in);
        for (String p : inputs) {
            double v = sol.v(p) - g;
            boolean old = in.get(p);
            boolean lvl = v > vih() || (old && v > vil());
            if (Double.isNaN(v)) lvl = old;
            if (lvl != old) { in.put(p, lvl); any = true; }
        }
        if (any) inputsChanged(t);
    }

    @Override public long nextEvent(long t) { return pending ? t : timedEvent(t); }

    /** Next internal timed event (write cycle end, PWM...), or Long.MAX_VALUE. */
    protected long timedEvent(long t) { return Long.MAX_VALUE; }

    /** A timed event is due; return true if outputs changed. */
    protected boolean onTimer(long t) { return false; }

    @Override public boolean onTime(long t) {
        now = t;
        boolean ch = pending;
        pending = false;
        if (timedEvent(t) <= t) ch |= onTimer(t);
        ch |= pending;
        pending = false;
        return ch;
    }

    @Override public List<String> drainWarnings() {
        List<String> w = List.copyOf(warnings);
        warnings.clear();
        return w;
    }
}
