package com.embedlab.circuit;

import com.embedlab.circuit.api.PinDef;
import com.embedlab.circuit.model.Schematic;
import com.embedlab.circuit.model.Schematic.PlacedComponent;
import com.embedlab.circuit.model.Schematic.Pt;
import com.embedlab.circuit.netlist.Geometry;
import com.embedlab.circuit.registry.ComponentRegistry;

import java.util.List;

/** Small fluent helper for building schematics in tests. */
public final class TestCircuit {
    public final Schematic s = new Schematic();
    public final ComponentRegistry reg = ComponentRegistry.loadDefault();
    private int wires;

    public TestCircuit add(String type, String id, int x, int y, String... kv) {
        PlacedComponent c = new PlacedComponent(id, type, x, y);
        for (int i = 0; i + 1 < kv.length; i += 2) c.props.put(kv[i], kv[i + 1]);
        s.components.add(c);
        return this;
    }

    public Pt pin(String id, String pin) {
        PlacedComponent c = s.component(id).orElseThrow();
        PinDef p = reg.get(c.type).pins(c).stream().filter(x -> x.name().equals(pin)).findFirst().orElseThrow();
        return Geometry.pinWorld(c, p);
    }

    /** Connect two pins with a wire (L-shaped orthogonal route: vertical first, then horizontal). */
    public TestCircuit wire(String a, String pa, String b, String pb) {
        Pt p1 = pin(a, pa), p2 = pin(b, pb);
        List<Pt> pts = p1.x == p2.x || p1.y == p2.y ? List.of(p1, p2) : List.of(p1, new Pt(p1.x, p2.y), p2);
        s.wires.add(new Schematic.Wire("W" + (++wires), pts));
        return this;
    }

    private int labels;

    /** Connect pins ("R1.1", "U1.GPIO21" …) into one net with net labels placed on the pins (no wire routing). */
    public TestCircuit net(String name, String... refs) {
        for (String r : refs) {
            int d = r.indexOf('.');
            Pt at = pin(r.substring(0, d), r.substring(d + 1));
            s.labels.add(new Schematic.NetLabel("NL" + (++labels), name, at.x, at.y));
        }
        return this;
    }

    public TestCircuit rawWire(Pt... pts) {
        s.wires.add(new Schematic.Wire("W" + (++wires), List.of(pts)));
        return this;
    }
}
