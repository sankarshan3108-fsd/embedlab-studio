package com.embedlab.app.ui.practical;

import com.embedlab.app.AppContext;
import com.embedlab.app.ui.Dialogs;
import com.embedlab.circuit.api.ComponentModel;
import com.embedlab.circuit.render.SchematicRenderer;
import com.embedlab.workspace.io.PracticalIO;
import com.embedlab.workspace.model.LabRecord;
import com.embedlab.workspace.model.LabRecord.Section;
import com.embedlab.workspace.record.RecordContent;
import com.embedlab.workspace.record.RecordPdf;
import javafx.beans.property.SimpleStringProperty;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.geometry.Insets;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.CheckBox;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.control.ListView;
import javafx.scene.control.MenuItem;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.SplitPane;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableView;
import javafx.scene.control.TextArea;
import javafx.scene.control.TextField;
import javafx.scene.control.Tooltip;
import javafx.scene.control.cell.TextFieldTableCell;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;
import javafx.stage.FileChooser;

import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;

/** Lab-record builder: header, editable/reorderable sections with auto content, and PDF export. */
final class RecordTab implements PracticalTab {

    private final PracticalContext ctx;
    private final SplitPane root = new SplitPane();
    private final ObservableList<Section> sections = FXCollections.observableArrayList();
    private final ListView<Section> list = new ListView<>(sections);
    private final VBox editor = new VBox(8);
    private final Supplier<byte[]> schematicPng;
    private TextField titleField;

    RecordTab(PracticalContext ctx, Supplier<byte[]> schematicPng) {
        this.ctx = ctx;
        this.schematicPng = schematicPng;
        VBox left = new VBox(8);
        left.setPadding(new Insets(10));
        Label h = new Label("Record");
        h.getStyleClass().add("section-title");
        left.getChildren().addAll(h, header(), new Label("Sections (tick to include; reorder with ↑ ↓)"), list, sectionButtons(), exportBar());
        VBox.setVgrow(list, Priority.ALWAYS);
        list.setCellFactory(lv -> new ListCell<>() {
            @Override protected void updateItem(Section s, boolean empty) {
                super.updateItem(s, empty);
                if (empty || s == null) { setGraphic(null); setText(null); return; }
                CheckBox cb = new CheckBox(s.title == null || s.title.isBlank() ? s.kind.defaultTitle : s.title);
                cb.setSelected(s.enabled);
                cb.selectedProperty().addListener((o, a, b) -> { s.enabled = b; ctx.changed(); });
                Label auto = new Label(autoLabel(s));
                auto.getStyleClass().add("muted");
                setGraphic(new HBox(8, cb, auto));
                setText(null);
            }
        });
        list.getSelectionModel().selectedItemProperty().addListener((o, a, b) -> showEditor(b));
        editor.setPadding(new Insets(10));
        ScrollPane sp = new ScrollPane(editor);
        sp.setFitToWidth(true);
        root.getItems().addAll(left, sp);
        root.setDividerPositions(0.34);
        reload();
    }

    private static String autoLabel(Section s) {
        return switch (s.kind) {
            case COMPONENTS, CONNECTIONS -> "auto";
            case CIRCUIT -> "auto image";
            case PROGRAM -> "auto listing";
            case OUTPUT -> "graphs";
            case OBSERVATIONS -> "table";
            default -> "";
        };
    }

    private LabRecord rec() { return ctx.practical().record; }

    private Node header() {
        GridPane g = new GridPane();
        g.setHgap(8);
        g.setVgap(6);
        titleField = new TextField(rec().practicalTitle == null || rec().practicalTitle.isBlank() ? ctx.practical().title : rec().practicalTitle);
        titleField.textProperty().addListener((o, a, b) -> { rec().practicalTitle = b; ctx.session().titleProperty().set(b); });
        TextField number = new TextField(rec().practicalNumber);
        number.setPromptText("optional, e.g. 4 or Ex 2b");
        number.setTooltip(new Tooltip("Type the number your lab manual uses. EmbedLab never numbers practicals itself."));
        number.textProperty().addListener((o, a, b) -> { rec().practicalNumber = b; ctx.changed(); });
        TextField date = new TextField(rec().date);
        date.textProperty().addListener((o, a, b) -> { rec().date = b; ctx.changed(); });
        g.addRow(0, new Label("Title"), titleField);
        titleField.setPrefColumnCount(28);
        javafx.scene.layout.GridPane.setHgrow(titleField, Priority.ALWAYS);
        g.addRow(1, new Label("Practical no."), number);
        g.addRow(2, new Label("Date"), date);
        Label who = new Label("Name, register number, department and course come from Settings.");
        who.getStyleClass().add("muted");
        who.setWrapText(true);
        return new VBox(6, g, who);
    }

    private Node sectionButtons() {
        Button up = new Button("↑");
        up.setOnAction(e -> move(-1));
        Button down = new Button("↓");
        down.setOnAction(e -> move(1));
        Button add = new Button("＋ Section");
        add.setOnAction(e -> {
            Section s = new Section(LabRecord.Kind.CUSTOM);
            s.title = "Notes";
            rec().sections.add(s);
            reload();
            list.getSelectionModel().select(s);
            ctx.changed();
        });
        Button del = new Button("Remove");
        del.setOnAction(e -> {
            Section s = list.getSelectionModel().getSelectedItem();
            if (s != null && Dialogs.confirm("Remove section", "Remove the section \"" + s.title + "\" and its text?")) {
                rec().sections.remove(s);
                reload();
                ctx.changed();
            }
        });
        return new HBox(6, up, down, add, del);
    }

    private void move(int d) {
        int i = list.getSelectionModel().getSelectedIndex();
        int j = i + d;
        if (i < 0 || j < 0 || j >= rec().sections.size()) return;
        Section s = rec().sections.remove(i);
        rec().sections.add(j, s);
        reload();
        list.getSelectionModel().select(j);
        ctx.changed();
    }

    private Node exportBar() {
        Button pdf = new Button("⤓ Export PDF…");
        pdf.getStyleClass().add("accent");
        pdf.setOnAction(e -> exportPdf());
        return new HBox(8, pdf);
    }

    private void exportPdf() {
        ctx.view().flushAll();
        FileChooser fc = new FileChooser();
        fc.setTitle("Export lab record");
        String base = PracticalIO.suggestedFileName(titleField.getText()).replace(PracticalIO.EXTENSION, "");
        fc.setInitialFileName(base + "-record.pdf");
        fc.getExtensionFilters().add(new FileChooser.ExtensionFilter("PDF document", "*.pdf"));
        if (ctx.session().file() != null && ctx.session().file().getParent() != null)
            fc.setInitialDirectory(ctx.session().file().getParent().toFile());
        File f = fc.showSaveDialog(Dialogs.owner());
        if (f == null) return;
        try {
            RecordPdf.export(ctx.practical(), ctx.registry(), RecordPdf.Header.of(ctx.app().settings()), schematicPng.get(), f.toPath());
            ctx.app().console(AppContext.ConsoleLevel.INFO, "Record", "Lab record exported to " + f, () ->
                    ctx.app().hostServices().showDocument(f.toURI().toString()));
            if (Dialogs.confirm("Record exported", "Saved to\n" + f + "\n\nOpen it now?")) ctx.app().hostServices().showDocument(f.toURI().toString());
        } catch (Exception ex) {
            Dialogs.error("Export failed", "The PDF could not be written: " + ex.getMessage(), ex);
        }
    }

    // ------------------------------------------------------------------ section editors

    private void showEditor(Section s) {
        editor.getChildren().clear();
        if (s == null) {
            Label l = new Label("Select a section on the left to edit it.");
            l.getStyleClass().add("muted");
            editor.getChildren().add(l);
            return;
        }
        TextField title = new TextField(s.title);
        title.textProperty().addListener((o, a, b) -> { s.title = b; ctx.changed(); list.refresh(); });
        TextArea text = new TextArea(s.text);
        text.setWrapText(true);
        text.setPrefRowCount(s.kind == LabRecord.Kind.THEORY || s.kind == LabRecord.Kind.CUSTOM ? 14 : 6);
        text.setPromptText(prompt(s.kind));
        text.textProperty().addListener((o, a, b) -> { s.text = b; ctx.changed(); });
        editor.getChildren().addAll(new Label("Heading"), title, new Label("Text (blank line = new paragraph, \"- \" = bullet)"), text);
        switch (s.kind) {
            case COMPONENTS -> editor.getChildren().add(preview("Bill of materials (generated from the circuit)",
                    RecordContent.bom(ctx.practical().schematic, ctx.registry()).stream()
                            .map(b -> b.quantity() + " × " + b.component() + " — " + b.value() + "  (" + b.references() + ")").toList()));
            case CONNECTIONS -> editor.getChildren().add(preview("Connections (generated from the netlist)",
                    RecordContent.connections(ctx.practical().schematic, ctx.registry()).stream().map(c -> c.net() + ": " + c.pins()).toList()));
            case CIRCUIT -> editor.getChildren().add(preview("The current schematic is inserted as a figure.", List.of()));
            case PROGRAM -> editor.getChildren().add(checklist("Files to list (none ticked = all files)",
                    ctx.practical().sources.stream().map(x -> x.name).toList(), s.programFiles));
            case OUTPUT -> editor.getChildren().add(checklist("Graphs to include (none ticked = all graphs)",
                    ctx.practical().graphs.stream().map(g -> g.id + "|" + g.title).toList(), s.graphIds));
            case OBSERVATIONS -> editor.getChildren().add(observationEditor(s));
            default -> { }
        }
    }

    private static String prompt(LabRecord.Kind k) {
        return switch (k) {
            case AIM -> "e.g. To blink an LED at 1 Hz using a timer interrupt.";
            case THEORY -> "Explain the principle in your own words.";
            case CALCULATIONS -> "e.g. R = (Vs − Vf) / If = (3.3 − 2.0) / 0.010 = 130 Ω";
            case RESULT -> "State what you observed and whether the aim was achieved.";
            case VIVA -> "Questions and answers you prepared.";
            default -> "";
        };
    }

    private Node preview(String heading, List<String> lines) {
        VBox v = new VBox(4, sub(heading));
        if (lines.isEmpty() && !heading.startsWith("The current")) v.getChildren().add(muted("(nothing yet)"));
        for (String l : lines) v.getChildren().add(new Label(l));
        return v;
    }

    private Node checklist(String heading, List<String> items, List<String> selected) {
        VBox v = new VBox(4, sub(heading));
        if (items.isEmpty()) v.getChildren().add(muted("(none in this practical yet)"));
        for (String item : items) {
            String key = item.contains("|") ? item.substring(0, item.indexOf('|')) : item;
            String label = item.contains("|") ? item.substring(item.indexOf('|') + 1) : item;
            CheckBox cb = new CheckBox(label);
            cb.setSelected(selected.contains(key));
            cb.selectedProperty().addListener((o, a, b) -> {
                if (b) { if (!selected.contains(key)) selected.add(key); } else selected.remove(key);
                ctx.changed();
            });
            v.getChildren().add(cb);
        }
        return v;
    }

    @SuppressWarnings("unchecked")
    private Node observationEditor(Section s) {
        if (s.table == null) s.table = new LabRecord.ObservationTable();
        LabRecord.ObservationTable t = s.table;
        TableView<List<String>> tv = new TableView<>();
        tv.setEditable(true);
        tv.getSelectionModel().setCellSelectionEnabled(true);
        Runnable rebuild = new Runnable() {
            @Override public void run() {
                tv.getColumns().clear();
                for (int c = 0; c < t.columns.size(); c++) {
                    int ci = c;
                    TableColumn<List<String>, String> col = new TableColumn<>(t.columns.get(c));
                    col.setCellValueFactory(x -> new SimpleStringProperty(ci < x.getValue().size() ? x.getValue().get(ci) : ""));
                    col.setCellFactory(TextFieldTableCell.forTableColumn());
                    col.setOnEditCommit(e -> { setCell(t, tv.getItems().indexOf(e.getRowValue()), ci, e.getNewValue()); ctx.changed(); });
                    col.setPrefWidth(120);
                    tv.getColumns().add(col);
                }
                tv.getItems().setAll(t.rows);
            }
        };
        rebuild.run();
        tv.setPrefHeight(240);
        tv.setPlaceholder(new Label("No rows. Click ＋ Row."));
        Button addRow = new Button("＋ Row");
        addRow.setOnAction(e -> {
            List<String> row = new ArrayList<>();
            for (int i = 0; i < t.columns.size(); i++) row.add(i == 0 ? String.valueOf(t.rows.size() + 1) : "");
            t.rows.add(row);
            rebuild.run();
            ctx.changed();
        });
        Button delRow = new Button("Remove row");
        delRow.setOnAction(e -> {
            int i = tv.getSelectionModel().getSelectedIndex();
            if (i >= 0) { t.rows.remove(i); rebuild.run(); ctx.changed(); }
        });
        Button addCol = new Button("＋ Column");
        addCol.setOnAction(e -> Dialogs.prompt("Add column", "Column heading (with unit), e.g. Voltage (V)", "").ifPresent(n -> {
            if (n.isBlank()) return;
            t.columns = new ArrayList<>(t.columns);
            t.columns.add(n);
            for (List<String> r : t.rows) r.add("");
            rebuild.run();
            ctx.changed();
        }));
        Button renCol = new Button("Rename column");
        renCol.setOnAction(e -> {
            var pos = tv.getSelectionModel().getSelectedCells();
            int c = pos.isEmpty() ? 0 : pos.get(0).getColumn();
            if (c < 0 || c >= t.columns.size()) return;
            Dialogs.prompt("Rename column", "New heading", t.columns.get(c)).ifPresent(n -> {
                t.columns = new ArrayList<>(t.columns);
                t.columns.set(c, n);
                rebuild.run();
                ctx.changed();
            });
        });
        Button delCol = new Button("Remove column");
        delCol.setOnAction(e -> {
            var pos = tv.getSelectionModel().getSelectedCells();
            if (pos.isEmpty() || t.columns.size() <= 1) return;
            int c = pos.get(0).getColumn();
            t.columns = new ArrayList<>(t.columns);
            t.columns.remove(c);
            for (List<String> r : t.rows) if (c < r.size()) r.remove(c);
            rebuild.run();
            ctx.changed();
        });
        Button capture = new Button("⊕ Capture reading");
        capture.setTooltip(new Tooltip("Insert a live reading (probe, meter, LED current, board counters…) into the selected cell."));
        capture.setOnAction(e -> {
            var pos = tv.getSelectionModel().getSelectedCells();
            if (pos.isEmpty()) { Dialogs.info("Capture", "Select a cell in the table first."); return; }
            int row = pos.get(0).getRow(), col = pos.get(0).getColumn();
            ContextMenu menu = captureMenu(v -> { setCell(t, row, col, v); rebuild.run(); ctx.changed(); });
            menu.show(capture, javafx.geometry.Side.BOTTOM, 0, 0);
        });
        VBox v = new VBox(6, sub("Observation table"), tv, new HBox(6, addRow, delRow, addCol, renCol, delCol), new HBox(6, capture),
                muted("Run the simulation, select a cell, then click Capture to copy a live reading into it."));
        return v;
    }

    private static void setCell(LabRecord.ObservationTable t, int row, int col, String value) {
        if (row < 0 || row >= t.rows.size()) return;
        List<String> r = new ArrayList<>(t.rows.get(row));
        while (r.size() <= col) r.add("");
        r.set(col, value);
        t.rows.set(row, r);
    }

    private ContextMenu captureMenu(java.util.function.Consumer<String> sink) {
        ContextMenu m = new ContextMenu();
        SchematicRenderer.Live live = ctx.sim().live();
        if (live == null) {
            MenuItem none = new MenuItem("Run the simulation first — readings come from the running circuit.");
            none.setDisable(true);
            m.getItems().add(none);
            return m;
        }
        for (var c : ctx.practical().schematic.components) {
            ComponentModel model = live.model(c.id);
            if (model == null) continue;
            for (ComponentModel.Readout r : model.readouts(live.now())) {
                String label = c.id + (r.label().isBlank() ? "" : " " + r.label()) + " = " + r.value();
                MenuItem mi = new MenuItem(label);
                mi.setOnAction(e -> sink.accept(r.value()));
                m.getItems().add(mi);
            }
        }
        if (m.getItems().isEmpty()) {
            MenuItem none = new MenuItem("No readings available. Add a probe or meter to the circuit.");
            none.setDisable(true);
            m.getItems().add(none);
        }
        return m;
    }

    private static Label sub(String s) {
        Label l = new Label(s);
        l.setStyle("-fx-font-weight: bold;");
        l.setWrapText(true);
        return l;
    }

    private static Label muted(String s) {
        Label l = new Label(s);
        l.getStyleClass().add("muted");
        l.setWrapText(true);
        return l;
    }

    @Override public String name() { return PracticalView.RECORD; }
    @Override public Node node() { return root; }

    @Override public void onSelected() {
        if (titleField != null && (rec().practicalTitle == null || rec().practicalTitle.isBlank())) titleField.setText(ctx.practical().title);
        showEditor(list.getSelectionModel().getSelectedItem());
    }

    @Override public void reload() {
        Section sel = list.getSelectionModel().getSelectedItem();
        sections.setAll(rec().sections);
        if (sel != null && sections.contains(sel)) list.getSelectionModel().select(sel);
        else if (!sections.isEmpty()) list.getSelectionModel().select(0);
    }
}
