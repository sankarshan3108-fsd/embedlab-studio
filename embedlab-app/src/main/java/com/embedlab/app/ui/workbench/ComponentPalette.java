package com.embedlab.app.ui.workbench;

import com.embedlab.circuit.api.ComponentDefinition;
import com.embedlab.circuit.model.Schematic.PlacedComponent;
import com.embedlab.circuit.registry.ComponentRegistry;
import com.embedlab.circuit.render.SchematicRenderer;
import javafx.scene.canvas.Canvas;
import javafx.scene.canvas.GraphicsContext;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.control.ListView;
import javafx.scene.control.TextField;
import javafx.scene.control.Tooltip;
import javafx.scene.input.ClipboardContent;
import javafx.scene.input.Dragboard;
import javafx.scene.input.TransferMode;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;
import javafx.scene.paint.Color;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Consumer;

/** Searchable component palette grouped by category. Drag a part onto the canvas, or click it then click the canvas. */
final class ComponentPalette extends VBox {

    private record Item(String category, ComponentDefinition def) {}

    private final ListView<Item> list = new ListView<>();
    private final List<Item> all = new ArrayList<>();

    ComponentPalette(ComponentRegistry reg, Consumer<String> onChoose) {
        setSpacing(6);
        setPrefWidth(210);
        setMinWidth(170);
        getStyleClass().add("palette-list");
        TextField search = new TextField();
        search.setPromptText("Search parts…");
        for (Map.Entry<String, List<ComponentDefinition>> e : reg.byCategory().entrySet()) {
            all.add(new Item(e.getKey(), null));
            for (ComponentDefinition d : e.getValue()) all.add(new Item(e.getKey(), d));
        }
        list.getItems().setAll(all);
        list.setCellFactory(lv -> new ListCell<>() {
            @Override protected void updateItem(Item it, boolean empty) {
                super.updateItem(it, empty);
                setOnDragDetected(null);
                setTooltip(null);
                if (empty || it == null) { setGraphic(null); setText(null); setDisable(false); return; }
                if (it.def() == null) {
                    Label h = new Label(it.category().toUpperCase(Locale.ROOT));
                    h.setStyle("-fx-font-weight: bold; -fx-opacity: 0.6; -fx-font-size: 0.85em; -fx-padding: 6 0 0 0;");
                    setGraphic(h);
                    setText(null);
                    setMouseTransparent(true);
                    return;
                }
                setMouseTransparent(false);
                Label name = new Label(it.def().displayName());
                HBox row = new HBox(8, icon(it.def()), name);
                row.setStyle("-fx-alignment: center-left;");
                setGraphic(row);
                setText(null);
                Tooltip tip = new Tooltip(it.def().displayName() + "\n" + it.def().summary()
                        + "\n\nDrag onto the canvas, or click then click the canvas.");
                tip.setWrapText(true);
                tip.setMaxWidth(320);
                setTooltip(tip);
                setOnDragDetected(ev -> {
                    Dragboard db = startDragAndDrop(TransferMode.COPY);
                    ClipboardContent cc = new ClipboardContent();
                    cc.putString(SchematicCanvas.DND_TYPE_PREFIX + it.def().type());
                    db.setContent(cc);
                    ev.consume();
                });
            }
        });
        list.setOnMouseClicked(e -> {
            Item it = list.getSelectionModel().getSelectedItem();
            if (it != null && it.def() != null && e.getClickCount() >= 1) onChoose.accept(it.def().type());
        });
        search.textProperty().addListener((o, a, q) -> {
            String s = q.toLowerCase(Locale.ROOT).trim();
            if (s.isEmpty()) { list.getItems().setAll(all); return; }
            List<Item> r = new ArrayList<>();
            for (Item it : all) {
                if (it.def() == null) continue;
                String hay = (it.def().displayName() + " " + it.def().type() + " " + it.def().summary()).toLowerCase(Locale.ROOT);
                if (hay.contains(s)) r.add(it);
            }
            list.getItems().setAll(r);
        });
        VBox.setVgrow(list, Priority.ALWAYS);
        getChildren().addAll(search, list);
    }

    /** A small rendering of the part's symbol. */
    private static Canvas icon(ComponentDefinition d) {
        Canvas c = new Canvas(44, 30);
        GraphicsContext g = c.getGraphicsContext2D();
        ComponentDefinition.Bounds b = d.bounds();
        double sc = Math.min(40.0 / Math.max(1, b.w()), 26.0 / Math.max(1, b.h()));
        sc = Math.min(sc, 0.6);
        g.setFill(Color.TRANSPARENT);
        g.translate(22, 15);
        g.scale(sc, sc);
        g.translate(-(b.x() + b.w() / 2.0), -(b.y() + b.h() / 2.0));
        PlacedComponent ghost = new PlacedComponent("", d.type(), 0, 0);
        d.properties().forEach(p -> ghost.props.put(p.key(), p.defaultValue()));
        try {
            FxPainter p = new FxPainter(g);
            // icons skip text labels: draw with a painter that ignores text
            d.draw(new NoTextPainter(p), SchematicRenderer.context(ghost, null));
        } catch (RuntimeException ignored) {
            // a broken icon must not break the palette
        }
        return c;
    }
}
