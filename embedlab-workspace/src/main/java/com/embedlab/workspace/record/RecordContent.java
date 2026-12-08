package com.embedlab.workspace.record;

import com.embedlab.circuit.api.ComponentDefinition;
import com.embedlab.circuit.api.PropertyDef;
import com.embedlab.circuit.model.Schematic;
import com.embedlab.circuit.model.Schematic.PlacedComponent;
import com.embedlab.circuit.netlist.Netlist;
import com.embedlab.circuit.netlist.NetlistBuilder;
import com.embedlab.circuit.registry.ComponentRegistry;
import com.embedlab.core.Units;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Auto-generated record content: bill of materials and pin-to-pin connections. */
public final class RecordContent {
    private RecordContent() {}

    public record BomLine(String component, String value, int quantity, String references) {}

    public record Connection(String net, String pins) {}

    private static final Set<String> NOT_IN_BOM = Set.of("GROUND", "VCC");

    /** Groups identical parts: "Resistor | 220 Ω, 0.25 W | 2 | R1, R2". */
    public static List<BomLine> bom(Schematic s, ComponentRegistry reg) {
        Map<String, List<String>> groups = new LinkedHashMap<>();
        Map<String, String[]> info = new LinkedHashMap<>();
        for (PlacedComponent c : s.components) {
            if (NOT_IN_BOM.contains(c.type)) continue;
            ComponentDefinition d = reg.find(c.type).orElse(null);
            String name = d == null ? c.type : d.displayName();
            String value = d == null ? "" : describe(c, d);
            String key = name + "|" + value;
            groups.computeIfAbsent(key, k -> new ArrayList<>()).add(c.id);
            info.putIfAbsent(key, new String[]{name, value});
        }
        List<BomLine> out = new ArrayList<>();
        for (Map.Entry<String, List<String>> e : groups.entrySet()) {
            String[] i = info.get(e.getKey());
            out.add(new BomLine(i[0], i[1], e.getValue().size(), String.join(", ", e.getValue())));
        }
        return out;
    }

    /** Short value description from the first meaningful properties. */
    static String describe(PlacedComponent c, ComponentDefinition d) {
        List<String> parts = new ArrayList<>();
        for (PropertyDef p : d.properties()) {
            if (p.type() == PropertyDef.Type.PROGRAM) {
                String prog = c.props.get(p.key());
                if (prog != null && !prog.isBlank()) parts.add("program " + prog);
                continue;
            }
            String v = c.props.getOrDefault(p.key(), p.defaultValue());
            if (v == null || v.isBlank() || p.live() && p.type() == PropertyDef.Type.BOOL) continue;
            String shown;
            if (p.type() == PropertyDef.Type.NUMBER && !p.unit().isBlank() && !p.unit().equals("%")) {
                double x = Units.parseOr(v, Double.NaN);
                shown = Double.isNaN(x) ? v + " " + p.unit() : p.unit().equals("MHz") ? v + " MHz" : Units.format(x, p.unit());
            } else if (p.type() == PropertyDef.Type.BOOL) {
                if (!Boolean.parseBoolean(v)) continue;
                shown = p.label().toLowerCase();
            } else shown = v + (p.unit().isBlank() ? "" : " " + p.unit());
            parts.add(shown);
            if (parts.size() >= 3) break;
        }
        return String.join(", ", parts);
    }

    /** Every net with at least two pins, e.g. "N3 | U1.PB3, R1.1". */
    public static List<Connection> connections(Schematic s, ComponentRegistry reg) {
        Netlist nl = NetlistBuilder.build(s, reg);
        List<Connection> out = new ArrayList<>();
        for (Netlist.Net n : nl.nets()) {
            if (n.pins().size() < 2) continue;
            List<String> pins = new ArrayList<>();
            for (Netlist.PinRef r : n.pins()) pins.add(r.toString());
            out.add(new Connection(n.name(), String.join(", ", pins)));
        }
        return out;
    }
}
