package com.embedlab.app.ui.instruments;

import com.embedlab.app.ui.Dialogs;
import com.embedlab.app.ui.practical.PracticalContext;
import com.embedlab.core.SimTime;
import com.embedlab.instruments.decode.SerialLine;
import com.embedlab.workspace.sim.SerialHub;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.CheckBox;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.TextArea;
import javafx.scene.control.TextField;
import javafx.scene.control.ToggleButton;
import javafx.scene.control.ToggleGroup;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.concurrent.ConcurrentLinkedQueue;

/**
 * Bottom-dock Serial Monitor (text) and Serial Plotter (numbers) for one serial port. The monitor has its own baud
 * rate: text sent by the board at a different rate is decoded the way a real receiver would, i.e. garbled, and text
 * typed here reaches the board garbled too.
 */
public final class SerialMonitorPane extends BorderPane {

    private static final Integer[] BAUDS = {300, 1200, 2400, 4800, 9600, 19200, 38400, 57600, 115200};
    private static final int MAX_CHARS = 200_000;

    private final PracticalContext ctx;
    private final InstrumentHub hub;
    private final ComboBox<InstrumentHub.SerialPort> port = new ComboBox<>();
    private final ComboBox<Integer> baud = new ComboBox<>();
    private final ComboBox<String> ending = new ComboBox<>();
    private final CheckBox timestamps = new CheckBox("Timestamps");
    private final CheckBox autoscroll = new CheckBox("Autoscroll");
    private final ToggleButton textMode = new ToggleButton("Monitor"), plotMode = new ToggleButton("Plotter");
    private final TextArea text = new TextArea();
    private final SerialPlotter plotter = new SerialPlotter();
    private final TextField input = new TextField();
    private final Label status = new Label();
    private final ConcurrentLinkedQueue<SerialHub.Chunk> incoming = new ConcurrentLinkedQueue<>();
    private final StringBuilder lineBuf = new StringBuilder();
    private boolean atLineStart = true;
    private double lastSenderBaud;

    public SerialMonitorPane(PracticalContext ctx, InstrumentHub hub) {
        this.ctx = ctx;
        this.hub = hub;
        var setup = ctx.practical().instruments;
        baud.getItems().setAll(BAUDS);
        baud.setValue(setup.serialBaud);
        baud.setOnAction(e -> { setup.serialBaud = baud.getValue(); ctx.changed(); updateStatus(); });
        ending.getItems().setAll("No line ending", "Newline (LF)", "Carriage return (CR)", "Both CR + LF");
        ending.setValue(setup.extra.getOrDefault("serial.ending", "Newline (LF)"));
        ending.setOnAction(e -> { setup.extra.put("serial.ending", ending.getValue()); ctx.changed(); });
        autoscroll.setSelected(true);
        timestamps.setOnAction(e -> rebuild());
        port.setOnShowing(e -> fillPorts());
        port.setOnAction(e -> rebuild());
        fillPorts();
        ToggleGroup tg = new ToggleGroup();
        textMode.setToggleGroup(tg);
        plotMode.setToggleGroup(tg);
        textMode.setSelected(true);
        tg.selectedToggleProperty().addListener((o, a, b) -> {
            if (b == null) { (a == null ? textMode : (ToggleButton) a).setSelected(true); return; }
            setCenter(b == plotMode ? plotter : text);
            plotter.redraw();
        });
        Button clear = new Button("Clear");
        clear.setOnAction(e -> { text.clear(); plotter.clear(); lineBuf.setLength(0); atLineStart = true; });
        Button toGraph = new Button("Add plot to Graphs");
        toGraph.setOnAction(e -> {
            if (plotter.isEmpty()) { Dialogs.info("Nothing to add", "The Serial Plotter has no numbers yet. Print numbers from the board and Run."); return; }
            ctx.addGraph(plotter.toGraph(String.valueOf(port.getValue())));
        });
        FlowPane bar = new FlowPane(8, 4, new HBox(0, textMode, plotMode), port, baud, ending, timestamps, autoscroll, clear, toGraph);
        bar.setAlignment(Pos.CENTER_LEFT);
        bar.setPadding(new Insets(4));
        text.setEditable(false);
        text.setWrapText(false);
        text.getStyleClass().add("mono");
        input.setPromptText("Type text to send to the board's serial input, then press Enter");
        input.setOnAction(e -> send());
        Button send = new Button("Send");
        send.setOnAction(e -> send());
        HBox.setHgrow(input, Priority.ALWAYS);
        HBox bottom = new HBox(6, input, send);
        bottom.setPadding(new Insets(4));
        bottom.setAlignment(Pos.CENTER_LEFT);
        status.getStyleClass().add("muted");
        status.setWrapText(true);
        status.setPadding(new Insets(0, 6, 2, 6));
        setTop(bar);
        setCenter(text);
        setBottom(new javafx.scene.layout.VBox(status, bottom));
        hub.onSerial(incoming::add);
        hub.onReset(() -> { incoming.clear(); text.clear(); plotter.clear(); lineBuf.setLength(0); atLineStart = true; lastSenderBaud = 0; fillPorts(); updateStatus(); });
        ctx.sim().onFrame(this::drain);
        ctx.sim().onActiveChanged(a -> updateStatus());
        updateStatus();
    }

    private void fillPorts() {
        InstrumentHub.SerialPort keep = port.getValue();
        List<InstrumentHub.SerialPort> ports = hub.serialPorts();
        port.getItems().setAll(ports);
        port.setValue(keep != null && ports.contains(keep) ? keep : ports.isEmpty() ? null : ports.get(0));
    }

    private boolean matches(SerialHub.Chunk c) {
        InstrumentHub.SerialPort p = port.getValue();
        return p != null && p.device().equals(c.device()) && p.port() == c.port();
    }

    /** Text the monitor shows for a chunk at its current baud setting. */
    private String decode(SerialHub.Chunk c) {
        if (c.baud() <= 0 || SerialLine.compatible(c.baud(), baud.getValue())) return c.text();
        byte[] rx = SerialLine.receive(c.text().getBytes(StandardCharsets.ISO_8859_1), c.baud(), baud.getValue()).bytes();
        return SerialLine.display(rx);
    }

    private void drain() {
        StringBuilder add = new StringBuilder();
        SerialHub.Chunk c;
        boolean any = false;
        while ((c = incoming.poll()) != null) {
            if (!matches(c)) continue;
            any = true;
            if (c.baud() > 0) lastSenderBaud = c.baud();
            append(add, c);
        }
        if (!any) return;
        appendText(add.toString());
        if (plotMode.isSelected()) plotter.redraw();
        updateStatus();
    }

    private void append(StringBuilder add, SerialHub.Chunk c) {
        for (char ch : decode(c).toCharArray()) {
            if (ch == '\r') continue;
            if (atLineStart && timestamps.isSelected()) add.append(String.format(Locale.ROOT, "[%s] ", SimTime.format(c.timeNs())));
            atLineStart = false;
            add.append(ch);
            if (ch == '\n') {
                atLineStart = true;
                plotter.addLine(c.timeNs() / 1e9, lineBuf.toString());
                lineBuf.setLength(0);
            } else lineBuf.append(ch);
        }
    }

    private void appendText(String s) {
        if (s.isEmpty()) return;
        double scroll = text.getScrollTop();
        text.appendText(s);
        if (text.getLength() > MAX_CHARS) text.deleteText(0, text.getLength() - MAX_CHARS * 3 / 4);
        if (autoscroll.isSelected()) text.setScrollTop(Double.MAX_VALUE);
        else text.setScrollTop(scroll);
    }

    /** Re-show everything received on the selected port (after changing port or timestamps). */
    private void rebuild() {
        text.clear();
        plotter.clear();
        lineBuf.setLength(0);
        atLineStart = true;
        incoming.clear();
        StringBuilder sb = new StringBuilder();
        for (SerialHub.Chunk c : hub.serialSnapshot()) if (matches(c)) append(sb, c);
        appendText(sb.toString());
        plotter.redraw();
        updateStatus();
    }

    private void send() {
        InstrumentHub.SerialPort p = port.getValue();
        if (p == null) { Dialogs.info("No serial port", "No board with UART/Serial is in this circuit."); return; }
        String end = switch (ending.getValue()) {
            case "Newline (LF)" -> "\n";
            case "Carriage return (CR)" -> "\r";
            case "Both CR + LF" -> "\r\n";
            default -> "";
        };
        if (!hub.send(p, input.getText() + end, baud.getValue())) {
            Dialogs.info("Not running", "Press Run (F5) first — the board can only receive while the simulation runs.");
            return;
        }
        input.clear();
    }

    private void updateStatus() {
        InstrumentHub.SerialPort p = port.getValue();
        String s;
        if (p == null) s = "No board with UART/Serial is in this circuit. Add an ESP32 DevKit or Arduino Uno and use Serial.begin(115200) / Serial.println(...).";
        else if (hub.runner() == null) s = "Press Run (F5) to see what " + p.label() + " prints. Monitor set to " + baud.getValue() + " baud.";
        else if (lastSenderBaud > 0 && !SerialLine.compatible(lastSenderBaud, baud.getValue()))
            s = String.format(Locale.ROOT, "⚠ %s sends at about %.0f baud but this monitor is set to %d baud, so the text is garbled. "
                    + "Choose the same baud rate as Serial.begin(...) in the program.", p.label(), lastSenderBaud, baud.getValue());
        else if (lastSenderBaud > 0)
            s = String.format(Locale.ROOT, "%s at %.0f baud (monitor %d baud). SIMULATED — not real hardware.", p.label(), lastSenderBaud, baud.getValue());
        else s = "Waiting for output from " + p.label() + "…";
        if (!Objects.equals(status.getText(), s)) status.setText(s);
    }
}
