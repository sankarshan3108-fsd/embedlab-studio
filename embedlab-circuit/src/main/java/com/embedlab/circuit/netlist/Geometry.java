package com.embedlab.circuit.netlist;

import com.embedlab.circuit.api.ComponentDefinition;
import com.embedlab.circuit.api.PinDef;
import com.embedlab.circuit.model.Schematic.PlacedComponent;
import com.embedlab.circuit.model.Schematic.Pt;

/**
 * Local → world transforms. A component is first mirrored (flip: x → −x), then rotated clockwise on screen
 * by its rotation (screen y points down), then translated to its position.
 */
public final class Geometry {
    private Geometry() {}

    public static Pt toWorld(PlacedComponent c, int lx, int ly) {
        int x = c.flip ? -lx : lx;
        int y = ly;
        int rx, ry;
        switch (((c.rotation % 360) + 360) % 360) {
            case 90 -> { rx = -y; ry = x; }
            case 180 -> { rx = -x; ry = -y; }
            case 270 -> { rx = y; ry = -x; }
            default -> { rx = x; ry = y; }
        }
        return new Pt(c.x + rx, c.y + ry);
    }

    public static Pt pinWorld(PlacedComponent c, PinDef p) { return toWorld(c, p.x(), p.y()); }

    /** World-space axis-aligned bounds {x, y, w, h}. */
    public static int[] worldBounds(PlacedComponent c, ComponentDefinition d) {
        ComponentDefinition.Bounds b = d.bounds(c);
        Pt a = toWorld(c, b.x(), b.y());
        Pt z = toWorld(c, b.x() + b.w(), b.y() + b.h());
        int x = Math.min(a.x, z.x), y = Math.min(a.y, z.y);
        return new int[]{x, y, Math.abs(z.x - a.x), Math.abs(z.y - a.y)};
    }

    /** True if point p lies on the axis-aligned segment a–b (inclusive). */
    public static boolean onSegment(Pt p, Pt a, Pt b) {
        if (a.x == b.x) return p.x == a.x && p.y >= Math.min(a.y, b.y) && p.y <= Math.max(a.y, b.y);
        if (a.y == b.y) return p.y == a.y && p.x >= Math.min(a.x, b.x) && p.x <= Math.max(a.x, b.x);
        // diagonal segment (should not happen with orthogonal routing): exact collinearity check
        long cross = (long) (b.x - a.x) * (p.y - a.y) - (long) (b.y - a.y) * (p.x - a.x);
        return cross == 0 && p.x >= Math.min(a.x, b.x) && p.x <= Math.max(a.x, b.x)
                && p.y >= Math.min(a.y, b.y) && p.y <= Math.max(a.y, b.y);
    }

    /** Distance from point (px,py) to segment a–b. */
    public static double distToSegment(double px, double py, Pt a, Pt b) {
        double dx = b.x - a.x, dy = b.y - a.y;
        double len2 = dx * dx + dy * dy;
        double t = len2 == 0 ? 0 : Math.max(0, Math.min(1, ((px - a.x) * dx + (py - a.y) * dy) / len2));
        double cx = a.x + t * dx, cy = a.y + t * dy;
        return Math.hypot(px - cx, py - cy);
    }
}
