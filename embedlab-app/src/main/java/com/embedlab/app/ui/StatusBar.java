package com.embedlab.app.ui;

import com.embedlab.app.AppContext;
import com.embedlab.core.SimTime;
import javafx.beans.binding.Bindings;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;

/** Bottom status bar: simulation state, simulated time, speed, boards, error count and the theme toggle. */
public final class StatusBar {
    private final HBox bar = new HBox();
    private final Region dot = new Region();
    private final Button theme = new Button();
    private final AppContext ctx;

    public StatusBar(AppContext ctx, MainWindow w) {
        this.ctx = ctx;
        SimControls sc = w.simControls();
        dot.getStyleClass().add("status-dot");
        Label state = new Label();
        state.textProperty().bind(sc.stateProperty());
        sc.stateProperty().addListener((o, a, b) -> updateDot(b));
        HBox stateBox = new HBox(6, dot, state);
        stateBox.setAlignment(Pos.CENTER_LEFT);

        Label time = value(Bindings.createStringBinding(() -> SimTime.format(sc.simTimeProperty().get()), sc.simTimeProperty()));
        Label speed = value(Bindings.createStringBinding(() -> sc.speedProperty().get() <= 0 ? "max" : trim(sc.speedProperty().get()) + "×",
                sc.speedProperty()));
        Label boards = value(Bindings.createStringBinding(() -> sc.boardsProperty().get().isBlank() ? "—" : sc.boardsProperty().get(),
                sc.boardsProperty()));

        Label errors = new Label();
        errors.setGraphic(Icons.of(Icons.ALERT, Icons.SMALL));
        errors.getStyleClass().add("status-errors");
        errors.textProperty().bind(Bindings.createStringBinding(() -> {
            int n = sc.errorsProperty().get();
            return n == 0 ? "No problems" : n + (n == 1 ? " problem" : " problems");
        }, sc.errorsProperty()));
        sc.errorsProperty().addListener((o, a, b) -> {
            errors.getStyleClass().remove("has-errors");
            if (b.intValue() > 0) errors.getStyleClass().add("has-errors");
        });
        errors.setOnMouseClicked(e -> w.showDock(Dock.CONSOLE));
        errors.getStyleClass().add("clickable");
        errors.setTooltip(new Tooltip("Build errors and ERC warnings — click to open the console"));

        theme.getStyleClass().addAll("tool-button");
        theme.setOnAction(e -> w.toggleTheme());
        theme.setFocusTraversable(true);
        Region sp = new Region();
        HBox.setHgrow(sp, Priority.ALWAYS);
        bar.getChildren().addAll(stateBox, pair("Time", time), pair("Speed", speed), pair("Board", boards), errors, sp, theme);
        bar.getStyleClass().add("status-bar");
        refresh();
        updateDot(sc.stateProperty().get());
    }

    public Node node() { return bar; }

    public void refresh() {
        boolean dark = Theme.isDark();
        Icons.iconOnly(theme, dark ? Icons.SUN : Icons.MOON, dark ? "Switch to the light theme (Paper)" : "Switch to the dark theme (Graphite)");
        theme.setText(dark ? "Graphite" : "Paper");
        if ("system".equalsIgnoreCase(ctx.settings().theme)) theme.setText(theme.getText() + " (system)");
    }

    private void updateDot(String s) {
        dot.getStyleClass().removeAll("running", "paused", "fault");
        if (s == null) return;
        if (s.startsWith("Running")) dot.getStyleClass().add("running");
        else if (s.startsWith("Paused")) dot.getStyleClass().add("paused");
        else if (s.startsWith("Fault")) dot.getStyleClass().add("fault");
    }

    private static HBox pair(String name, Label v) {
        HBox h = new HBox(5, new Label(name), v);
        h.setAlignment(Pos.CENTER_LEFT);
        return h;
    }

    private static Label value(javafx.beans.binding.StringBinding b) {
        Label l = new Label();
        l.textProperty().bind(b);
        l.getStyleClass().add("value");
        return l;
    }

    private static String trim(double d) {
        return d == Math.rint(d) ? String.valueOf((long) d) : String.valueOf(d);
    }
}
