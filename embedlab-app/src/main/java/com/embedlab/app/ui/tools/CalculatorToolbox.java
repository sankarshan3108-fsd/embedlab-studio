package com.embedlab.app.ui.tools;

import com.embedlab.app.AppContext;
import com.embedlab.app.ui.MainWindow;
import com.embedlab.app.ui.views.CourseView;
import com.embedlab.core.calc.Calculators;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Control;
import javafx.scene.control.Hyperlink;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.control.ListView;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.SplitPane;
import javafx.scene.control.TextArea;
import javafx.scene.control.TextField;
import javafx.scene.control.Tooltip;
import javafx.scene.input.Clipboard;
import javafx.scene.input.ClipboardContent;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.scene.paint.Color;
import javafx.scene.shape.Rectangle;
import javafx.stage.Stage;

import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.function.Supplier;

/**
 * Calculator toolbox (Tools menu, Ctrl+Shift+C): every engineering calculation of the course with live results and the
 * full working (formula → substitution → result) ready to copy into a lab record.
 */
public final class CalculatorToolbox {

    private static CalculatorToolbox instance;

    private final AppContext ctx;
    private final MainWindow window;
    private final Stage stage = new Stage();
    private final ListView<Calculators.Calculator> list = new ListView<>();
    private final VBox form = new VBox(10);
    private final Map<String, Supplier<String>> fields = new LinkedHashMap<>();
    private final GridPane outputs = new GridPane();
    private final TextArea working = new TextArea();
    private final Label error = new Label();
    private Calculators.Calculator current;

    public static void show(AppContext ctx, MainWindow window) {
        if (instance == null) instance = new CalculatorToolbox(ctx, window);
        instance.stage.show();
        instance.stage.toFront();
    }

    /** Selects a calculator by id (UI-check scripts, links from topics). */
    public static void select(String id) {
        if (instance == null) return;
        instance.list.getItems().stream().filter(c -> c.id().equals(id)).findFirst()
                .ifPresent(c -> instance.list.getSelectionModel().select(c));
    }

    private CalculatorToolbox(AppContext ctx, MainWindow window) {
        this.ctx = ctx;
        this.window = window;
        TextField search = new TextField();
        search.setPromptText("Search calculators…");
        search.textProperty().addListener((o, a, q) -> filter(q));
        list.getItems().setAll(Calculators.all());
        list.setCellFactory(v -> new ListCell<>() {
            @Override protected void updateItem(Calculators.Calculator c, boolean empty) {
                super.updateItem(c, empty);
                if (empty || c == null) { setGraphic(null); setText(null); return; }
                Label t = new Label(c.title());
                t.setStyle("-fx-font-weight: bold;");
                Label g = new Label(c.group());
                g.getStyleClass().add("page-subtitle");
                g.setStyle("-fx-font-size: 0.85em;");
                setGraphic(new VBox(0, t, g));
                setText(null);
            }
        });
        list.getSelectionModel().selectedItemProperty().addListener((o, a, c) -> { if (c != null) showCalculator(c); });
        VBox left = new VBox(6, search, list);
        VBox.setVgrow(list, Priority.ALWAYS);
        left.setPadding(new Insets(10));
        left.setMinWidth(230);

        working.setEditable(false);
        working.setWrapText(true);
        working.setPrefRowCount(5);
        working.setStyle("-fx-font-family: 'JetBrains Mono', monospace; -fx-font-size: 12px;");
        error.setWrapText(true);
        error.setStyle("-fx-text-fill: #CF222E; -fx-font-weight: bold;");
        outputs.setHgap(14);
        outputs.setVgap(6);
        form.setPadding(new Insets(14));
        ScrollPane sp = new ScrollPane(form);
        sp.setFitToWidth(true);

        SplitPane split = new SplitPane(left, sp);
        split.setDividerPositions(0.3);
        Label note = new Label("Ideal formulas from the course — real parts have tolerances. Values accept 4.7k, 4k7, 100n, 11.0592M …");
        note.getStyleClass().add("page-subtitle");
        note.setPadding(new Insets(4, 10, 6, 10));
        BorderPane root = new BorderPane(split);
        root.setBottom(note);
        root.getStyleClass().add("page");
        root.setPadding(Insets.EMPTY);

        Scene scene = new Scene(root, 940, 600);
        com.embedlab.app.ui.Theme.install(scene, ctx.settings());
        com.embedlab.app.ui.Theme.darkProperty().addListener(o -> com.embedlab.app.ui.Theme.applyDarkClass(root));
        stage.setScene(scene);
        stage.setTitle("Calculator Toolbox — EmbedLab Studio");
        stage.initOwner(window.stage());
        stage.getIcons().setAll(window.stage().getIcons());
        list.getSelectionModel().select(0);
        com.embedlab.app.DebugScript.register("calc", CalculatorToolbox::select);
    }

    private void filter(String q) {
        String s = q == null ? "" : q.toLowerCase(Locale.ROOT).trim();
        list.getItems().setAll(Calculators.all().stream().filter(c -> s.isEmpty()
                || (c.title() + " " + c.group() + " " + c.description()).toLowerCase(Locale.ROOT).contains(s)).toList());
        if (!list.getItems().isEmpty()) list.getSelectionModel().select(0);
    }

    private void showCalculator(Calculators.Calculator c) {
        current = c;
        fields.clear();
        Label title = new Label(c.title());
        title.setStyle("-fx-font-size: 1.4em; -fx-font-weight: bold;");
        Label desc = new Label(c.description());
        desc.setWrapText(true);
        GridPane in = new GridPane();
        in.setHgap(10);
        in.setVgap(8);
        int row = 0;
        for (Calculators.Input i : c.inputs()) {
            Control ctl;
            if (i.isChoice()) {
                ComboBox<String> cb = new ComboBox<>();
                cb.getItems().setAll(i.options());
                cb.setValue(i.defaultValue());
                cb.valueProperty().addListener(o -> recompute());
                fields.put(i.key(), cb::getValue);
                ctl = cb;
            } else {
                TextField tf = new TextField(i.defaultValue());
                tf.setPrefColumnCount(10);
                tf.textProperty().addListener(o -> recompute());
                fields.put(i.key(), tf::getText);
                ctl = tf;
            }
            if (!i.hint().isBlank()) ctl.setTooltip(new Tooltip(i.hint()));
            Label unit = new Label(i.unit());
            unit.getStyleClass().add("page-subtitle");
            Label hint = new Label(i.hint());
            hint.getStyleClass().add("page-subtitle");
            hint.setStyle("-fx-font-size: 0.85em;");
            in.addRow(row++, new Label(i.label()), ctl, unit, hint);
        }
        Button copy = new Button("Copy working");
        copy.setOnAction(e -> {
            ClipboardContent cc = new ClipboardContent();
            cc.putString(c.title() + "\n" + outputsText() + "\n" + working.getText());
            Clipboard.getSystemClipboard().setContent(cc);
        });
        HBox actions = new HBox(10, copy);
        actions.setAlignment(Pos.CENTER_LEFT);
        ctx.content().topic(c.topic()).ifPresent(t -> {
            Hyperlink h = new Hyperlink("Read the topic: " + t.title + " →");
            h.setOnAction(e -> {
                window.navigate(MainWindow.Nav.COURSE);
                ((CourseView) window.view(MainWindow.Nav.COURSE)).openTopic(t.id);
                window.stage().toFront();
            });
            actions.getChildren().add(h);
        });
        Label res = new Label("Results");
        res.setStyle("-fx-font-weight: bold; -fx-font-size: 1.1em;");
        Label wk = new Label("Working");
        wk.setStyle("-fx-font-weight: bold;");
        form.getChildren().setAll(title, desc, in, res, error, outputs, wk, working, actions);
        recompute();
    }

    private void recompute() {
        if (current == null) return;
        Map<String, String> v = new LinkedHashMap<>();
        fields.forEach((k, s) -> v.put(k, s.get()));
        outputs.getChildren().clear();
        try {
            Calculators.Result r = current.run(v);
            error.setText("");
            error.setManaged(false);
            int row = 0;
            for (Calculators.Output o : r.outputs()) {
                Label k = new Label(o.label());
                Label val = new Label(o.value());
                val.setStyle("-fx-font-weight: bold; -fx-font-family: 'JetBrains Mono', monospace;");
                val.setWrapText(true);
                if (o.colours().isEmpty()) outputs.addRow(row++, k, val);
                else outputs.addRow(row++, k, val, bands(o));
            }
            working.setText(r.working());
        } catch (RuntimeException ex) {
            error.setManaged(true);
            error.setText(ex.getMessage() == null ? ex.toString() : ex.getMessage());
            working.setText("");
        }
    }

    private static HBox bands(Calculators.Output o) {
        HBox body = new HBox(5);
        body.setPadding(new Insets(4, 10, 4, 10));
        body.setStyle("-fx-background-color: #E8D5A9; -fx-background-radius: 8;");
        for (String hex : o.colours()) {
            Rectangle r = new Rectangle(9, 22, Color.web(hex));
            r.setStroke(Color.web("#00000055"));
            body.getChildren().add(r);
        }
        body.setMaxWidth(Region.USE_PREF_SIZE);
        return body;
    }

    private String outputsText() {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i + 1 < outputs.getChildren().size(); i++) {
            if (outputs.getChildren().get(i) instanceof Label k && outputs.getChildren().get(i + 1) instanceof Label v
                    && GridPane.getColumnIndex(k) == 0) sb.append(k.getText()).append(": ").append(v.getText()).append('\n');
        }
        return sb.toString();
    }
}
