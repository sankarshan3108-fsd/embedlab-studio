package com.embedlab.app.ui.practical;

import com.embedlab.app.AppContext;
import com.embedlab.app.session.PracticalSession;
import com.embedlab.app.ui.MainWindow;
import javafx.scene.Node;
import javafx.scene.control.Label;
import javafx.scene.control.Tab;
import javafx.scene.control.TabPane;
import javafx.scene.layout.StackPane;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** The open practical: seven tabs sharing one {@link PracticalContext}. */
public final class PracticalView {

    public static final String CIRCUIT = "Circuit";
    public static final String CODE = "Code";
    public static final String STIMULUS = "Stimulus";
    public static final String INSTRUMENTS = "Instruments";
    public static final String GRAPHS = "Graphs";
    public static final String COMPARE = "Compare";
    public static final String RECORD = "Record";

    private final TabPane tabs = new TabPane();
    private final Map<String, Tab> byName = new LinkedHashMap<>();
    private final List<PracticalTab> contents = new ArrayList<>();
    private final PracticalContext pctx;
    private final Runnable flusher;

    public PracticalView(AppContext ctx, MainWindow window, PracticalSession session) {
        this.pctx = new PracticalContext(ctx, window, session, this);
        tabs.setTabClosingPolicy(TabPane.TabClosingPolicy.UNAVAILABLE);
        for (String name : List.of(CIRCUIT, CODE, STIMULUS, INSTRUMENTS, GRAPHS, COMPARE, RECORD)) {
            PracticalTab content = PracticalTabs.create(name, pctx);
            Tab t = new Tab(name, content != null ? content.node() : placeholder(name));
            if (content != null) {
                contents.add(content);
                t.setOnSelectionChanged(e -> { if (t.isSelected()) content.onSelected(); });
            }
            byName.put(name, t);
            tabs.getTabs().add(t);
        }
        flusher = () -> contents.forEach(PracticalTab::flush);
        window.fileActions().addBeforeSave(flusher);
        session.revisionProperty().addListener((o, a, b) -> contents.forEach(PracticalTab::reload));
        pctx.start();
    }

    private static Node placeholder(String name) {
        Label l = new Label(name + " — coming in a later build phase.");
        l.getStyleClass().add("muted");
        return new StackPane(l);
    }

    public Node node() { return tabs; }

    public PracticalContext context() { return pctx; }

    public void select(String name) {
        Tab t = byName.get(name);
        if (t != null) tabs.getSelectionModel().select(t);
    }

    public String selectedName() {
        Tab t = tabs.getSelectionModel().getSelectedItem();
        return t == null ? "" : t.getText();
    }

    public void showTab(MainWindow.Nav nav) {
        switch (nav) {
            case WORKBENCH -> select(CIRCUIT);
            case CODE -> select(CODE);
            case INSTRUMENTS -> select(INSTRUMENTS);
            case COMPARE -> select(COMPARE);
            default -> { }
        }
    }

    public void flushAll() { flusher.run(); }

    public void dispose() {
        pctx.window().fileActions().removeBeforeSave(flusher);
        pctx.dispose();
        contents.forEach(PracticalTab::dispose);
    }
}
