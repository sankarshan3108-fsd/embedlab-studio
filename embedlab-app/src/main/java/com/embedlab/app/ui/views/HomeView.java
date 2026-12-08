package com.embedlab.app.ui.views;

import com.embedlab.app.AppContext;
import com.embedlab.app.ui.Extensions;
import com.embedlab.app.ui.MainWindow;
import com.embedlab.app.ui.View;
import com.embedlab.assess.progress.ProgressStore;
import com.embedlab.content.CourseModule;
import com.embedlab.workspace.io.RecentFiles;
import javafx.geometry.Insets;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.ProgressBar;
import javafx.scene.control.ScrollPane;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.VBox;

import java.nio.file.Path;

/** Home: greeting, quick actions, last practical and course progress overview. */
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
        String name = ctx.settings().studentName == null || ctx.settings().studentName.isBlank()
                ? "" : ", " + ctx.settings().studentName.split(" ")[0];
        Label title = new Label("Welcome" + name + "!");
        title.getStyleClass().add("page-title");
        Label sub = new Label("EmbedLab Studio is your open embedded-systems lab: build any practical your course asks for on "
                + "simulated hardware, measure it, compare runs and produce your lab record.");
        sub.getStyleClass().add("page-subtitle");
        sub.setWrapText(true);

        Button newP = big("➕  New Practical", window.fileActions()::newPractical);
        newP.getStyleClass().add("accent");
        Button open = big("📂  Open Practical…", window.fileActions()::open);
        Button course = big("📘  Browse the Course", () -> window.navigate(MainWindow.Nav.COURSE));
        Button calc = big("Σ  Calculator Toolbox", () -> Extensions.calculators(ctx, window));
        FlowPane actions = new FlowPane(10, 10, newP, open, course, calc);

        page.getChildren().addAll(title, sub, actions);

        var recent = ctx.recent().entries().stream().filter(RecentFiles.Entry::exists).limit(1).toList();
        if (!recent.isEmpty()) {
            RecentFiles.Entry e = recent.get(0);
            Label h = section("Continue where you left off");
            VBox card = new VBox(new Label(e.title), muted(e.path));
            card.getStyleClass().addAll("card", "clickable");
            ((Label) card.getChildren().get(0)).getStyleClass().add("card-title");
            card.setOnMouseClicked(ev -> window.fileActions().open(Path.of(e.path)));
            card.setMaxWidth(620);
            page.getChildren().addAll(h, card);
        }

        page.getChildren().add(section("Course progress"));
        GridPane grid = new GridPane();
        grid.setHgap(14);
        grid.setVgap(6);
        int row = 0;
        for (CourseModule m : ctx.content().modules()) {
            long done = m.topics.stream().filter(t -> ctx.progress().status(t.id) == ProgressStore.Status.COMPLETED).count();
            double frac = m.topics.isEmpty() ? 0 : done / (double) m.topics.size();
            Label l = new Label(m.number + ". " + m.title);
            l.getStyleClass().add("clickable");
            l.setOnMouseClicked(e -> window.navigate(MainWindow.Nav.COURSE));
            ProgressBar pb = new ProgressBar(frac);
            pb.setPrefWidth(220);
            grid.addRow(row++, l, pb, muted(done + " / " + m.topics.size() + " topics"));
        }
        page.getChildren().add(grid);

        Label simNote = muted("All boards, sensors and instruments are SIMULATED — not real hardware. Timing is approximate "
                + "unless a board states it is cycle-counted.");
        simNote.setWrapText(true);
        simNote.setPadding(new Insets(16, 0, 0, 0));
        page.getChildren().add(simNote);
    }

    private static Button big(String text, Runnable r) {
        Button b = new Button(text);
        b.getStyleClass().add("big-action");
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

    @SuppressWarnings("unused")
    private static HBox row(Node... n) { return new HBox(8, n); }
}
