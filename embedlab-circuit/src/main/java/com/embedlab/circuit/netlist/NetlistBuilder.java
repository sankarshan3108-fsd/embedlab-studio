package com.embedlab.circuit.netlist;

import com.embedlab.circuit.api.ComponentDefinition;
import com.embedlab.circuit.api.PinDef;
import com.embedlab.circuit.model.Schematic;
import com.embedlab.circuit.model.Schematic.NetLabel;
import com.embedlab.circuit.model.Schematic.PlacedComponent;
import com.embedlab.circuit.model.Schematic.Pt;
import com.embedlab.circuit.model.Schematic.Wire;
import com.embedlab.circuit.registry.ComponentRegistry;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * Builds a {@link Netlist}. Connection rules:
 * <ul>
 *   <li>Everything at the same grid point is connected (pins, wire vertices, labels).</li>
 *   <li>All vertices of one wire are connected.</li>
 *   <li>A pin, wire end or label lying on another wire's segment connects to it (T-junction).
 *       Wires that merely cross do <b>not</b> connect.</li>
 *   <li>Net labels with the same name connect; pins with the same global net name (GND, +5V) connect.</li>
 * </ul>
 */
public final class NetlistBuilder {

    private final Map<Pt, Pt> parent = new HashMap<>();

    private Pt find(Pt p) {
        Pt r = parent.computeIfAbsent(p, k -> k);
        while (!r.equals(parent.get(r))) r = parent.get(r);
        // path compression
        Pt c = p;
        while (!c.equals(r)) {
            Pt next = parent.get(c);
            parent.put(c, r);
            c = next;
        }
        return r;
    }

    private void union(Pt a, Pt b) {
        Pt ra = find(a), rb = find(b);
        if (!ra.equals(rb)) parent.put(ra, rb);
    }

    public static Netlist build(Schematic s, ComponentRegistry reg) {
        return new NetlistBuilder().doBuild(s, reg);
    }

    private Netlist doBuild(Schematic s, ComponentRegistry reg) {
        // 1. collect pins
        Map<Pt, List<Netlist.PinRef>> pinsAt = new LinkedHashMap<>();
        Map<String, Pt> globalAnchor = new HashMap<>();
        List<Pt> groundKindPins = new ArrayList<>();
        Pt gndGlobal = null;
        for (PlacedComponent c : s.components) {
            Optional<ComponentDefinition> od = reg.find(c.type);
            if (od.isEmpty()) continue;
            ComponentDefinition d = od.get();
            for (PinDef p : d.pins(c)) {
                Pt w = Geometry.pinWorld(c, p);
                find(w);
                pinsAt.computeIfAbsent(w, k -> new ArrayList<>()).add(new Netlist.PinRef(c.id, p.name()));
                String g = d.globalNet(c, p.name());
                if (g != null && !g.isBlank()) {
                    Pt anchor = globalAnchor.putIfAbsent(g, w);
                    if (anchor != null) union(anchor, w);
                    if (g.equals("GND") && gndGlobal == null) gndGlobal = w;
                }
                if (p.kind() == PinDef.Kind.GROUND) groundKindPins.add(w);
            }
        }

        // 2. special points: pins, wire endpoints, labels
        Set<Pt> special = new HashSet<>(pinsAt.keySet());
        for (Wire w : s.wires) {
            if (w.points.isEmpty()) continue;
            special.add(w.points.get(0));
            special.add(w.points.get(w.points.size() - 1));
            for (Pt p : w.points) find(p);
            for (int i = 1; i < w.points.size(); i++) union(w.points.get(i - 1), w.points.get(i));
        }
        Map<String, Pt> labelAnchor = new HashMap<>();
        for (NetLabel l : s.labels) {
            Pt p = new Pt(l.x, l.y);
            special.add(p);
            find(p);
            if (l.name != null && !l.name.isBlank()) {
                Pt a = labelAnchor.putIfAbsent(l.name.trim(), p);
                if (a != null) union(a, p);
                Pt g = globalAnchor.get(l.name.trim());
                if (g != null) union(g, p);
            }
        }

        // 3. T-junctions: special points lying on wire segments
        Map<Pt, Integer> connCount = new HashMap<>();
        for (Wire w : s.wires) {
            if (w.points.size() < 2) continue;
            connCount.merge(w.points.get(0), 1, Integer::sum);
            connCount.merge(w.points.get(w.points.size() - 1), 1, Integer::sum);
            for (int i = 1; i < w.points.size() - 1; i++) connCount.merge(w.points.get(i), 2, Integer::sum);
            for (int i = 1; i < w.points.size(); i++) {
                Pt a = w.points.get(i - 1), b = w.points.get(i);
                for (Pt p : special) {
                    if (Geometry.onSegment(p, a, b)) {
                        union(p, a);
                        if (!p.equals(a) && !p.equals(b)) connCount.merge(p, 2, Integer::sum);
                    }
                }
            }
        }
        for (Map.Entry<Pt, List<Netlist.PinRef>> e : pinsAt.entrySet()) connCount.merge(e.getKey(), e.getValue().size(), Integer::sum);

        // 4. reference net
        Pt refPt = gndGlobal != null ? gndGlobal : (groundKindPins.isEmpty() ? null : groundKindPins.get(0));
        boolean hasGround = refPt != null;

        // 5. number nets: reference first, then in order of appearance
        Map<Pt, Integer> rootId = new LinkedHashMap<>();
        List<List<Netlist.PinRef>> netPins = new ArrayList<>();
        List<List<String>> netWires = new ArrayList<>();
        if (refPt != null) {
            rootId.put(find(refPt), 0);
            netPins.add(new ArrayList<>());
            netWires.add(new ArrayList<>());
        }
        java.util.function.Function<Pt, Integer> idOf = p -> rootId.computeIfAbsent(find(p), k -> {
            netPins.add(new ArrayList<>());
            netWires.add(new ArrayList<>());
            return netPins.size() - 1;
        });
        Map<String, Map<String, Integer>> pinNet = new LinkedHashMap<>();
        for (Map.Entry<Pt, List<Netlist.PinRef>> e : pinsAt.entrySet()) {
            int id = idOf.apply(e.getKey());
            for (Netlist.PinRef r : e.getValue()) {
                netPins.get(id).add(r);
                pinNet.computeIfAbsent(r.componentId(), k -> new LinkedHashMap<>()).put(r.pin(), id);
            }
        }
        Map<String, Integer> wireNet = new HashMap<>();
        for (Wire w : s.wires) {
            if (w.points.isEmpty()) continue;
            int id = idOf.apply(w.points.get(0));
            netWires.get(id).add(w.id);
            wireNet.put(w.id, id);
        }

        // 6. names: label > global name > auto
        Map<Integer, String> names = new HashMap<>();
        for (NetLabel l : s.labels) {
            if (l.name == null || l.name.isBlank()) continue;
            names.putIfAbsent(idOf.apply(new Pt(l.x, l.y)), l.name.trim());
        }
        for (Map.Entry<String, Pt> g : globalAnchor.entrySet()) names.putIfAbsent(idOf.apply(g.getValue()), g.getKey());
        if (hasGround) names.putIfAbsent(0, "GND");

        List<Netlist.Net> nets = new ArrayList<>();
        for (int i = 0; i < netPins.size(); i++) {
            String n = names.get(i);
            nets.add(new Netlist.Net(i, n != null ? n : "N" + i, netPins.get(i), netWires.get(i), n != null));
        }

        Map<Pt, Integer> junctions = new LinkedHashMap<>();
        for (Map.Entry<Pt, Integer> e : connCount.entrySet()) {
            if (e.getValue() >= 3 && parent.containsKey(e.getKey())) junctions.put(e.getKey(), idOf.apply(e.getKey()));
        }
        return new Netlist(nets, pinNet, wireNet, junctions, hasGround);
    }
}
