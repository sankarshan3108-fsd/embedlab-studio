package com.embedlab.circuit.model;

import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/** A schematic: placed components, wires and net labels. Pure data (serialised into .embl files). */
@JsonIgnoreProperties(ignoreUnknown = true)
public class Schematic {
    public List<PlacedComponent> components = new ArrayList<>();
    public List<Wire> wires = new ArrayList<>();
    public List<NetLabel> labels = new ArrayList<>();

    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class PlacedComponent {
        /** Reference designator, e.g. "R1", "D2", "U1". Unique in the schematic. */
        public String id;
        /** Component type id from the registry, e.g. "RESISTOR". */
        public String type;
        /** Grid position of the component origin (world units, multiples of the grid). */
        public int x, y;
        /** Rotation in degrees: 0, 90, 180, 270. */
        public int rotation;
        public boolean flip;
        public Map<String, String> props = new LinkedHashMap<>();

        public PlacedComponent() {}

        public PlacedComponent(String id, String type, int x, int y) {
            this.id = id; this.type = type; this.x = x; this.y = y;
        }

        public String prop(String key, String fallback) {
            String v = props.get(key);
            return v == null || v.isBlank() ? fallback : v;
        }

        public PlacedComponent copy() {
            PlacedComponent c = new PlacedComponent(id, type, x, y);
            c.rotation = rotation; c.flip = flip; c.props = new LinkedHashMap<>(props);
            return c;
        }
    }

    /** An orthogonal polyline of grid points. Connects at its end points and at junctions. */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class Wire {
        public String id;
        public List<Pt> points = new ArrayList<>();

        public Wire() {}
        public Wire(String id, List<Pt> pts) { this.id = id; this.points = new ArrayList<>(pts); }

        public Wire copy() {
            Wire w = new Wire();
            w.id = id;
            for (Pt p : points) w.points.add(new Pt(p.x, p.y));
            return w;
        }
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class NetLabel {
        public String id;
        public String name;
        public int x, y;

        public NetLabel() {}
        public NetLabel(String id, String name, int x, int y) { this.id = id; this.name = name; this.x = x; this.y = y; }
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class Pt {
        public int x, y;
        public Pt() {}
        public Pt(int x, int y) { this.x = x; this.y = y; }
        @Override public boolean equals(Object o) { return o instanceof Pt p && p.x == x && p.y == y; }
        @Override public int hashCode() { return x * 31_337 + y; }
        @Override public String toString() { return "(" + x + "," + y + ")"; }
    }

    @JsonIgnore
    public Optional<PlacedComponent> component(String id) {
        return components.stream().filter(c -> c.id.equals(id)).findFirst();
    }

    /** Next free reference designator with the given prefix, e.g. nextId("R") → "R3". */
    public String nextId(String prefix) {
        int n = 1;
        while (true) {
            String id = prefix + n;
            if (component(id).isEmpty()) return id;
            n++;
        }
    }

    public Schematic deepCopy() {
        Schematic s = new Schematic();
        for (PlacedComponent c : components) s.components.add(c.copy());
        for (Wire w : wires) s.wires.add(w.copy());
        for (NetLabel l : labels) s.labels.add(new NetLabel(l.id, l.name, l.x, l.y));
        return s;
    }
}
