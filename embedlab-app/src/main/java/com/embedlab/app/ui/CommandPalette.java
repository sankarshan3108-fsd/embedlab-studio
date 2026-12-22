package com.embedlab.app.ui;

import com.embedlab.app.AppContext;
import com.embedlab.app.ui.views.CourseView;
import com.embedlab.content.Topic;
import com.embedlab.workspace.io.RecentFiles;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.scene.Scene;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.control.ListView;
import javafx.scene.control.TextField;
import javafx.scene.input.KeyCode;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.scene.paint.Color;
import javafx.stage.Stage;
import javafx.stage.StageStyle;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Function;

/** Ctrl/Cmd+K: jump to any topic, practical, component or command. */
public final class CommandPalette {

    public record Entry(String kind, String label, String detail, Runnable action) {}

    /** Extra entry providers (e.g. components from the Workbench palette). */
    private static final List<Function<MainWindow, List<Entry>>> PROVIDERS = new CopyOnWriteArrayList<>();

    public static void addProvider(Function<MainWindow, List<Entry>> p) { PROVIDERS.add(p); }

    private final AppContext ctx;
    private final MainWindow window;

    public CommandPalette(AppContext ctx, MainWindow window) {
        this.ctx = ctx;
        this.window = window;
    }

    private List<Entry> allEntries() {
        List<Entry> list = new ArrayList<>();
        FileActionsRef f = new FileActionsRef();
        list.add(new Entry("Command", "New Practical", "File", f::newPractical));
        list.add(new Entry("Command", "Open Practical…", "File", f::open));
        list.add(new Entry("Command", "Save", "File", f::save));
        list.add(new Entry("Command", "Calculator Toolbox", "Tools", () -> Extensions.calculators(ctx, window)));
        list.add(new Entry("Command", "How do I…", "Help", () -> Extensions.howDoI(ctx, window)));
        list.add(new Entry("Command", "Toggle light/dark theme", "View", window::toggleTheme));
        for (var e : com.embedlab.content.labmanual.LabManual.get().experiments())
            list.add(new Entry("Experiment", "Exp " + e.number + " · " + e.shortTitle, "Module " + e.module + " · " + e.co, () -> {
                window.navigate(MainWindow.Nav.LAB_MANUAL);
                ((com.embedlab.app.ui.views.LabManualView) window.view(MainWindow.Nav.LAB_MANUAL)).open(e.id);
            }));
        for (MainWindow.Nav n : MainWindow.Nav.values())
            if (n != MainWindow.Nav.COMPARE) list.add(new Entry("Go to", n.label, "View", () -> window.navigate(n)));
        for (Topic t : ctx.content().allTopics()) {
            String mod = ctx.content().module(t.moduleId).map(m -> "Module " + m.number).orElse("");
            list.add(new Entry("Topic", t.title, mod, () -> {
                window.navigate(MainWindow.Nav.COURSE);
                ((CourseView) window.view(MainWindow.Nav.COURSE)).openTopic(t.id);
            }));
        }
        for (RecentFiles.Entry e : ctx.recent().entries())
            list.add(new Entry("Practical", e.title, e.path, () -> window.fileActions().open(Path.of(e.path))));
        for (var p : PROVIDERS) list.addAll(p.apply(window));
        return list;
    }

    private final class FileActionsRef {
        void newPractical() { window.fileActions().newPractical(); }
        void open() { window.fileActions().open(); }
        void save() { window.fileActions().save(); }
    }

    public void show() {
        List<Entry> all = allEntries();
        ObservableList<Entry> shown = FXCollections.observableArrayList(all.subList(0, Math.min(40, all.size())));
        TextField search = new TextField();
        search.setPromptText("Type an experiment, topic, practical, component or command…");
        ListView<Entry> list = new ListView<>(shown);
        list.setPrefHeight(360);
        list.setCellFactory(lv -> new ListCell<>() {
            @Override protected void updateItem(Entry e, boolean empty) {
                super.updateItem(e, empty);
                if (empty || e == null) { setGraphic(null); setText(null); return; }
                Label kind = new Label(e.kind());
                kind.getStyleClass().add("palette-kind");
                kind.setMinWidth(80);
                Label label = new Label(e.label());
                Region sp = new Region();
                HBox.setHgrow(sp, Priority.ALWAYS);
                Label detail = new Label(e.detail());
                detail.getStyleClass().add("palette-kind");
                setGraphic(new HBox(8, kind, label, sp, detail));
                setText(null);
            }
        });
        VBox box = new VBox(search, list);
        box.getStyleClass().add("palette");
        box.setPrefWidth(640);
        Stage st = new Stage(StageStyle.TRANSPARENT);
        st.initOwner(window.stage());
        Scene sc = new Scene(box);
        sc.setFill(Color.TRANSPARENT);
        Theme.style(sc, ctx.settings());
        box.setStyle(box.getStyle() + "-fx-background-color: -el-raised;");
        st.setScene(sc);

        search.textProperty().addListener((o, a, q) -> {
            String s = q.toLowerCase(Locale.ROOT).trim();
            List<Entry> r = s.isEmpty() ? all : all.stream()
                    .filter(e -> (e.label() + " " + e.kind() + " " + e.detail()).toLowerCase(Locale.ROOT).contains(s))
                    .sorted((x, y) -> Boolean.compare(!x.label().toLowerCase(Locale.ROOT).startsWith(s), !y.label().toLowerCase(Locale.ROOT).startsWith(s)))
                    .limit(60).toList();
            shown.setAll(r);
            if (!shown.isEmpty()) list.getSelectionModel().select(0);
        });
        Runnable choose = () -> {
            Entry e = list.getSelectionModel().getSelectedItem();
            if (e == null && !shown.isEmpty()) e = shown.get(0);
            st.close();
            if (e != null) e.action().run();
        };
        search.setOnKeyPressed(k -> {
            if (k.getCode() == KeyCode.DOWN) { list.requestFocus(); list.getSelectionModel().selectNext(); }
            else if (k.getCode() == KeyCode.ENTER) choose.run();
            else if (k.getCode() == KeyCode.ESCAPE) st.close();
        });
        list.setOnKeyPressed(k -> {
            if (k.getCode() == KeyCode.ENTER) choose.run();
            else if (k.getCode() == KeyCode.ESCAPE) st.close();
        });
        list.setOnMouseClicked(m -> { if (m.getClickCount() == 2) choose.run(); });
        st.focusedProperty().addListener((o, a, focused) -> { if (!focused) st.close(); });
        st.show();
        var owner = window.stage();
        st.setX(owner.getX() + (owner.getWidth() - box.getWidth()) / 2);
        st.setY(owner.getY() + 90);
        search.requestFocus();
    }
}
