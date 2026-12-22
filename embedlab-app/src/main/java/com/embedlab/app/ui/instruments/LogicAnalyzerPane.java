package com.embedlab.app.ui.instruments;

import com.embedlab.app.ui.Dialogs;
import com.embedlab.app.ui.practical.PracticalContext;
import com.embedlab.core.SimTime;
import com.embedlab.core.Units;
import com.embedlab.instruments.decode.Decoders;
import com.embedlab.instruments.graph.GraphExport;
import com.embedlab.instruments.signal.Trace;
import com.embedlab.workspace.model.Practical;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonType;
import javafx.scene.control.CheckBox;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Dialog;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollBar;
import javafx.scene.control.TextField;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.GridPane;

import java.util.ArrayList;
import java.util.List;

/**
 * Bottom-dock logic analyzer: up to 8 channels (any pin), time/div, follow-live or scroll back, and protocol
 * decoders (UART, SPI, I2C, pulse width / HC-SR04 distance) drawn above the first decoded channel.
 */
public final class LogicAnalyzerPane extends BorderPane {

    public static final int CHANNELS = 8;

    enum Decoder {
        NONE("No decoder"), UART("UART (line)"), SPI("SPI (SCK, then MOSI, MISO, CS)"),
        I2C("I2C (SCL, then SDA)"), CAN("CAN (RX/TX line, LOW = dominant)"), PULSE("Pulse width"), ULTRASONIC("HC-SR04 echo → distance");
        final String label;
        Decoder(String l) { label = l; }
        @Override public String toString() { return label; }
    }

    private final PracticalContext ctx;
    private final InstrumentHub hub;
    private final WaveformView view = new WaveformView();
    private final ComboBox<Long> timeDiv;
    private final CheckBox follow = new CheckBox("Follow live");
    private final ComboBox<Decoder> decoder = new ComboBox<>();
    private final TextField param = new TextField();
    private final Label paramLabel = new Label();
    private final ScrollBar scroll = new ScrollBar();
    private final ComboBox<Integer> decodeCh = new ComboBox<>();
    private boolean adjusting;

    public LogicAnalyzerPane(PracticalContext ctx, InstrumentHub hub) {
        this.ctx = ctx;
        this.hub = hub;
        Practical.InstrumentSetup s = ctx.practical().instruments;
        timeDiv = InstrumentUi.timeDivCombo(Long.parseLong(s.extra.getOrDefault("logic.timeDiv", String.valueOf(SimTime.MS))));
        timeDiv.setOnAction(e -> { s.extra.put("logic.timeDiv", String.valueOf(timeDiv.getValue())); ctx.changed(); refresh(); });
        follow.setSelected(true);
        follow.setOnAction(e -> refresh());
        decoder.getItems().setAll(Decoder.values());
        decoder.setValue(parseDecoder(s.extra.get("logic.decoder")));
        param.setPrefColumnCount(6);
        param.setText(s.extra.getOrDefault("logic.param", "9600"));
        param.textProperty().addListener((o, a, b) -> { s.extra.put("logic.param", b); ctx.changed(); });
        decoder.setOnAction(e -> {
            s.extra.put("logic.decoder", decoder.getValue().name());
            ctx.changed();
            updateParam();
            refresh();
        });
        for (int i = 1; i <= CHANNELS; i++) decodeCh.getItems().add(i);
        decodeCh.setConverter(new javafx.util.StringConverter<>() {
            @Override public String toString(Integer i) { return i == null ? "" : "on CH" + i; }
            @Override public Integer fromString(String x) { return null; }
        });
        decodeCh.setValue(Math.max(1, Math.min(CHANNELS, (int) Units.parseOr(s.extra.get("logic.decodeCh"), 1))));
        decodeCh.setOnAction(e -> { s.extra.put("logic.decodeCh", String.valueOf(decodeCh.getValue())); ctx.changed(); refresh(); });
        updateParam();
        Button channels = new Button("Channels…");
        channels.setOnAction(e -> editChannels());
        Button toGraph = new Button("Add to Graphs");
        toGraph.setOnAction(e -> addToGraphs());
        Button csv = new Button("Export CSV");
        csv.setOnAction(e -> exportCsv());
        FlowPane bar = new FlowPane(8, 4, channels, timeDiv, follow, decoder, decodeCh, paramLabel, param, toGraph, csv);
        bar.setAlignment(Pos.CENTER_LEFT);
        bar.setPadding(new Insets(4));
        scroll.setMin(0);
        scroll.setMax(1);
        scroll.valueProperty().addListener((o, a, b) -> {
            if (adjusting) return;
            follow.setSelected(false);
            refresh();
        });
        setTop(bar);
        setCenter(view);
        setBottom(scroll);
        ctx.sim().onFrame(this::refresh);
        hub.onReset(this::refresh);
        visibleProperty().addListener(o -> refresh());
        refresh();
    }

    private static Decoder parseDecoder(String s) {
        try { return s == null ? Decoder.NONE : Decoder.valueOf(s); } catch (IllegalArgumentException e) { return Decoder.NONE; }
    }

    private void updateParam() {
        Decoder d = decoder.getValue();
        boolean show = d == Decoder.UART || d == Decoder.SPI || d == Decoder.CAN;
        decodeCh.setVisible(d != Decoder.NONE);
        decodeCh.setManaged(d != Decoder.NONE);
        param.setVisible(show);
        param.setManaged(show);
        paramLabel.setVisible(show);
        paramLabel.setManaged(show);
        if (d == Decoder.UART) {
            paramLabel.setText("Baud");
            if (!param.getText().matches("\\d{3,7}")) param.setText("9600");
        } else if (d == Decoder.SPI) {
            paramLabel.setText("Mode 0–3");
            if (!param.getText().matches("[0-3]")) param.setText("0");
        } else if (d == Decoder.CAN) {
            paramLabel.setText("Bit rate");
            if (Units.parseOr(param.getText(), 0) < 10_000) param.setText("500000");
        }
    }

    private List<String> channelKeys() {
        List<String> keys = new ArrayList<>(ctx.practical().instruments.logicChannels);
        while (keys.size() < CHANNELS) keys.add("");
        return keys.subList(0, CHANNELS);
    }

    private void editChannels() {
        Dialog<ButtonType> d = new Dialog<>();
        d.initOwner(Dialogs.owner());
        d.setTitle("Logic analyzer channels");
        d.setHeaderText("Pick the pins to record. Recording starts when you press Run (Reset ⟲ clears it).");
        GridPane grid = new GridPane();
        grid.setHgap(8);
        grid.setVgap(6);
        List<ComboBox<String>> combos = new ArrayList<>();
        List<String> keys = channelKeys();
        for (int i = 0; i < CHANNELS; i++) {
            ComboBox<String> c = InstrumentUi.pinCombo(hub, keys.get(i));
            c.setPrefWidth(200);
            combos.add(c);
            grid.addRow(i, new Label("CH" + (i + 1)), c);
        }
        d.getDialogPane().setContent(grid);
        d.getDialogPane().getButtonTypes().setAll(ButtonType.OK, ButtonType.CANCEL);
        if (d.showAndWait().orElse(ButtonType.CANCEL) != ButtonType.OK) return;
        List<String> out = new ArrayList<>();
        for (ComboBox<String> c : combos) out.add(InstrumentUi.key(c));
        while (!out.isEmpty() && out.get(out.size() - 1).isEmpty()) out.remove(out.size() - 1);
        ctx.practical().instruments.logicChannels = out;
        ctx.changed();
        hub.updateChannels();
        refresh();
    }

    private List<Trace> traces(List<String> labels) {
        List<Trace> out = new ArrayList<>();
        for (String k : channelKeys()) {
            Trace t = k.isEmpty() ? null : hub.recorder().get(k);
            out.add(t);
            labels.add(k);
        }
        return out;
    }

    private void refresh() {
        if (getScene() == null || !isVisible() || getWidth() < 20) return;
        long span = timeDiv.getValue() * 10;
        long now = hub.now();
        long first = Long.MAX_VALUE;
        List<String> keys = new ArrayList<>();
        List<Trace> traces = traces(keys);
        for (Trace t : traces) if (t != null && t.size() > 0) first = Math.min(first, t.firstTime());
        if (first == Long.MAX_VALUE) first = 0;
        long end;
        adjusting = true;
        try {
            long range = Math.max(0, now - first - span);
            scroll.setVisibleAmount(range == 0 ? 1 : Math.min(1, span / (double) (range + span)));
            if (follow.isSelected()) {
                end = Math.max(now, span);
                scroll.setValue(1);
            } else {
                end = first + span + (long) (scroll.getValue() * range);
            }
        } finally {
            adjusting = false;
        }
        long start = end - span;
        List<WaveformView.Channel> chans = new ArrayList<>();
        List<Decoders.Annotation> ann = decode(traces, start, end);
        int annRow = decodeCh.getValue() - 1;
        for (int i = 0; i < traces.size(); i++) {
            if (traces.get(i) == null) continue;
            chans.add(new WaveformView.Channel("CH" + (i + 1) + " " + keys.get(i), traces.get(i), WaveformView.COLORS[i],
                    i == annRow ? ann : List.of()));
        }
        String msg = chans.isEmpty() ? "No channels yet — press Channels… and pick pins (e.g. U1.PA5), then Run (F5)."
                : hub.runner() == null ? "Press Run (F5) to record. SIMULATED — not real hardware." : "";
        view.show(WaveformView.Mode.LOGIC, chans, start, end, 1, msg);
    }

    private List<Decoders.Annotation> decode(List<Trace> t, long from, long to) {
        Decoder d = decoder.getValue();
        int b = decodeCh.getValue() - 1;
        java.util.function.IntFunction<Trace> at = k -> b + k < t.size() ? t.get(b + k) : null;
        Trace c1 = at.apply(0);
        if (d == Decoder.NONE || c1 == null) return List.of();
        double th = threshold(c1, from, to);
        try {
            return switch (d) {
                case UART -> Decoders.uart(c1, Units.parseOr(param.getText(), 9600), th, from, to);
                case SPI -> Decoders.spi(c1, at.apply(1), at.apply(2), at.apply(3), (int) Units.parseOr(param.getText(), 0) & 3, th, from, to);
                case I2C -> Decoders.i2c(c1, at.apply(1), th, from, to);
                case CAN -> Decoders.can(c1, Units.parseOr(param.getText(), 500_000), th, from, to);
                case PULSE -> Decoders.pulses(c1, th, from, to, false);
                case ULTRASONIC -> Decoders.pulses(c1, th, from, to, true);
                default -> List.of();
            };
        } catch (RuntimeException e) {
            return List.of();
        }
    }

    /** Logic threshold: half the highest voltage seen in the window (at least 0.8 V / 2). */
    static double threshold(Trace t, long from, long to) {
        double max = 0.8;
        for (double v : t.windowValues(from, to)) max = Math.max(max, v);
        return max / 2;
    }

    private List<Trace> used() {
        List<Trace> out = new ArrayList<>();
        for (Trace t : traces(new ArrayList<>())) if (t != null) out.add(t);
        return out;
    }

    private void addToGraphs() {
        List<Trace> used = used();
        if (used.isEmpty()) { Dialogs.info("Nothing to add", "Choose channels and run the simulation first."); return; }
        ctx.addGraph(InstrumentUi.tracesToGraph("Logic analyzer capture", used, view.windowStart(), view.windowEnd(), "Logic analyzer."));
    }

    private void exportCsv() {
        List<Trace> used = used();
        if (used.isEmpty()) { Dialogs.info("Nothing to export", "Choose channels and run the simulation first."); return; }
        var g = InstrumentUi.tracesToGraph("Logic analyzer capture", used, view.windowStart(), view.windowEnd(), "Logic analyzer.");
        InstrumentUi.saveText(ctx, "Export logic analyzer data", "logic-capture.csv", "CSV file", "csv", GraphExport.csv(g));
    }
}
