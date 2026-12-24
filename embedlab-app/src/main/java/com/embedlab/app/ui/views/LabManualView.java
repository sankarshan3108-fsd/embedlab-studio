package com.embedlab.app.ui.views;

import com.embedlab.app.AppContext;
import com.embedlab.app.ui.Icons;
import com.embedlab.app.ui.MainWindow;
import com.embedlab.app.ui.View;
import com.embedlab.content.labmanual.Experiment;
import com.embedlab.content.labmanual.LabManual;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.SplitPane;
import javafx.scene.control.TreeCell;
import javafx.scene.control.TreeItem;
import javafx.scene.control.TreeView;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;


/**
 * Lab Manual: Modules I–V → Experiments 1–15 of 25CS211 as guides. The guide page itself is built by
 * {@link GuidePage}; students always build the circuit themselves.
 */
public final class LabManualView implements View {
    private final AppContext ctx;
    private final MainWindow window;
    private final SplitPane split = new SplitPane();
    private final TreeView<Object> tree = new TreeView<>();
    private final ScrollPane detail = new ScrollPane();

    public LabManualView(AppContext ctx, MainWindow window) {
        this.ctx = ctx;
        this.window = window;
        TreeItem<Object> root = new TreeItem<>("25CS211");
        for (LabManual.Module m : LabManual.get().modules()) {
            TreeItem<Object> mi = new TreeItem<>(m);
            mi.setExpanded(true);
            for (Experiment e : m.experiments()) mi.getChildren().add(new TreeItem<>(e));
            root.getChildren().add(mi);
        }
        tree.setRoot(root);
        tree.setShowRoot(false);
        tree.setCellFactory(tv -> new TreeCell<>() {
            @Override protected void updateItem(Object o, boolean empty) {
                super.updateItem(o, empty);
                setGraphic(null);
                if (empty || o == null) { setText(null); return; }
                if (o instanceof LabManual.Module m) {
                    setText("Module " + m.roman() + " · " + m.title());
                    getStyleClass().add("eyebrow");
                } else if (o instanceof Experiment e) {
                    getStyleClass().remove("eyebrow");
                    Label n = new Label(String.format("%02d", e.number));
                    n.getStyleClass().add("mono");
                    n.setMinWidth(22);
                    Label t = new Label(e.shortTitle);
                    Region sp = new Region();
                    HBox.setHgrow(sp, Priority.ALWAYS);
                    Label co = new Label(e.co);
                    co.getStyleClass().add("tag");
                    HBox row = new HBox(8, n, t, sp, co);
                    row.setAlignment(Pos.CENTER_LEFT);
                    setText(null);
                    setGraphic(row);
                }
            }
        });
        tree.getSelectionModel().selectedItemProperty().addListener((o, a, b) -> {
            if (b != null && b.getValue() instanceof Experiment e) show(e);
        });
        tree.setMinWidth(260);
        detail.setFitToWidth(true);
        split.getItems().addAll(tree, detail);
        split.setDividerPositions(0.27);
        SplitPane.setResizableWithParent(tree, false);
        showEmpty();
    }

    @Override public Node node() { return split; }

    @Override public void onShow() { window.hideDock(); }

    /** UI-check hooks (registered by MainWindow, which exists before this lazily created view). */
    public static void registerScriptHooks(AppContext ctx, MainWindow window) {
        com.embedlab.app.DebugScript.register("guide", id -> {
            window.navigate(MainWindow.Nav.LAB_MANUAL);
            if (window.view(MainWindow.Nav.LAB_MANUAL) instanceof LabManualView v) v.open(id);
        });
        com.embedlab.app.DebugScript.register("guidescroll", val -> {
            if (window.view(MainWindow.Nav.LAB_MANUAL) instanceof LabManualView v) v.detail.setVvalue(Double.parseDouble(val));
        });
        com.embedlab.app.DebugScript.register("guidenew", id -> LabManual.get().experiment(id).ifPresent(e -> GuideActions.newPractical(ctx, window, e)));
        com.embedlab.app.DebugScript.register("guidecheck", id -> LabManual.get().experiment(id).ifPresent(e -> GuideActions.checkCircuit(ctx, window, e)));
    }

    /** Select and show an experiment ("exp01" …). */
    public void open(String id) {
        for (TreeItem<Object> m : tree.getRoot().getChildren())
            for (TreeItem<Object> e : m.getChildren())
                if (e.getValue() instanceof Experiment x && x.id.equals(id)) tree.getSelectionModel().select(e);
    }

    private void show(Experiment e) {
        detail.setContent(new GuidePage(ctx, window, e).node());
        detail.setVvalue(0);
    }

    private void showEmpty() {
        Label title = new Label("Choose an experiment");
        title.getStyleClass().add("empty-title");
        Label text = new Label("Pick an experiment on the left to see its guide: circuit, components, Static and Dynamic code,\n"
                + "expected outcome and viva questions. Then press \"New practical for this experiment\" and build the circuit yourself.");
        text.getStyleClass().add("empty-text");
        VBox box = new VBox(Icons.of(Icons.LAB_MANUAL, Icons.HUGE), title, text);
        box.getStyleClass().add("empty-state");
        detail.setContent(box);
    }
}
