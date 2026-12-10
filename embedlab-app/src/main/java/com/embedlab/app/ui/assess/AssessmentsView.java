package com.embedlab.app.ui.assess;

import com.embedlab.app.AppContext;
import com.embedlab.app.ui.MainWindow;
import com.embedlab.app.ui.View;
import com.embedlab.assess.exam.Exam;
import com.embedlab.assess.exam.QuestionBank;
import com.embedlab.assess.exam.VivaDeck;
import com.embedlab.content.CourseModule;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.control.ListView;
import javafx.scene.control.SplitPane;
import javafx.scene.control.Tab;
import javafx.scene.control.TabPane;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;

import java.util.List;
import java.util.Map;

/** Assessments: module tests, a timed mock exam and viva practice; results go into the progress store. */
public final class AssessmentsView implements View {

    private final AppContext ctx;
    private final MainWindow window;
    private final BorderPane root = new BorderPane();
    private final TabPane tabs = new TabPane();
    private final QuestionBank bank;
    private final StackPane testArea = new StackPane();
    private final StackPane mockArea = new StackPane();
    private final ListView<CourseModule> modules = new ListView<>();
    private ExamPane running;

    public AssessmentsView(AppContext ctx, MainWindow window) {
        this.ctx = ctx;
        this.window = window;
        this.bank = new QuestionBank(ctx.content());
        Label title = new Label("Assessments");
        title.getStyleClass().add("page-title");
        Label sub = new Label("Test yourself: module tests with numerical problems, a timed mock exam and viva practice. "
                + "Results are saved in your progress (Progress page).");
        sub.getStyleClass().add("page-subtitle");
        sub.setWrapText(true);
        VBox head = new VBox(2, title, sub);
        head.setPadding(new Insets(12, 16, 6, 16));
        tabs.setTabClosingPolicy(TabPane.TabClosingPolicy.UNAVAILABLE);
        tabs.getTabs().addAll(new Tab("Module tests", moduleTests()), new Tab("Mock exam", mockExam()), new Tab("Viva practice", new VivaPane(ctx)));
        root.setTop(head);
        root.setCenter(tabs);
        com.embedlab.app.DebugScript.register("assess", this::script);
    }

    @Override public Node node() { return root; }

    @Override public void onShow() { modules.refresh(); window.hideDock(); }

    private String moduleName(String id) {
        return ctx.content().module(id).map(m -> m.number + ". " + m.title).orElse(id);
    }

    private void finished(Exam e, Exam.Result r) {
        ctx.progress().testResult(e.key, e.title, r.percent());
        modules.refresh();
    }

    // ------------------------------------------------------------------ module tests

    private Node moduleTests() {
        modules.getItems().setAll(bank.modules());
        modules.setCellFactory(v -> new ListCell<>() {
            @Override protected void updateItem(CourseModule m, boolean empty) {
                super.updateItem(m, empty);
                if (empty || m == null) { setGraphic(null); setText(null); return; }
                Integer best = ctx.progress().tests().get("test:" + m.id);
                Label t = new Label(m.number + ". " + m.title);
                t.setStyle("-fx-font-weight: bold;");
                Label s = new Label((best == null ? "not taken" : "best " + best + " %") + " · " + bank.mcqs(m.id).size() + " questions"
                        + (bank.generatorCount(m.id) > 0 ? " + numericals" : ""));
                s.getStyleClass().add("page-subtitle");
                setGraphic(new VBox(1, t, s));
                setText(null);
            }
        });
        modules.getSelectionModel().selectedItemProperty().addListener((o, a, m) -> { if (m != null) moduleIntro(m); });
        modules.setPrefWidth(320);
        SplitPane sp = new SplitPane(modules, testArea);
        sp.setDividerPositions(0.3);
        modules.getSelectionModel().select(0);
        return sp;
    }

    private void moduleIntro(CourseModule m) {
        if (running != null) running.stopClock();
        running = null;
        int numericals = bank.generatorCount(m.id) > 0 ? 2 : 0;
        Label t = new Label("Module " + m.number + " test — " + m.title);
        t.setStyle("-fx-font-size: 1.3em; -fx-font-weight: bold;");
        Label d = new Label("10 questions drawn from the module's topics" + (numericals > 0 ? ", including 2 numerical problems with new values every time" : "")
                + ". You can move between questions and change answers until you submit. After submitting you see every answer "
                + "with an explanation.");
        d.setWrapText(true);
        Button start = new Button("Start test");
        start.setDefaultButton(true);
        start.setOnAction(e -> startModuleTest(m.id));
        VBox box = new VBox(12, t, d, start);
        box.setPadding(new Insets(20));
        box.setMaxWidth(720);
        box.setAlignment(Pos.TOP_LEFT);
        testArea.getChildren().setAll(box);
        StackPane.setAlignment(box, Pos.TOP_LEFT);
    }

    private void startModuleTest(String moduleId) {
        int numericals = bank.generatorCount(moduleId) > 0 ? 2 : 0;
        Exam e = Exam.moduleTest(bank, moduleId, 10 - numericals, numericals, System.nanoTime());
        running = new ExamPane(e, this::moduleName, this::finished);
        testArea.getChildren().setAll(running);
    }

    // ------------------------------------------------------------------ mock exam

    private Node mockExam() {
        Label t = new Label("Mock exam");
        t.setStyle("-fx-font-size: 1.3em; -fx-font-weight: bold;");
        Label d = new Label("A 60-minute paper across all 11 modules: about 30 quick-check questions (1 mark each) and numerical "
                + "problems from the circuits, signals, microcontroller, peripherals, computer-organisation and real-time modules "
                + "(2 marks each). The timer submits automatically when time is up. Afterwards you get your score, a grade band, "
                + "the score per module and the modules to revise.");
        d.setWrapText(true);
        Integer best = ctx.progress().tests().get("mock");
        Label b = new Label(best == null ? "Not taken yet." : "Your best mock-exam score: " + best + " %");
        b.getStyleClass().add("page-subtitle");
        Button start = new Button("Start mock exam (60 min)");
        start.setDefaultButton(true);
        start.setOnAction(e -> {
            Exam x = Exam.mockExam(bank, System.nanoTime());
            running = new ExamPane(x, this::moduleName, this::finished);
            mockArea.getChildren().setAll(running);
        });
        VBox box = new VBox(12, t, d, b, start);
        box.setPadding(new Insets(20));
        box.setMaxWidth(760);
        mockArea.getChildren().setAll(box);
        StackPane.setAlignment(box, Pos.TOP_LEFT);
        return mockArea;
    }

    // ------------------------------------------------------------------ UI-check script: assess:tab=N | start=moduleId | mock | answer | submit

    private void script(String arg) {
        String[] kv = arg.split("=", 2);
        switch (kv[0]) {
            case "tab" -> tabs.getSelectionModel().select(Integer.parseInt(kv[1]));
            case "start" -> { tabs.getSelectionModel().select(0); startModuleTest(kv[1]); }
            case "mock" -> { tabs.getSelectionModel().select(1); running = new ExamPane(Exam.mockExam(bank, 1), this::moduleName, this::finished); mockArea.getChildren().setAll(running); }
            case "answer" -> { if (running != null) running.answerAllCorrectly(); }
            case "submit" -> { if (running != null) running.finish(); }
            default -> { }
        }
    }

    // ------------------------------------------------------------------ viva practice

    /** One card at a time: question → think/answer aloud → show model answer → rate yourself. */
    static final class VivaPane extends BorderPane {
        private final AppContext ctx;
        private final ComboBox<Object> module = new ComboBox<>();
        private final Label counter = new Label(), topic = new Label(), question = new Label(), answer = new Label();
        private final Button show = new Button("Show model answer");
        private final HBox rate;
        private List<VivaDeck.Card> session = List.of();
        private int index;

        VivaPane(AppContext ctx) {
            this.ctx = ctx;
            module.getItems().add("All modules");
            module.getItems().addAll(ctx.content().modules());
            module.getSelectionModel().select(0);
            module.setOnAction(e -> restart());
            Button restart = new Button("New session");
            restart.setOnAction(e -> restart());
            HBox bar = new HBox(8, new Label("Questions from:"), module, restart, counter);
            bar.setAlignment(Pos.CENTER_LEFT);
            bar.setPadding(new Insets(10, 16, 6, 16));
            topic.getStyleClass().add("page-subtitle");
            question.setWrapText(true);
            question.setStyle("-fx-font-size: 1.35em; -fx-font-weight: bold;");
            answer.setWrapText(true);
            answer.setStyle("-fx-font-size: 1.1em; -fx-padding: 10; -fx-border-color: -color-border-default; -fx-border-radius: 8;");
            show.setDefaultButton(true);
            show.setOnAction(e -> reveal());
            Button again = new Button("Again — I did not know"), hard = new Button("Hard — partly"), good = new Button("Good — I knew it");
            again.setOnAction(e -> rate(VivaDeck.AGAIN));
            hard.setOnAction(e -> rate(VivaDeck.HARD));
            good.setOnAction(e -> rate(VivaDeck.GOOD));
            rate = new HBox(8, again, hard, good);
            Label how = new Label("Answer aloud as in a real viva (2–4 sentences, correct terms, an example from your practicals), then compare.");
            how.setWrapText(true);
            how.getStyleClass().add("page-subtitle");
            VBox card = new VBox(14, topic, question, how, show, answer, rate);
            card.setPadding(new Insets(20));
            card.setMaxWidth(860);
            VBox.setVgrow(answer, Priority.NEVER);
            setTop(bar);
            setCenter(card);
            BorderPane.setAlignment(card, Pos.TOP_LEFT);
            restart();
        }

        private void restart() {
            Object sel = module.getValue();
            String id = sel instanceof CourseModule m ? m.id : null;
            Map<String, Integer> ratings = ctx.progress().vivaRatings();
            session = VivaDeck.session(ctx.content(), id, ratings, System.nanoTime());
            index = 0;
            showCard();
        }

        private void showCard() {
            if (index >= session.size()) {
                long weak = VivaDeck.weak(ctx.content(), ctx.progress().vivaRatings()).size();
                topic.setText("");
                question.setText("Session complete — " + session.size() + " questions. " + weak + " are marked \"again\" and will come first next time.");
                show.setVisible(false); answer.setVisible(false); rate.setVisible(false);
                counter.setText("");
                return;
            }
            VivaDeck.Card c = session.get(index);
            counter.setText("Card " + (index + 1) + " / " + session.size());
            topic.setText(c.topicTitle());
            question.setText(c.question());
            answer.setText(c.answer());
            show.setVisible(true);
            answer.setVisible(false);
            rate.setVisible(false);
        }

        private void reveal() {
            answer.setVisible(true);
            rate.setVisible(true);
            show.setVisible(false);
        }

        private void rate(int r) {
            ctx.progress().vivaRating(session.get(index).key(), r);
            index++;
            showCard();
        }
    }
}
