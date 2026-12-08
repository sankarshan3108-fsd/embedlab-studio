package com.embedlab.app.ui;

import com.embedlab.app.AppContext;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.control.ListView;
import javafx.scene.control.Tab;
import javafx.scene.control.TabPane;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.Map;

/** Bottom dock: Console/Errors · Serial Monitor · Logic Analyzer · Oscilloscope · Plots · Registers · Memory. */
public final class Dock {

    public static final String CONSOLE = "Console / Errors";
    public static final String SERIAL = "Serial Monitor";
    public static final String LOGIC = "Logic Analyzer";
    public static final String SCOPE = "Oscilloscope";
    public static final String PLOTS = "Plots";
    public static final String REGISTERS = "Registers";
    public static final String MEMORY = "Memory";

    private final TabPane tabs = new TabPane();
    private final Map<String, Tab> byName = new LinkedHashMap<>();
    private final ObservableList<AppContext.ConsoleMessage> messages = FXCollections.observableArrayList();
    private final ListView<AppContext.ConsoleMessage> console = new ListView<>(messages);

    public Dock(AppContext ctx) {
        tabs.setTabClosingPolicy(TabPane.TabClosingPolicy.UNAVAILABLE);
        tabs.getStyleClass().add("dock");
        console.getStyleClass().add("console-list");
        console.setPlaceholder(new Label("Messages, build errors and ERC warnings appear here."));
        SimpleDateFormat fmt = new SimpleDateFormat("HH:mm:ss");
        console.setCellFactory(lv -> new ListCell<>() {
            @Override protected void updateItem(AppContext.ConsoleMessage m, boolean empty) {
                super.updateItem(m, empty);
                getStyleClass().removeAll("console-info", "console-warn", "console-error");
                if (empty || m == null) { setText(null); setOnMouseClicked(null); return; }
                setText(fmt.format(new Date(m.time())) + "  [" + m.source() + "]  " + m.text());
                getStyleClass().add("console-" + m.level().name().toLowerCase());
                setOnMouseClicked(e -> { if (m.onClick() != null && e.getClickCount() >= 1) m.onClick().run(); });
                setStyle(m.onClick() != null ? "-fx-cursor: hand;" : "");
            }
        });
        ctx.addConsoleListener(m -> runFx(() -> {
            messages.add(m);
            if (messages.size() > 2000) messages.remove(0, 200);
            console.scrollTo(messages.size() - 1);
            if (m.level() == AppContext.ConsoleLevel.ERROR) select(CONSOLE);
        }));
        Button clear = new Button("Clear");
        clear.setOnAction(e -> messages.clear());
        Region sp = new Region();
        HBox.setHgrow(sp, Priority.ALWAYS);
        BorderPane consolePane = new BorderPane(console);
        consolePane.setTop(new HBox(6, sp, clear));
        add(CONSOLE, consolePane);
        for (String n : new String[]{SERIAL, LOGIC, SCOPE, PLOTS, REGISTERS, MEMORY}) {
            Label l = new Label("Open a practical and press Run ▶ to use the " + n + ".");
            l.getStyleClass().add("muted");
            add(n, new StackPane(l));
        }
    }

    private void add(String name, Node content) {
        Tab t = new Tab(name, content);
        byName.put(name, t);
        tabs.getTabs().add(t);
    }

    public void setContent(String name, Node content) {
        Tab t = byName.get(name);
        if (t != null) t.setContent(content);
    }

    public void select(String name) {
        Tab t = byName.get(name);
        if (t != null) tabs.getSelectionModel().select(t);
    }

    public Node node() { return tabs; }

    private static void runFx(Runnable r) {
        if (javafx.application.Platform.isFxApplicationThread()) r.run();
        else javafx.application.Platform.runLater(r);
    }
}
