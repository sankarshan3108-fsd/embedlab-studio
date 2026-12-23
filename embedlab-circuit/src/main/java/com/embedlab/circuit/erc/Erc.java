package com.embedlab.circuit.erc;

import com.embedlab.circuit.api.ComponentDefinition;
import com.embedlab.circuit.api.PinDef;
import com.embedlab.circuit.model.Schematic;
import com.embedlab.circuit.model.Schematic.PlacedComponent;
import com.embedlab.circuit.netlist.Netlist;
import com.embedlab.circuit.netlist.Netlist.PinRef;
import com.embedlab.circuit.registry.ComponentRegistry;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * Electrical rule check, run before every simulation. Every issue names the component/pin and explains the
 * fix in plain English. Issues are warnings: the student may still run the circuit.
 */
public final class Erc {
    private Erc() {}

    public enum Severity { ERROR, WARNING, INFO }

    public record Issue(Severity severity, String componentId, String pin, String message, String hint) {
        @Override public String toString() {
            return severity + ": " + message + (hint.isBlank() ? "" : " — " + hint);
        }
    }

    public static List<Issue> check(Schematic s, ComponentRegistry reg, Netlist nl) {
        List<Issue> out = new ArrayList<>();
        Map<String, PlacedComponent> comps = new HashMap<>();
        Map<String, ComponentDefinition> defs = new HashMap<>();
        for (PlacedComponent c : s.components) {
            comps.put(c.id, c);
            Optional<ComponentDefinition> d = reg.find(c.type);
            if (d.isEmpty()) {
                out.add(new Issue(Severity.WARNING, c.id, null, c.id + " (" + c.type + ") is not available in this version and is not simulated.",
                        "It was removed in EmbedLab 2.0 (or comes from a newer version). Delete the placeholder or replace it with a 2.0 part."));
            } else defs.put(c.id, d.get());
        }

        // per-net pin kinds
        Map<Integer, List<PinRef>> netPins = new HashMap<>();
        for (Netlist.Net n : nl.nets()) netPins.put(n.id(), n.pins());

        boolean anyPower = false;
        for (PlacedComponent c : s.components) {
            ComponentDefinition d = defs.get(c.id);
            if (d == null) continue;
            for (PinDef p : d.pins(c)) {
                if (p.kind() == PinDef.Kind.POWER_OUT) anyPower = true;
                int net = nl.netOf(c.id, p.name());
                Netlist.Net n = net < 0 ? null : nl.net(net);
                boolean alone = n == null || (n.pins().size() <= 1 && n.wireIds().isEmpty() && !n.named());
                if (alone && d.requiresConnection(p)) {
                    out.add(new Issue(Severity.WARNING, c.id, p.name(),
                            "Pin " + c.id + "." + p.name() + " (" + (p.function().isBlank() ? p.name() : p.function()) + ") is not connected.",
                            "Draw a wire from this pin, or delete the part if it is not needed."));
                }
            }
        }

        // missing ground
        if (anyPower && !nl.hasGround()) {
            out.add(new Issue(Severity.ERROR, null, null, "The circuit has no ground (0 V reference).",
                    "Place a Ground symbol and connect it to the negative side of your supply and the GND of every board."));
        }

        for (Netlist.Net n : nl.nets()) {
            List<PinRef> pins = n.pins();
            List<PinRef> powerOut = new ArrayList<>();
            List<PinRef> outputs = new ArrayList<>();
            List<PinRef> grounds = new ArrayList<>();
            for (PinRef r : pins) {
                PinDef p = pinDef(defs, comps, r);
                if (p == null) continue;
                switch (p.kind()) {
                    case POWER_OUT -> powerOut.add(r);
                    case OUTPUT -> outputs.add(r);
                    case GROUND -> grounds.add(r);
                    default -> { }
                }
            }
            boolean isGroundNet = n.id() == 0 && nl.hasGround();

            // shorted supply
            for (PinRef r : powerOut) {
                double nominal = defs.get(r.componentId()).nominalVoltage(comps.get(r.componentId()), r.pin());
                if ((isGroundNet || !grounds.isEmpty()) && !(nominal == 0)) {
                    out.add(new Issue(Severity.ERROR, r.componentId(), r.pin(),
                            "Short circuit: supply output " + r + " is connected directly to ground.",
                            "Remove the wire between the supply output and GND; put a load (resistor, LED + resistor) in between."));
                }
            }
            // two supplies with different voltages on one net
            Set<Double> volts = new HashSet<>();
            for (PinRef r : powerOut) {
                double v = defs.get(r.componentId()).nominalVoltage(comps.get(r.componentId()), r.pin());
                if (!Double.isNaN(v)) volts.add(Math.round(v * 100) / 100.0);
            }
            if (volts.size() > 1) {
                out.add(new Issue(Severity.ERROR, powerOut.get(0).componentId(), powerOut.get(0).pin(),
                        "Supplies with different voltages " + volts + " are connected together on net " + n.name() + ".",
                        "Each rail must come from one source. Separate the nets."));
            }
            // output-to-output conflicts
            Set<String> drivers = new HashSet<>();
            for (PinRef r : outputs) drivers.add(r.componentId());
            for (PinRef r : powerOut) drivers.add(r.componentId());
            if (outputs.size() >= 2 || (!outputs.isEmpty() && !powerOut.isEmpty())) {
                if (drivers.size() >= 2) {
                    PinRef first = !outputs.isEmpty() ? outputs.get(0) : powerOut.get(0);
                    out.add(new Issue(Severity.WARNING, first.componentId(), first.pin(),
                            "Two outputs drive net " + n.name() + " (" + outputs + powerOut + ").",
                            "If they disagree, large currents flow and the level is undefined (X). Use only one driver per net."));
                }
            }
            // over-voltage
            double maxNominal = Double.NEGATIVE_INFINITY;
            for (PinRef r : powerOut) {
                double v = defs.get(r.componentId()).nominalVoltage(comps.get(r.componentId()), r.pin());
                if (!Double.isNaN(v)) maxNominal = Math.max(maxNominal, v);
            }
            if (maxNominal > 0) {
                for (PinRef r : pins) {
                    ComponentDefinition d = defs.get(r.componentId());
                    if (d == null) continue;
                    double max = d.pinMaxVoltage(comps.get(r.componentId()), r.pin());
                    if (maxNominal > max + 0.05) {
                        out.add(new Issue(Severity.WARNING, r.componentId(), r.pin(),
                                String.format("%s is a %.1f V-max pin but net %s carries %.1f V.", r, max, n.name(), maxNominal),
                                "Use a logic-level shifter (BSS138) or a resistor divider to bring the signal down."));
                    }
                }
            }
        }

        // LED without current-limiting resistor
        for (PlacedComponent c : s.components) {
            if (!"LED".equals(c.type) && !"RGB_LED".equals(c.type)) continue;
            int a = nl.netOf(c.id, "A"), k = nl.netOf(c.id, "K");
            if (a < 0 || k < 0) continue;
            boolean aStiff = stiffSource(defs, comps, nl, a, c.id, true);
            boolean kStiff = stiffSource(defs, comps, nl, k, c.id, false);
            if (aStiff && kStiff) {
                out.add(new Issue(Severity.WARNING, c.id, null,
                        "LED " + c.id + " has no current-limiting resistor.",
                        "Add a series resistor R = (Vs − Vf) / If, e.g. (5 − 2) / 0.010 = 300 Ω (330 Ω standard). "
                                + "Without it the LED (and the pin driving it) can be damaged."));
            }
        }
        // relay coil without a flyback diode
        for (PlacedComponent c : s.components) {
            if (!"RELAY".equals(c.type)) continue;
            int plus = nl.netOf(c.id, "COIL+"), minus = nl.netOf(c.id, "COIL-");
            if (plus < 0 || minus < 0) continue;
            boolean diode = false;
            for (PlacedComponent d : s.components) {
                if (!"DIODE".equals(d.type)) continue;
                if (nl.netOf(d.id, "K") == plus && nl.netOf(d.id, "A") == minus) diode = true;
            }
            if (!diode) out.add(new Issue(Severity.WARNING, c.id, null,
                    "Relay " + c.id + " has no flyback diode across its coil.",
                    "When the coil is switched off it produces a high-voltage spike that can destroy the transistor or pin. "
                            + "Add a diode (1N4148/1N4007) across the coil: cathode to COIL+, anode to COIL−."));
        }
        out.addAll(LabRules.check(s, comps, defs, nl));
        return out;
    }

    private static PinDef pinDef(Map<String, ComponentDefinition> defs, Map<String, PlacedComponent> comps, PinRef r) {
        ComponentDefinition d = defs.get(r.componentId());
        if (d == null) return null;
        for (PinDef p : d.pins(comps.get(r.componentId()))) if (p.name().equals(r.pin())) return p;
        return null;
    }

    /** Parts that are (nearly) 0 Ω when closed: an LED behind one of these still has no current limiting. */
    private static final Set<String> ZERO_OHM = Set.of("SWITCH", "PUSH_BUTTON", "SPDT_SWITCH", "AMMETER", "FUSE");

    /**
     * Does this net reach a low-impedance source/sink without passing through a resistor?
     * Searches through zero-ohm parts (switches, buttons, ammeters).
     */
    private static boolean stiffSource(Map<String, ComponentDefinition> defs, Map<String, PlacedComponent> comps,
                                       Netlist nl, int startNet, String ledId, boolean high) {
        Set<Integer> seen = new HashSet<>();
        java.util.ArrayDeque<Integer> queue = new java.util.ArrayDeque<>();
        queue.add(startNet);
        while (!queue.isEmpty()) {
            int net = queue.poll();
            if (!seen.add(net)) continue;
            if (!high && net == 0 && nl.hasGround()) return true;
            for (PinRef r : nl.net(net).pins()) {
                if (r.componentId().equals(ledId)) continue;
                PinDef p = pinDef(defs, comps, r);
                if (p == null) continue;
                switch (p.kind()) {
                    case POWER_OUT, OUTPUT, BIDIR -> { return true; }
                    case GROUND -> { if (!high) return true; }
                    default -> { }
                }
                PlacedComponent pc = comps.get(r.componentId());
                if (pc != null && ZERO_OHM.contains(pc.type)) {
                    for (int other : nl.pinsOf(pc.id).values()) if (other >= 0) queue.add(other);
                }
            }
        }
        return false;
    }
}
