package com.embedlab.app.ui.workbench;

import com.embedlab.app.ui.Theme;
import com.embedlab.circuit.api.ComponentDefinition;
import com.embedlab.circuit.api.Grid;
import com.embedlab.circuit.api.PinDef;
import com.embedlab.circuit.erc.Erc;
import com.embedlab.circuit.model.Schematic;
import com.embedlab.circuit.model.Schematic.NetLabel;
import com.embedlab.circuit.model.Schematic.PlacedComponent;
import com.embedlab.circuit.model.Schematic.Pt;
import com.embedlab.circuit.model.Schematic.Wire;
import com.embedlab.circuit.netlist.Geometry;
import com.embedlab.circuit.netlist.Netlist;
import com.embedlab.circuit.netlist.NetlistBuilder;
import com.embedlab.circuit.registry.ComponentRegistry;
import com.embedlab.circuit.render.SchematicRenderer;
import com.embedlab.circuit.sim.NetState;
import com.embedlab.core.LogicFamily;
import com.embedlab.core.LogicLevel;
import com.embedlab.core.Units;
import javafx.geometry.Point2D;
import javafx.scene.Cursor;
import javafx.scene.canvas.Canvas;
import javafx.scene.canvas.GraphicsContext;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.input.MouseButton;
import javafx.scene.input.MouseEvent;
import javafx.scene.input.ScrollEvent;
import javafx.scene.input.TransferMode;
import javafx.scene.layout.Pane;
import javafx.scene.paint.Color;
import javafx.scene.text.Font;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import java.util.function.Supplier;

/** Interactive schematic editor canvas. */
public final class SchematicCanvas extends Pane {

    public enum Tool { SELECT, WIRE, LABEL, PLACE }

    public static final String DND_TYPE_PREFIX = "embedlab-component:";

    private final Canvas canvas = new Canvas();
    private final ComponentRegistry reg;
    private Schematic s;
    private Netlist netlist;

    // view transform: screen = world·scale + offset
    private double scale = 1.0, offX = 60, offY = 60;

    private Tool tool = Tool.SELECT;
    private String placeType;
    private final Set<String> selection = new LinkedHashSet<>();

    // interaction state
    private Point2D pressScreen, lastWorld;
    private boolean dragging, panning, rubber, movedSomething;
    private Point2D rubberStart, rubberEnd;
    private final List<Pt> wirePts = new ArrayList<>();
    private Pt wireCursor;
    private boolean spaceDown;
    private String pressedInteractive;
    private Pt hoverWorld;
    private String hoverText;
    private List<Erc.Issue> ercMarkers = List.of();

    // callbacks
    private Runnable beforeEdit = () -> {};
    private Runnable afterEdit = () -> {};
    private Consumer<Set<String>> selectionListener = s -> {};
    private Consumer<PlacedComponent> doubleClick = c -> {};
    private BiConsumer<String, Boolean> interactivePress = (id, down) -> {};
    private Supplier<SchematicRenderer.Live> live = () -> null;
    private Consumer<String> status = m -> {};

    public SchematicCanvas(ComponentRegistry reg, Schematic schematic) {
        this.reg = reg;
        this.s = schematic;
        getChildren().add(canvas);
        canvas.widthProperty().bind(widthProperty());
        canvas.heightProperty().bind(heightProperty());
        canvas.widthProperty().addListener(o -> redraw());
        canvas.heightProperty().addListener(o -> redraw());
        setFocusTraversable(true);
        setMinSize(200, 200);
        rebuildNetlist();

        setOnMousePressed(this::onPressed);
        setOnMouseDragged(this::onDragged);
        setOnMouseReleased(this::onReleased);
        setOnMouseMoved(this::onMoved);
        setOnMouseExited(e -> { hoverText = null; hoverWorld = null; redraw(); });
        setOnScroll(this::onScroll);
        addEventFilter(KeyEvent.KEY_PRESSED, this::onKey);
        addEventFilter(KeyEvent.KEY_RELEASED, e -> { if (e.getCode() == KeyCode.SPACE) { spaceDown = false; updateCursor(); } });
        setOnDragOver(e -> {
            if (e.getDragboard().hasString() && e.getDragboard().getString().startsWith(DND_TYPE_PREFIX) && live.get() == null) {
                e.acceptTransferModes(TransferMode.COPY);
            }
            e.consume();
        });
        setOnDragDropped(e -> {
            String str = e.getDragboard().getString();
            boolean ok = false;
            if (str != null && str.startsWith(DND_TYPE_PREFIX)) {
                Point2D w = toWorld(e.getX(), e.getY());
                place(str.substring(DND_TYPE_PREFIX.length()), Grid.snap(w.getX()), Grid.snap(w.getY()));
                ok = true;
            }
            e.setDropCompleted(ok);
            e.consume();
            requestFocus();
        });
    }

    // ------------------------------------------------------------------ configuration

    public void setSchematic(Schematic schematic) { s = schematic; selection.clear(); rebuildNetlist(); redraw(); }
    public Schematic schematic() { return s; }
    public Netlist netlist() { return netlist; }
    public void onBeforeEdit(Runnable r) { beforeEdit = r; }
    public void onAfterEdit(Runnable r) { afterEdit = r; }
    public void onSelection(Consumer<Set<String>> c) { selectionListener = c; }
    public void onDoubleClick(Consumer<PlacedComponent> c) { doubleClick = c; }
    public void onInteractivePress(BiConsumer<String, Boolean> c) { interactivePress = c; }
    public void setLive(Supplier<SchematicRenderer.Live> l) { live = l; }
    public void onStatus(Consumer<String> c) { status = c; }
    public void setErcMarkers(List<Erc.Issue> issues) { ercMarkers = issues; redraw(); }

    public Set<String> selection() { return selection; }

    public void select(String id) {
        selection.clear();
        if (id != null) selection.add(id);
        selectionListener.accept(selection);
        redraw();
    }

    public Tool tool() { return tool; }

    public void setTool(Tool t) {
        tool = t;
        if (t != Tool.PLACE) placeType = null;
        if (t != Tool.WIRE) { wirePts.clear(); wireCursor = null; }
        updateCursor();
        status.accept(switch (t) {
            case SELECT -> "Select: click to select, drag to move, drag from a pin to wire. R rotate, F flip, Del delete.";
            case WIRE -> "Wire: click a pin or grid point to start, click to add corners, click a pin/wire to finish. Esc cancels.";
            case LABEL -> "Net label: click a wire or pin to name its net. Labels with the same name are connected.";
            case PLACE -> "Click on the canvas to place " + placeType + ". Esc to cancel.";
        });
        redraw();
    }

    public void startPlacing(String type) {
        placeType = type;
        setTool(Tool.PLACE);
    }

    private void updateCursor() {
        setCursor(spaceDown || panning ? Cursor.MOVE : tool == Tool.WIRE || tool == Tool.PLACE || tool == Tool.LABEL
                ? Cursor.CROSSHAIR : Cursor.DEFAULT);
    }

    // ------------------------------------------------------------------ coordinates

    public Point2D toWorld(double sx, double sy) { return new Point2D((sx - offX) / scale, (sy - offY) / scale); }

    private Pt snapWorld(double sx, double sy) {
        Point2D w = toWorld(sx, sy);
        return new Pt(Grid.snap(w.getX()), Grid.snap(w.getY()));
    }

    public double scale() { return scale; }

    public void zoomBy(double factor, double sx, double sy) {
        double ns = Math.max(0.25, Math.min(4.0, scale * factor));
        Point2D w = toWorld(sx, sy);
        scale = ns;
        offX = sx - w.getX() * scale;
        offY = sy - w.getY() * scale;
        redraw();
    }

    public void zoomFit() {
        double[] e = SchematicRenderer.extent(s, reg);
        double w = Math.max(1, getWidth()), h = Math.max(1, getHeight());
        double ew = e[2] - e[0], eh = e[3] - e[1];
        scale = Math.max(0.25, Math.min(2.0, Math.min(w / ew, h / eh) * 0.95));
        offX = (w - ew * scale) / 2 - e[0] * scale;
        offY = (h - eh * scale) / 2 - e[1] * scale;
        redraw();
    }

    // ------------------------------------------------------------------ hit testing

    record PinHit(PlacedComponent comp, PinDef pin, Pt world) {}

    Optional<PinHit> pinAt(Point2D w) {
        double tol = 7 / scale;
        for (int i = s.components.size() - 1; i >= 0; i--) {
            PlacedComponent c = s.components.get(i);
            Optional<ComponentDefinition> d = reg.find(c.type);
            if (d.isEmpty()) continue;
            for (PinDef p : d.get().pins(c)) {
                Pt pw = Geometry.pinWorld(c, p);
                if (Math.abs(pw.x - w.getX()) <= tol && Math.abs(pw.y - w.getY()) <= tol) return Optional.of(new PinHit(c, p, pw));
            }
        }
        return Optional.empty();
    }

    Optional<PlacedComponent> componentAt(Point2D w) {
        for (int i = s.components.size() - 1; i >= 0; i--) {
            PlacedComponent c = s.components.get(i);
            Optional<ComponentDefinition> d = reg.find(c.type);
            int[] b = d.isPresent() ? Geometry.worldBounds(c, d.get()) : new int[]{c.x - 30, c.y - 20, 60, 40};
            if (w.getX() >= b[0] && w.getX() <= b[0] + b[2] && w.getY() >= b[1] && w.getY() <= b[1] + b[3]) return Optional.of(c);
        }
        return Optional.empty();
    }

    Optional<Wire> wireAt(Point2D w) {
        double tol = 5 / scale;
        for (int i = s.wires.size() - 1; i >= 0; i--) {
            Wire wire = s.wires.get(i);
            for (int k = 1; k < wire.points.size(); k++) {
                if (Geometry.distToSegment(w.getX(), w.getY(), wire.points.get(k - 1), wire.points.get(k)) <= tol) return Optional.of(wire);
            }
        }
        return Optional.empty();
    }

    Optional<NetLabel> labelAt(Point2D w) {
        for (NetLabel l : s.labels) {
            double width = Math.max(30, (l.name == null ? 0 : l.name.length()) * 6.5 + 14);
            if (w.getX() >= l.x - 2 && w.getX() <= l.x + width && Math.abs(w.getY() - l.y) <= 9) return Optional.of(l);
        }
        return Optional.empty();
    }

    /** Id of whatever is under the point (component, wire or label). */
    private String hitId(Point2D w) {
        Optional<NetLabel> l = labelAt(w);
        if (l.isPresent()) return l.get().id;
        Optional<PlacedComponent> c = componentAt(w);
        if (c.isPresent()) return c.get().id;
        return wireAt(w).map(x -> x.id).orElse(null);
    }

    // ------------------------------------------------------------------ mouse

    private void onPressed(MouseEvent e) {
        requestFocus();
        pressScreen = new Point2D(e.getX(), e.getY());
        Point2D w = toWorld(e.getX(), e.getY());
        lastWorld = w;
        movedSomething = false;
        if (e.getButton() == MouseButton.MIDDLE || e.getButton() == MouseButton.SECONDARY || spaceDown) {
            panning = true;
            updateCursor();
            return;
        }
        boolean running = live.get() != null;
        if (running) {
            Optional<PlacedComponent> c = componentAt(w);
            if (c.isPresent()) {
                select(c.get().id);
                ComponentDefinition d = reg.find(c.get().type).orElse(null);
                if (d != null && d.interactive()) {
                    pressedInteractive = c.get().id;
                    interactivePress.accept(pressedInteractive, true);
                }
            } else select(null);
            return;
        }
        switch (tool) {
            case PLACE -> {
                if (placeType != null) place(placeType, Grid.snap(w.getX()), Grid.snap(w.getY()));
                if (!e.isShiftDown()) setTool(Tool.SELECT);
            }
            case WIRE -> wireClick(e, w);
            case LABEL -> placeLabel(w);
            case SELECT -> {
                if (e.getClickCount() == 2) {
                    componentAt(w).ifPresent(doubleClick);
                    return;
                }
                Optional<PinHit> pin = pinAt(w);
                String id = hitId(w);
                if (pin.isPresent() && (id == null || !selection.contains(id))) {
                    // dragging from a pin starts a wire
                    setTool(Tool.WIRE);
                    wirePts.clear();
                    wirePts.add(pin.get().world());
                    wireCursor = pin.get().world();
                    return;
                }
                if (id == null) {
                    if (!e.isShiftDown()) selection.clear();
                    rubber = true;
                    rubberStart = rubberEnd = new Point2D(e.getX(), e.getY());
                } else {
                    if (e.isShiftDown() || e.isShortcutDown()) {
                        if (!selection.remove(id)) selection.add(id);
                    } else if (!selection.contains(id)) {
                        selection.clear();
                        selection.add(id);
                    }
                    dragging = true;
                }
                selectionListener.accept(selection);
                redraw();
            }
        }
    }

    private void onDragged(MouseEvent e) {
        Point2D w = toWorld(e.getX(), e.getY());
        if (panning) {
            offX += e.getX() - pressScreen.getX();
            offY += e.getY() - pressScreen.getY();
            pressScreen = new Point2D(e.getX(), e.getY());
            redraw();
            return;
        }
        if (tool == Tool.WIRE && !wirePts.isEmpty()) {
            wireCursor = snapWorld(e.getX(), e.getY());
            redraw();
            return;
        }
        if (rubber) {
            rubberEnd = new Point2D(e.getX(), e.getY());
            redraw();
            return;
        }
        if (dragging && !selection.isEmpty()) {
            int dx = Grid.snap(w.getX() - lastWorld.getX()), dy = Grid.snap(w.getY() - lastWorld.getY());
            if (dx != 0 || dy != 0) {
                if (!movedSomething) beforeEdit.run();
                movedSomething = true;
                moveSelection(dx, dy);
                lastWorld = new Point2D(lastWorld.getX() + dx, lastWorld.getY() + dy);
                rebuildNetlist();
                redraw();
            }
        }
    }

    private void onReleased(MouseEvent e) {
        if (pressedInteractive != null) {
            interactivePress.accept(pressedInteractive, false);
            pressedInteractive = null;
        }
        if (panning) {
            panning = false;
            updateCursor();
            return;
        }
        if (tool == Tool.WIRE && wirePts.size() == 1 && pressScreen != null
                && pressScreen.distance(e.getX(), e.getY()) > 8) {
            // drag-from-pin gesture: finish at release point
            Pt end = snapWorld(e.getX(), e.getY());
            addWireSegmentTo(end);
            finishWire();
            setTool(Tool.SELECT);
            return;
        }
        if (rubber) {
            rubber = false;
            Point2D a = toWorld(Math.min(rubberStart.getX(), rubberEnd.getX()), Math.min(rubberStart.getY(), rubberEnd.getY()));
            Point2D b = toWorld(Math.max(rubberStart.getX(), rubberEnd.getX()), Math.max(rubberStart.getY(), rubberEnd.getY()));
            if (b.getX() - a.getX() > 2 || b.getY() - a.getY() > 2) {
                for (PlacedComponent c : s.components) {
                    if (c.x >= a.getX() && c.x <= b.getX() && c.y >= a.getY() && c.y <= b.getY()) selection.add(c.id);
                }
                for (Wire w : s.wires) {
                    if (w.points.stream().allMatch(p -> p.x >= a.getX() && p.x <= b.getX() && p.y >= a.getY() && p.y <= b.getY()))
                        selection.add(w.id);
                }
                for (NetLabel l : s.labels) {
                    if (l.x >= a.getX() && l.x <= b.getX() && l.y >= a.getY() && l.y <= b.getY()) selection.add(l.id);
                }
            }
            selectionListener.accept(selection);
            redraw();
        }
        if (dragging) {
            dragging = false;
            if (movedSomething) afterEdit.run();
        }
    }

    private void onMoved(MouseEvent e) {
        Point2D w = toWorld(e.getX(), e.getY());
        hoverWorld = new Pt((int) w.getX(), (int) w.getY());
        if (tool == Tool.WIRE && !wirePts.isEmpty()) wireCursor = snapWorld(e.getX(), e.getY());
        if (tool == Tool.PLACE) wireCursor = snapWorld(e.getX(), e.getY());
        hoverText = hoverTextAt(w);
        redraw();
    }

    private void onScroll(ScrollEvent e) {
        if (e.getDeltaY() == 0) return;
        zoomBy(e.getDeltaY() > 0 ? 1.1 : 1 / 1.1, e.getX(), e.getY());
        e.consume();
    }

    private void onKey(KeyEvent e) {
        if (e.getTarget() != this) return;
        boolean running = live.get() != null;
        KeyCode k = e.getCode();
        if (k == KeyCode.SPACE) { spaceDown = true; updateCursor(); e.consume(); return; }
        if (k == KeyCode.ESCAPE) {
            if (tool == Tool.WIRE && wirePts.size() >= 2) finishWire();
            setTool(Tool.SELECT);
            e.consume();
            return;
        }
        if (k == KeyCode.ENTER && tool == Tool.WIRE) { finishWire(); setTool(Tool.SELECT); e.consume(); return; }
        if (running) return;
        if (e.isShortcutDown()) {
            switch (k) {
                case C -> { copy(); e.consume(); }
                case V -> { paste(); e.consume(); }
                case X -> { copy(); deleteSelection(); e.consume(); }
                case D -> { copy(); paste(); e.consume(); }
                case A -> { selectAll(); e.consume(); }
                default -> { }
            }
            return;
        }
        switch (k) {
            case DELETE, BACK_SPACE -> { deleteSelection(); e.consume(); }
            case R -> { rotateSelection(); e.consume(); }
            case F -> { flipSelection(); e.consume(); }
            case W -> { setTool(Tool.WIRE); e.consume(); }
            case L -> { setTool(Tool.LABEL); e.consume(); }
            default -> { }
        }
    }

    // ------------------------------------------------------------------ wiring

    private void wireClick(MouseEvent e, Point2D w) {
        Optional<PinHit> pin = pinAt(w);
        Pt p = pin.map(PinHit::world).orElse(new Pt(Grid.snap(w.getX()), Grid.snap(w.getY())));
        if (wirePts.isEmpty()) {
            wirePts.add(p);
            wireCursor = p;
            redraw();
            return;
        }
        addWireSegmentTo(p);
        boolean endsOnSomething = pin.isPresent() || touchesWire(p) || e.getClickCount() == 2;
        if (endsOnSomething) {
            finishWire();
            if (e.getClickCount() == 2) setTool(Tool.SELECT);
        }
        redraw();
    }

    private boolean touchesWire(Pt p) {
        for (Wire w : s.wires) {
            for (int k = 1; k < w.points.size(); k++) if (Geometry.onSegment(p, w.points.get(k - 1), w.points.get(k))) return true;
        }
        return false;
    }

    /** Add an L-shaped route (horizontal first) from the last point to p. */
    private void addWireSegmentTo(Pt p) {
        Pt last = wirePts.get(wirePts.size() - 1);
        if (last.equals(p)) return;
        if (last.x != p.x && last.y != p.y) wirePts.add(new Pt(p.x, last.y));
        wirePts.add(p);
    }

    private void finishWire() {
        List<Pt> pts = simplify(wirePts);
        wirePts.clear();
        wireCursor = null;
        if (pts.size() < 2) { redraw(); return; }
        beforeEdit.run();
        s.wires.add(new Wire(nextWireId(), pts));
        rebuildNetlist();
        afterEdit.run();
        redraw();
    }

    /** Remove duplicate and collinear points. */
    static List<Pt> simplify(List<Pt> in) {
        List<Pt> out = new ArrayList<>();
        for (Pt p : in) {
            if (!out.isEmpty() && out.get(out.size() - 1).equals(p)) continue;
            out.add(new Pt(p.x, p.y));
            while (out.size() >= 3) {
                Pt a = out.get(out.size() - 3), b = out.get(out.size() - 2), c = out.get(out.size() - 1);
                boolean collinear = (a.x == b.x && b.x == c.x) || (a.y == b.y && b.y == c.y);
                if (collinear) out.remove(out.size() - 2);
                else break;
            }
        }
        return out;
    }

    private String nextWireId() {
        int n = s.wires.size() + 1;
        while (true) {
            String id = "wire-" + n;
            int finalN = n;
            if (s.wires.stream().noneMatch(w -> w.id.equals(id))) return id;
            n = finalN + 1;
        }
    }

    private String nextLabelId() {
        int n = s.labels.size() + 1;
        while (true) {
            String id = "label-" + n;
            if (s.labels.stream().noneMatch(l -> l.id.equals(id))) return id;
            n++;
        }
    }

    private void placeLabel(Point2D w) {
        Pt p = pinAt(w).map(PinHit::world).orElse(new Pt(Grid.snap(w.getX()), Grid.snap(w.getY())));
        Optional<String> name = com.embedlab.app.ui.Dialogs.prompt("Net label",
                "Name this net (e.g. SDA, LED_PIN, VREF). Labels with the same name are connected.", "");
        if (name.isEmpty() || name.get().isBlank()) return;
        beforeEdit.run();
        s.labels.add(new NetLabel(nextLabelId(), name.get().trim(), p.x, p.y));
        rebuildNetlist();
        afterEdit.run();
        setTool(Tool.SELECT);
    }

    // ------------------------------------------------------------------ editing operations

    public PlacedComponent place(String type, int x, int y) {
        ComponentDefinition d = reg.find(type).orElse(null);
        if (d == null) return null;
        beforeEdit.run();
        PlacedComponent c = new PlacedComponent(s.nextId(d.prefix()), type, x, y);
        d.properties().forEach(p -> {
            if (p.defaultValue() != null && !p.defaultValue().isEmpty()) c.props.put(p.key(), p.defaultValue());
        });
        s.components.add(c);
        rebuildNetlist();
        select(c.id);
        afterEdit.run();
        return c;
    }

    private void moveSelection(int dx, int dy) {
        // remember pin positions of moved components to drag attached wire ends along
        List<Pt> oldPins = new ArrayList<>();
        for (PlacedComponent c : s.components) {
            if (!selection.contains(c.id)) continue;
            reg.find(c.type).ifPresent(d -> d.pins(c).forEach(p -> oldPins.add(Geometry.pinWorld(c, p))));
            c.x += dx;
            c.y += dy;
        }
        for (Wire w : s.wires) {
            if (selection.contains(w.id)) {
                for (Pt p : w.points) { p.x += dx; p.y += dy; }
                continue;
            }
            stretchEnd(w, 0, oldPins, dx, dy);
            stretchEnd(w, w.points.size() - 1, oldPins, dx, dy);
        }
        for (NetLabel l : s.labels) if (selection.contains(l.id)) { l.x += dx; l.y += dy; }
    }

    /** Move a wire end that was attached to a moved pin and keep the wire orthogonal. */
    private static void stretchEnd(Wire w, int idx, List<Pt> oldPins, int dx, int dy) {
        if (w.points.size() < 2) return;
        Pt end = w.points.get(idx);
        if (!oldPins.contains(end)) return;
        int nIdx = idx == 0 ? 1 : w.points.size() - 2;
        Pt neighbour = w.points.get(nIdx);
        boolean horizontal = neighbour.y == end.y;
        Pt moved = new Pt(end.x + dx, end.y + dy);
        if (w.points.size() == 2) {
            // insert a corner to keep orthogonal routing
            Pt corner = horizontal ? new Pt(neighbour.x, moved.y) : new Pt(moved.x, neighbour.y);
            if (corner.x == moved.x || corner.y == moved.y) {
                if (idx == 0) { w.points.set(0, moved); w.points.add(1, corner); }
                else { w.points.set(idx, moved); w.points.add(idx, corner); }
            } else w.points.set(idx, moved);
        } else {
            w.points.set(idx, moved);
            if (horizontal) neighbour.y = moved.y; else neighbour.x = moved.x;
        }
        List<Pt> simple = simplify(w.points);
        w.points.clear();
        w.points.addAll(simple);
    }

    public void deleteSelection() {
        if (selection.isEmpty()) return;
        beforeEdit.run();
        s.components.removeIf(c -> selection.contains(c.id));
        s.wires.removeIf(w -> selection.contains(w.id));
        s.labels.removeIf(l -> selection.contains(l.id));
        selection.clear();
        selectionListener.accept(selection);
        rebuildNetlist();
        afterEdit.run();
        redraw();
    }

    public void rotateSelection() {
        if (selection.isEmpty()) return;
        beforeEdit.run();
        for (PlacedComponent c : s.components) if (selection.contains(c.id)) c.rotation = (c.rotation + 90) % 360;
        rebuildNetlist();
        afterEdit.run();
        redraw();
    }

    public void flipSelection() {
        if (selection.isEmpty()) return;
        beforeEdit.run();
        for (PlacedComponent c : s.components) if (selection.contains(c.id)) c.flip = !c.flip;
        rebuildNetlist();
        afterEdit.run();
        redraw();
    }

    public void selectAll() {
        selection.clear();
        s.components.forEach(c -> selection.add(c.id));
        s.wires.forEach(w -> selection.add(w.id));
        s.labels.forEach(l -> selection.add(l.id));
        selectionListener.accept(selection);
        redraw();
    }

    /** Align selected components: "left", "top", "hcenter", "vcenter". */
    public void align(String how) {
        List<PlacedComponent> sel = s.components.stream().filter(c -> selection.contains(c.id)).toList();
        if (sel.size() < 2) return;
        beforeEdit.run();
        switch (how) {
            case "left" -> { int x = sel.stream().mapToInt(c -> c.x).min().orElse(0); sel.forEach(c -> c.x = x); }
            case "top" -> { int y = sel.stream().mapToInt(c -> c.y).min().orElse(0); sel.forEach(c -> c.y = y); }
            case "hcenter" -> { int y = Grid.snap(sel.stream().mapToInt(c -> c.y).average().orElse(0)); sel.forEach(c -> c.y = y); }
            case "vcenter" -> { int x = Grid.snap(sel.stream().mapToInt(c -> c.x).average().orElse(0)); sel.forEach(c -> c.x = x); }
            default -> { }
        }
        rebuildNetlist();
        afterEdit.run();
        redraw();
    }

    // clipboard (internal: a partial schematic)
    private static Schematic clipboard;

    public void copy() {
        if (selection.isEmpty()) return;
        Schematic c = new Schematic();
        s.components.stream().filter(x -> selection.contains(x.id)).forEach(x -> c.components.add(x.copy()));
        s.wires.stream().filter(x -> selection.contains(x.id)).forEach(x -> c.wires.add(x.copy()));
        s.labels.stream().filter(x -> selection.contains(x.id)).forEach(x -> c.labels.add(new NetLabel(x.id, x.name, x.x, x.y)));
        clipboard = c;
        status.accept("Copied " + (c.components.size() + c.wires.size() + c.labels.size()) + " item(s).");
    }

    public void paste() {
        if (clipboard == null) return;
        beforeEdit.run();
        selection.clear();
        int d = 40;
        for (PlacedComponent c : clipboard.components) {
            PlacedComponent n = c.copy();
            String prefix = reg.find(c.type).map(ComponentDefinition::prefix).orElse("U");
            n.id = s.nextId(prefix);
            n.x += d; n.y += d;
            s.components.add(n);
            selection.add(n.id);
        }
        for (Wire w : clipboard.wires) {
            Wire n = w.copy();
            n.id = nextWireId();
            n.points.forEach(p -> { p.x += d; p.y += d; });
            s.wires.add(n);
            selection.add(n.id);
        }
        for (NetLabel l : clipboard.labels) {
            NetLabel n = new NetLabel(nextLabelId(), l.name, l.x + d, l.y + d);
            s.labels.add(n);
            selection.add(n.id);
        }
        clipboard = shifted(clipboard, d);
        rebuildNetlist();
        selectionListener.accept(selection);
        afterEdit.run();
        redraw();
    }

    private static Schematic shifted(Schematic src, int d) {
        Schematic c = src.deepCopy();
        c.components.forEach(x -> { x.x += d; x.y += d; });
        c.wires.forEach(w -> w.points.forEach(p -> { p.x += d; p.y += d; }));
        c.labels.forEach(l -> { l.x += d; l.y += d; });
        return c;
    }

    public void rebuildNetlist() {
        netlist = NetlistBuilder.build(s, reg);
    }

    // ------------------------------------------------------------------ hover text

    private String hoverTextAt(Point2D w) {
        SchematicRenderer.Live lv = live.get();
        Optional<PinHit> pin = pinAt(w);
        if (pin.isPresent()) {
            PinHit h = pin.get();
            String fn = h.pin().function().isBlank() ? "" : " — " + h.pin().function();
            String txt = h.comp().id + "." + h.pin().name() + fn;
            int net = netlist.netOf(h.comp().id, h.pin().name());
            txt += "\nNet: " + netlist.netName(net);
            if (lv != null) txt += "\n" + describe(lv.netState(net));
            return txt;
        }
        if (lv != null) {
            Optional<Wire> wire = wireAt(w);
            if (wire.isPresent()) {
                int net = netlist.netOfWire(wire.get().id);
                return "Net " + netlist.netName(net) + "\n" + describe(lv.netState(net));
            }
        }
        Optional<PlacedComponent> c = componentAt(w);
        if (c.isPresent()) {
            ComponentDefinition d = reg.find(c.get().type).orElse(null);
            if (d != null) return c.get().id + " — " + d.displayName() + (lv != null && d.interactive() ? "\nClick to operate" : "");
        }
        return null;
    }

    static String describe(NetState st) {
        if (st == null || Double.isNaN(st.voltage())) return "(not solved)";
        if (st.conflict()) return String.format("%.2f V — CONFLICT (X): two outputs drive different levels", st.voltage());
        if (st.floating()) return "Floating (Hi-Z) — nothing drives this net";
        LogicLevel l = st.logic(st.voltage() > 3.6 ? LogicFamily.CMOS_5V : LogicFamily.CMOS_3V3);
        return Units.format(st.voltage(), "V") + "  ·  logic " + (l == LogicLevel.X ? "X (undefined)" : l.name());
    }

    // ------------------------------------------------------------------ drawing

    public void redraw() {
        double w = canvas.getWidth(), h = canvas.getHeight();
        if (w <= 0 || h <= 0) return;
        GraphicsContext g = canvas.getGraphicsContext2D();
        g.save();
        g.setTransform(new javafx.scene.transform.Affine());
        g.setFill(Color.web(Theme.bg()));
        g.fillRect(0, 0, w, h);
        drawGrid(g, w, h);
        g.translate(offX, offY);
        g.scale(scale, scale);
        FxPainter p = new FxPainter(g);
        SchematicRenderer.Live lv = live.get();
        SchematicRenderer.render(p, s, reg, netlist, lv, selection, Theme.accent());

        // ERC markers
        for (Erc.Issue i : ercMarkers) {
            if (i.componentId() == null) continue;
            s.component(i.componentId()).ifPresent(c -> {
                g.setFill(i.severity() == Erc.Severity.ERROR ? Color.web(Theme.c("error")) : Color.web(Theme.c("warn-strong")));
                g.fillPolygon(new double[]{c.x - 26, c.x - 18, c.x - 34}, new double[]{c.y - 34, c.y - 20, c.y - 20}, 3);
                g.setFill(Color.WHITE);
                g.setFont(Font.font("IBM Plex Sans", 9));
                g.fillText("!", c.x - 27.5, c.y - 22);
            });
        }

        // wire preview
        if (tool == Tool.WIRE && !wirePts.isEmpty() && wireCursor != null) {
            List<Pt> pts = new ArrayList<>(wirePts);
            Pt last = pts.get(pts.size() - 1);
            if (last.x != wireCursor.x && last.y != wireCursor.y) pts.add(new Pt(wireCursor.x, last.y));
            pts.add(wireCursor);
            g.setStroke(Color.web(Theme.accent()));
            g.setLineWidth(2);
            g.setLineDashes(6, 4);
            double[] xs = pts.stream().mapToDouble(q -> q.x).toArray(), ys = pts.stream().mapToDouble(q -> q.y).toArray();
            g.strokePolyline(xs, ys, xs.length);
            g.setLineDashes();
            g.setFill(Color.web(Theme.accent()));
            g.fillOval(wireCursor.x - 3, wireCursor.y - 3, 6, 6);
        }
        // placement ghost
        if (tool == Tool.PLACE && placeType != null && wireCursor != null) {
            reg.find(placeType).ifPresent(d -> {
                g.setGlobalAlpha(0.45);
                PlacedComponent ghost = new PlacedComponent("?", placeType, wireCursor.x, wireCursor.y);
                d.properties().forEach(pd -> ghost.props.put(pd.key(), pd.defaultValue()));
                p.push();
                p.translate(ghost.x, ghost.y);
                d.draw(p, SchematicRenderer.context(ghost, null));
                p.pop();
                g.setGlobalAlpha(1);
            });
        }
        // pin highlight under cursor
        if (hoverWorld != null && lv == null) {
            pinAt(new Point2D(hoverWorld.x, hoverWorld.y)).ifPresent(ph -> {
                g.setStroke(Color.web(Theme.accent()));
                g.setLineWidth(2 / scale);
                g.strokeOval(ph.world().x - 6, ph.world().y - 6, 12, 12);
            });
        }
        g.restore();

        // rubber band (screen space)
        if (rubber && rubberStart != null) {
            double x = Math.min(rubberStart.getX(), rubberEnd.getX()), y = Math.min(rubberStart.getY(), rubberEnd.getY());
            double rw = Math.abs(rubberEnd.getX() - rubberStart.getX()), rh = Math.abs(rubberEnd.getY() - rubberStart.getY());
            g.setFill(Color.web(Theme.accent(), 0.12));
            g.fillRect(x, y, rw, rh);
            g.setStroke(Color.web(Theme.accent()));
            g.setLineWidth(1);
            g.strokeRect(x, y, rw, rh);
        }
        // hover tooltip (screen space)
        if (hoverText != null && hoverWorld != null) drawTooltip(g, hoverText, hoverWorld.x * scale + offX + 14, hoverWorld.y * scale + offY + 18, w, h);
        // empty-canvas hint
        if (s.components.isEmpty() && s.wires.isEmpty()) {
            g.setFill(Color.web(Theme.muted()));
            g.setFont(Font.font("IBM Plex Sans", 15));
            g.setTextAlign(javafx.scene.text.TextAlignment.CENTER);
            g.fillText("Drag components from the palette on the left, or click one and then click here.\n"
                    + "Drag from a pin (or press W) to draw a wire. Every circuit needs a Ground symbol.", w / 2, h / 2);
            g.setTextAlign(javafx.scene.text.TextAlignment.LEFT);
        }
    }

    /** Engineering-paper grid: hairline minor lines every grid step, stronger major lines every 5 steps. */
    private void drawGrid(GraphicsContext g, double w, double h) {
        double step = Grid.SIZE * scale;
        if (step < 5) return;
        double sx = ((offX % step) + step) % step, sy = ((offY % step) + step) % step;
        long ix0 = Math.round((sx - offX) / step), iy0 = Math.round((sy - offY) / step);
        g.setLineWidth(1);
        Color minor = Color.web(Theme.grid()), major = Color.web(Theme.gridMajor());
        long i = ix0;
        for (double x = sx; x < w; x += step, i++) {
            g.setStroke(Math.floorMod(i, 5) == 0 ? major : minor);
            double px = Math.floor(x) + 0.5;
            g.strokeLine(px, 0, px, h);
        }
        i = iy0;
        for (double y = sy; y < h; y += step, i++) {
            g.setStroke(Math.floorMod(i, 5) == 0 ? major : minor);
            double py = Math.floor(y) + 0.5;
            g.strokeLine(0, py, w, py);
        }
    }

    private void drawTooltip(GraphicsContext g, String text, double x, double y, double w, double h) {
        g.setFont(Font.font("IBM Plex Sans", 12));
        String[] lines = text.split("\n");
        double tw = 0;
        for (String l : lines) {
            javafx.scene.text.Text t = new javafx.scene.text.Text(l);
            t.setFont(g.getFont());
            tw = Math.max(tw, t.getLayoutBounds().getWidth());
        }
        double th = lines.length * 15 + 8;
        double bx = Math.min(x, w - tw - 20), by = Math.min(y, h - th - 4);
        g.setFill(Color.web(Theme.c("raised"), 0.97));
        g.fillRoundRect(bx, by, tw + 16, th, 8, 8);
        g.setStroke(Color.web(Theme.c("border-strong")));
        g.setLineWidth(1);
        g.strokeRoundRect(bx, by, tw + 16, th, 8, 8);
        g.setFill(Color.web(Theme.fg()));
        for (int i = 0; i < lines.length; i++) g.fillText(lines[i], bx + 8, by + 17 + i * 15);
    }

    /** Render the whole schematic to an image (for PNG export, thumbnails and the lab record). */
    public javafx.scene.image.WritableImage renderImage(double maxW, double maxH, boolean withLive) {
        double[] e = SchematicRenderer.extent(s, reg);
        double ew = e[2] - e[0], eh = e[3] - e[1];
        double sc = Math.min(maxW / ew, maxH / eh);
        if (maxW <= 0) sc = 2.0;
        int iw = (int) Math.ceil(ew * sc), ih = (int) Math.ceil(eh * sc);
        Canvas c = new Canvas(Math.max(1, iw), Math.max(1, ih));
        GraphicsContext g = c.getGraphicsContext2D();
        boolean dark = Theme.isDark();
        // exports always use the light palette so they print well
        Theme.darkProperty().set(false);
        try {
            g.setFill(Color.WHITE);
            g.fillRect(0, 0, iw, ih);
            g.scale(sc, sc);
            g.translate(-e[0], -e[1]);
            SchematicRenderer.render(new FxPainter(g), s, reg, netlist, withLive ? live.get() : null, null, Theme.accent());
        } finally {
            Theme.darkProperty().set(dark);
        }
        javafx.scene.SnapshotParameters sp = new javafx.scene.SnapshotParameters();
        sp.setFill(Color.WHITE);
        return c.snapshot(sp, null);
    }
}
