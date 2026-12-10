package com.embedlab.app.ui.assess;

import com.embedlab.app.AppContext;
import com.embedlab.app.ui.Dialogs;
import com.embedlab.app.ui.MainWindow;
import com.embedlab.app.ui.View;
import com.embedlab.app.ui.views.CourseView;
import com.embedlab.assess.exam.VivaDeck;
import com.embedlab.assess.progress.ProgressStore;
import com.embedlab.content.CourseModule;
import com.embedlab.content.Topic;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.Hyperlink;
import javafx.scene.control.Label;
import javafx.scene.control.ProgressBar;
import javafx.scene.control.ScrollPane;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.VBox;
import javafx.stage.FileChooser;

import java.io.File;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Map;

/** Progress dashboard: completion per module, quiz and test scores, weak topics, viva status and recent activity. */
public final class ProgressView implements View {

    private final AppContext ctx;
    private final MainWindow window;
    private final VBox page = new VBox(16);
    private final ScrollPane root = new ScrollPane(page);

    public ProgressView(AppContext ctx, MainWindow window) {
        this.ctx = ctx;
        this.window = window;
        page.setPadding(new Insets(14, 18, 24, 18));
        root.setFitToWidth(true);
    }

    @Override public Node node() { return root; }

    @Override public void onShow() {
        window.hideDock();
        rebuild();
    }

    /** Pure summary numbers (also used by tests through the store). */
    record Summary(int topics, int completed, int attempted, int avgQuiz, int testsTaken, Integer mock, int vivaGood, int vivaAgain) {}

    Summary summary() {
        ProgressStore p = ctx.progress();
        int topics = 0, completed = 0, attempted = 0, quizSum = 0;
        for (CourseModule m : ctx.content().modules())
            for (Topic t : m.topics) {
                topics++;
                ProgressStore.TopicProgress tp = p.topic(t.id);
                if (tp.status == ProgressStore.Status.COMPLETED) completed++;
                if (tp.bestQuizPercent >= 0) { attempted++; quizSum += tp.bestQuizPercent; }
            }
        Map<String, Integer> viva = p.vivaRatings();
        int good = (int) viva.values().stream().filter(v -> v == VivaDeck.GOOD).count();
        int again = (int) viva.values().stream().filter(v -> v == VivaDeck.AGAIN).count();
        Map<String, Integer> tests = p.tests();
        return new Summary(topics, completed, attempted, attempted == 0 ? 0 : quizSum / attempted,
                (int) tests.keySet().stream().filter(k -> k.startsWith("test:")).count(), tests.get("mock"), good, again);
    }

    private void rebuild() {
        ProgressStore p = ctx.progress();
        Summary s = summary();
        Label title = new Label("Progress");
        title.getStyleClass().add("page-title");
        Label sub = new Label("Your learning at a glance. Everything is stored only on this computer (Export to back it up or move it).");
        sub.getStyleClass().add("page-subtitle");
        sub.setWrapText(true);

        FlowPane cards = new FlowPane(12, 12,
                card("Topics completed", s.completed() + " / " + s.topics()),
                card("Quick checks", s.attempted() == 0 ? "none yet" : s.attempted() + " done · avg " + s.avgQuiz() + " %"),
                card("Module tests taken", s.testsTaken() + " / " + ctx.content().modules().size()),
                card("Best mock exam", s.mock() == null ? "not taken" : s.mock() + " %"),
                card("Viva cards", s.vivaGood() + " known · " + s.vivaAgain() + " to repeat"));

        GridPane mods = new GridPane();
        mods.setHgap(14);
        mods.setVgap(8);
        mods.addRow(0, bold("Module"), bold("Topics completed"), bold("Quick-check average"), bold("Best test"));
        int row = 1;
        Map<String, Integer> tests = p.tests();
        for (CourseModule m : ctx.content().modules()) {
            int done = 0, att = 0, sum = 0;
            for (Topic t : m.topics) {
                ProgressStore.TopicProgress tp = p.topic(t.id);
                if (tp.status == ProgressStore.Status.COMPLETED) done++;
                if (tp.bestQuizPercent >= 0) { att++; sum += tp.bestQuizPercent; }
            }
            ProgressBar bar = new ProgressBar(m.topics.isEmpty() ? 0 : (double) done / m.topics.size());
            bar.setPrefWidth(180);
            Integer best = tests.get("test:" + m.id);
            Hyperlink name = new Hyperlink(m.number + ". " + m.title);
            name.setOnAction(e -> { window.navigate(MainWindow.Nav.COURSE); if (!m.topics.isEmpty()) ((CourseView) window.view(MainWindow.Nav.COURSE)).openTopic(m.topics.get(0).id); });
            mods.addRow(row++, name, new HBox(8, bar, new Label(done + "/" + m.topics.size())),
                    new Label(att == 0 ? "—" : (sum / att) + " %"), score(best));
        }

        VBox weak = new VBox(4);
        var weakTopics = p.weakTopics();
        if (weakTopics.isEmpty()) weak.getChildren().add(muted("No weak topics yet — topics with a quick-check score below 60 % appear here."));
        for (String id : weakTopics) {
            ctx.content().topic(id).ifPresent(t -> {
                Hyperlink h = new Hyperlink(t.title + " — best " + p.topic(id).bestQuizPercent + " %");
                h.setOnAction(e -> { window.navigate(MainWindow.Nav.COURSE); ((CourseView) window.view(MainWindow.Nav.COURSE)).openTopic(id); });
                weak.getChildren().add(h);
            });
        }
        for (Map.Entry<String, Integer> e : tests.entrySet())
            if (e.getValue() < 60) weak.getChildren().add(new Label("Test below 60 %: " + label(e.getKey()) + " (" + e.getValue() + " %)"));
        if (s.vivaAgain() > 0) weak.getChildren().add(new Label(s.vivaAgain() + " viva questions marked \"again\" — practise them in Assessments → Viva practice."));

        VBox recent = new VBox(3);
        SimpleDateFormat fmt = new SimpleDateFormat("dd MMM HH:mm");
        var acts = p.recent();
        if (acts.isEmpty()) recent.getChildren().add(muted("Nothing yet."));
        for (int i = 0; i < Math.min(15, acts.size()); i++)
            recent.getChildren().add(new Label(fmt.format(new Date(acts.get(i).time)) + "   " + acts.get(i).text));

        Button export = new Button("Export progress…"), imp = new Button("Import progress…");
        export.setOnAction(e -> {
            FileChooser fc = new FileChooser();
            fc.setInitialFileName("embedlab-progress.json");
            fc.getExtensionFilters().add(new FileChooser.ExtensionFilter("Progress (*.json)", "*.json"));
            File f = fc.showSaveDialog(window.stage());
            if (f != null) try { p.exportTo(f.toPath()); } catch (Exception ex) { Dialogs.error("Export progress", ex.getMessage(), ex); }
        });
        imp.setOnAction(e -> {
            FileChooser fc = new FileChooser();
            fc.getExtensionFilters().add(new FileChooser.ExtensionFilter("Progress (*.json)", "*.json"));
            File f = fc.showOpenDialog(window.stage());
            if (f != null && Dialogs.confirm("Import progress", "Replace your current progress with the contents of " + f.getName() + "?"))
                try { p.importFrom(f.toPath()); rebuild(); } catch (Exception ex) { Dialogs.error("Import progress", "This is not an EmbedLab progress file.", ex); }
        });

        page.getChildren().setAll(new VBox(2, title, sub), cards, section("Modules"), mods, section("Needs attention"), weak,
                section("Recent activity"), recent, new HBox(8, export, imp));
    }

    private String label(String key) {
        if (key.equals("mock")) return "mock exam";
        String id = key.startsWith("test:") ? key.substring(5) : key;
        return ctx.content().module(id).map(m -> "Module " + m.number + " test").orElse(key);
    }

    private static Node card(String title, String value) {
        Label t = new Label(title);
        t.getStyleClass().add("page-subtitle");
        Label v = new Label(value);
        v.setStyle("-fx-font-size: 1.35em; -fx-font-weight: bold;");
        VBox b = new VBox(4, t, v);
        b.setPadding(new Insets(10, 16, 10, 16));
        b.setMinWidth(190);
        b.setStyle("-fx-border-color: -color-border-default; -fx-border-radius: 10; -fx-background-radius: 10; -fx-background-color: -color-bg-subtle;");
        b.setAlignment(Pos.TOP_LEFT);
        return b;
    }

    private static Label score(Integer best) {
        Label l = new Label(best == null ? "—" : best + " %");
        if (best != null) l.setStyle("-fx-font-weight: bold; -fx-text-fill: " + (best >= 60 ? "#1A7F37" : "#CF222E") + ";");
        return l;
    }

    private static Label section(String s) {
        Label l = new Label(s);
        l.setStyle("-fx-font-size: 1.15em; -fx-font-weight: bold;");
        return l;
    }

    private static Label bold(String s) {
        Label l = new Label(s);
        l.setStyle("-fx-font-weight: bold;");
        return l;
    }

    private static Label muted(String s) {
        Label l = new Label(s);
        l.setWrapText(true);
        l.getStyleClass().add("page-subtitle");
        return l;
    }
}
