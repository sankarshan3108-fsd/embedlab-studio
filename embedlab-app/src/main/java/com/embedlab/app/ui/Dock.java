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

/** Bottom dock: Console/Errors · Serial Monitor · Logic Analyzer · Oscilloscope · Plots · Pins/Registers · Memory · NVS · MQTT. */
public final class Dock {

    public static final String CONSOLE = "Console / Errors";
    public static final String SERIAL = "Serial Monitor";
    public static final String LOGIC = "Logic Analyzer";
    public static final String SCOPE = "Oscilloscope";
    public static final String PLOTS = "Plots";
    public static final String REGISTERS = "Pins / Registers";
    public static final String MEMORY = "Memory";
    public static final String NVS = "NVS";
    public static final String MQTT = "MQTT";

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
        for (String n : new String[]{SERIAL, LOGIC, SCOPE, PLOTS, REGISTERS, MEMORY, NVS, MQTT}) {
            Label l = new Label();
            l.getStyleClass().add("muted");
            l.setWrapText(true);
            l.setMaxWidth(640);
            l.setTextAlignment(javafx.scene.text.TextAlignment.CENTER);
            placeholders.put(n, l);
            add(n, new StackPane(l));
        }
        updateContext(Context.NONE);
    }

    /** What the dock needs to know to explain an empty tab. */
    public record Context(boolean practicalOpen, boolean simulating, java.util.List<String> serialDevices,
                          java.util.List<String> programmableBoards) {
        public static final Context NONE = new Context(false, false, java.util.List.of(), java.util.List.of());
    }

    private final Map<String, Label> placeholders = new LinkedHashMap<>();

    /** Refresh the explanatory text of tabs that have no live content yet. */
    public void updateContext(Context c) {
        runFx(() -> placeholders.forEach((name, label) -> label.setText(placeholderText(name, c))));
    }

    static String placeholderText(String tab, Context c) {
        if (!c.practicalOpen()) return "Open or create a practical to use the " + tab + ".";
        return switch (tab) {
            case SERIAL -> c.serialDevices().isEmpty()
                    ? "No board with UART/Serial is in this circuit, so there is nothing to show here.\n"
                    + "Add an ESP32 DevKit or Arduino Uno, call Serial.begin(115200) in setup() and print with Serial.println / "
                    + "Serial.printf — the text appears in this monitor."
                    : c.simulating() ? "Waiting for serial output from " + String.join(", ", c.serialDevices()) + "…"
                    : "Press Run (F5) to see serial output from " + String.join(", ", c.serialDevices()) + ".";
            case NVS -> "NVS (Preferences) appears here for an ESP32 DevKit in this practical.";
            case MQTT -> "The MQTT broker panel appears here when a practical is open.";
            case REGISTERS, MEMORY -> c.programmableBoards().isEmpty()
                    ? "No programmable board (ESP32 DevKit, Arduino Uno, LPC2148) is in this circuit.\n"
                    + "The " + tab.toLowerCase() + " view shows the board's internals while its program runs."
                    : c.simulating() ? "Showing " + String.join(", ", c.programmableBoards()) + "…"
                    : "Press Run or Step to inspect " + String.join(", ", c.programmableBoards()) + ".";
            default -> "The " + tab + " is not available in this version yet.\n"
                    + (c.simulating() ? "Meanwhile, hover over a wire or pin, or place a Probe, Voltmeter or Multimeter on the "
                    + "circuit to read live voltages." : "Meanwhile, place a Probe, Voltmeter or Multimeter on the circuit and "
                    + "press Run (F5) to read live voltages.");
        };
    }

    private void add(String name, Node content) {
        Tab t = new Tab(name, content);
        byName.put(name, t);
        tabs.getTabs().add(t);
    }

    private final Map<String, Label> savedPlaceholders = new LinkedHashMap<>();

    /** Replace a tab's placeholder with live content (its placeholder text is no longer updated). */
    public void setContent(String name, Node content) {
        Tab t = byName.get(name);
        if (t != null) {
            t.setContent(content);
            Label l = placeholders.remove(name);
            if (l != null) savedPlaceholders.put(name, l);
        }
    }

    /** Put the explanatory placeholder back (the practical providing the content was closed). */
    public void resetContent(String name) {
        Tab t = byName.get(name);
        Label l = savedPlaceholders.remove(name);
        if (t != null && l != null) {
            t.setContent(new StackPane(l));
            placeholders.put(name, l);
        }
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
