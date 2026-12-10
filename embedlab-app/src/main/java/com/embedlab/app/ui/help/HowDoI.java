package com.embedlab.app.ui.help;

import com.embedlab.app.AppContext;
import com.embedlab.app.ui.Dock;
import com.embedlab.app.ui.Extensions;
import com.embedlab.app.ui.MainWindow;
import com.embedlab.app.ui.Theme;
import com.embedlab.content.HelpTopic;
import javafx.geometry.Insets;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.ListView;
import javafx.scene.control.SplitPane;
import javafx.scene.control.TextField;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;
import javafx.stage.Stage;

import java.util.List;
import java.util.Set;

/** Help → How do I… (F1): searchable task help with numbered steps and a "Take me there" button. */
public final class HowDoI {

    private static HowDoI instance;

    private final AppContext ctx;
    private final MainWindow window;
    private final Stage stage = new Stage();
    private final TextField search = new TextField();
    private final ListView<HelpTopic> list = new ListView<>();
    private final VBox detail = new VBox(10);

    public static void show(AppContext ctx, MainWindow window) {
        if (instance == null) instance = new HowDoI(ctx, window);
        instance.stage.show();
        instance.stage.toFront();
        instance.search.requestFocus();
    }

    /** Valid targets for {@link HelpTopic#go} (checked by the tests). */
    public static boolean validTarget(String go) {
        if (go == null || go.isBlank()) return true;
        if (go.startsWith("dock:")) return Set.of(Dock.CONSOLE, Dock.SERIAL, Dock.LOGIC, Dock.SCOPE, Dock.PLOTS, Dock.REGISTERS, Dock.MEMORY, Dock.CPU).contains(go.substring(5));
        if (go.startsWith("tool:")) return Set.of("calc", "rtos", "example").contains(go.substring(5));
        try { MainWindow.Nav.valueOf(go); return true; } catch (IllegalArgumentException e) { return false; }
    }

    /** Takes the student to a help target. */
    public static void go(AppContext ctx, MainWindow window, String go) {
        if (go == null || go.isBlank()) return;
        if (go.startsWith("dock:")) window.showDock(go.substring(5));
        else if (go.equals("tool:calc")) Extensions.calculators(ctx, window);
        else if (go.equals("tool:rtos")) Extensions.rtosVisualizer(ctx, window);
        else if (go.equals("tool:example")) com.embedlab.app.ui.tools.ExamplePicker.choose(ctx, window);
        else window.navigate(MainWindow.Nav.valueOf(go));
        window.stage().toFront();
    }

    private HowDoI(AppContext ctx, MainWindow window) {
        this.ctx = ctx;
        this.window = window;
        search.setPromptText("What do you want to do? e.g. decode I2C, export PDF, baud rate");
        search.textProperty().addListener((o, a, q) -> filter(q));
        list.getSelectionModel().selectedItemProperty().addListener((o, a, h) -> showDetail(h));
        VBox left = new VBox(6, search, list);
        VBox.setVgrow(list, Priority.ALWAYS);
        left.setPadding(new Insets(10));
        detail.setPadding(new Insets(14));
        SplitPane sp = new SplitPane(left, detail);
        sp.setDividerPositions(0.42);
        Label foot = new Label("Keyboard shortcuts: Help → Keyboard Shortcuts. Course topics explain the theory behind each tool.");
        foot.getStyleClass().add("page-subtitle");
        foot.setPadding(new Insets(4, 10, 6, 10));
        BorderPane root = new BorderPane(sp);
        root.setBottom(foot);
        root.getStyleClass().add("page");
        root.setPadding(Insets.EMPTY);
        Scene scene = new Scene(root, 900, 540);
        Theme.install(scene, ctx.settings());
        Theme.darkProperty().addListener(o -> Theme.applyDarkClass(root));
        stage.setScene(scene);
        stage.setTitle("How do I… — EmbedLab Studio");
        stage.initOwner(window.stage());
        stage.getIcons().setAll(window.stage().getIcons());
        filter("");
        com.embedlab.app.DebugScript.register("howdoi", q -> search.setText(q));
    }

    private void filter(String q) {
        List<HelpTopic> r = ctx.content().searchHelp(q);
        list.getItems().setAll(r);
        if (!r.isEmpty()) list.getSelectionModel().select(0);
        else detail.getChildren().setAll(new Label("Nothing found — try fewer or other words (e.g. \"serial\", \"pdf\", \"wire\")."));
    }

    private void showDetail(HelpTopic h) {
        if (h == null) return;
        Label t = new Label(h.q);
        t.setStyle("-fx-font-size: 1.3em; -fx-font-weight: bold;");
        t.setWrapText(true);
        detail.getChildren().setAll(t);
        for (int i = 0; i < h.steps.size(); i++) {
            Label s = new Label((i + 1) + ".  " + h.steps.get(i));
            s.setWrapText(true);
            detail.getChildren().add(s);
        }
        if (!h.go.isBlank()) {
            Button b = new Button("Take me there");
            b.setDefaultButton(true);
            b.setOnAction(e -> go(ctx, window, h.go));
            detail.getChildren().add(b);
        }
    }
}
