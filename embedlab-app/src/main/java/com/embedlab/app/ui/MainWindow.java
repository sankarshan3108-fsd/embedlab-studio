package com.embedlab.app.ui;

import com.embedlab.app.AppContext;
import com.embedlab.app.session.FileActions;
import com.embedlab.app.session.PracticalSession;
import com.embedlab.app.ui.views.CourseView;
import com.embedlab.app.ui.views.HomeView;
import com.embedlab.app.ui.views.PlaceholderView;
import com.embedlab.app.ui.views.SettingsView;
import com.embedlab.app.ui.views.WorkspaceView;
import com.embedlab.core.Platform;
import com.embedlab.core.SimTime;
import com.embedlab.workspace.io.RecentFiles;
import javafx.beans.binding.Bindings;
import javafx.geometry.Orientation;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.Menu;
import javafx.scene.control.MenuBar;
import javafx.scene.control.MenuItem;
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

import java.nio.file.Path;
import java.util.EnumMap;
import java.util.Map;
import java.util.function.Supplier;

/** The application shell: menu bar, top bar, sidebar, content area and bottom dock. */
public final class MainWindow {

    public enum Nav {
        HOME("Home", "🏠"), COURSE("Course", "📘"), WORKSPACE("Workspace", "📁"), WORKBENCH("Workbench", "🔌"),
        CODE("Code", "⌨"), INSTRUMENTS("Instruments", "📈"), COMPARE("Compare", "⚖"),
        ARCHITECTURE("Architecture Explorer", "▦"), ASSESSMENTS("Assessments", "✅"), PROGRESS("Progress", "📊"),
        SETTINGS("Settings", "⚙");

        public final String label, icon;
        Nav(String label, String icon) { this.label = label; this.icon = icon; }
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
        factories.put(Nav.COURSE, () -> new CourseView(ctx, this));
        factories.put(Nav.WORKSPACE, () -> new WorkspaceView(ctx, this));
        factories.put(Nav.SETTINGS, () -> new SettingsView(ctx, this));
        factories.put(Nav.ARCHITECTURE, () -> Extensions.architectureView(ctx, this));
        factories.put(Nav.ASSESSMENTS, () -> Extensions.assessmentsView(ctx, this));
        factories.put(Nav.PROGRESS, () -> Extensions.progressView(ctx, this));

        VBox top = new VBox(buildMenuBar(), buildTopBar());
        root.setTop(top);
        root.setLeft(buildSidebar());
        split.setOrientation(Orientation.VERTICAL);
        split.getItems().addAll(center, dock.node());
        split.setDividerPositions(0.74);
        SplitPane.setResizableWithParent(dock.node(), false);
        root.setCenter(split);

        fileActions.setOnOpened(s -> navigate(Nav.WORKSPACE));
        ctx.sessionProperty().addListener((o, a, b) -> updateTitle());
    }

    // ------------------------------------------------------------------ public API

    public AppContext ctx() { return ctx; }
    public Stage stage() { return stage; }
    public Dock dock() { return dock; }
    public FileActions fileActions() { return fileActions; }
    public SimControls simControls() { return simControls; }

    public void setEditTarget(EditTarget t) { editTarget = t; }

    public void show() {
        Scene scene = new Scene(root, 1280, 800);
        Theme.install(scene, ctx.settings());
        installShortcuts(scene);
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
        // fit on small laptop screens (1366×768)
        var bounds = javafx.stage.Screen.getPrimary().getVisualBounds();
        if (bounds.getWidth() < 1300 || bounds.getHeight() < 820) stage.setMaximized(true);
    }

    /** Called once after the window is visible. */
    public void afterShown(Path fileToOpen) {
        fileActions.offerRecovery();
        if (fileToOpen != null) fileActions.open(fileToOpen);
        // first start: the tour (not during scripted UI checks, which start it explicitly with tool:tour)
        if (!ctx.settings().onboardingDone && System.getProperty("embedlab.debugScript") == null) Extensions.startTour(ctx, this);
    }

    public void navigate(Nav nav) {
        View v = views.computeIfAbsent(nav, n -> {
            Supplier<View> f = factories.get(n);
            if (f != null) return f.get();
            return null;
        });
        if (v == null) {
            // Workbench / Code / Instruments / Compare live inside the open practical
            WorkspaceView ws = (WorkspaceView) views.computeIfAbsent(Nav.WORKSPACE, n -> factories.get(n).get());
            ws.showTab(nav);
            v = ws;
        }
        current = nav;
        center.getChildren().setAll(v.node());
        ToggleButton b = navButtons.get(nav);
        if (b != null) b.setSelected(true);
        v.onShow();
    }

    public Nav currentNav() { return current; }

    public View view(Nav nav) {
        return views.computeIfAbsent(nav, n -> factories.containsKey(n) ? factories.get(n).get() : null);
    }

    /** Re-apply theme and scale after settings changed. */
    public void refreshTheme() {
        Theme.apply(ctx.settings());
        Theme.applyScale(root, ctx.settings());
        Theme.applyDarkClass(root);
        Extensions.themeChanged();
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
        MenuItem exportFolder = item("Export Practical Folder…", null, () -> Extensions.exportPracticalFolder(ctx, this));
        exportFolder.disableProperty().bind(ctx.sessionProperty().isNull());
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
                recentMenu,
                item("Open Example Practical…", null, () -> com.embedlab.app.ui.tools.ExamplePicker.choose(ctx, this)), new SeparatorMenuItem(), save, saveAs, dup, exportFolder, new SeparatorMenuItem(), close);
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

        Menu view = new Menu("View");
        view.getItems().addAll(
                item("Command Palette…", "Shortcut+K", () -> new CommandPalette(ctx, this).show()),
                item("Toggle Light/Dark Theme", "Shortcut+Shift+L", () -> {
                    ctx.settings().theme = Theme.isDark() ? "light" : "dark";
                    ctx.settings().save();
                    refreshTheme();
                }),
                item("Zoom UI In", "Shortcut+Shift+EQUALS", () -> zoomUi(10)),
                item("Zoom UI Out", "Shortcut+Shift+MINUS", () -> zoomUi(-10)),
                item("Reset UI Zoom", null, () -> { ctx.settings().uiScale = 100; ctx.settings().save(); refreshTheme(); }),
                new SeparatorMenuItem(),
                item("Toggle Bottom Dock", "Shortcut+J", this::toggleDock),
                goToMenu());

        Menu sim = new Menu("Simulation");
        MenuItem run = item("Run", "F5", simControls::run);
        MenuItem pause = item("Pause", "F6", simControls::pause);
        MenuItem step = item("Step", "F10", simControls::step);
        MenuItem reset = item("Reset", "Shortcut+F5", simControls::reset);
        for (MenuItem mi : new MenuItem[]{run, pause, step, reset}) mi.disableProperty().bind(simControls.availableProperty().not());
        sim.getItems().addAll(run, pause, step, reset);

        Menu tools = new Menu("Tools");
        tools.getItems().addAll(
                item("Calculator Toolbox…", "Shortcut+Shift+C", () -> Extensions.calculators(ctx, this)),
                item("RTOS Scheduler Visualizer…", null, () -> Extensions.rtosVisualizer(ctx, this)));

        Menu help = new Menu("Help");
        help.getItems().addAll(
                item("How do I…", "F1", () -> Extensions.howDoI(ctx, this)),
                item("Keyboard Shortcuts", null, this::showShortcuts),
                item("Onboarding Tour", null, () -> Extensions.startTour(ctx, this)),
                new SeparatorMenuItem(),
                item("About EmbedLab Studio", null, () -> Dialogs.info("About EmbedLab Studio",
                        "EmbedLab Studio 1.0 — Embedded Systems Practical Laboratory.\n\n"
                                + "All hardware in this app is SIMULATED — not real hardware. The VMCU is a teaching "
                                + "microcontroller, not a clone of any real chip; the 8051 and RV32I simulators are "
                                + "cycle-counted against documented models.\n\nFonts: Source Sans 3 and JetBrains Mono (SIL OFL).")));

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

        Button run = toolButton("▶ Run", "Run the simulation (F5)", simControls::run);
        Button pause = toolButton("⏸ Pause", "Pause (F6)", simControls::pause);
        Button step = toolButton("⏭ Step", "Single-step boards (F10)", simControls::step);
        Button reset = toolButton("⟲ Reset", "Reset all boards and time to zero", simControls::reset);
        run.disableProperty().bind(simControls.availableProperty().not().or(simControls.runningProperty()));
        pause.disableProperty().bind(simControls.runningProperty().not());
        step.disableProperty().bind(simControls.availableProperty().not().or(simControls.runningProperty()));
        reset.disableProperty().bind(simControls.availableProperty().not());

        ComboBox<String> speed = new ComboBox<>();
        speed.getItems().addAll("0.01×", "0.1×", "0.5×", "1×", "2×", "5×", "10×", "max");
        speed.setValue("1×");
        speed.setTooltip(new Tooltip("Simulation speed relative to real time. 'max' runs as fast as the computer allows."));
        speed.valueProperty().addListener((o, a, b) -> simControls.setSpeed(b.equals("max") ? 0 : Double.parseDouble(b.replace("×", ""))));

        Label time = new Label();
        time.getStyleClass().add("sim-time");
        time.textProperty().bind(Bindings.createStringBinding(() -> "t = " + SimTime.format(simControls.simTimeProperty().get()),
                simControls.simTimeProperty()));
        time.setTooltip(new Tooltip("Simulated time since Reset"));

        Label badge = new Label("SIMULATED — not real hardware");
        badge.getStyleClass().add("sim-badge");
        badge.setTooltip(new Tooltip("Everything runs on a virtual microcontroller and instruction-set simulators.\n"
                + "Timing is approximate unless a board says it is cycle-counted."));

        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);
        Button palette = toolButton("⌕ " + Platform.shortcutKeyName() + "+K", "Command palette: jump to any topic, practical, component or command",
                () -> new CommandPalette(ctx, this).show());
        HBox bar = new HBox(name, run, pause, step, reset, new Label("Speed"), speed, time, spacer, palette, badge);
        bar.getStyleClass().add("top-bar");
        return bar;
    }

    private Node buildSidebar() {
        VBox box = new VBox();
        box.getStyleClass().add("sidebar");
        Label title = new Label("EmbedLab Studio");
        title.getStyleClass().add("app-title");
        box.getChildren().add(title);
        for (Nav n : Nav.values()) {
            if (n == Nav.WORKBENCH) box.getChildren().add(section("Current practical"));
            if (n == Nav.ARCHITECTURE) box.getChildren().add(section("Learn & revise"));
            if (n == Nav.SETTINGS) {
                Region sp = new Region();
                VBox.setVgrow(sp, Priority.ALWAYS);
                box.getChildren().add(sp);
            }
            ToggleButton b = new ToggleButton(n.icon + "  " + n.label);
            b.getStyleClass().add("nav-button");
            b.setAccessibleText(n.label);                    // screen readers read the name, not the icon
            String key = goToKey(n);
            if (key != null) b.setTooltip(new javafx.scene.control.Tooltip(n.label + "  (" + Platform.shortcutKeyName() + "+" + key + ")"));
            b.setToggleGroup(navGroup);
            b.setMaxWidth(Double.MAX_VALUE);
            b.setOnAction(e -> {
                navigate(n);
                b.setSelected(true);
            });
            navButtons.put(n, b);
            box.getChildren().add(b);
        }
        box.setStyle("-fx-pref-width: 15.4em; -fx-min-width: 15.4em;");   // 200 px at 100 %, grows with the UI scale
        return box;
    }

    private static Label section(String s) {
        Label l = new Label(s.toUpperCase());
        l.getStyleClass().add("nav-section");
        return l;
    }

    private static MenuItem item(String text, String accel, Runnable action) {
        MenuItem mi = new MenuItem(text);
        if (accel != null) mi.setAccelerator(KeyCombination.keyCombination(accel));
        mi.setOnAction(e -> action.run());
        return mi;
    }

    private static Button toolButton(String text, String tip, Runnable action) {
        Button b = new Button(text);
        b.setTooltip(new Tooltip(tip));
        b.setOnAction(e -> action.run());
        b.setFocusTraversable(false);
        return b;
    }

    private void installShortcuts(Scene scene) {
        // menu accelerators handle most shortcuts; nothing else needed here yet
    }

    private void zoomUi(int delta) {
        ctx.settings().uiScale = Math.max(100, Math.min(200, ctx.settings().uiScale + delta));
        ctx.settings().save();
        refreshTheme();
    }

    private double lastDivider = 0.74;

    /** Hides the bottom dock (pages that do not use instruments need the height); Ctrl+J brings it back. */
    public void hideDock() {
        if (split.getItems().contains(dock.node())) toggleDock();
    }

    private void toggleDock() {
        if (split.getItems().contains(dock.node())) {
            lastDivider = split.getDividerPositions()[0];
            split.getItems().remove(dock.node());
        } else {
            split.getItems().add(dock.node());
            split.setDividerPositions(lastDivider);
        }
    }

    public void showDock(String tab) {
        if (!split.getItems().contains(dock.node())) toggleDock();
        dock.select(tab);
        // waveforms need room: give the instruments at least ~40 % of the height when they are opened
        if (java.util.Set.of(Dock.LOGIC, Dock.SCOPE, Dock.PLOTS, Dock.SERIAL).contains(tab) && split.getDividerPositions()[0] > 0.6)
            split.setDividerPositions(0.58);
    }

    /** Ctrl/⌘ + digit for the sidebar views (keyboard-only navigation); Settings has no digit. */
    static String goToKey(Nav n) {
        return switch (n) {
            case HOME -> "1"; case COURSE -> "2"; case WORKSPACE -> "3"; case WORKBENCH -> "4"; case CODE -> "5";
            case INSTRUMENTS -> "6"; case COMPARE -> "7"; case ARCHITECTURE -> "8"; case ASSESSMENTS -> "9"; case PROGRESS -> "0";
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
                k + "+K   Command palette", k + "+J   Toggle bottom dock", k + "+Shift+L   Light/dark theme",
                k + "+Shift+=  /  " + k + "+Shift+-   Zoom UI", k + "+Shift+C   Calculator toolbox",
                "F1   How do I…", "F5 / F6 / F10   Run / Pause / Step", k + "+F5   Reset simulation",
                k + "+1 … " + k + "+9, " + k + "+0   Go to Home, Course, Workspace, Workbench, Code, Instruments, Compare, Architecture, Assessments, Progress",
                "Tab / Shift+Tab   Move between controls   ·   Space / Enter   Press the focused button",
                "", "Workbench:", "R   Rotate selected   ·   F   Flip   ·   W   Wire tool   ·   Esc   Select tool",
                "Delete   Remove selection   ·   " + k + "+C / " + k + "+V   Copy / Paste   ·   " + k + "+D   Duplicate",
                "Mouse wheel   Zoom   ·   Middle/right drag or Space+drag   Pan",
                "", "Code editor:", k + "+B   Build   ·   F9   Toggle breakpoint   ·   F11 / Shift+F11   Step into / out"));
    }
}
