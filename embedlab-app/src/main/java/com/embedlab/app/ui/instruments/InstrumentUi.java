package com.embedlab.app.ui.instruments;

import com.embedlab.app.AppContext;
import com.embedlab.app.ui.Dialogs;
import com.embedlab.app.ui.practical.PracticalContext;
import com.embedlab.core.SimTime;
import com.embedlab.instruments.graph.GraphData;
import com.embedlab.instruments.signal.Trace;
import javafx.scene.control.ComboBox;
import javafx.stage.FileChooser;
import javafx.util.StringConverter;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.List;

/** Small helpers shared by the instrument panes. */
public final class InstrumentUi {
    private InstrumentUi() {}

    public static final String NONE = "(none)";

    public static final long[] TIME_DIVS = {
            SimTime.US, 2 * SimTime.US, 5 * SimTime.US, 10 * SimTime.US, 20 * SimTime.US, 50 * SimTime.US,
            100 * SimTime.US, 200 * SimTime.US, 500 * SimTime.US, SimTime.MS, 2 * SimTime.MS, 5 * SimTime.MS,
            10 * SimTime.MS, 20 * SimTime.MS, 50 * SimTime.MS, 100 * SimTime.MS, 200 * SimTime.MS, 500 * SimTime.MS, SimTime.S};

    public static ComboBox<Long> timeDivCombo(long initial) {
        ComboBox<Long> c = new ComboBox<>();
        for (long d : TIME_DIVS) c.getItems().add(d);
        c.setConverter(new StringConverter<>() {
            @Override public String toString(Long v) { return v == null ? "" : SimTime.format(v) + "/div"; }
            @Override public Long fromString(String s) { return null; }
        });
        long best = TIME_DIVS[0];
        for (long d : TIME_DIVS) if (Math.abs(d - initial) < Math.abs(best - initial)) best = d;
        c.setValue(best);
        return c;
    }

    /** A pin chooser listing "(none)" and every pin of the circuit; the list refreshes each time it opens. */
    public static ComboBox<String> pinCombo(InstrumentHub hub, String initial) {
        ComboBox<String> c = new ComboBox<>();
        c.setPrefWidth(130);
        c.setVisibleRowCount(16);
        Runnable fill = () -> {
            String keep = c.getValue();
            List<String> keys = hub.pinKeys();
            c.getItems().setAll(NONE);
            c.getItems().addAll(keys);
            c.setValue(keep);
        };
        c.setValue(initial == null || initial.isBlank() ? NONE : initial);
        fill.run();
        c.setOnShowing(e -> fill.run());
        return c;
    }

    public static String key(ComboBox<String> c) {
        String v = c.getValue();
        return v == null || v.equals(NONE) ? "" : v;
    }

    /** Traces in [from, to] as a step graph with time in milliseconds. */
    public static GraphData tracesToGraph(String title, List<Trace> traces, long from, long to, String note) {
        GraphData g = new GraphData(title, "Time", "ms", "Voltage", "V");
        g.kind = GraphData.Kind.STEP;
        g.notes = note + " Window " + SimTime.format(from) + " – " + SimTime.format(to) + ". SIMULATED — not real hardware.";
        for (Trace tr : traces) {
            GraphData.Series s = g.addSeries(tr.name());
            long[] t = tr.windowTimes(from, to);
            double[] v = tr.windowValues(from, to);
            for (int i = 0; i < t.length && s.size() < 20_000; i++) s.add(Math.max(t[i], from) / 1e6, v[i]);
            if (t.length > 0) s.add(to / 1e6, v[v.length - 1]);
        }
        return g;
    }

    /** Ask for a file and write text to it; reports to the console. */
    public static void saveText(PracticalContext ctx, String title, String fileName, String description, String ext, String content) {
        FileChooser fc = new FileChooser();
        fc.setTitle(title);
        fc.setInitialFileName(fileName);
        fc.getExtensionFilters().add(new FileChooser.ExtensionFilter(description, "*." + ext));
        if (ctx.session().file() != null && ctx.session().file().getParent() != null)
            fc.setInitialDirectory(ctx.session().file().getParent().toFile());
        File f = fc.showSaveDialog(Dialogs.owner());
        if (f == null) return;
        try {
            Files.writeString(f.toPath(), content, StandardCharsets.UTF_8);
            ctx.app().console(AppContext.ConsoleLevel.INFO, "Export", "Saved " + f);
        } catch (Exception ex) {
            Dialogs.error("Export failed", "The file could not be written: " + ex.getMessage(), ex);
        }
    }

    /** File-name friendly version of a title. */
    public static String fileName(String title) {
        String s = title.replaceAll("[^A-Za-z0-9._ -]", "").trim().replace(' ', '-');
        return s.isEmpty() ? "graph" : s.length() > 60 ? s.substring(0, 60) : s;
    }
}
