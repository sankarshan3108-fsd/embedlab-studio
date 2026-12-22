package com.embedlab.circuit.render;

import com.embedlab.circuit.api.ComponentDefinition;
import com.embedlab.circuit.api.ComponentModel;
import com.embedlab.circuit.api.DrawContext;
import com.embedlab.circuit.api.PinDef;
import com.embedlab.circuit.api.SymbolPainter;
import com.embedlab.circuit.model.Schematic;
import com.embedlab.circuit.model.Schematic.NetLabel;
import com.embedlab.circuit.model.Schematic.PlacedComponent;
import com.embedlab.circuit.model.Schematic.Pt;
import com.embedlab.circuit.model.Schematic.Wire;
import com.embedlab.circuit.netlist.Geometry;
import com.embedlab.circuit.netlist.Netlist;
import com.embedlab.circuit.registry.ComponentRegistry;
import com.embedlab.circuit.sim.NetState;

import java.util.Map;
import java.util.Optional;
import java.util.Set;

/** Draws a schematic through any {@link SymbolPainter} (screen canvas, SVG export, thumbnails). */
public final class SchematicRenderer {
    private SchematicRenderer() {}

    /** Live simulation access for colouring wires and animating parts; null when not simulating. */
    public interface Live {
        ComponentModel model(String componentId);
        long now();
        NetState netState(int net);
        double pinVoltage(String componentId, String pin);
    }

    /** Theme tokens for wire states (the painter resolves them for Paper or Graphite). */
    public static final String HIGH = SymbolPainter.WIRE_HIGH, LOW = SymbolPainter.WIRE_LOW, ANALOG = SymbolPainter.WIRE_ANALOG,
            HIGHZ = SymbolPainter.WIRE_HIZ, CONFLICT = SymbolPainter.WIRE_CONFLICT;

    /**
     * Line style paired with each wire colour so states stay distinguishable without colour (colour-blind safe):
     * HIGH solid and heavier, LOW dashed, analog solid, Hi-Z dotted, conflict dash-dot and heaviest.
     */
    public static double[] wireDash(NetState st) { return st == null ? new double[0] : wireDash(st.kind()); }

    public static double[] wireDash(NetState.Kind k) {
        return switch (k) {
            case LOW -> new double[]{7, 4};
            case HIGH_Z -> new double[]{1.5, 4};
            case CONFLICT -> new double[]{9, 3, 2, 3};
            default -> new double[0];
        };
    }

    public static double wireWidth(NetState st) { return st == null ? 1.6 : wireWidth(st.kind()); }

    public static double wireWidth(NetState.Kind k) {
        return switch (k) {
            case HIGH -> 2.6;
            case LOW -> 2.2;
            case CONFLICT -> 3.0;
            case HIGH_Z -> 1.6;
            default -> 2.0;
        };
    }

    public static String wireColor(NetState st) {
        if (st == null) return SymbolPainter.FG;
        return switch (st.kind()) {
            case HIGH -> HIGH;
            case LOW -> LOW;
            case ANALOG -> ANALOG;
            case HIGH_Z -> HIGHZ;
            case CONFLICT -> CONFLICT;
            case UNKNOWN -> SymbolPainter.FG;
        };
    }

    public static void render(SymbolPainter p, Schematic s, ComponentRegistry reg, Netlist nl, Live live,
                              Set<String> selected, String selectColor) {
        // wires
        for (Wire w : s.wires) {
            if (w.points.size() < 2) continue;
            NetState st = live != null && nl != null ? live.netState(nl.netOfWire(w.id)) : null;
            boolean sel = selected != null && selected.contains(w.id);
            p.stroke(sel ? selectColor : wireColor(st));
            p.lineWidth(sel ? 3 : wireWidth(st));
            p.dash(sel ? new double[0] : wireDash(st));
            double[] xs = new double[w.points.size()], ys = new double[w.points.size()];
            for (int i = 0; i < xs.length; i++) { xs[i] = w.points.get(i).x; ys[i] = w.points.get(i).y; }
            p.polyline(xs, ys);
            p.dash();
        }
        // junction dots
        if (nl != null) {
            for (Map.Entry<Pt, Integer> j : nl.junctions().entrySet()) {
                NetState st = live != null ? live.netState(j.getValue()) : null;
                p.fill(wireColor(st));
                p.fillCircle(j.getKey().x, j.getKey().y, 3.5);
            }
        }
        // net labels
        for (NetLabel l : s.labels) {
            boolean sel = selected != null && selected.contains(l.id);
            String name = l.name == null ? "" : l.name;
            double w = Math.max(30, name.length() * 6.5 + 14);
            p.stroke(sel ? selectColor : SymbolPainter.ACCENT);
            p.lineWidth(sel ? 2.5 : 1.3);
            p.polygon(new double[]{l.x, l.x + 8, l.x + w, l.x + w, l.x + 8},
                    new double[]{l.y, l.y - 8, l.y - 8, l.y + 8, l.y + 8});
            p.fill(SymbolPainter.ACCENT);
            p.text(l.x + 11, l.y + 4, name, 10, SymbolPainter.Align.LEFT);
        }
        // components
        for (PlacedComponent c : s.components) {
            Optional<ComponentDefinition> od = reg.find(c.type);
            p.push();
            p.translate(c.x, c.y);
            p.rotate(c.rotation);
            if (c.flip) p.scale(-1, 1);
            if (od.isEmpty()) {
                // a part removed in 2.0 (or from a newer version): kept in the file, shown as a placeholder, not simulated
                p.stroke(SymbolPainter.MUTED);
                p.lineWidth(1.2);
                p.dash(5, 4);
                p.rect(-60, -30, 120, 60);
                p.dash();
                p.fill(SymbolPainter.MUTED);
                p.text(0, -6, c.id + " · " + c.type, 10, SymbolPainter.Align.CENTER);
                p.text(0, 12, "not available in 2.0", 9, SymbolPainter.Align.CENTER);
            } else {
                ComponentDefinition d = od.get();
                d.draw(p, context(c, live));
                // pin stubs: show unconnected pins as small open circles when editing
                if (live == null && nl != null) {
                    for (PinDef pin : d.pins(c)) {
                        int net = nl.netOf(c.id, pin.name());
                        Netlist.Net n = net < 0 ? null : nl.net(net);
                        boolean alone = n == null || (n.pins().size() <= 1 && n.wireIds().isEmpty() && !n.named());
                        if (alone) {
                            p.stroke(SymbolPainter.MUTED);
                            p.lineWidth(1);
                            p.circle(pin.x(), pin.y(), 3);
                        }
                    }
                }
                if (selected != null && selected.contains(c.id)) {
                    ComponentDefinition.Bounds b = d.bounds(c);
                    p.stroke(selectColor);
                    p.lineWidth(1.5);
                    p.roundRect(b.x() - 4, b.y() - 4, b.w() + 8, b.h() + 8, 6);
                }
            }
            p.pop();
        }
    }

    public static DrawContext context(PlacedComponent c, Live live) {
        return new DrawContext() {
            @Override public PlacedComponent component() { return c; }
            @Override public ComponentModel model() { return live == null ? null : live.model(c.id); }
            @Override public long now() { return live == null ? 0 : live.now(); }
            @Override public double pinVoltage(String pin) { return live == null ? Double.NaN : live.pinVoltage(c.id, pin); }
        };
    }

    /** World bounds {minX, minY, maxX, maxY} of everything in the schematic (empty → small default box). */
    public static double[] extent(Schematic s, ComponentRegistry reg) {
        double minX = Double.MAX_VALUE, minY = Double.MAX_VALUE, maxX = -Double.MAX_VALUE, maxY = -Double.MAX_VALUE;
        for (PlacedComponent c : s.components) {
            Optional<ComponentDefinition> d = reg.find(c.type);
            int[] b = d.isPresent() ? Geometry.worldBounds(c, d.get()) : new int[]{c.x - 30, c.y - 20, 60, 40};
            minX = Math.min(minX, b[0]); minY = Math.min(minY, b[1]);
            maxX = Math.max(maxX, b[0] + b[2]); maxY = Math.max(maxY, b[1] + b[3]);
        }
        for (Wire w : s.wires) for (Pt p : w.points) {
            minX = Math.min(minX, p.x); minY = Math.min(minY, p.y); maxX = Math.max(maxX, p.x); maxY = Math.max(maxY, p.y);
        }
        for (NetLabel l : s.labels) {
            minX = Math.min(minX, l.x); minY = Math.min(minY, l.y - 10); maxX = Math.max(maxX, l.x + 80); maxY = Math.max(maxY, l.y + 10);
        }
        if (minX == Double.MAX_VALUE) return new double[]{0, 0, 400, 300};
        return new double[]{minX - 30, minY - 40, maxX + 30, maxY + 40};
    }

    /** Export the schematic as an SVG document. */
    public static String toSvg(Schematic s, ComponentRegistry reg, Netlist nl) {
        SvgPainter p = new SvgPainter();
        render(p, s, reg, nl, null, null, SymbolPainter.ACCENT);
        double[] e = extent(s, reg);
        return p.document(e[0], e[1], e[2] - e[0], e[3] - e[1]);
    }
}
