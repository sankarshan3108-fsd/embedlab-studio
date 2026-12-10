package com.embedlab.app.ui.views;

import com.embedlab.app.AppContext;
import com.embedlab.app.session.NewPracticals;
import com.embedlab.app.ui.Dialogs;
import com.embedlab.app.ui.Extensions;
import com.embedlab.app.ui.MainWindow;
import com.embedlab.app.ui.View;
import com.embedlab.app.ui.content.TopicHtml;
import com.embedlab.assess.progress.ProgressStore;
import com.embedlab.circuit.model.Schematic;
import com.embedlab.content.CourseModule;
import com.embedlab.content.Topic;
import com.embedlab.workspace.model.Practical;
import javafx.concurrent.Worker;
import javafx.scene.Node;
import javafx.scene.control.SplitPane;
import javafx.scene.control.TreeCell;
import javafx.scene.control.TreeItem;
import javafx.scene.control.TreeView;
import javafx.scene.web.WebView;
import netscape.javascript.JSObject;

import java.util.ArrayList;
import java.util.List;

/** Course browser: module/topic tree with progress, and the topic page. */
public final class CourseView implements View {

    private final AppContext ctx;
    private final MainWindow window;
    private final SplitPane split = new SplitPane();
    private final TreeView<Object> tree = new TreeView<>();
    private final WebView web = new WebView();
    private final Bridge bridge = new Bridge();
    private Object shown;

    public CourseView(AppContext ctx, MainWindow window) {
        this.ctx = ctx;
        this.window = window;
        TreeItem<Object> root = new TreeItem<>("Course");
        for (CourseModule m : ctx.content().modules()) {
            TreeItem<Object> mi = new TreeItem<>(m);
            for (Topic t : m.topics) mi.getChildren().add(new TreeItem<>(t));
            root.getChildren().add(mi);
        }
        tree.setRoot(root);
        tree.setShowRoot(false);
        tree.setCellFactory(tv -> new TreeCell<>() {
            @Override protected void updateItem(Object item, boolean empty) {
                super.updateItem(item, empty);
                if (empty || item == null) { setText(null); return; }
                if (item instanceof CourseModule m) {
                    long done = m.topics.stream().filter(t -> ctx.progress().status(t.id) == ProgressStore.Status.COMPLETED).count();
                    setText(m.number + ". " + m.title + "  (" + done + "/" + m.topics.size() + ")");
                } else if (item instanceof Topic t) {
                    String mark = switch (ctx.progress().status(t.id)) {
                        case COMPLETED -> "✔ ";
                        case IN_PROGRESS -> "● ";
                        default -> "○ ";
                    };
                    setText(mark + t.title);
                } else setText(item.toString());
            }
        });
        tree.getSelectionModel().selectedItemProperty().addListener((o, a, b) -> {
            if (b != null) show(b.getValue());
        });
        web.getEngine().getLoadWorker().stateProperty().addListener((o, a, b) -> {
            if (b == Worker.State.SUCCEEDED) {
                JSObject win = (JSObject) web.getEngine().executeScript("window");
                win.setMember("app", bridge);
            }
        });
        web.setContextMenuEnabled(false);
        split.getItems().addAll(tree, web);
        split.setDividerPositions(0.27);
        SplitPane.setResizableWithParent(tree, false);
        Extensions.onThemeChanged(() -> { if (shown != null) show(shown); });
        if (!ctx.content().modules().isEmpty()) {
            tree.getSelectionModel().select(root.getChildren().get(0));
        }
    }

    @Override public Node node() { return split; }

    @Override public void onShow() { tree.refresh(); }

    public void openTopic(String topicId) {
        for (TreeItem<Object> mi : tree.getRoot().getChildren()) {
            for (TreeItem<Object> ti : mi.getChildren()) {
                if (ti.getValue() instanceof Topic t && t.id.equals(topicId)) {
                    mi.setExpanded(true);
                    tree.getSelectionModel().select(ti);
                    tree.scrollTo(Math.max(0, tree.getRow(ti) - 3));
                    return;
                }
            }
        }
    }

    private void show(Object item) {
        shown = item;
        if (item instanceof CourseModule m) {
            web.getEngine().loadContent(TopicHtml.module(m, id -> switch (ctx.progress().status(id)) {
                case COMPLETED -> "completed";
                case IN_PROGRESS -> "in progress";
                default -> "not started";
            }));
        } else if (item instanceof Topic t) {
            CourseModule m = ctx.content().module(t.moduleId).orElseThrow();
            List<TopicHtml.ExampleLink> examples = com.embedlab.workspace.examples.Examples.all().stream()
                    .filter(x -> x.topics().contains(t.id))
                    .map(x -> new TopicHtml.ExampleLink(x.id(), x.title(), x.summary())).toList();
            web.getEngine().loadContent(TopicHtml.topic(m, t, ctx.content()::table, examples));
            ctx.progress().visited(t.id, t.title);
            tree.refresh();
        }
    }

    private Topic currentTopic() { return shown instanceof Topic t ? t : null; }

    /** Builds the "Try it in Workspace" starting point: a blank practical with suggested parts placed. */
    public static Practical practicalFor(Topic t) {
        List<NewPracticals.Board> boards = new ArrayList<>();
        for (String b : t.tryIt.boards) {
            switch (b.toUpperCase()) {
                case "VMCU" -> boards.add(NewPracticals.Board.VMCU);
                case "8051", "MCS51" -> boards.add(NewPracticals.Board.MCS51);
                case "RV32I", "RISCV", "RISC-V" -> boards.add(NewPracticals.Board.RV32I);
                default -> { }
            }
        }
        Practical p = NewPracticals.blank(t.tryIt.title.isBlank() ? t.title : t.tryIt.title, boards);
        for (Topic.TryIt.Part part : t.tryIt.components) {
            String id = part.id != null && p.schematic.component(part.id).isEmpty() ? part.id : p.schematic.nextId(prefixFor(part.type));
            Schematic.PlacedComponent c = new Schematic.PlacedComponent(id, part.type, part.x, part.y);
            c.rotation = part.rotation;
            c.props.putAll(part.props);
            p.schematic.components.add(c);
        }
        for (Topic.TryIt.Code code : t.tryIt.code) {
            String name = NewPracticals.uniqueName(p, code.name);
            // replace the empty template of the matching board instead of adding a second file
            Schematic.PlacedComponent board = p.schematic.components.stream()
                    .filter(c -> c.props.containsKey("program") && languageOf(c.type).equals(code.language))
                    .findFirst().orElse(null);
            if (board != null) {
                String old = board.props.get("program");
                p.sources.removeIf(s -> s.name.equals(old));
                board.props.put("program", name);
            }
            p.sources.add(new Practical.SourceFile(name, code.language, code.source));
        }
        return p;
    }

    private static String languageOf(String boardType) {
        return switch (boardType) {
            case "VMCU_BOARD" -> "c";
            case "I8051_BOARD" -> "asm8051";
            case "RV32I_BOARD" -> "rv32i";
            default -> "";
        };
    }

    public static String prefixFor(String type) {
        if (type == null) return "X";
        return switch (type) {
            case "RESISTOR", "POTENTIOMETER", "LDR", "NTC" -> type.equals("POTENTIOMETER") ? "RV" : "R";
            case "CAPACITOR", "CAPACITOR_ELECTROLYTIC" -> "C";
            case "LED", "RGB_LED", "DIODE", "ZENER" -> "D";
            case "PUSH_BUTTON", "SWITCH", "DIP_SWITCH" -> "SW";
            case "GROUND" -> "GND";
            case "VCC" -> "PWR";
            default -> "U";
        };
    }

    /** JavaScript → Java bridge used by topic pages. Must be public with public methods. */
    public class Bridge {
        public void tryIt() {
            Topic t = currentTopic();
            if (t == null || t.tryIt == null) return;
            javafx.application.Platform.runLater(() -> window.fileActions().openUnsaved(practicalFor(t)));
        }

        public void openExample(int index) {
            Topic t = currentTopic();
            if (t == null || index < 0 || index >= t.examples.size()) return;
            Topic.CodeExample ex = t.examples.get(index);
            javafx.application.Platform.runLater(() -> openExampleInEditor(t, ex));
        }

        public void quiz(int correct, int total) {
            Topic t = currentTopic();
            if (t == null) return;
            ctx.progress().quizResult(t.id, t.title, correct, total);
            javafx.application.Platform.runLater(tree::refresh);
        }

        public void markDone() {
            Topic t = currentTopic();
            if (t == null) return;
            ctx.progress().markCompleted(t.id, t.title);
            javafx.application.Platform.runLater(tree::refresh);
        }

        public void openTopic(String id) {
            javafx.application.Platform.runLater(() -> CourseView.this.openTopic(id));
        }

        /** Opens a tool window from a topic page: "rtos" or "calc". */
        public void openTool(String tool) {
            javafx.application.Platform.runLater(() -> {
                if ("rtos".equals(tool)) com.embedlab.app.ui.Extensions.rtosVisualizer(ctx, window);
                else if ("calc".equals(tool)) com.embedlab.app.ui.Extensions.calculators(ctx, window);
            });
        }

        public void openPractical(String exampleId) {
            javafx.application.Platform.runLater(() -> com.embedlab.app.ui.tools.ExamplePicker.open(ctx, window, exampleId));
        }
    }

    private void openExampleInEditor(Topic t, Topic.CodeExample ex) {
        String file = switch (ex.language) {
            case "asm8051" -> "example.asm";
            case "rv32i" -> "example.s";
            default -> "example.c";
        };
        var session = ctx.session();
        if (session != null && Dialogs.confirm("Open example",
                "Add \"" + ex.title + "\" as a new file to the open practical \"" + session.practical().title
                        + "\"?\n\nChoose Cancel to open it in a new blank practical instead.")) {
            Practical p = session.practical();
            String name = NewPracticals.uniqueName(p, file);
            p.sources.add(new Practical.SourceFile(name, ex.language, ex.code));
            session.markDirty();
            session.bumpRevision();
            window.navigate(MainWindow.Nav.CODE);
            return;
        }
        NewPracticals.Board board = switch (ex.language) {
            case "asm8051" -> NewPracticals.Board.MCS51;
            case "rv32i" -> NewPracticals.Board.RV32I;
            default -> NewPracticals.Board.VMCU;
        };
        Practical p = NewPracticals.blank(t.title + " — " + ex.title, List.of(board));
        p.sources.get(0).text = ex.code;
        window.fileActions().openUnsaved(p);
        window.navigate(MainWindow.Nav.CODE);
    }
}
