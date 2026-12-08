package com.embedlab.app.ui.practical;

import com.embedlab.workspace.model.StimulusScript;
import com.embedlab.workspace.model.StimulusScript.StimulusStep;
import com.embedlab.workspace.sim.StimulusPlayer;
import javafx.beans.property.SimpleObjectProperty;
import javafx.beans.property.SimpleStringProperty;
import javafx.collections.FXCollections;
import javafx.geometry.Insets;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.CheckBox;
import javafx.scene.control.Label;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableView;
import javafx.scene.control.TextArea;
import javafx.scene.control.Tooltip;
import javafx.scene.control.cell.ComboBoxTableCell;
import javafx.scene.control.cell.TextFieldTableCell;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.util.converter.DoubleStringConverter;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** "Code for the components": a replayable timeline of input actions (table or text script). */
final class StimulusTab implements PracticalTab {

    private static final List<String> ACTIONS = List.of("PRESS", "RELEASE", "TOGGLE", "SET", "SWEEP", "UART_SEND");

    private final PracticalContext ctx;
    private final VBox root = new VBox(8);
    private final TableView<StimulusStep> table = new TableView<>();
    private final TextArea script = new TextArea();
    private final Label errors = new Label();
    private final CheckBox useScript = new CheckBox("Use the text script instead of the table");
    private final StackPane body = new StackPane();
    private final ComboBoxTableCellFactory targets = new ComboBoxTableCellFactory();

    StimulusTab(PracticalContext ctx) {
        this.ctx = ctx;
        root.setPadding(new Insets(10));
        Label title = new Label("Stimulus");
        title.getStyleClass().add("section-title");
        Label help = new Label("Drive buttons, switches, sensors and serial input at exact times, so every run is repeatable. "
                + "Times are simulated seconds from Reset.");
        help.setWrapText(true);
        help.getStyleClass().add("muted");

        buildTable();
        script.getStyleClass().add("mono");
        script.setPromptText("""
                # one action per line
                t=2s press BTN1 for 200ms
                t=3s release BTN1
                t=1s toggle SW1
                t=5s set RV1.position = 75
                t=0..10s sweep RV1.position 0 -> 100
                t=3s send U1 "ON\\n"
                """);
        script.textProperty().addListener((o, a, b) -> {
            st().script = b;
            ctx.changed();
            validate();
        });
        errors.setWrapText(true);
        errors.getStyleClass().add("erc-warning");

        useScript.selectedProperty().addListener((o, a, b) -> {
            st().useScript = b;
            ctx.changed();
            showMode();
        });
        Button add = new Button("＋ Add action");
        add.setOnAction(e -> {
            StimulusStep s = new StimulusStep(nextTime(), "PRESS", "", "", "", "", 0.1);
            st().steps.add(s);
            table.getItems().add(s);
            ctx.changed();
        });
        Button remove = new Button("Remove selected");
        remove.setOnAction(e -> {
            StimulusStep s = table.getSelectionModel().getSelectedItem();
            if (s != null) { st().steps.remove(s); table.getItems().remove(s); ctx.changed(); }
        });
        Button toScript = new Button("Copy table into script");
        toScript.setTooltip(new Tooltip("Writes the table rows as script lines you can edit further."));
        toScript.setOnAction(e -> {
            script.setText(toScriptText(st().steps));
            useScript.setSelected(true);
        });
        HBox bar = new HBox(8, add, remove, toScript, useScript);
        VBox.setVgrow(body, Priority.ALWAYS);
        root.getChildren().addAll(title, help, bar, body, errors);
        reload();
    }

    private StimulusScript st() { return ctx.practical().stimulus; }

    private double nextTime() {
        return st().steps.stream().mapToDouble(s -> s.time).max().orElse(0) + (st().steps.isEmpty() ? 0.5 : 0.5);
    }

    private void showMode() {
        body.getChildren().setAll(useScript.isSelected() ? script : table);
        validate();
    }

    private void validate() {
        List<StimulusPlayer.ParseError> errs = new ArrayList<>();
        if (useScript.isSelected()) StimulusPlayer.parse(script.getText(), errs);
        if (errs.isEmpty()) { errors.setText(""); return; }
        StringBuilder sb = new StringBuilder();
        for (StimulusPlayer.ParseError e : errs) sb.append("Line ").append(e.line()).append(": ").append(e.message()).append('\n');
        errors.setText(sb.toString().trim());
    }

    @SuppressWarnings("unchecked")
    private void buildTable() {
        table.setEditable(true);
        TableColumn<StimulusStep, Double> time = new TableColumn<>("Time (s)");
        time.setCellValueFactory(c -> new SimpleObjectProperty<>(c.getValue().time));
        time.setCellFactory(TextFieldTableCell.forTableColumn(new DoubleStringConverter()));
        time.setOnEditCommit(e -> { e.getRowValue().time = e.getNewValue() == null ? 0 : e.getNewValue(); ctx.changed(); });
        TableColumn<StimulusStep, String> action = new TableColumn<>("Action");
        action.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().action));
        action.setCellFactory(ComboBoxTableCell.forTableColumn(FXCollections.observableArrayList(ACTIONS)));
        action.setOnEditCommit(e -> { e.getRowValue().action = e.getNewValue(); ctx.changed(); });
        TableColumn<StimulusStep, String> target = new TableColumn<>("Part");
        target.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().target));
        target.setCellFactory(targets);
        target.setOnEditCommit(e -> { e.getRowValue().target = e.getNewValue(); ctx.changed(); });
        TableColumn<StimulusStep, String> prop = text("Property", s -> s.property, (s, v) -> s.property = v);
        TableColumn<StimulusStep, String> val = text("Value / text", s -> s.value, (s, v) -> s.value = v);
        TableColumn<StimulusStep, String> end = text("Sweep to", s -> s.endValue, (s, v) -> s.endValue = v);
        TableColumn<StimulusStep, Double> dur = new TableColumn<>("Duration (s)");
        dur.setCellValueFactory(c -> new SimpleObjectProperty<>(c.getValue().duration));
        dur.setCellFactory(TextFieldTableCell.forTableColumn(new DoubleStringConverter()));
        dur.setOnEditCommit(e -> { e.getRowValue().duration = e.getNewValue() == null ? 0 : e.getNewValue(); ctx.changed(); });
        table.getColumns().setAll(time, action, target, prop, val, end, dur);
        table.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY_FLEX_LAST_COLUMN);
        table.setPlaceholder(new Label("No actions yet. Click ＋ Add action. PRESS with a duration presses and releases a button; "
                + "SET changes a property (e.g. RV1 position); SWEEP ramps it; UART_SEND types text into a board's serial input."));
    }

    private TableColumn<StimulusStep, String> text(String name, java.util.function.Function<StimulusStep, String> get,
                                                    java.util.function.BiConsumer<StimulusStep, String> set) {
        TableColumn<StimulusStep, String> c = new TableColumn<>(name);
        c.setCellValueFactory(x -> new SimpleStringProperty(get.apply(x.getValue())));
        c.setCellFactory(TextFieldTableCell.forTableColumn());
        c.setOnEditCommit(e -> { set.accept(e.getRowValue(), e.getNewValue()); ctx.changed(); });
        return c;
    }

    /** Combo cell listing the practical's component ids (refreshed each time the tab is shown). */
    private final class ComboBoxTableCellFactory implements javafx.util.Callback<TableColumn<StimulusStep, String>, javafx.scene.control.TableCell<StimulusStep, String>> {
        final javafx.collections.ObservableList<String> ids = FXCollections.observableArrayList();

        @Override public javafx.scene.control.TableCell<StimulusStep, String> call(TableColumn<StimulusStep, String> col) {
            ComboBoxTableCell<StimulusStep, String> cell = new ComboBoxTableCell<>(ids);
            cell.setComboBoxEditable(true);
            return cell;
        }
    }

    static String toScriptText(List<StimulusStep> steps) {
        StringBuilder sb = new StringBuilder();
        for (StimulusStep s : steps) {
            String t = "t=" + fmt(s.time) + "s ";
            switch (s.action.toUpperCase(Locale.ROOT)) {
                case "PRESS", "PULSE" -> sb.append(t).append("press ").append(s.target).append(s.duration > 0 ? " for " + fmt(s.duration * 1000) + "ms" : "");
                case "RELEASE" -> sb.append(t).append("release ").append(s.target);
                case "TOGGLE" -> sb.append(t).append("toggle ").append(s.target);
                case "SET" -> sb.append(t).append("set ").append(s.target).append('.').append(s.property).append(" = ").append(s.value);
                case "SWEEP" -> sb.append("t=").append(fmt(s.time)).append("..").append(fmt(s.time + s.duration)).append("s sweep ")
                        .append(s.target).append('.').append(s.property).append(' ').append(s.value).append(" -> ").append(s.endValue);
                case "UART_SEND", "SEND" -> sb.append(t).append("send ").append(s.target).append(" \"")
                        .append(s.value.replace("\n", "\\n").replace("\r", "\\r")).append('"');
                default -> sb.append("# unknown action ").append(s.action);
            }
            sb.append('\n');
        }
        return sb.toString();
    }

    private static String fmt(double v) {
        return v == Math.rint(v) ? String.valueOf((long) v) : String.valueOf(v);
    }

    @Override public String name() { return PracticalView.STIMULUS; }
    @Override public Node node() { return root; }

    @Override public void onSelected() {
        targets.ids.setAll(ctx.practical().schematic.components.stream().map(c -> c.id).toList());
    }

    @Override public void reload() {
        table.getItems().setAll(st().steps);
        script.setText(st().script == null ? "" : st().script);
        useScript.setSelected(st().useScript);
        showMode();
    }
}
