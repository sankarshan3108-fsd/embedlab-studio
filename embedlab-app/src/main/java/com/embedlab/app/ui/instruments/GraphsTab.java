package com.embedlab.app.ui.instruments;

import com.embedlab.app.ui.Dialogs;
import com.embedlab.app.ui.practical.PracticalContext;
import com.embedlab.app.ui.practical.PracticalTab;
import com.embedlab.app.ui.practical.PracticalView;
import com.embedlab.instruments.graph.GraphData;
import com.embedlab.instruments.graph.GraphExport;
import com.embedlab.workspace.model.LabRecord;
import com.fasterxml.jackson.databind.ObjectMapper;
import javafx.beans.property.SimpleStringProperty;
import javafx.geometry.Insets;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.CheckBox;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.control.ListView;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.SplitPane;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableView;
import javafx.scene.control.TextArea;
import javafx.scene.control.TextField;
import javafx.scene.control.cell.TextFieldTableCell;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;
import javafx.stage.FileChooser;

import java.io.File;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Graphs tab: every graph saved in the practical. Edit the title, axis labels and units, graph type and notes;
 * edit the data points; export PNG / SVG / CSV; choose which graphs go into the lab record.
 */
public final class GraphsTab implements PracticalTab {

    /** OUTPUT-section id list that matches no graph: "no graphs" (an empty list means "all graphs"). */
    static final String NO_GRAPHS = "(none)";

    private final PracticalContext ctx;
    private final BorderPane root = new BorderPane();
    private final ListView<GraphData> list = new ListView<>();
    private final GraphCanvas canvas = new GraphCanvas();
    private final VBox editor = new VBox(8);
    private boolean loading;

    public GraphsTab(PracticalContext ctx) {
        this.ctx = ctx;
        list.setCellFactory(lv -> new ListCell<>() {
            @Override protected void updateItem(GraphData g, boolean empty) {
                super.updateItem(g, empty);
                setText(empty || g == null ? null : g.title + "  (" + g.series.size() + " series)");
            }
        });
        list.setPlaceholder(new Label("No graphs yet.\nUse “Add to Graphs” on an\ninstrument, or the sweep\ngenerator (Instruments tab)."));
        list.getSelectionModel().selectedItemProperty().addListener((o, a, b) -> show(b));
        Button sweep = new Button("Sweep generator…");
        sweep.setOnAction(e -> ctx.view().select(PracticalView.INSTRUMENTS));
        Button dup = new Button("Duplicate");
        dup.setOnAction(e -> duplicate());
        Button del = new Button("Delete");
        del.setOnAction(e -> delete());
        FlowPane buttons = new FlowPane(6, 6, sweep, dup, del);
        VBox left = new VBox(6, new Label("Graphs in this practical"), list, buttons);
        VBox.setVgrow(list, Priority.ALWAYS);
        left.setPadding(new Insets(8));
        left.setMinWidth(200);
        editor.setPadding(new Insets(8));
        ScrollPane edScroll = new ScrollPane(editor);
        edScroll.setFitToWidth(true);
        edScroll.setMinWidth(280);
        SplitPane sp = new SplitPane(left, canvas, edScroll);
        sp.setDividerPositions(0.2, 0.72);
        root.setCenter(sp);
        ctx.onGraphsChanged(g -> { reload(); if (g != null) list.getSelectionModel().select(g); });
        reload();
    }

    @Override public String name() { return PracticalView.GRAPHS; }
    @Override public Node node() { return root; }
    @Override public void onSelected() { canvas.redraw(); list.refresh(); }

    @Override public void reload() {
        GraphData keep = list.getSelectionModel().getSelectedItem();
        list.getItems().setAll(ctx.practical().graphs);
        if (keep != null && list.getItems().contains(keep)) list.getSelectionModel().select(keep);
        else if (!list.getItems().isEmpty()) list.getSelectionModel().select(list.getItems().size() - 1);
        else show(null);
    }

    private void edited() {
        if (loading) return;
        ctx.changed();
        canvas.redraw();
        list.refresh();
    }

    private TextField field(String value, java.util.function.Consumer<String> set) {
        TextField f = new TextField(value == null ? "" : value);
        f.textProperty().addListener((o, a, b) -> { set.accept(b); edited(); });
        return f;
    }

    private void show(GraphData g) {
        canvas.setGraph(g);
        editor.getChildren().clear();
        if (g == null) {
            Label l = new Label("Select a graph to edit its labels, data and export it.");
            l.getStyleClass().add("muted");
            l.setWrapText(true);
            editor.getChildren().add(l);
            return;
        }
        loading = true;
        try {
            GridPane grid = new GridPane();
            grid.setHgap(6);
            grid.setVgap(6);
            TextField title = field(g.title, v -> g.title = v);
            GridPane.setHgrow(title, Priority.ALWAYS);
            grid.add(new Label("Title"), 0, 0);
            grid.add(title, 1, 0, 3, 1);
            grid.addRow(1, new Label("X axis"), field(g.xLabel, v -> g.xLabel = v), new Label("unit"), small(field(g.xUnit, v -> g.xUnit = v)));
            grid.addRow(2, new Label("Y axis"), field(g.yLabel, v -> g.yLabel = v), new Label("unit"), small(field(g.yUnit, v -> g.yUnit = v)));
            ComboBox<GraphData.Kind> kind = new ComboBox<>();
            kind.getItems().setAll(GraphData.Kind.values());
            kind.setValue(g.kind);
            kind.setOnAction(e -> { g.kind = kind.getValue(); edited(); });
            grid.addRow(3, new Label("Type"), kind);
            TextArea notes = new TextArea(g.notes);
            notes.setWrapText(true);
            notes.setPrefRowCount(3);
            notes.textProperty().addListener((o, a, b) -> { g.notes = b; edited(); });
            CheckBox inRecord = new CheckBox("Include in the lab record (Output & Graphs)");
            inRecord.setSelected(inRecord(g));
            inRecord.setOnAction(e -> setInRecord(g, inRecord.isSelected()));
            Button png = new Button("PNG…"), svg = new Button("SVG…"), csv = new Button("CSV…");
            png.setOnAction(e -> exportPng(g));
            svg.setOnAction(e -> InstrumentUi.saveText(ctx, "Export graph as SVG", InstrumentUi.fileName(g.title) + ".svg", "SVG image", "svg",
                    GraphExport.svg(g, 960, 600)));
            csv.setOnAction(e -> InstrumentUi.saveText(ctx, "Export graph data as CSV", InstrumentUi.fileName(g.title) + ".csv", "CSV file", "csv",
                    GraphExport.csv(g)));
            editor.getChildren().addAll(grid, new Label("Notes (assumptions, settings) — shown under the graph"), notes, inRecord,
                    new HBox(6, new Label("Export"), png, svg, csv), seriesEditor(g));
        } finally {
            loading = false;
        }
    }

    private static TextField small(TextField f) { f.setPrefColumnCount(5); return f; }

    // ------------------------------------------------------------------ data editing

    private Node seriesEditor(GraphData g) {
        VBox box = new VBox(6);
        ComboBox<GraphData.Series> sel = new ComboBox<>();
        sel.getItems().setAll(g.series);
        sel.setConverter(new javafx.util.StringConverter<>() {
            @Override public String toString(GraphData.Series s) { return s == null ? "" : s.name + " (" + s.size() + " points)"; }
            @Override public GraphData.Series fromString(String x) { return null; }
        });
        TextField name = new TextField();
        TableView<Integer> table = new TableView<>();
        table.setEditable(true);
        table.setPrefHeight(240);
        table.setPlaceholder(new Label("No points."));
        TableColumn<Integer, String> xc = new TableColumn<>("X"), yc = new TableColumn<>("Y");
        Runnable fill = () -> {
            GraphData.Series s = sel.getValue();
            List<Integer> idx = new ArrayList<>();
            if (s != null) for (int i = 0; i < s.size(); i++) idx.add(i);
            table.getItems().setAll(idx);
            name.setText(s == null ? "" : s.name);
        };
        xc.setCellValueFactory(c -> new SimpleStringProperty(num(sel.getValue().x.get(c.getValue()))));
        yc.setCellValueFactory(c -> new SimpleStringProperty(num(sel.getValue().y.get(c.getValue()))));
        xc.setCellFactory(TextFieldTableCell.forTableColumn());
        yc.setCellFactory(TextFieldTableCell.forTableColumn());
        xc.setOnEditCommit(e -> setPoint(sel.getValue().x, e.getRowValue(), e.getNewValue(), table));
        yc.setOnEditCommit(e -> setPoint(sel.getValue().y, e.getRowValue(), e.getNewValue(), table));
        table.getColumns().setAll(List.of(xc, yc));
        table.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY_FLEX_LAST_COLUMN);
        sel.setOnAction(e -> fill.run());
        name.textProperty().addListener((o, a, b) -> {
            GraphData.Series s = sel.getValue();
            if (s != null && !b.equals(s.name)) { s.name = b; edited(); }
        });
        Button addPt = new Button("Add point"), delPt = new Button("Delete point");
        addPt.setOnAction(e -> {
            GraphData.Series s = sel.getValue();
            if (s == null) return;
            double x = s.size() == 0 ? 0 : s.x.get(s.size() - 1) + 1;
            s.add(x, s.size() == 0 ? 0 : s.y.get(s.size() - 1));
            fill.run();
            edited();
        });
        delPt.setOnAction(e -> {
            GraphData.Series s = sel.getValue();
            Integer i = table.getSelectionModel().getSelectedItem();
            if (s == null || i == null) return;
            s.x.remove((int) i);
            s.y.remove((int) i);
            fill.run();
            edited();
        });
        if (!g.series.isEmpty()) sel.setValue(g.series.get(0));
        fill.run();
        Label hint = new Label("Double-click a value to change it (e.g. to add a hand-measured reading).");
        hint.getStyleClass().add("muted");
        hint.setWrapText(true);
        box.getChildren().addAll(new Label("Series"), new HBox(6, sel, name), table, new HBox(6, addPt, delPt), hint);
        return box;
    }

    private void setPoint(List<Double> col, int i, String text, TableView<Integer> table) {
        try {
            col.set(i, Double.parseDouble(text.trim()));
            edited();
        } catch (NumberFormatException ex) {
            Dialogs.info("Not a number", "“" + text + "” is not a number. Use digits, e.g. 3.3 or 1e-3.");
        }
        table.refresh();
    }

    private static String num(double v) {
        return v == Math.rint(v) && Math.abs(v) < 1e12 ? String.valueOf((long) v) : String.format(Locale.ROOT, "%.6g", v);
    }

    // ------------------------------------------------------------------ list actions

    private void duplicate() {
        GraphData g = list.getSelectionModel().getSelectedItem();
        if (g == null) return;
        try {
            ObjectMapper m = new ObjectMapper();
            GraphData copy = m.readValue(m.writeValueAsBytes(g), GraphData.class);
            copy.id = java.util.UUID.randomUUID().toString();
            copy.title = g.title + " (copy)";
            ctx.practical().graphs.add(copy);
            ctx.changed();
            reload();
            list.getSelectionModel().select(copy);
        } catch (Exception ex) {
            Dialogs.error("Duplicate failed", ex.getMessage(), ex);
        }
    }

    private void delete() {
        GraphData g = list.getSelectionModel().getSelectedItem();
        if (g == null || !Dialogs.confirm("Delete graph", "Delete the graph “" + g.title + "”? This cannot be undone.")) return;
        ctx.practical().graphs.remove(g);
        LabRecord.Section out = ctx.practical().record.section(LabRecord.Kind.OUTPUT);
        if (out != null) out.graphIds.remove(g.id);
        ctx.changed();
        reload();
    }

    // ------------------------------------------------------------------ lab record

    boolean inRecord(GraphData g) {
        LabRecord.Section out = ctx.practical().record.section(LabRecord.Kind.OUTPUT);
        return out != null && (out.graphIds.isEmpty() || out.graphIds.contains(g.id));
    }

    private void setInRecord(GraphData g, boolean include) {
        LabRecord.Section out = ctx.practical().record.section(LabRecord.Kind.OUTPUT);
        if (out == null) return;
        List<String> ids = out.graphIds;
        if (include) {
            if (ids.remove(NO_GRAPHS)) ids.add(g.id);
            else if (!ids.isEmpty() && !ids.contains(g.id)) ids.add(g.id);
        } else {
            if (ids.isEmpty()) for (GraphData o : ctx.practical().graphs) if (o != g) ids.add(o.id);
            ids.remove(g.id);
            if (ids.isEmpty()) ids.add(NO_GRAPHS);
        }
        ctx.changed();
    }

    private void exportPng(GraphData g) {
        FileChooser fc = new FileChooser();
        fc.setTitle("Export graph as PNG");
        fc.setInitialFileName(InstrumentUi.fileName(g.title) + ".png");
        fc.getExtensionFilters().add(new FileChooser.ExtensionFilter("PNG image", "*.png"));
        File f = fc.showSaveDialog(Dialogs.owner());
        if (f == null) return;
        try {
            byte[] png = GraphCanvas.png(g, 1200, 750);
            if (png == null) throw new IllegalStateException("rendering failed");
            Files.write(f.toPath(), png);
            ctx.app().console(com.embedlab.app.AppContext.ConsoleLevel.INFO, "Export", "Saved " + f);
        } catch (Exception ex) {
            Dialogs.error("Export failed", "The PNG could not be written: " + ex.getMessage(), ex);
        }
    }
}
