package com.embedlab.app.ui.explorer;

import com.embedlab.app.ui.Theme;
import com.embedlab.content.Architecture;
import javafx.geometry.Pos;
import javafx.scene.Cursor;
import javafx.scene.Group;
import javafx.scene.control.Label;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.Pane;
import javafx.scene.layout.StackPane;
import javafx.scene.paint.Color;
import javafx.scene.shape.Line;
import javafx.scene.shape.Rectangle;
import javafx.scene.text.Text;
import javafx.scene.text.TextAlignment;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;

/**
 * Clickable block diagram of an {@link Architecture}: blocks coloured by kind, buses as thick lines, signals as thin
 * ones. Scales to fit the available space. Blocks can be selected (click) and highlighted (instruction flow step).
 */
public final class BlockDiagram extends StackPane {

    private final Pane canvas = new Pane();
    private final Group group = new Group(canvas);
    private final Map<String, Rectangle> rects = new HashMap<>();
    private final Map<String, Line[]> linkLines = new HashMap<>();
    private Architecture arch;
    private String selected;
    private Set<String> active = Set.of();
    private Consumer<Architecture.Block> onSelect = b -> { };

    public BlockDiagram() {
        getChildren().add(group);
        setAlignment(Pos.CENTER);
        setMinSize(200, 150);
        widthProperty().addListener((o, a, b) -> fit());
        heightProperty().addListener((o, a, b) -> fit());
        Theme.darkProperty().addListener((o, a, b) -> rebuild());
    }

    public void setOnSelect(Consumer<Architecture.Block> c) { onSelect = c; }

    public void show(Architecture a) {
        arch = a;
        selected = null;
        active = Set.of();
        rebuild();
    }

    public void select(String blockId) {
        selected = blockId;
        restyle();
    }

    /** Highlights the blocks of one flow step (and the links between two highlighted blocks). */
    public void highlight(Set<String> blocks) {
        active = blocks == null ? Set.of() : new HashSet<>(blocks);
        restyle();
    }

    private void fit() {
        if (arch == null) return;
        double s = Math.min((getWidth() - 16) / arch.width, (getHeight() - 16) / arch.height);
        s = Math.max(0.3, Math.min(1.8, s));
        group.setScaleX(s);
        group.setScaleY(s);
    }

    private void rebuild() {
        canvas.getChildren().clear();
        rects.clear();
        linkLines.clear();
        if (arch == null) return;
        canvas.setPrefSize(arch.width, arch.height);
        canvas.setMinSize(arch.width, arch.height);
        canvas.setMaxSize(arch.width, arch.height);
        for (Architecture.Link l : arch.links) addLink(l);
        for (Architecture.Block b : arch.blocks) addBlock(b);
        restyle();
        fit();
    }

    private void addLink(Architecture.Link l) {
        Architecture.Block a = arch.block(l.from), b = arch.block(l.to);
        if (a == null || b == null) return;
        double[] p = route(a, b);
        Line line = new Line(p[0], p[1], p[2], p[3]);
        line.setStrokeWidth(l.bus ? 5 : 1.6);
        line.setStroke(Color.web(Theme.muted()));
        if (!l.bus) line.getStrokeDashArray().setAll(5.0, 3.0);
        canvas.getChildren().add(line);
        linkLines.put(l.from + ">" + l.to, new Line[]{line});
        if (!l.label.isBlank()) {
            Text t = new Text(l.label);
            t.setFill(Color.web(Theme.muted()));
            t.setStyle("-fx-font-size: 10px;");
            t.setX((p[0] + p[2]) / 2 + 4);
            t.setY((p[1] + p[3]) / 2 - 3);
            canvas.getChildren().add(t);
        }
    }

    /** Vertical line when the blocks overlap horizontally, horizontal when they overlap vertically, else centre to centre. */
    static double[] route(Architecture.Block a, Architecture.Block b) {
        double lo = Math.max(a.x, b.x), hi = Math.min(a.x + a.w, b.x + b.w);
        if (hi - lo > 4) {
            Architecture.Block narrow = a.w <= b.w ? a : b;
            double x = Math.max(lo, Math.min(hi, narrow.x + narrow.w / 2));
            boolean aAbove = a.y < b.y;
            return new double[]{x, aAbove ? a.y + a.h : a.y, x, aAbove ? b.y : b.y + b.h};
        }
        double top = Math.max(a.y, b.y), bot = Math.min(a.y + a.h, b.y + b.h);
        if (bot - top > 4) {
            double y = (top + bot) / 2;
            boolean aLeft = a.x < b.x;
            return new double[]{aLeft ? a.x + a.w : a.x, y, aLeft ? b.x : b.x + b.w, y};
        }
        return new double[]{a.x + a.w / 2, a.y + a.h / 2, b.x + b.w / 2, b.y + b.h / 2};
    }

    private void addBlock(Architecture.Block b) {
        Rectangle r = new Rectangle(b.w, b.h);
        r.setArcWidth("bus".equals(b.kind) ? 6 : 14);
        r.setArcHeight("bus".equals(b.kind) ? 6 : 14);
        Label l = new Label(b.label);
        l.setWrapText(true);
        l.setTextAlignment(TextAlignment.CENTER);
        l.setAlignment(Pos.CENTER);
        l.setMaxWidth(b.w - 10);
        l.setStyle("-fx-font-size: " + (b.h < 40 ? 11 : 12.5) + "px; -fx-font-weight: bold; -fx-text-fill: " + Theme.fg() + ";");
        StackPane sp = new StackPane(r, l);
        sp.setLayoutX(b.x);
        sp.setLayoutY(b.y);
        sp.setPrefSize(b.w, b.h);
        sp.setCursor(Cursor.HAND);
        sp.setOnMouseClicked(e -> { select(b.id); onSelect.accept(b); });
        Tooltip.install(sp, new Tooltip(b.label + " — click for details"));
        canvas.getChildren().add(sp);
        rects.put(b.id, r);
    }

    private void restyle() {
        if (arch == null) return;
        Color accent = Color.web(Theme.accent());
        for (Architecture.Block b : arch.blocks) {
            Rectangle r = rects.get(b.id);
            if (r == null) continue;
            Color c = kindColor(b.kind);
            boolean on = active.contains(b.id), sel = b.id.equals(selected);
            r.setFill(c.deriveColor(0, 1, 1, on ? 0.55 : Theme.isDark() ? 0.22 : 0.14));
            r.setStroke(sel ? accent : on ? c.brighter() : c);
            r.setStrokeWidth(sel ? 3.5 : on ? 3 : 1.4);
            r.setEffect(on ? new javafx.scene.effect.DropShadow(14, c) : null);
        }
        for (Architecture.Link l : arch.links) {
            Line[] ls = linkLines.get(l.from + ">" + l.to);
            if (ls == null) continue;
            boolean on = active.contains(l.from) && active.contains(l.to);
            for (Line x : ls) x.setStroke(on ? accent : Color.web(Theme.muted()).deriveColor(0, 1, 1, 0.7));
        }
    }

    static Color kindColor(String kind) {
        return switch (kind == null ? "" : kind) {
            case "cpu" -> Color.web("#2F81F7");
            case "memory" -> Color.web("#2DA44E");
            case "bus" -> Color.web("#8C959F");
            case "io" -> Color.web("#D4762C");
            case "clock" -> Color.web("#1B9AAA");
            default -> Color.web("#8957E5");
        };
    }
}
