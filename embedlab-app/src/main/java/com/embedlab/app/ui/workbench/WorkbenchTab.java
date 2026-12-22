package com.embedlab.app.ui.workbench;

import com.embedlab.app.ui.Icons;

import com.embedlab.app.AppContext;
import com.embedlab.app.ui.Dialogs;
import com.embedlab.app.ui.EditTarget;
import com.embedlab.app.ui.practical.PracticalContext;
import com.embedlab.app.ui.practical.PracticalTab;
import com.embedlab.app.ui.practical.PracticalView;
import com.embedlab.circuit.api.PropertyDef;
import com.embedlab.circuit.model.Schematic;
import com.embedlab.circuit.model.Schematic.PlacedComponent;
import com.embedlab.circuit.render.SchematicRenderer;
import com.embedlab.workspace.io.Json;
import com.embedlab.workspace.io.PracticalIO;
import javafx.embed.swing.SwingFXUtils;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.MenuButton;
import javafx.scene.control.MenuItem;
import javafx.scene.control.Separator;
import javafx.scene.control.SplitPane;
import javafx.scene.control.ToggleButton;
import javafx.scene.control.ToggleGroup;
import javafx.scene.control.ToolBar;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.stage.FileChooser;

import javax.imageio.ImageIO;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Set;

/** The Circuit tab: palette · schematic canvas · properties, with toolbar and undo/redo. */
public final class WorkbenchTab implements PracticalTab, EditTarget {

    private static final int UNDO_LIMIT = 100;

    private final PracticalContext ctx;
    private final BorderPane root = new BorderPane();
    private final SchematicCanvas canvas;
    private final PropertiesPanel props;
    private final Label status = new Label();
    private final Deque<String> undo = new ArrayDeque<>();
    private final Deque<String> redo = new ArrayDeque<>();
    private final ToggleButton selectBtn = Icons.on(new ToggleButton("Select"), org.kordamp.ikonli.feather.Feather.MOUSE_POINTER);
    private final ToggleButton wireBtn = Icons.on(new ToggleButton("Wire"), org.kordamp.ikonli.feather.Feather.GIT_COMMIT);
    private final ToggleButton labelBtn = Icons.on(new ToggleButton("Label"), org.kordamp.ikonli.feather.Feather.TAG);
    private final javafx.beans.property.BooleanProperty simActive = new javafx.beans.property.SimpleBooleanProperty(false);

    public WorkbenchTab(PracticalContext ctx) {
        this.ctx = ctx;
        Schematic s = ctx.practical().schematic;
        canvas = new SchematicCanvas(ctx.registry(), s);
        props = new PropertiesPanel(ctx, new PropertiesPanel.Callbacks() {
            @Override public void beforeEdit() { pushUndo(); }
            @Override public void propertyChanged(PlacedComponent c, PropertyDef def, String value) {
                ctx.changed();
                if (ctx.sim().active()) {
                    if (def.live()) {
                        String id = c.id;
                        ctx.sim().post(e -> e.setProperty(id, def.key(), value));
                    } else ctx.sim().structureChanged();
                }
                canvas.rebuildNetlist();
                canvas.redraw();
            }
            @Override public void renamed() { edited(); props.show(canvas.selection()); }
            @Override public void labelChanged() { edited(); }
        });

        canvas.onBeforeEdit(this::pushUndo);
        canvas.onAfterEdit(this::edited);
        canvas.onSelection(sel -> props.show(Set.copyOf(sel)));
        canvas.setLive(() -> ctx.sim().live());
        canvas.onStatus(status::setText);
        canvas.onInteractivePress((id, down) -> ctx.sim().post(e -> e.press(id, down)));
        canvas.onDoubleClick(c -> {
            if (c.props.containsKey("program")) ctx.view().showBoardCode(c);
        });
        canvas.focusedProperty().addListener((o, a, f) -> { if (f) ctx.window().setEditTarget(this); });
        ctx.sim().onFrame(() -> { canvas.redraw(); props.refreshLive(); });
        ctx.sim().onActiveChanged(active -> {
            simActive.set(active);
            canvas.redraw();
            props.show(Set.copyOf(canvas.selection()));
            status.setText(active ? "Simulating — click buttons and switches to operate them. Reset ⟲ to edit the circuit."
                    : "Edit mode.");
        });
        ctx.sim().onErc(canvas::setErcMarkers);
        ctx.setComponentFocuser(id -> {
            ctx.view().select(PracticalView.CIRCUIT);
            canvas.select(id);
        });
        ctx.window().fileActions().setThumbnailSupplier(this::thumbnailPng);
        ctx.onDispose(() -> ctx.window().fileActions().setThumbnailSupplier(() -> null));

        ComponentPalette palette = new ComponentPalette(ctx.registry(), type -> {
            if (ctx.sim().active()) {
                status.setText("Reset ⟲ the simulation before adding parts.");
                return;
            }
            canvas.startPlacing(type);
            canvas.requestFocus();
            syncToolButtons();
        });

        SplitPane split = new SplitPane(palette, canvas, props);
        split.setDividerPositions(0.17, 0.77);
        SplitPane.setResizableWithParent(palette, false);
        SplitPane.setResizableWithParent(props, false);
        root.setTop(toolbar());
        root.setCenter(split);
        status.getStyleClass().add("muted");
        Label note = new Label("SIMULATED — not real hardware · " + com.embedlab.circuit.sim.CircuitEngine.MODEL_NOTE);
        note.getStyleClass().add("assumption-note");
        Region sp = new Region();
        HBox.setHgrow(sp, Priority.ALWAYS);
        HBox bottom = new HBox(10, status, sp, note);
        bottom.setStyle("-fx-padding: 3 8 3 8;");
        root.setBottom(bottom);
        status.setText("Drag parts from the palette. Drag from a pin to wire. Scroll to zoom, right-drag to pan.");
        javafx.application.Platform.runLater(() -> {
            if (!s.components.isEmpty()) canvas.zoomFit();
        });
    }

    private Node toolbar() {
        ToggleGroup tg = new ToggleGroup();
        for (ToggleButton b : new ToggleButton[]{selectBtn, wireBtn, labelBtn}) b.setToggleGroup(tg);
        selectBtn.setSelected(true);
        selectBtn.setTooltip(new Tooltip("Select and move (Esc)"));
        wireBtn.setTooltip(new Tooltip("Draw wires (W). Tip: you can also drag from any pin."));
        labelBtn.setTooltip(new Tooltip("Name a net with a label (L)"));
        selectBtn.setOnAction(e -> { canvas.setTool(SchematicCanvas.Tool.SELECT); syncToolButtons(); canvas.requestFocus(); });
        wireBtn.setOnAction(e -> { canvas.setTool(SchematicCanvas.Tool.WIRE); syncToolButtons(); canvas.requestFocus(); });
        labelBtn.setOnAction(e -> { canvas.setTool(SchematicCanvas.Tool.LABEL); syncToolButtons(); canvas.requestFocus(); });

        Button rotate = tb(org.kordamp.ikonli.feather.Feather.ROTATE_CW, "Rotate", "Rotate selection 90° (R)", canvas::rotateSelection);
        Button flip = tb(org.kordamp.ikonli.feather.Feather.REPEAT, "Flip", "Mirror selection (F)", canvas::flipSelection);
        Button del = tb(Icons.TRASH, "Delete", "Delete selection (Del)", canvas::deleteSelection);
        MenuButton align = new MenuButton("Align");
        align.getItems().addAll(alignItem("Align left edges", "left"), alignItem("Align tops", "top"),
                alignItem("Same row (centre)", "hcenter"), alignItem("Same column (centre)", "vcenter"));
        Button undoB = tb(org.kordamp.ikonli.feather.Feather.CORNER_UP_LEFT, null, "Undo (" + com.embedlab.core.Platform.shortcutKeyName() + "+Z)", this::undo);
        Button redoB = tb(org.kordamp.ikonli.feather.Feather.CORNER_UP_RIGHT, null, "Redo", this::redo);
        Button fit = tb(org.kordamp.ikonli.feather.Feather.MAXIMIZE, "Fit", "Zoom to fit the whole circuit", canvas::zoomFit);
        Button zin = tb(org.kordamp.ikonli.feather.Feather.ZOOM_IN, null, "Zoom in", () -> canvas.zoomBy(1.2, canvas.getWidth() / 2, canvas.getHeight() / 2));
        Button zout = tb(org.kordamp.ikonli.feather.Feather.ZOOM_OUT, null, "Zoom out", () -> canvas.zoomBy(1 / 1.2, canvas.getWidth() / 2, canvas.getHeight() / 2));
        Button erc = tb(Icons.CHECK, "Check (ERC)", "Electrical rule check: unconnected pins, shorts, missing ground, LED without resistor…",
                () -> { ctx.sim().runErc(true); ctx.window().showDock(com.embedlab.app.ui.Dock.CONSOLE); });
        MenuButton export = new MenuButton("Export");
        MenuItem png = new MenuItem("Schematic as PNG…");
        png.setOnAction(e -> exportPng());
        MenuItem svg = new MenuItem("Schematic as SVG…");
        svg.setOnAction(e -> exportSvg());
        export.getItems().addAll(png, svg);
        for (Node n : new Node[]{rotate, flip, del, align, selectBtn, wireBtn, labelBtn, undoB, redoB}) n.disableProperty().bind(simActive);
        ToolBar tb = new ToolBar(selectBtn, wireBtn, labelBtn, new Separator(), rotate, flip, del, align, new Separator(),
                undoB, redoB, new Separator(), zout, zin, fit, new Separator(), erc, export);
        return tb;
    }

    private MenuItem alignItem(String text, String how) {
        MenuItem mi = new MenuItem(text);
        mi.setOnAction(e -> canvas.align(how));
        return mi;
    }

    private static Button tb(org.kordamp.ikonli.Ikon icon, String text, String tip, Runnable r) {
        Button b = new Button(text, Icons.of(icon));
        if (text == null) b.setAccessibleText(tip);
        b.setTooltip(new Tooltip(tip));
        b.setOnAction(e -> r.run());
        b.setFocusTraversable(false);
        return b;
    }

    private void syncToolButtons() {
        switch (canvas.tool()) {
            case WIRE -> wireBtn.setSelected(true);
            case LABEL -> labelBtn.setSelected(true);
            default -> selectBtn.setSelected(true);
        }
    }

    // ------------------------------------------------------------------ undo / redo

    private String snapshot() {
        try {
            return Json.MAPPER.writeValueAsString(ctx.practical().schematic);
        } catch (Exception e) {
            return null;
        }
    }

    private void pushUndo() {
        String snap = snapshot();
        if (snap == null) return;
        if (!undo.isEmpty() && undo.peek().equals(snap)) return;
        undo.push(snap);
        while (undo.size() > UNDO_LIMIT) undo.removeLast();
        redo.clear();
    }

    private void restore(String json) {
        try {
            Schematic src = Json.MAPPER.readValue(json, Schematic.class);
            Schematic s = ctx.practical().schematic;
            s.components = src.components;
            s.wires = src.wires;
            s.labels = src.labels;
            canvas.selection().clear();
            edited();
            props.show(Set.of());
        } catch (Exception e) {
            ctx.app().console(AppContext.ConsoleLevel.ERROR, "Workbench", "Undo failed: " + e.getMessage());
        }
    }

    @Override public void undo() {
        if (undo.isEmpty() || ctx.sim().active()) return;
        String cur = snapshot();
        if (cur != null) redo.push(cur);
        restore(undo.pop());
    }

    @Override public void redo() {
        if (redo.isEmpty() || ctx.sim().active()) return;
        String cur = snapshot();
        if (cur != null) undo.push(cur);
        restore(redo.pop());
    }

    @Override public void copy() { canvas.copy(); }
    @Override public void paste() { canvas.paste(); }
    @Override public void cut() { canvas.copy(); canvas.deleteSelection(); }
    @Override public void delete() { canvas.deleteSelection(); }
    @Override public void selectAll() { canvas.selectAll(); }

    private void edited() {
        ctx.changed();
        ctx.sim().structureChanged();
        canvas.rebuildNetlist();
        canvas.redraw();
    }

    // ------------------------------------------------------------------ export

    private void exportPng() {
        FileChooser fc = new FileChooser();
        fc.setInitialFileName(PracticalIO.suggestedFileName(ctx.practical().title).replace(".embl", "") + "-schematic.png");
        fc.getExtensionFilters().add(new FileChooser.ExtensionFilter("PNG image", "*.png"));
        File f = fc.showSaveDialog(Dialogs.owner());
        if (f == null) return;
        try {
            var img = canvas.renderImage(0, 0, false);
            ImageIO.write(SwingFXUtils.fromFXImage(img, null), "png", f);
            ctx.app().console(AppContext.ConsoleLevel.INFO, "Export", "Schematic saved to " + f);
        } catch (Exception e) {
            Dialogs.error("Export failed", e.getMessage(), e);
        }
    }

    private void exportSvg() {
        FileChooser fc = new FileChooser();
        fc.setInitialFileName(PracticalIO.suggestedFileName(ctx.practical().title).replace(".embl", "") + "-schematic.svg");
        fc.getExtensionFilters().add(new FileChooser.ExtensionFilter("SVG image", "*.svg"));
        File f = fc.showSaveDialog(Dialogs.owner());
        if (f == null) return;
        try {
            String svg = SchematicRenderer.toSvg(ctx.practical().schematic, ctx.registry(), canvas.netlist());
            Files.writeString(f.toPath(), svg, StandardCharsets.UTF_8);
            ctx.app().console(AppContext.ConsoleLevel.INFO, "Export", "Schematic saved to " + f);
        } catch (Exception e) {
            Dialogs.error("Export failed", e.getMessage(), e);
        }
    }

    /** PNG bytes of a small schematic thumbnail for the recent-practicals list. */
    private byte[] thumbnailPng() {
        try {
            if (ctx.practical().schematic.components.isEmpty()) return null;
            var img = canvas.renderImage(320, 190, false);
            ByteArrayOutputStream bos = new ByteArrayOutputStream();
            ImageIO.write(SwingFXUtils.fromFXImage(img, null), "png", bos);
            return bos.toByteArray();
        } catch (Exception e) {
            return null;
        }
    }

    /** Schematic image for the lab record (PNG bytes). */
    public byte[] schematicPng() {
        try {
            var img = canvas.renderImage(0, 0, false);
            ByteArrayOutputStream bos = new ByteArrayOutputStream();
            ImageIO.write(SwingFXUtils.fromFXImage(img, null), "png", bos);
            return bos.toByteArray();
        } catch (Exception e) {
            return null;
        }
    }

    public SchematicCanvas canvas() { return canvas; }

    // ------------------------------------------------------------------ PracticalTab

    @Override public String name() { return PracticalView.CIRCUIT; }
    @Override public Node node() { return root; }

    @Override public void onSelected() {
        ctx.window().setEditTarget(this);
        canvas.requestFocus();
        canvas.redraw();
    }

    @Override public void reload() {
        canvas.setSchematic(ctx.practical().schematic);
    }
}
