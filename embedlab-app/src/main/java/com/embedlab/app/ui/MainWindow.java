package com.embedlab.app.ui;

import com.embedlab.app.AppContext;
import com.embedlab.app.session.FileActions;
import com.embedlab.app.session.PracticalSession;
import com.embedlab.app.ui.views.CourseView;
import com.embedlab.app.ui.views.HomeView;
import com.embedlab.app.ui.views.LabManualView;
import com.embedlab.app.ui.views.SettingsView;
import com.embedlab.app.ui.views.WorkspaceView;
import com.embedlab.core.Platform;
import com.embedlab.core.SimTime;
import com.embedlab.workspace.io.RecentFiles;
import javafx.animation.Interpolator;
import javafx.animation.KeyFrame;
import javafx.animation.KeyValue;
import javafx.animation.Timeline;
import javafx.beans.binding.Bindings;
import javafx.beans.property.DoubleProperty;
import javafx.beans.property.SimpleDoubleProperty;
import javafx.geometry.Orientation;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.Menu;
import javafx.scene.control.MenuBar;
import javafx.scene.control.MenuItem;
import javafx.scene.control.RadioMenuItem;
import javafx.scene.control.Separator;
import javafx.scene.control.SeparatorMenuItem;
import javafx.scene.control.SplitPane;
import javafx.scene.control.ToggleButton;
import javafx.scene.control.ToggleGroup;
import javafx.scene.control.Tooltip;
import javafx.scene.input.KeyCombination;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.stage.Stage;
import javafx.util.Duration;
import org.kordamp.ikonli.Ikon;

import java.nio.file.Path;
import java.util.EnumMap;
import java.util.Map;
import java.util.function.Supplier;

/**
 * The application shell: menu bar, top bar (practical, run controls, sim time, SIMULATED badge), slim icon rail
 * (Home, Lab Manual, Workspace, Course, Progress, Settings), content area with a resizable instrument dock (bottom or
 * right, layout saved per user), status bar and a toast layer.
 */
public final class MainWindow {

    public enum Nav {
        HOME("Home", Icons.HOME, true), LAB_MANUAL("Lab Manual", Icons.LAB_MANUAL, true),
        WORKSPACE("Workspace", Icons.WORKSPACE, true), COURSE("Course", Icons.COURSE, true),
        PROGRESS("Progress", Icons.PROGRESS, true), SETTINGS("Settings", Icons.SETTINGS, true),
        // tabs of the open practical and pages reached from inside Course (not on the rail)
        WORKBENCH("Workbench", Icons.CIRCUIT, false), CODE("Code", Icons.CODE, false),
        INSTRUMENTS("Instruments", Icons.WAVE, false), RECORD("Record", Icons.FILE, false),
        ARCHITECTURE("Architecture Explorer", Icons.CHIP, false), ASSESSMENTS("Assessments", Icons.CHECK, false);

        public final String label;
        public final Ikon icon;
        public final boolean rail;
        Nav(String label, Ikon icon, boolean rail) { this.label = label; this.icon = icon; this.rail = rail; }
    }

    private final AppContext ctx;
    private final Stage stage;
    private final BorderPane root = new BorderPane();
    private final StackPane center = new StackPane();
    private final Dock dock;
    private final FileActions fileActions;
    private final SimControls simControls = new SimControls();
    private final Map<Nav, Supplier<View>> factories = new EnumMap<>(Nav.class);
    private final Map<Nav, View> views = new EnumMap<>(Nav.class);
    private final Map<Nav, ToggleButton> navButtons = new EnumMap<>(Nav.class);
    private final ToggleGroup navGroup = new ToggleGroup();
    private final SplitPane split = new SplitPane();
    private final StatusBar statusBar;
    private EditTarget editTarget;
    private Nav current;
    private Menu recentMenu;

    public MainWindow(AppContext ctx, Stage stage) {
        this.ctx = ctx;
        this.stage = stage;
        this.dock = new Dock(ctx);
        this.fileActions = new FileActions(ctx);
        Dialogs.setOwner(stage);
        Extensions.init(ctx, this);

        factories.put(Nav.HOME, () -> new HomeView(ctx, this));
        factories.put(Nav.LAB_MANUAL, () -> new LabManualView(ctx, this));
        factories.put(Nav.COURSE, () -> new CourseView(ctx, this));
        factories.put(Nav.WORKSPACE, () -> new WorkspaceView(ctx, this));
        factories.put(Nav.SETTINGS, () -> new SettingsView(ctx, this));
        factories.put(Nav.ARCHITECTURE, () -> Extensions.architectureView(ctx, this));
        factories.put(Nav.ASSESSMENTS, () -> Extensions.assessmentsView(ctx, this));
        factories.put(Nav.PROGRESS, () -> Extensions.progressView(ctx, this));

        statusBar = new StatusBar(ctx, this);
        root.setTop(new VBox(buildMenuBar(), buildTopBar()));
        root.setLeft(buildRail());
        boolean right = dockSide().equals("right");
        split.setOrientation(right ? Orientation.HORIZONTAL : Orientation.VERTICAL);
        split.getItems().addAll(center, dock.node());
        split.setDividerPositions(savedDivider());
        SplitPane.setResizableWithParent(dock.node(), false);
        split.getDividers().get(0).positionProperty().addListener((o, a, b) -> rememberDivider(b.doubleValue()));
        StackPane content = new StackPane(split, Toasts.layer());
        root.setCenter(content);
        root.setBottom(statusBar.node());

        ctx.addConsoleListener(m -> {
            if (m.level() == AppContext.ConsoleLevel.ERROR)
                javafx.application.Platform.runLater(() -> simControls.errorsProperty().set(simControls.errorsProperty().get() + 1));
        });
        fileActions.setOnOpened(s -> navigate(Nav.WORKSPACE));
        ctx.sessionProperty().addListener((o, a, b) -> updateTitle());
    }

    // ------------------------------------------------------------------ public API

    public AppContext ctx() { return ctx; }
    public Stage stage() { return stage; }
    public Dock dock() { return dock; }
    public FileActions fileActions() { return fileActions; }

    /** Rebuild the open practical's views after a change made from outside them (Lab Manual guides). */
    public void refreshPractical() {
        if (view(Nav.WORKSPACE) instanceof com.embedlab.app.ui.views.WorkspaceView w) w.reload();
    }
    public SimControls simControls() { return simControls; }
    public StatusBar statusBar() { return statusBar; }

    public void setEditTarget(EditTarget t) { editTarget = t; }

    public void show() {
        Scene scene = new Scene(root, 1280, 800);
        Theme.install(scene, ctx.settings());
        stage.setScene(scene);
        for (int s : new int[]{16, 32, 64, 128, 256}) {
            var url = MainWindow.class.getResource("/com/embedlab/app/icon-" + s + ".png");
            if (url != null) stage.getIcons().add(new javafx.scene.image.Image(url.toExternalForm()));
        }
        stage.setMinWidth(1000);
        stage.setMinHeight(640);
        stage.setOnCloseRequest(e -> {
            if (!fileActions.closeCurrent()) e.consume();
        });
        updateTitle();
        navigate(Nav.HOME);
        stage.show();
        javafx.application.Platform.runLater(() -> { var b = navButtons.get(Nav.HOME); if (b != null) b.requestFocus(); });
        var bounds = javafx.stage.Screen.getPrimary().getVisualBounds();
        if (bounds.getWidth() < 1300 || bounds.getHeight() < 820) stage.setMaximized(true);
    }

    /** Called once after the window is visible. */
    public void afterShown(Path fileToOpen) {
        fileActions.offerRecovery();
        if (fileToOpen != null) fileActions.open(fileToOpen);
        if (!ctx.settings().onboardingDone && System.getProperty("embedlab.debugScript") == null) Extensions.startTour(ctx, this);
    }

    public void navigate(Nav nav) {
        View v = views.computeIfAbsent(nav, n -> {
            Supplier<View> f = factories.get(n);
            return f != null ? f.get() : null;
        });
        if (v == null) {
            // Workbench / Code / Instruments / Record live inside the open practical
            WorkspaceView ws = (WorkspaceView) views.computeIfAbsent(Nav.WORKSPACE, n -> factories.get(n).get());
            ws.showTab(nav);
            v = ws;
        }
        current = nav;
        center.getChildren().setAll(v.node());
        boolean practicalPage = ctx.session() != null && switch (nav) {
            case WORKSPACE, WORKBENCH, CODE, INSTRUMENTS, RECORD -> true;
            default -> false;
        };
        if (!practicalPage) hideDockQuietly();
        else if (dockWanted && !dockVisible()) { split.getItems().add(dock.node()); split.setDividerPositions(lastDivider); }
        Nav railNav = nav.rail ? nav : switch (nav) {
            case ARCHITECTURE, ASSESSMENTS -> Nav.COURSE;
            default -> Nav.WORKSPACE;
        };
        ToggleButton b = navButtons.get(railNav);
        if (b != null) b.setSelected(true);
        v.onShow();
    }

    public Nav currentNav() { return current; }

    public View view(Nav nav) {
        return views.computeIfAbsent(nav, n -> factories.containsKey(n) ? factories.get(n).get() : null);
    }

    /** Re-apply theme, density and scale after settings changed. */
    public void refreshTheme() {
        Theme.apply(ctx.settings());
        Theme.applyScale(root, ctx.settings());
        Theme.applyDarkClass(root);
        Theme.applyDensity(root, ctx.settings());
        Extensions.themeChanged();
        statusBar.refresh();
    }

    public void toggleTheme() {
        ctx.settings().theme = Theme.isDark() ? "light" : "dark";
        ctx.settings().save();
        refreshTheme();
    }

    public void updateTitle() {
        PracticalSession s = ctx.session();
        stage.setTitle(s == null ? "EmbedLab Studio" : s.displayName() + " — EmbedLab Studio");
    }

    // ------------------------------------------------------------------ building

    private MenuBar buildMenuBar() {
        MenuBar mb = new MenuBar();
        mb.setUseSystemMenuBar(Platform.isMac());

        Menu file = new Menu("File");
        recentMenu = new Menu("Open Recent");
        recentMenu.setOnShowing(e -> fillRecent());
        fillRecent();
        MenuItem exportFolder = item("Export…", null, () -> Extensions.exportPracticalFolder(ctx, this));
        exportFolder.disableProperty().bind(ctx.sessionProperty().isNull());
        MenuItem realTools = item("Export for Real Tools (Wokwi, GNU ARM, GHDL)…", null, () -> com.embedlab.app.ui.code.RealToolExport.show(ctx, this));
        realTools.disableProperty().bind(ctx.sessionProperty().isNull());
        MenuItem save = item("Save", "Shortcut+S", fileActions::save);
        MenuItem saveAs = item("Save As…", "Shortcut+Shift+S", fileActions::saveAs);
        MenuItem dup = item("Duplicate…", null, fileActions::duplicate);
        MenuItem close = item("Close Practical", "Shortcut+W", () -> {
            if (fileActions.closeCurrent()) navigate(Nav.WORKSPACE);
        });
        for (MenuItem mi : new MenuItem[]{save, saveAs, dup, close}) mi.disableProperty().bind(ctx.sessionProperty().isNull());
        file.getItems().addAll(
                item("New Practical…", "Shortcut+N", fileActions::newPractical),
                item("Open…", "Shortcut+O", fileActions::open),
                recentMenu, new SeparatorMenuItem(), save, saveAs, dup, exportFolder, realTools, new SeparatorMenuItem(), close);
        if (!Platform.isMac()) {
            file.getItems().addAll(new SeparatorMenuItem(), item("Exit", null, () -> {
                if (fileActions.closeCurrent()) javafx.application.Platform.exit();
            }));
        }

        Menu edit = new Menu("Edit");
        edit.getItems().addAll(
                item("Undo", "Shortcut+Z", () -> { if (editTarget != null) editTarget.undo(); }),
                item("Redo", Platform.isMac() ? "Shortcut+Shift+Z" : "Shortcut+Y", () -> { if (editTarget != null) editTarget.redo(); }),
                new SeparatorMenuItem(),
                item("Cut", null, () -> { if (editTarget != null) editTarget.cut(); }),
                item("Copy", null, () -> { if (editTarget != null) editTarget.copy(); }),
                item("Paste", null, () -> { if (editTarget != null) editTarget.paste(); }),
                item("Delete", null, () -> { if (editTarget != null) editTarget.delete(); }));

        Menu dockSide = new Menu("Instrument Dock");
        ToggleGroup sideGroup = new ToggleGroup();
        RadioMenuItem bottom = new RadioMenuItem("Bottom"), right = new RadioMenuItem("Right");
        bottom.setToggleGroup(sideGroup);
        right.setToggleGroup(sideGroup);
        (dockSide().equals("right") ? right : bottom).setSelected(true);
        bottom.setOnAction(e -> setDockSide("bottom"));
        right.setOnAction(e -> setDockSide("right"));
        dockSide.getItems().addAll(bottom, right);

        Menu view = new Menu("View");
        view.getItems().addAll(
                item("Command Palette…", "Shortcut+K", () -> new CommandPalette(ctx, this).show()),
                item("Toggle Light/Dark Theme", "Shortcut+Shift+L", this::toggleTheme),
                item("Zoom UI In", "Shortcut+Shift+EQUALS", () -> zoomUi(10)),
                item("Zoom UI Out", "Shortcut+Shift+MINUS", () -> zoomUi(-10)),
                item("Reset UI Zoom", null, () -> { ctx.settings().uiScale = 100; ctx.settings().save(); refreshTheme(); }),
                new SeparatorMenuItem(),
                item("Toggle Instrument Dock", "Shortcut+J", this::toggleDock), dockSide,
                goToMenu());

        Menu sim = new Menu("Simulation");
        MenuItem run = item("Run", "F5", simControls::run);
        MenuItem pause = item("Pause", "F6", simControls::pause);
        MenuItem step = item("Step", "F10", simControls::step);
        MenuItem stopItem = item("Stop", "Shortcut+F5", simControls::stop);
        MenuItem reset = item("Reset Boards (EN)", "Shortcut+Shift+R", simControls::reset);
        MenuItem power = item("Power Cycle", null, simControls::powerCycle);
        for (MenuItem mi : new MenuItem[]{run, pause, step, stopItem}) mi.disableProperty().bind(simControls.availableProperty().not());
        for (MenuItem mi : new MenuItem[]{reset, power}) mi.disableProperty().bind(simControls.powerCycleSupportedProperty().not());
        sim.getItems().addAll(run, pause, step, stopItem, new SeparatorMenuItem(), reset, power);

        Menu tools = new Menu("Tools");
        tools.getItems().addAll(
                item("Calculator Toolbox…", "Shortcut+Shift+C", () -> Extensions.calculators(ctx, this)),
                item("TinyML Tools (model inspector, Mini quantizer, Colab)…", null, () -> com.embedlab.app.ui.tools.TinyMlTools.show(ctx, stage)));
        com.embedlab.app.DebugScript.register("tinyml", x -> com.embedlab.app.ui.tools.TinyMlTools.show(ctx, stage));
        com.embedlab.app.ui.views.LabManualView.registerScriptHooks(ctx, this);

        Menu help = new Menu("Help");
        help.getItems().addAll(
                item("How do I…", "F1", () -> Extensions.howDoI(ctx, this)),
                item("Keyboard Shortcuts", null, this::showShortcuts),
                item("Onboarding Tour", null, () -> Extensions.startTour(ctx, this)),
                new SeparatorMenuItem(),
                item("About EmbedLab Studio", null, () -> Dialogs.info("About EmbedLab Studio",
                        "EmbedLab Studio " + Version.VERSION + " — practical workspace for 25CS211 Embedded Systems.\n\n"
                                + "All hardware in this app is SIMULATED — not real hardware. Boards are behavioural models of the "
                                + "ESP32 DevKit, Arduino Uno, LPC2148 (ARM7TDMI-S) and an FPGA board; timing labels say how exact "
                                + "each one is.\n\nFonts: IBM Plex Sans, IBM Plex Mono and Tinos (SIL OFL). Icons: Feather (MIT).")));

        mb.getMenus().addAll(file, edit, view, sim, tools, help);
        return mb;
    }

    private void fillRecent() {
        recentMenu.getItems().clear();
        var entries = ctx.recent().entries();
        if (entries.isEmpty()) {
            MenuItem none = new MenuItem("(no recent practicals)");
            none.setDisable(true);
            recentMenu.getItems().add(none);
            return;
        }
        for (RecentFiles.Entry e : entries) {
            MenuItem mi = new MenuItem(e.title + "  —  " + e.path);
            mi.setMnemonicParsing(false);
            mi.setOnAction(a -> fileActions.open(Path.of(e.path)));
            recentMenu.getItems().add(mi);
        }
        recentMenu.getItems().addAll(new SeparatorMenuItem(), item("Remove missing files", null, () -> ctx.recent().clearMissing()));
    }

    private Node buildTopBar() {
        Label name = new Label();
        name.getStyleClass().add("project-name");
        name.textProperty().bind(Bindings.createStringBinding(() -> {
            PracticalSession s = ctx.session();
            return s == null ? "No practical open" : s.displayName();
        }, ctx.sessionProperty()));
        ctx.sessionProperty().addListener((o, a, s) -> {
            if (s != null) {
                s.dirtyProperty().addListener((oo, x, y) -> {
                    name.textProperty().unbind();
                    name.setText(s.displayName());
                    updateTitle();
                });
                s.titleProperty().addListener((oo, x, y) -> { name.textProperty().unbind(); name.setText(s.displayName()); updateTitle(); });
            }
        });

        Button run = toolButton(Icons.RUN, "Run", "Run the simulation (F5)", simControls::run);
        run.getStyleClass().add("run");
        Button pause = toolButton(Icons.PAUSE, "Pause", "Pause (F6)", simControls::pause);
        Button step = toolButton(Icons.STEP, "Step", "Single-step the boards (F10)", simControls::step);
        Button stop = toolButton(org.kordamp.ikonli.feather.Feather.SQUARE, "Stop", "Stop the simulation: time back to 0, edit mode (Ctrl+F5)", simControls::stop);
        Button reset = toolButton(Icons.RESET, "Reset", "Reset (EN button): every board restarts its program; RAM cleared, NVS kept", simControls::reset);
        Button power = toolButton(Icons.POWER, "Power cycle",
                "Power cycle: cut power (RAM is lost, non-volatile memory keeps its contents) and power up again", simControls::powerCycle);
        power.getStyleClass().add("danger");
        run.disableProperty().bind(simControls.availableProperty().not().or(simControls.runningProperty()));
        pause.disableProperty().bind(simControls.runningProperty().not());
        step.disableProperty().bind(simControls.availableProperty().not().or(simControls.runningProperty()));
        stop.disableProperty().bind(simControls.availableProperty().not());
        reset.disableProperty().bind(simControls.availableProperty().not().or(simControls.powerCycleSupportedProperty().not()));
        power.disableProperty().bind(simControls.availableProperty().not().or(simControls.powerCycleSupportedProperty().not()));

        ComboBox<String> speed = new ComboBox<>();
        speed.getItems().addAll("0.01×", "0.1×", "0.5×", "1×", "2×", "5×", "10×", "max");
        speed.setValue("1×");
        speed.setTooltip(new Tooltip("Simulation speed relative to real time. 'max' runs as fast as the computer allows."));
        speed.valueProperty().addListener((o, a, b) -> simControls.setSpeed(b.equals("max") ? 0 : Double.parseDouble(b.replace("×", ""))));
        speed.setAccessibleText("Simulation speed");

        Label time = new Label();
        time.getStyleClass().add("sim-time");
        time.textProperty().bind(Bindings.createStringBinding(() -> "t = " + SimTime.format(simControls.simTimeProperty().get()),
                simControls.simTimeProperty()));
        time.setTooltip(new Tooltip("Simulated time since Reset"));

        Label badge = new Label("SIMULATED — not real hardware");
        badge.getStyleClass().add("sim-badge");
        badge.setTooltip(new Tooltip("Everything runs on behavioural models of the boards, not on real hardware.\n"
                + "Each board states its timing model (approximate, or cycle-counted for the ARM7 core)."));

        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);
        Button palette = new Button(Platform.shortcutKeyName() + "+K");
        palette.setGraphic(Icons.of(Icons.SEARCH, Icons.SMALL));
        palette.getStyleClass().add("tool-button");
        palette.setTooltip(new Tooltip("Command palette: jump to any experiment, topic, practical, component or command"));
        palette.setOnAction(e -> new CommandPalette(ctx, this).show());
        palette.setFocusTraversable(false);
        HBox bar = new HBox(name, sep(), run, pause, step, stop, sep(), reset, power, sep(), speed, time, spacer, palette, badge);
        bar.getStyleClass().add("top-bar");
        return bar;
    }

    private static Separator sep() { return new Separator(Orientation.VERTICAL); }

    private Node buildRail() {
        VBox box = new VBox();
        box.getStyleClass().add("icon-rail");
        Label mark = new Label();
        mark.setGraphic(Icons.of(Icons.CHIP, Icons.LARGE));
        mark.getGraphic().getStyleClass().add("icon-accent");
        mark.getStyleClass().add("rail-mark");
        mark.setTooltip(new Tooltip("EmbedLab Studio " + Version.VERSION));
        box.getChildren().add(mark);
        for (Nav n : Nav.values()) {
            if (!n.rail) continue;
            if (n == Nav.SETTINGS) {
                Region sp = new Region();
                VBox.setVgrow(sp, Priority.ALWAYS);
                box.getChildren().add(sp);
            }
            ToggleButton b = new ToggleButton();
            Label caption = new Label(n == Nav.LAB_MANUAL ? "Manual" : n.label);
            caption.getStyleClass().add("rail-caption");
            VBox g = new VBox(2, Icons.of(n.icon, Icons.LARGE), caption);
            g.setAlignment(Pos.CENTER);
            b.setGraphic(g);
            b.getStyleClass().add("rail-button");
            b.setAccessibleText(n.label);
            String key = goToKey(n);
            b.setTooltip(new Tooltip(n.label + (key == null ? "" : "  (" + Platform.shortcutKeyName() + "+" + key + ")")));
            b.setToggleGroup(navGroup);
            b.setOnAction(e -> { navigate(n); b.setSelected(true); });
            navButtons.put(n, b);
            box.getChildren().add(b);
        }
        box.setMinWidth(Region.USE_PREF_SIZE);
        return box;
    }

    private static MenuItem item(String text, String accel, Runnable action) {
        MenuItem mi = new MenuItem(text);
        if (accel != null) mi.setAccelerator(KeyCombination.keyCombination(accel));
        mi.setOnAction(e -> action.run());
        return mi;
    }

    private static Button toolButton(Ikon icon, String name, String tip, Runnable action) {
        Button b = new Button();
        Icons.iconOnly(b, icon, name);
        b.getTooltip().setText(tip);
        b.getStyleClass().add("tool-button");
        b.setOnAction(e -> action.run());
        b.setFocusTraversable(false);
        return b;
    }

    private void zoomUi(int delta) {
        ctx.settings().uiScale = Math.max(100, Math.min(200, ctx.settings().uiScale + delta));
        ctx.settings().save();
        refreshTheme();
    }

    // ------------------------------------------------------------------ dock (resizable, bottom or right, saved per user)

    private double lastDivider = 0.72;

    private String dockSide() {
        Double v = ctx.settings().panelLayout.get("dock.right");
        return v != null && v > 0.5 ? "right" : "bottom";
    }

    private void setDockSide(String side) {
        ctx.settings().panelLayout.put("dock.right", side.equals("right") ? 1.0 : 0.0);
        ctx.settings().save();
        double pos = savedDivider();
        split.setOrientation(side.equals("right") ? Orientation.HORIZONTAL : Orientation.VERTICAL);
        if (split.getItems().contains(dock.node())) split.setDividerPositions(pos);
    }

    private double savedDivider() {
        Double v = ctx.settings().panelLayout.get("dock.divider." + dockSide());
        return v == null ? 0.72 : Math.max(0.3, Math.min(0.92, v));
    }

    private void rememberDivider(double v) {
        if (v < 0.2 || v > 0.97) return;
        ctx.settings().panelLayout.put("dock.divider." + dockSide(), v);
    }

    /** The user wants the dock on practical pages (Ctrl+J toggles this). */
    private boolean dockWanted = true;

    private void hideDockQuietly() {
        if (!dockVisible()) return;
        lastDivider = split.getDividerPositions()[0];
        split.getItems().remove(dock.node());
    }

    /** Hides the instrument dock (pages that do not use instruments need the room); Ctrl+J brings it back. */
    public void hideDock() {
        if (split.getItems().contains(dock.node())) toggleDock();
    }

    public boolean dockVisible() { return split.getItems().contains(dock.node()); }

    private void toggleDock() {
        dockWanted = !dockVisible();
        if (split.getItems().contains(dock.node())) {
            lastDivider = split.getDividerPositions()[0];
            animateDivider(lastDivider, 1.0, () -> split.getItems().remove(dock.node()));
        } else {
            split.getItems().add(dock.node());
            split.setDividerPositions(1.0);
            animateDivider(1.0, lastDivider, null);
        }
    }

    /** 150 ms ease-out (instant when "reduce motion" is on). */
    private void animateDivider(double from, double to, Runnable done) {
        if (Theme.reduceMotion() || split.getDividers().isEmpty()) {
            if (!split.getDividers().isEmpty()) split.setDividerPositions(to);
            if (done != null) done.run();
            return;
        }
        DoubleProperty p = new SimpleDoubleProperty(from);
        p.addListener((o, a, b) -> { if (!split.getDividers().isEmpty()) split.setDividerPositions(b.doubleValue()); });
        Timeline t = new Timeline(new KeyFrame(Duration.millis(150), new KeyValue(p, to, Interpolator.EASE_OUT)));
        t.setOnFinished(e -> { if (done != null) done.run(); });
        t.play();
    }

    public void showDock(String tab) {
        if (!split.getItems().contains(dock.node())) toggleDock();
        dockWanted = true;
        dock.select(tab);
        if (java.util.Set.of(Dock.LOGIC, Dock.SCOPE, Dock.PLOTS, Dock.SERIAL).contains(tab) && split.getDividerPositions()[0] > 0.66)
            split.setDividerPositions(0.6);
    }

    /** Ctrl/⌘ + digit for keyboard-only navigation. */
    static String goToKey(Nav n) {
        return switch (n) {
            case HOME -> "1"; case LAB_MANUAL -> "2"; case WORKSPACE -> "3"; case COURSE -> "4"; case PROGRESS -> "5";
            case WORKBENCH -> "6"; case CODE -> "7"; case INSTRUMENTS -> "8"; case RECORD -> "9";
            default -> null;
        };
    }

    private Menu goToMenu() {
        Menu m = new Menu("Go To");
        for (Nav n : Nav.values()) {
            String key = goToKey(n);
            m.getItems().add(item(n.label, key == null ? null : "Shortcut+" + key, () -> navigate(n)));
        }
        return m;
    }

    private void showShortcuts() {
        String k = Platform.shortcutKeyName();
        Dialogs.info("Keyboard Shortcuts", String.join("\n",
                k + "+N   New practical", k + "+O   Open", k + "+S   Save", k + "+Shift+S   Save As", k + "+W   Close practical",
                k + "+Z / " + k + (Platform.isMac() ? "+Shift+Z" : "+Y") + "   Undo / Redo",
                k + "+K   Command palette", k + "+J   Toggle instrument dock", k + "+Shift+L   Light/dark theme",
                k + "+Shift+=  /  " + k + "+Shift+-   Zoom UI", k + "+Shift+C   Calculator toolbox",
                "F1   How do I…", "F5 / F6 / F10   Run / Pause / Step", k + "+F5   Stop simulation   ·   " + k + "+Shift+R   Reset boards",
                k + "+1 … " + k + "+9   Home, Lab Manual, Workspace, Course, Progress, Workbench, Code, Instruments, Record",
                "Tab / Shift+Tab   Move between controls   ·   Space / Enter   Press the focused button",
                "", "Workbench:", "R   Rotate selected   ·   F   Flip   ·   W   Wire tool   ·   Esc   Select tool",
                "Delete   Remove selection   ·   " + k + "+C / " + k + "+V   Copy / Paste   ·   " + k + "+D   Duplicate",
                "Mouse wheel   Zoom   ·   Middle/right drag or Space+drag   Pan",
                "", "Code editor:", k + "+B   Build   ·   F9   Toggle breakpoint   ·   F11 / Shift+F11   Step into / out"));
    }
}
