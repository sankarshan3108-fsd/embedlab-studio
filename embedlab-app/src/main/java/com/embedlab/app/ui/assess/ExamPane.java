package com.embedlab.app.ui.assess;

import com.embedlab.app.ui.Dialogs;
import com.embedlab.assess.exam.Exam;
import com.embedlab.assess.exam.Question;
import javafx.animation.KeyFrame;
import javafx.animation.Timeline;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.RadioButton;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.TextField;
import javafx.scene.control.ToggleGroup;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.util.Duration;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.function.BiConsumer;
import java.util.function.Function;

/**
 * Runs one {@link Exam}: countdown timer, question navigator, MCQ and numerical answers, submit (or time-out) and a
 * review page with explanations, per-module scores and weak modules.
 */
public final class ExamPane extends BorderPane {

    private final Exam exam;
    private final List<String> answers;
    private final Function<String, String> moduleName;
    private final BiConsumer<Exam, Exam.Result> onFinished;
    private final Label timer = new Label();
    private final Button submit = new Button("Submit");
    private final FlowPane nav = new FlowPane(4, 4);
    private final VBox body = new VBox(10);
    private final Timeline clock;
    private final long started = System.currentTimeMillis();
    private int current;
    private boolean finished;

    public ExamPane(Exam exam, Function<String, String> moduleName, BiConsumer<Exam, Exam.Result> onFinished) {
        this.exam = exam;
        this.moduleName = moduleName;
        this.onFinished = onFinished;
        this.answers = new ArrayList<>(Collections.nCopies(exam.questions.size(), (String) null));
        Label title = new Label(exam.title);
        title.setStyle("-fx-font-size: 1.3em; -fx-font-weight: bold;");
        Label info = new Label(exam.questions.size() + " questions · " + exam.totalMarks() + " marks (MCQ 1, numerical 2) · " + exam.minutes + " minutes");
        info.getStyleClass().add("page-subtitle");
        timer.setStyle("-fx-font-family: 'JetBrains Mono', monospace; -fx-font-size: 1.2em; -fx-font-weight: bold;");
        submit.setDefaultButton(false);
        submit.setOnAction(e -> {
            long blank = answers.stream().filter(a -> a == null || a.isBlank()).count();
            if (blank == 0 || Dialogs.confirm("Submit", blank + " question(s) are not answered. Submit anyway?")) finish();
        });
        Region sp = new Region();
        HBox.setHgrow(sp, javafx.scene.layout.Priority.ALWAYS);
        HBox head = new HBox(12, new VBox(2, title, info), sp, timer, submit);
        head.setAlignment(Pos.CENTER_LEFT);
        VBox top = new VBox(8, head, nav);
        top.setPadding(new Insets(10, 14, 8, 14));
        setTop(top);
        body.setPadding(new Insets(10, 14, 14, 14));
        ScrollPane scroll = new ScrollPane(body);
        scroll.setFitToWidth(true);
        setCenter(scroll);
        for (int i = 0; i < exam.questions.size(); i++) {
            final int k = i;
            Button b = new Button(String.valueOf(i + 1));
            b.setMinWidth(34);
            b.setOnAction(e -> show(k));
            nav.getChildren().add(b);
        }
        clock = new Timeline(new KeyFrame(Duration.seconds(1), e -> tick()));
        clock.setCycleCount(Timeline.INDEFINITE);
        clock.play();
        tick();
        show(0);
    }

    private long elapsed() { return (System.currentTimeMillis() - started) / 1000; }

    private void tick() {
        if (finished) return;
        long left = exam.minutes * 60L - elapsed();
        if (left <= 0) { finish(); return; }
        timer.setText(String.format("⏱ %d:%02d", left / 60, left % 60));
        timer.setStyle(timer.getStyle().replaceAll("-fx-text-fill:[^;]*;", "") + (left < 60 ? "-fx-text-fill: #CF222E;" : ""));
    }

    private void markNav() {
        for (int i = 0; i < nav.getChildren().size(); i++) {
            Button b = (Button) nav.getChildren().get(i);
            boolean answered = answers.get(i) != null && !answers.get(i).isBlank();
            b.setStyle((i == current ? "-fx-border-color: -color-accent-emphasis; -fx-border-width: 2;" : "")
                    + (answered ? "-fx-background-color: -color-success-muted;" : ""));
        }
    }

    private void show(int i) {
        if (finished) return;
        current = i;
        Question q = exam.questions.get(i);
        Label n = new Label("Question " + (i + 1) + " of " + exam.questions.size() + "  ·  " + q.marks() + (q.marks() == 1 ? " mark" : " marks")
                + "  ·  " + moduleName.apply(q.moduleId()));
        n.getStyleClass().add("page-subtitle");
        Label text = new Label(q.text());
        text.setWrapText(true);
        text.setStyle("-fx-font-size: 1.15em;");
        body.getChildren().setAll(n, text);
        switch (q) {
            case Question.Mcq m -> {
                ToggleGroup g = new ToggleGroup();
                for (int o = 0; o < m.options().size(); o++) {
                    RadioButton rb = new RadioButton(m.options().get(o));
                    rb.setWrapText(true);
                    rb.setToggleGroup(g);
                    rb.setUserData(String.valueOf(o));
                    if (String.valueOf(o).equals(answers.get(i))) rb.setSelected(true);
                    body.getChildren().add(rb);
                }
                g.selectedToggleProperty().addListener((obs, a, b) -> { answers.set(i, b == null ? null : (String) b.getUserData()); markNav(); });
            }
            case Question.Numeric num -> {
                TextField f = new TextField(answers.get(i) == null ? "" : answers.get(i));
                f.setPrefColumnCount(14);
                f.setMaxWidth(220);
                f.setPromptText("e.g. 130, 4.7k, FC18H");
                f.textProperty().addListener((obs, a, b) -> { answers.set(i, b); markNav(); });
                Label unit = new Label(num.unit());
                Label hint = new Label("Engineering notation and hex are accepted (4.7k, 100n, 0xFC18 or FC18H). Numerical answers within the stated tolerance score.");
                hint.setWrapText(true);
                hint.getStyleClass().add("page-subtitle");
                HBox row = new HBox(8, new Label("Answer:"), f, unit);
                row.setAlignment(Pos.CENTER_LEFT);
                body.getChildren().addAll(row, hint);
                f.requestFocus();
            }
        }
        Button prev = new Button("◀ Previous"), next = new Button("Next ▶");
        prev.setDisable(i == 0);
        next.setDisable(i == exam.questions.size() - 1);
        prev.setOnAction(e -> show(i - 1));
        next.setOnAction(e -> show(i + 1));
        HBox buttons = new HBox(8, prev, next);
        buttons.setPadding(new Insets(10, 0, 0, 0));
        body.getChildren().add(buttons);
        markNav();
    }

    /** Fills in the correct answers (UI-check scripts only). */
    void answerAllCorrectly() {
        for (int i = 0; i < exam.questions.size(); i++)
            answers.set(i, switch (exam.questions.get(i)) {
                case Question.Mcq m -> String.valueOf(m.answer());
                case Question.Numeric n -> n.correctAnswerText();
            });
        show(current);
    }

    void finish() {
        if (finished) return;
        finished = true;
        clock.stop();
        Exam.Result r = exam.grade(answers, elapsed());
        onFinished.accept(exam, r);
        showReview(r);
    }

    private void showReview(Exam.Result r) {
        nav.getChildren().clear();
        submit.setVisible(false);
        timer.setText(r.timedOut() ? "Time is up" : "Finished");
        Label score = new Label(r.marks() + " / " + r.total() + " marks  (" + r.percent() + " %)  —  " + r.grade());
        score.setStyle("-fx-font-size: 1.5em; -fx-font-weight: bold;");
        VBox mod = new VBox(3);
        for (Exam.ModuleScore s : r.byModule().values())
            mod.getChildren().add(new Label(String.format("%-48s %2d / %2d  (%d %%)", moduleName.apply(s.moduleId()), s.marks(), s.total(), s.percent())));
        mod.setStyle("-fx-font-family: 'JetBrains Mono', monospace;");
        Label weak = new Label(r.weakModules().isEmpty() ? "No weak modules — well done."
                : "Revise: " + String.join(", ", r.weakModules().stream().map(moduleName).toList()));
        weak.setWrapText(true);
        body.getChildren().setAll(score, new Label("Score by module"), mod, weak, new Label("Review"));
        for (int i = 0; i < exam.questions.size(); i++) {
            Question q = exam.questions.get(i);
            String a = answers.get(i);
            String given = a == null || a.isBlank() ? "(not answered)"
                    : q instanceof Question.Mcq m ? m.options().get(Math.max(0, Math.min(m.options().size() - 1, parseIdx(a)))) : a;
            Label ql = new Label((i + 1) + ". " + q.text());
            ql.setWrapText(true);
            ql.setStyle("-fx-font-weight: bold;");
            Label res = new Label((r.correct()[i] ? "✓ Correct" : "✗ Your answer: " + given + "  ·  Correct: " + q.correctAnswerText()));
            res.setWrapText(true);
            res.setStyle("-fx-text-fill: " + (r.correct()[i] ? "#1A7F37" : "#CF222E") + ";");
            Label ex = new Label(q.explain());
            ex.setWrapText(true);
            ex.getStyleClass().add("page-subtitle");
            VBox box = new VBox(3, ql, res, ex);
            box.setStyle("-fx-border-color: -color-border-default; -fx-border-radius: 8; -fx-padding: 8;");
            body.getChildren().add(box);
        }
    }

    private static int parseIdx(String s) {
        try { return Integer.parseInt(s.trim()); } catch (NumberFormatException e) { return 0; }
    }

    public void stopClock() { clock.stop(); }
}
