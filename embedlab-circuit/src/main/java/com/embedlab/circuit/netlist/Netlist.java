package com.embedlab.circuit.netlist;

import com.embedlab.circuit.model.Schematic.Pt;

import java.util.Collections;
import java.util.List;
import java.util.Map;

/**
 * Connectivity of a schematic: which component pins share a net. Net 0 is always the reference (ground) net
 * when one exists.
 */
public final class Netlist {

    public record PinRef(String componentId, String pin) {
        @Override public String toString() { return componentId + "." + pin; }
    }

    public record Net(int id, String name, List<PinRef> pins, List<String> wireIds, boolean named) {}

    private final List<Net> nets;
    private final Map<String, Map<String, Integer>> pinNet;
    private final Map<String, Integer> wireNet;
    private final Map<Pt, Integer> junctions;
    private final boolean hasGround;

    Netlist(List<Net> nets, Map<String, Map<String, Integer>> pinNet, Map<String, Integer> wireNet,
            Map<Pt, Integer> junctions, boolean hasGround) {
        this.nets = nets;
        this.pinNet = pinNet;
        this.wireNet = wireNet;
        this.junctions = junctions;
        this.hasGround = hasGround;
    }

    public List<Net> nets() { return Collections.unmodifiableList(nets); }

    public int netCount() { return nets.size(); }

    public Net net(int id) { return nets.get(id); }

    /** Net of a component pin, or -1 if unknown. */
    public int netOf(String componentId, String pin) {
        Map<String, Integer> m = pinNet.get(componentId);
        if (m == null) return -1;
        Integer n = m.get(pin);
        return n == null ? -1 : n;
    }

    public Map<String, Integer> pinsOf(String componentId) {
        return pinNet.getOrDefault(componentId, Map.of());
    }

    public int netOfWire(String wireId) { return wireNet.getOrDefault(wireId, -1); }

    /** Points where 3 or more connections meet (drawn as junction dots), with their net. */
    public Map<Pt, Integer> junctions() { return Collections.unmodifiableMap(junctions); }

    /** True if the schematic contains a ground reference (ground symbol or a ground-kind pin). */
    public boolean hasGround() { return hasGround; }

    public String netName(int id) { return id < 0 || id >= nets.size() ? "?" : nets.get(id).name(); }
}
