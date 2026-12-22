package com.embedlab.app.ui.views;

import com.embedlab.app.AppContext;
import com.embedlab.app.ui.Icons;
import com.embedlab.app.ui.MainWindow;
import com.embedlab.app.ui.View;
import com.embedlab.content.labmanual.Experiment;
import com.embedlab.content.labmanual.LabManual;
import com.embedlab.workspace.io.RecentFiles;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.layout.ColumnConstraints;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;

import java.nio.file.Path;

/**
 * Home: start or continue a practical (left), the 25CS211 experiments with their progress (right). Plain, dense,
 * tool-like — no hero banner.
 */
public final class HomeView implements View {
    private final AppContext ctx;
    private final MainWindow window;
    private final VBox page = new VBox();
    private final ScrollPane scroll = new ScrollPane(page);

    public HomeView(AppContext ctx, MainWindow window) {
        this.ctx = ctx;
        this.window = window;
        page.getStyleClass().add("page");
        scroll.setFitToWidth(true);
    }

    @Override public Node node() { return scroll; }

    @Override public void onShow() { rebuild(); }

    private void rebuild() {
        page.getChildren().clear();
        String who = ctx.settings().studentName == null || ctx.settings().studentName.isBlank() ? "" : ctx.settings().studentName;
        Label eyebrow = new Label("25CS211 · EMBEDDED SYSTEMS PRACTICAL LABORATORY");
        eyebrow.getStyleClass().add("eyebrow");
        Label title = new Label(who.isEmpty() ? "EmbedLab Studio" : who);
        title.getStyleClass().add("page-title");
        page.getChildren().addAll(eyebrow, title);

        GridPane cols = new GridPane();
        cols.setHgap(24);
        ColumnConstraints left = new ColumnConstraints();
        left.setPercentWidth(42);
        ColumnConstraints right = new ColumnConstraints();
        right.setPercentWidth(58);
        cols.getColumnConstraints().addAll(left, right);
        cols.add(startColumn(), 0, 0);
        cols.add(experimentsColumn(), 1, 0);
        page.getChildren().add(cols);

        Label simNote = new Label("All boards, sensors, networks and instruments are SIMULATED — not real hardware. Each board states "
                + "how exact its timing is.");
        simNote.getStyleClass().add("muted");
        simNote.setWrapText(true);
        page.getChildren().add(simNote);
    }

    private Node startColumn() {
        VBox col = new VBox(8);
        col.getChildren().add(section("Start"));
        Button labManual = action(Icons.LAB_MANUAL, "Open the Lab Manual", "Guides for experiments 1–15",
                () -> window.navigate(MainWindow.Nav.LAB_MANUAL));
        labManual.getStyleClass().add("accent");
        col.getChildren().addAll(labManual,
                action(Icons.NEW, "New practical", "Blank workspace: choose your board(s)", window.fileActions()::newPractical),
                action(Icons.OPEN, "Open practical…", ".embl files saved anywhere", window.fileActions()::open));

        col.getChildren().add(section("Recent practicals"));
        var recent = ctx.recent().entries().stream().filter(RecentFiles.Entry::exists).limit(6).toList();
        if (recent.isEmpty()) {
            Label none = new Label("Nothing yet. Open an experiment in the Lab Manual and press \"New practical for this experiment\".");
            none.getStyleClass().add("muted");
            none.setWrapText(true);
            col.getChildren().add(none);
        }
        VBox list = new VBox();
        for (RecentFiles.Entry e : recent) {
            Label t = new Label(e.title == null ? Path.of(e.path).getFileName().toString() : e.title);
            t.getStyleClass().add("card-title");
            Label p = new Label(e.path);
            p.getStyleClass().addAll("muted", "t-12");
            VBox text = new VBox(1, t, p);
            HBox row = new HBox(10, Icons.of(Icons.FILE), text);
            row.getStyleClass().addAll("list-row", "clickable");
            row.setAlignment(Pos.CENTER_LEFT);
            row.setOnMouseClicked(ev -> window.fileActions().open(Path.of(e.path)));
            list.getChildren().add(row);
        }
        col.getChildren().add(list);
        return col;
    }

    private Node experimentsColumn() {
        VBox col = new VBox(0);
        col.getChildren().add(section("Experiments"));
        for (LabManual.Module m : LabManual.get().modules()) {
            Label mh = new Label("MODULE " + m.roman() + " · " + m.title().toUpperCase() + " · " + m.co());
            mh.getStyleClass().add("eyebrow");
            mh.setPadding(new javafx.geometry.Insets(10, 0, 4, 0));
            col.getChildren().add(mh);
            for (Experiment e : m.experiments()) {
                Label n = new Label(String.format("%02d", e.number));
                n.getStyleClass().addAll("mono", "muted");
                n.setMinWidth(24);
                Label t = new Label(e.shortTitle);
                Region sp = new Region();
                HBox.setHgrow(sp, Priority.ALWAYS);
                Label st = new Label(statusOf(e));
                st.getStyleClass().addAll("t-12", "muted");
                HBox row = new HBox(8, n, t, sp, st, Icons.of(Icons.CHEVRON_RIGHT, Icons.SMALL));
                row.getStyleClass().addAll("list-row", "clickable");
                row.setAlignment(Pos.CENTER_LEFT);
                row.setOnMouseClicked(ev -> {
                    window.navigate(MainWindow.Nav.LAB_MANUAL);
                    ((LabManualView) window.view(MainWindow.Nav.LAB_MANUAL)).open(e.id);
                });
                col.getChildren().add(row);
            }
        }
        return col;
    }

    /** Short progress text for an experiment (filled in by the progress store). */
    private String statusOf(Experiment e) {
        var p = ctx.progress().experiment(e.id);
        int done = p == null ? 0 : p.doneCount();
        return done == 0 ? "not started" : done + " / 6 steps";
    }

    private static Button action(org.kordamp.ikonli.Ikon icon, String title, String sub, Runnable r) {
        Label t = new Label(title);
        t.getStyleClass().add("card-title");
        Label s = new Label(sub);
        s.getStyleClass().addAll("muted", "t-12");
        VBox text = new VBox(1, t, s);
        Button b = new Button();
        b.setGraphic(new HBox(10, Icons.of(icon, Icons.LARGE), text));
        ((HBox) b.getGraphic()).setAlignment(Pos.CENTER_LEFT);
        b.getStyleClass().add("big-action");
        b.setMaxWidth(Double.MAX_VALUE);
        b.setAlignment(Pos.CENTER_LEFT);
        b.setAccessibleText(title);
        b.setOnAction(e -> r.run());
        return b;
    }

    static Label section(String s) {
        Label l = new Label(s);
        l.getStyleClass().add("section-title");
        return l;
    }

    static Label muted(String s) {
        Label l = new Label(s);
        l.getStyleClass().add("muted");
        return l;
    }
}
