package com.embedlab.app.ui.instruments;

import com.embedlab.app.ui.Dialogs;
import com.embedlab.app.ui.practical.PracticalContext;
import com.embedlab.core.SimTime;
import com.embedlab.core.Units;
import com.embedlab.instruments.signal.Measurements;
import com.embedlab.instruments.signal.Trace;
import com.embedlab.workspace.model.Practical;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.TextField;
import javafx.scene.control.ToggleButton;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.FlowPane;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Bottom-dock two-channel oscilloscope: V/div, time/div, edge trigger on CH1 (Auto / Normal / Roll) with level and
 * slope, Hold, and automatic measurements (Vpp, Vavg, Vrms, frequency, duty) over the visible window.
 */
public final class OscilloscopePane extends BorderPane {

    enum Trigger { AUTO("Trigger: Auto"), NORMAL("Trigger: Normal"), ROLL("Roll (no trigger)");
        final String label; Trigger(String l) { label = l; } @Override public String toString() { return label; } }

    private static final double[] VOLTS = {0.01, 0.02, 0.05, 0.1, 0.2, 0.5, 1, 2, 5, 10};

    private final PracticalContext ctx;
    private final InstrumentHub hub;
    private final WaveformView view = new WaveformView();
    private final ComboBox<String> ch1, ch2;
    private final ComboBox<Double> vdiv = new ComboBox<>();
    private final ComboBox<Long> tdiv;
    private final ComboBox<Trigger> trigger = new ComboBox<>();
    private final ComboBox<String> slope = new ComboBox<>();
    private final TextField level = new TextField();
    private final ToggleButton hold = new ToggleButton("Hold");
    private final Label measure = new Label();
    private long lastStart = 0, lastEnd = 0;
    private boolean triggered;

    public OscilloscopePane(PracticalContext ctx, InstrumentHub hub) {
        this.ctx = ctx;
        this.hub = hub;
        Practical.InstrumentSetup s = ctx.practical().instruments;
        ch1 = InstrumentUi.pinCombo(hub, s.scopeChannels.size() > 0 ? s.scopeChannels.get(0) : "");
        ch2 = InstrumentUi.pinCombo(hub, s.scopeChannels.size() > 1 ? s.scopeChannels.get(1) : "");
        ch1.setOnAction(e -> channelsChanged());
        ch2.setOnAction(e -> channelsChanged());
        for (double v : VOLTS) vdiv.getItems().add(v);
        vdiv.setConverter(new javafx.util.StringConverter<>() {
            @Override public String toString(Double v) { return v == null ? "" : Units.format(v, "V") + "/div"; }
            @Override public Double fromString(String x) { return null; }
        });
        vdiv.setValue(closest(s.scopeVoltsPerDiv));
        vdiv.setOnAction(e -> { s.scopeVoltsPerDiv = vdiv.getValue(); ctx.changed(); refresh(); });
        tdiv = InstrumentUi.timeDivCombo(Math.round(s.scopeTimePerDiv * 1e9));
        tdiv.setOnAction(e -> { s.scopeTimePerDiv = tdiv.getValue() / 1e9; ctx.changed(); refresh(); });
        trigger.getItems().setAll(Trigger.values());
        trigger.setValue(Trigger.AUTO);
        trigger.setOnAction(e -> refresh());
        slope.getItems().setAll("Rising ↑", "Falling ↓");
        slope.setValue("Rising ↑");
        level.setText(s.extra.getOrDefault("scope.level", "1.5"));
        level.setPrefColumnCount(4);
        level.textProperty().addListener((o, a, b) -> { s.extra.put("scope.level", b); ctx.changed(); });
        hold.setOnAction(e -> refresh());
        Button toGraph = new Button("Add to Graphs");
        toGraph.setOnAction(e -> addToGraphs());
        Label l1 = new Label("CH1"), l2 = new Label("CH2");
        l1.setTextFill(WaveformView.COLORS[0]);
        l2.setTextFill(WaveformView.COLORS[1]);
        FlowPane bar = new FlowPane(8, 4, l1, ch1, l2, ch2, vdiv, tdiv, trigger, slope, new Label("Level (V)"), level, hold, toGraph);
        bar.setAlignment(Pos.CENTER_LEFT);
        bar.setPadding(new Insets(4));
        measure.getStyleClass().add("mono");
        measure.setPadding(new Insets(4, 8, 4, 8));
        measure.setMinWidth(190);
        measure.setAlignment(Pos.TOP_LEFT);
        javafx.scene.control.ScrollPane mScroll = new javafx.scene.control.ScrollPane(measure);
        mScroll.setFitToWidth(true);
        mScroll.setPrefWidth(210);
        setTop(bar);
        setCenter(view);
        setRight(mScroll);
        ctx.sim().onFrame(this::refresh);
        hub.onReset(() -> { lastStart = lastEnd = 0; refresh(); });
        visibleProperty().addListener(o -> refresh());
        refresh();
    }

    private static double closest(double v) {
        double best = VOLTS[0];
        for (double x : VOLTS) if (Math.abs(Math.log(x / v)) < Math.abs(Math.log(best / v))) best = x;
        return best;
    }

    private void channelsChanged() {
        List<String> keys = new ArrayList<>();
        keys.add(InstrumentUi.key(ch1));
        keys.add(InstrumentUi.key(ch2));
        ctx.practical().instruments.scopeChannels = keys;
        ctx.changed();
        hub.updateChannels();
        refresh();
    }

    private Trace trace(ComboBox<String> c) {
        String k = InstrumentUi.key(c);
        return k.isEmpty() ? null : hub.recorder().get(k);
    }

    private void refresh() {
        if (getScene() == null || !isVisible() || getWidth() < 20) return;
        Trace t1 = trace(ch1), t2 = trace(ch2);
        long div = tdiv.getValue(), span = div * 10, now = hub.now();
        long start, end;
        String msg = "";
        if (hold.isSelected() && lastEnd > 0) {
            start = lastStart;
            end = lastEnd;
            msg = "";
        } else {
            Trigger mode = trigger.getValue();
            Long trig = mode == Trigger.ROLL || t1 == null ? null : findTrigger(t1, now, span);
            if (trig != null) {
                start = trig - div;
                end = start + span;
                triggered = true;
            } else if (mode == Trigger.NORMAL && lastEnd > 0) {
                start = lastStart;
                end = lastEnd;
                msg = "";
            } else {
                end = Math.max(now, span);
                start = end - span;
                triggered = false;
            }
            lastStart = start;
            lastEnd = end;
        }
        List<WaveformView.Channel> chans = new ArrayList<>();
        if (t1 != null) chans.add(new WaveformView.Channel("CH1 " + InstrumentUi.key(ch1), t1, WaveformView.COLORS[0], List.of()));
        if (t2 != null) chans.add(new WaveformView.Channel("CH2 " + InstrumentUi.key(ch2), t2, WaveformView.COLORS[1], List.of()));
        if (chans.isEmpty()) msg = "Pick a pin for CH1 (and CH2), then press Run (F5).";
        else if (hub.runner() == null) msg = "Press Run (F5) to see the waveform. SIMULATED — not real hardware.";
        else if (trigger.getValue() == Trigger.NORMAL && !triggered) msg = "Waiting for trigger on CH1…";
        view.show(WaveformView.Mode.SCOPE, chans, start, end, vdiv.getValue(), msg);
        StringBuilder sb = new StringBuilder();
        if (t1 != null) sb.append(describe("CH1", Measurements.measure(t1, start, Math.min(end, now))));
        if (t2 != null) sb.append(sb.length() > 0 ? "\n\n" : "").append(describe("CH2", Measurements.measure(t2, start, Math.min(end, now))));
        if (sb.length() == 0) sb.append("Measurements appear\nhere: Vpp, Vavg, Vrms,\nfrequency, duty.");
        measure.setText(sb.toString());
    }

    /** Latest edge through the trigger level whose full sweep (1 div before, 9 after) is already recorded. */
    private Long findTrigger(Trace t, long now, long span) {
        double lv = Units.parseOr(level.getText(), 1.5);
        boolean rising = slope.getValue().startsWith("Rising");
        long latest = now - span * 9 / 10;
        long from = Math.max(t.firstTime(), latest - span * 20);
        if (latest <= from) return null;
        Long found = null;
        for (var e : t.edges(lv, from, latest)) if (e.rising() == rising) found = e.time();
        return found;
    }

    private static String describe(String ch, Measurements.Result m) {
        if (Double.isNaN(m.vpp())) return ch + ": no data";
        return String.format(Locale.ROOT, "%s%n Vpp  %s%n Vavg %s%n Vrms %s%n Vmin %s%n Vmax %s%s", ch,
                Units.format(m.vpp(), "V"), Units.format(m.vavg(), "V"), Units.format(m.vrms(), "V"),
                Units.format(m.vmin(), "V"), Units.format(m.vmax(), "V"),
                Double.isNaN(m.frequency()) ? "" : "\n f    " + Units.format(m.frequency(), "Hz") + "\n T    " + Units.format(m.period(), "s")
                        + String.format(Locale.ROOT, "\n duty %.1f %%", m.duty() * 100));
    }

    private void addToGraphs() {
        List<Trace> used = new ArrayList<>();
        if (trace(ch1) != null) used.add(trace(ch1));
        if (trace(ch2) != null) used.add(trace(ch2));
        if (used.isEmpty()) { Dialogs.info("Nothing to add", "Pick channels and run the simulation first."); return; }
        ctx.addGraph(InstrumentUi.tracesToGraph("Oscilloscope capture", used, view.windowStart(), view.windowEnd(),
                "Oscilloscope, " + SimTime.format(tdiv.getValue()) + "/div."));
    }
}
