package com.embedlab.app.ui.explorer;

import com.embedlab.app.AppContext;
import com.embedlab.app.ui.MainWindow;
import com.embedlab.app.ui.View;
import com.embedlab.app.ui.views.CourseView;
import com.embedlab.content.Architecture;
import com.embedlab.content.ComparisonTable;
import javafx.animation.KeyFrame;
import javafx.animation.Timeline;
import javafx.beans.property.SimpleStringProperty;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Hyperlink;
import javafx.scene.control.Label;
import javafx.scene.control.ListView;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.SplitPane;
import javafx.scene.control.Tab;
import javafx.scene.control.TabPane;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableView;
import javafx.scene.control.ToggleButton;
import javafx.scene.control.ToggleGroup;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.util.Duration;

import java.util.Comparator;
import java.util.HashSet;
import java.util.List;

/**
 * Architecture Explorer: clickable block diagrams of the VMCU, 8051 and RV32I with step-by-step instruction data flow,
 * an RV32I pipeline lab that runs real code on the simulator, and sortable comparison tables.
 */
public final class ArchitectureView implements View {

    private final AppContext ctx;
    private final MainWindow window;
    private final BorderPane root = new BorderPane();
    private final TabPane tabs = new TabPane();
    private final ToggleGroup boardGroup = new ToggleGroup();

    // block diagrams
    private final BlockDiagram diagram = new BlockDiagram();
    private final VBox details = new VBox(8);
    private final ComboBox<Architecture.Flow> flows = new ComboBox<>();
    private final Label stepTitle = new Label();
    private final Label stepText = new Label();
    private final Button prev = new Button("◀ Back"), next = new Button("Next ▶"), play = new Button("▶ Play");
    private final Timeline player = new Timeline(new KeyFrame(Duration.seconds(2.2), e -> advance()));
    private Architecture current;
    private int step = -1;

    public ArchitectureView(AppContext ctx, MainWindow window) {
        this.ctx = ctx;
        this.window = window;
        Label title = new Label("Architecture Explorer");
        title.getStyleClass().add("page-title");
        Label sub = new Label("How the three EmbedLab boards are built inside: click a block, follow an instruction, "
                + "watch the RV32I pipeline and compare platforms and interfaces.");
        sub.getStyleClass().add("page-subtitle");
        sub.setWrapText(true);
        VBox head = new VBox(2, title, sub);
        head.setPadding(new Insets(12, 16, 6, 16));

        tabs.setTabClosingPolicy(TabPane.TabClosingPolicy.UNAVAILABLE);
        tabs.getTabs().addAll(new Tab("Block diagrams", diagrams()), new Tab("Pipeline lab (RV32I)", new PipelineLab()),
                new Tab("Comparison tables", tables()));
        root.setTop(head);
        root.setCenter(tabs);
        player.setCycleCount(Timeline.INDEFINITE);
        // UI-check script: xp:tab=N | xp:board=N | xp:block=id | xp:flow=N,step
        com.embedlab.app.DebugScript.register("xp", this::script);
    }

    @Override public Node node() { return root; }

    @Override public void onShow() { window.hideDock(); }

    // ------------------------------------------------------------------ block diagrams

    private Node diagrams() {
        ToggleGroup g = boardGroup;
        HBox boards = new HBox(6);
        boards.setAlignment(Pos.CENTER_LEFT);
        boards.getChildren().add(new Label("Board:"));
        for (Architecture a : ctx.content().architectures()) {
            ToggleButton b = new ToggleButton(a.name);
            b.setToggleGroup(g);
            b.setUserData(a);
            boards.getChildren().add(b);
        }
        g.selectedToggleProperty().addListener((o, a, b) -> {
            if (b == null) { if (a != null) a.setSelected(true); return; }
            showArchitecture((Architecture) b.getUserData());
        });

        diagram.setOnSelect(this::showBlock);
        flows.setPromptText("Follow an instruction…");
        flows.setOnAction(e -> { stop(); step = -1; advance(); });
        prev.setOnAction(e -> { stop(); go(step - 1); });
        next.setOnAction(e -> { stop(); go(step + 1); });
        play.setOnAction(e -> {
            if (player.getStatus() == javafx.animation.Animation.Status.RUNNING) stop();
            else { if (flow() != null && step >= flow().steps.size() - 1) step = -1; advance(); player.play(); play.setText("⏸ Pause"); }
        });
        stepTitle.setStyle("-fx-font-weight: bold;");
        stepText.setWrapText(true);
        stepText.setMinHeight(Region.USE_PREF_SIZE);
        HBox flowBar = new HBox(8, new Label("Data flow:"), flows, prev, next, play, stepTitle);
        flowBar.setAlignment(Pos.CENTER_LEFT);
        VBox bottom = new VBox(4, flowBar, stepText);
        bottom.setPadding(new Insets(8, 12, 10, 12));

        details.setPadding(new Insets(10));
        details.setPrefWidth(320);
        ScrollPane ds = new ScrollPane(details);
        ds.setFitToWidth(true);
        ds.setMinWidth(240);

        BorderPane centre = new BorderPane(diagram);
        boards.setPadding(new Insets(6, 12, 4, 12));
        centre.setTop(boards);
        centre.setBottom(bottom);
        SplitPane sp = new SplitPane(centre, ds);
        sp.setDividerPositions(0.75);

        if (!g.getToggles().isEmpty()) g.getToggles().get(0).setSelected(true);
        return sp;
    }

    private void showArchitecture(Architecture a) {
        stop();
        current = a;
        diagram.show(a);
        flows.getItems().setAll(a.flows);
        flows.setValue(null);
        step = -1;
        stepTitle.setText("");
        stepText.setText("Choose an instruction under “Data flow” and press Next ▶ or Play to follow it through the blocks.");
        details.getChildren().setAll(heading(a.name), wrap(a.summary),
                muted("Click any block for its job, key facts and registers. Colours: blue = CPU, green = memory, "
                        + "purple = peripheral, grey = bus, orange = pins, teal = clock."));
    }

    private void showBlock(Architecture.Block b) {
        details.getChildren().setAll(heading(b.label), wrap(b.description));
        if (!b.facts.isEmpty()) {
            details.getChildren().add(sectionLabel("Key facts"));
            for (String f : b.facts) details.getChildren().add(wrap("• " + f));
        }
        if (!b.registers.isEmpty()) {
            details.getChildren().add(sectionLabel("Registers"));
            for (String r : b.registers) {
                Label l = wrap(r);
                l.setStyle("-fx-font-family: 'JetBrains Mono', monospace; -fx-font-size: 11.5px;");
                details.getChildren().add(l);
            }
        }
        if (!b.topic.isBlank()) {
            ctx.content().topic(b.topic).ifPresent(t -> {
                Hyperlink h = new Hyperlink("Read the topic: " + t.title + " →");
                h.setOnAction(e -> openTopic(t.id));
                details.getChildren().add(h);
            });
        }
        Hyperlink back = new Hyperlink("← Board overview");
        back.setOnAction(e -> { diagram.select(null); showArchitecture(current); });
        details.getChildren().add(back);
    }

    private Architecture.Flow flow() { return flows.getValue(); }

    private void advance() {
        Architecture.Flow f = flow();
        if (f == null) { stop(); return; }
        if (step + 1 >= f.steps.size()) { stop(); return; }
        go(step + 1);
    }

    private void go(int s) {
        Architecture.Flow f = flow();
        if (f == null) return;
        step = Math.max(0, Math.min(f.steps.size() - 1, s));
        Architecture.Step st = f.steps.get(step);
        diagram.highlight(new HashSet<>(st.blocks));
        stepTitle.setText("Step " + (step + 1) + " / " + f.steps.size() + " — " + st.stage);
        stepText.setText((f.code.isBlank() ? "" : f.code.replace("\n", "   ·   ") + "\n") + st.text);
        prev.setDisable(step == 0);
        next.setDisable(step == f.steps.size() - 1);
    }

    private void stop() {
        player.stop();
        play.setText("▶ Play");
    }

    private void script(String arg) {
        String[] kv = arg.split("=", 2);
        String v = kv.length > 1 ? kv[1] : "";
        switch (kv[0]) {
            case "tab" -> tabs.getSelectionModel().select(Integer.parseInt(v));
            case "board" -> boardGroup.getToggles().get(Integer.parseInt(v)).setSelected(true);
            case "block" -> { Architecture.Block b = current.block(v); diagram.select(v); showBlock(b); }
            case "flow" -> {
                String[] p = v.split(",");
                flows.getSelectionModel().select(Integer.parseInt(p[0]));
                go(p.length > 1 ? Integer.parseInt(p[1]) : 0);
            }
            default -> { }
        }
    }

    // ------------------------------------------------------------------ comparison tables

    private Node tables() {
        ListView<ComparisonTable> list = new ListView<>();
        list.getItems().setAll(ctx.content().tables());
        list.setPrefWidth(280);
        VBox right = new VBox(8);
        right.setPadding(new Insets(10));
        list.getSelectionModel().selectedItemProperty().addListener((o, a, t) -> {
            if (t == null) return;
            TableView<List<String>> tv = tableView(t);
            VBox.setVgrow(tv, Priority.ALWAYS);
            right.getChildren().setAll(heading(t.title), tv, muted(t.caption + "  Click a column heading to sort."));
            if (!t.topic.isBlank()) ctx.content().topic(t.topic).ifPresent(tp -> {
                Hyperlink h = new Hyperlink("Read the topic: " + tp.title + " →");
                h.setOnAction(e -> openTopic(tp.id));
                right.getChildren().add(h);
            });
        });
        if (!list.getItems().isEmpty()) list.getSelectionModel().select(0);
        SplitPane sp = new SplitPane(list, right);
        sp.setDividerPositions(0.24);
        return sp;
    }

    static TableView<List<String>> tableView(ComparisonTable t) {
        TableView<List<String>> tv = new TableView<>();
        for (int c = 0; c < t.columns.size(); c++) {
            final int col = c;
            TableColumn<List<String>, String> tc = new TableColumn<>(t.columns.get(c));
            tc.setCellValueFactory(d -> new SimpleStringProperty(col < d.getValue().size() ? d.getValue().get(col) : ""));
            tc.setComparator(NUMERIC_AWARE);
            tc.setPrefWidth(c == 0 ? 190 : 150);
            tc.setCellFactory(x -> new javafx.scene.control.TableCell<>() {
                private final Label l = new Label();
                { l.setWrapText(true); setGraphic(null); }
                @Override protected void updateItem(String s, boolean empty) {
                    super.updateItem(s, empty);
                    if (empty || s == null) { setGraphic(null); return; }
                    l.setText(s);
                    l.maxWidthProperty().bind(tc.widthProperty().subtract(12));
                    setGraphic(l);
                    setPrefHeight(Region.USE_COMPUTED_SIZE);
                }
            });
            tv.getColumns().add(tc);
        }
        tv.getItems().setAll(t.rows);
        tv.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY_FLEX_LAST_COLUMN);
        return tv;
    }

    /** Sorts by the leading number when both cells start with one, otherwise alphabetically. */
    static final Comparator<String> NUMERIC_AWARE = (a, b) -> {
        Double x = leadingNumber(a), y = leadingNumber(b);
        if (x != null && y != null) return Double.compare(x, y);
        return String.CASE_INSENSITIVE_ORDER.compare(a == null ? "" : a, b == null ? "" : b);
    };

    static Double leadingNumber(String s) {
        if (s == null) return null;
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("^\\s*[~≈]?\\s*(-?\\d+(?:\\.\\d+)?)").matcher(s);
        return m.find() ? Double.valueOf(m.group(1)) : null;
    }

    // ------------------------------------------------------------------ helpers

    private void openTopic(String id) {
        window.navigate(MainWindow.Nav.COURSE);
        ((CourseView) window.view(MainWindow.Nav.COURSE)).openTopic(id);
    }

    private static Label heading(String s) {
        Label l = new Label(s);
        l.setWrapText(true);
        l.setStyle("-fx-font-size: 1.3em; -fx-font-weight: bold;");
        return l;
    }

    private static Label sectionLabel(String s) {
        Label l = new Label(s);
        l.setStyle("-fx-font-weight: bold; -fx-padding: 6 0 0 0;");
        return l;
    }

    private static Label wrap(String s) {
        Label l = new Label(s);
        l.setWrapText(true);
        l.setMinHeight(Region.USE_PREF_SIZE);
        return l;
    }

    private static Label muted(String s) {
        Label l = wrap(s);
        l.getStyleClass().add("page-subtitle");
        return l;
    }
}
