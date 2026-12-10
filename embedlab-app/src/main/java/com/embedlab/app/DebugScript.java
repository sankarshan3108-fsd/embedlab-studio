package com.embedlab.app;

import com.embedlab.app.ui.MainWindow;
import com.embedlab.app.ui.views.CourseView;
import com.embedlab.app.ui.views.WorkspaceView;
import javafx.animation.PauseTransition;
import javafx.embed.swing.SwingFXUtils;
import javafx.scene.image.WritableImage;
import javafx.util.Duration;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import javax.imageio.ImageIO;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.function.Consumer;

/**
 * Developer-only UI automation used for smoke checks and screenshots:
 * {@code -Dembedlab.debugScript="nav:COURSE;wait:1500;shot:out.png;exit"}. Not used by students.
 * Steps: nav:NAV · tab:NAME · topic:ID · open:FILE · wait:MS · shot:NAME.png (always saved in target/screenshots) · size:WxH · theme:light|dark · run · pause · exit
 * Extra steps can be registered with {@link #register}.
 */
public final class DebugScript {
    private static final Logger LOG = LoggerFactory.getLogger(DebugScript.class);
    private static final java.util.Map<String, Consumer<String>> EXTRA = new java.util.concurrent.ConcurrentHashMap<>();

    private final AppContext ctx;
    private final MainWindow window;
    private final Deque<String> steps = new ArrayDeque<>();

    public static void register(String name, Consumer<String> action) { EXTRA.put(name, action); }

    DebugScript(AppContext ctx, MainWindow window, String script) {
        this.ctx = ctx;
        this.window = window;
        for (String s : script.split(";")) if (!s.isBlank()) steps.add(s.trim());
    }

    void start() { next(); }

    private void next() {
        String step = steps.poll();
        if (step == null) return;
        int c = step.indexOf(':');
        String cmd = c < 0 ? step : step.substring(0, c);
        String arg = c < 0 ? "" : step.substring(c + 1);
        long delay = 150;
        try {
            switch (cmd) {
                case "nav" -> window.navigate(MainWindow.Nav.valueOf(arg));
                case "tab" -> {
                    var wv = (WorkspaceView) window.view(MainWindow.Nav.WORKSPACE);
                    if (wv.practicalView() != null) wv.practicalView().select(arg);
                }
                case "topic" -> {
                    window.navigate(MainWindow.Nav.COURSE);
                    ((CourseView) window.view(MainWindow.Nav.COURSE)).openTopic(arg);
                }
                case "open" -> window.fileActions().open(Path.of(arg));
                case "wait" -> delay = Long.parseLong(arg);
                case "size" -> {
                    String[] wh = arg.split("x");
                    window.stage().setMaximized(false);
                    window.stage().setWidth(Double.parseDouble(wh[0]));
                    window.stage().setHeight(Double.parseDouble(wh[1]));
                }
                case "theme" -> {
                    ctx.settings().theme = arg;
                    window.refreshTheme();
                }
                case "press" -> {
                    var wv = (WorkspaceView) window.view(MainWindow.Nav.WORKSPACE);
                    if (wv.practicalView() != null) {
                        wv.practicalView().context().sim().post(e -> { e.press(arg, true); e.press(arg, false); });
                    }
                }
                case "select" -> {
                    var wv = (WorkspaceView) window.view(MainWindow.Nav.WORKSPACE);
                    if (wv.practicalView() != null) wv.practicalView().context().focusComponent(arg);
                }
                case "dock" -> window.showDock(arg);
                case "breakpoint" -> {
                    var wv = (WorkspaceView) window.view(MainWindow.Nav.WORKSPACE);
                    int c2 = arg.lastIndexOf(':');
                    if (wv.practicalView() != null && c2 > 0)
                        wv.practicalView().codeTab().toggleBreakpointAt(arg.substring(0, c2), Integer.parseInt(arg.substring(c2 + 1)));
                }
                case "run" -> window.simControls().run();
                case "pause" -> window.simControls().pause();
                case "shot" -> shot(arg);
                case "exit" -> {
                    ctx.session();
                    if (ctx.session() != null) ctx.session().markClean();
                    javafx.application.Platform.exit();
                    return;
                }
                default -> {
                    Consumer<String> extra = EXTRA.get(cmd);
                    if (extra != null) extra.accept(arg);
                    else LOG.warn("Unknown debug step {}", step);
                }
            }
        } catch (Exception e) {
            LOG.error("Debug step failed: " + step, e);
        }
        PauseTransition p = new PauseTransition(Duration.millis(delay));
        p.setOnFinished(e -> next());
        p.play();
    }

    /**
     * Screenshots always go to one fixed folder ({@code -Dembedlab.screenshotDir}, default
     * {@code target/screenshots} under the working directory). Only a plain file name is accepted, so a
     * mistyped or shell-mangled path can never write anywhere else.
     */
    static Path screenshotTarget(String name) {
        String n = name == null ? "" : name.trim();
        if (n.isEmpty() || n.contains("/") || n.contains("\\") || n.contains(":") || n.contains(".."))
            throw new IllegalArgumentException("shot: expects a plain file name like 'home.png', got '" + name + "'");
        if (!n.toLowerCase(java.util.Locale.ROOT).endsWith(".png")) n += ".png";
        String dir = System.getProperty("embedlab.screenshotDir");
        Path base = (dir == null || dir.isBlank() ? Path.of("target", "screenshots") : Path.of(dir)).toAbsolutePath().normalize();
        return base.resolve(n);
    }

    private void shot(String name) {
        try {
            Path target = screenshotTarget(name);
            java.nio.file.Files.createDirectories(target.getParent());
            // a tool window (calculators, RTOS visualizer) in front of the main window is captured instead
            javafx.scene.Scene scene = window.stage().getScene();
            for (javafx.stage.Window w : javafx.stage.Window.getWindows())
                if (w.isShowing() && w instanceof javafx.stage.Stage s && s.getOwner() == window.stage() && s.getScene() != null) scene = s.getScene();
            WritableImage img = scene.snapshot(null);
            java.awt.image.BufferedImage out = SwingFXUtils.fromFXImage(img, null);
            // popups (onboarding tour, menus) are separate windows: paint them on top at their screen position
            javafx.stage.Window base = scene.getWindow();
            for (javafx.stage.Window w : javafx.stage.Window.getWindows())
                if (w.isShowing() && w instanceof javafx.stage.PopupWindow p && p.getScene() != null && base != null) {
                    java.awt.image.BufferedImage pi = SwingFXUtils.fromFXImage(p.getScene().snapshot(null), null);
                    int x = (int) Math.round(p.getX() - base.getX() - scene.getX()), y = (int) Math.round(p.getY() - base.getY() - scene.getY());
                    java.awt.Graphics2D g = out.createGraphics();
                    g.drawImage(pi, x, y, null);
                    g.dispose();
                }
            ImageIO.write(out, "png", target.toFile());
            LOG.info("Snapshot written to {}", target);
        } catch (Exception e) {
            LOG.error("Snapshot failed: " + e.getMessage(), e);
        }
    }
}
