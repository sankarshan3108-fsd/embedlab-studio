package com.embedlab.app.ui.practical;

import com.embedlab.app.ui.Dialogs;
import com.embedlab.app.ui.Icons;
import com.embedlab.mcu.Nvs;
import javafx.animation.AnimationTimer;
import javafx.beans.property.SimpleStringProperty;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableView;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

/**
 * NVS inspector: the Preferences namespaces, keys and values stored in a board's non-volatile flash, with write counts
 * and an endurance note. The image is part of the practical and survives Reset, Power cycle and Stop.
 */
final class NvsPane extends BorderPane {

    record Row(String ns, String key, String type, String value, String writes) {}

    private final PracticalContext ctx;
    private final ComboBox<String> board = new ComboBox<>();
    private final TableView<Row> table = new TableView<>();
    private final Label summary = new Label();
    private long lastRefresh, lastVersion = -1;
    private String lastBoard;

    NvsPane(PracticalContext ctx) {
        this.ctx = ctx;
        Button erase = Icons.on(new Button("Erase NVS"), Icons.TRASH);
        erase.setOnAction(e -> {
            Nvs n = current();
            if (n == null || !Dialogs.confirm("Erase NVS", "Erase every stored value of " + board.getValue() + "? (like 'Erase flash' on a real board)")) return;
            n.eraseAll();
            ctx.session().markDirty();
            lastVersion = -1;
        });
        summary.getStyleClass().add("muted");
        summary.setWrapText(true);
        Region sp = new Region();
        HBox.setHgrow(sp, Priority.ALWAYS);
        board.setMinWidth(120);
        erase.setMinWidth(Region.USE_PREF_SIZE);
        Label boardLabel = new Label("Board");
        boardLabel.setMinWidth(Region.USE_PREF_SIZE);
        HBox top = new HBox(8, boardLabel, board, sp, erase);
        top.setAlignment(Pos.CENTER_LEFT);
        top.setPadding(new Insets(4));
        summary.setPadding(new Insets(4));
        setBottom(summary);
        table.getColumns().add(col("Namespace", Row::ns, 130));
        table.getColumns().add(col("Key", Row::key, 130));
        table.getColumns().add(col("Type", Row::type, 70));
        table.getColumns().add(col("Value", Row::value, 200));
        table.getColumns().add(col("Writes", Row::writes, 70));
        table.getStyleClass().add("mono");
        table.setPlaceholder(new Label("Nothing stored yet. A program stores values with Preferences: nvm.begin(\"name\"); nvm.putFloat(\"key\", value);"));
        setTop(top);
        setCenter(table);
        board.setOnShowing(e -> refreshBoards());
        refreshBoards();
        new AnimationTimer() {
            @Override public void handle(long t) { refresh(); }
        }.start();
    }

    private static TableColumn<Row, String> col(String title, Function<Row, String> f, double w) {
        TableColumn<Row, String> c = new TableColumn<>(title);
        c.setCellValueFactory(cd -> new SimpleStringProperty(f.apply(cd.getValue())));
        c.setPrefWidth(w);
        return c;
    }

    private void refreshBoards() {
        List<String> ids = ctx.practical().schematic.components.stream().filter(c -> c.type.equals("ESP32_DEVKIT")).map(c -> c.id).toList();
        String keep = board.getValue();
        board.getItems().setAll(ids);
        board.setValue(keep != null && ids.contains(keep) ? keep : ids.isEmpty() ? null : ids.get(0));
    }

    private Nvs current() {
        String id = board.getValue();
        return id == null ? null : ctx.practical().nvs.computeIfAbsent(id, k -> new Nvs());
    }

    private void refresh() {
        long now = System.currentTimeMillis();
        if (now - lastRefresh < 400 || getScene() == null) return;
        lastRefresh = now;
        Nvs n = current();
        if (n == null) {
            table.getItems().clear();
            summary.setText("NVS (Preferences) exists on the ESP32 DevKit only.");
            return;
        }
        long v;
        List<Row> rows = new ArrayList<>();
        synchronized (n) {
            v = n.version + n.totalWrites * 31 + n.entryCount();
            if (v == lastVersion && board.getValue().equals(lastBoard)) return;
            for (Map.Entry<String, Map<String, Nvs.Entry>> ns : n.namespaces.entrySet())
                for (Map.Entry<String, Nvs.Entry> e : ns.getValue().entrySet())
                    rows.add(new Row(ns.getKey(), e.getKey(), e.getValue().type, e.getValue().value, String.valueOf(e.getValue().writes)));
        }
        lastVersion = v;
        lastBoard = board.getValue();
        table.getItems().setAll(rows);
        summary.setText(String.format("%d key(s) · %d flash write(s) · %d free entries — flash sectors survive ≈ 100 000 erase cycles; "
                + "NVS spreads writes over its pages, but saving every second would still wear the partition out within months.",
                n.entryCount(), n.totalWrites, n.freeEntries()));
    }
}
