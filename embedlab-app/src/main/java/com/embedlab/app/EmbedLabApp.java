package com.embedlab.app;

import com.embedlab.app.ui.MainWindow;
import com.embedlab.app.ui.Theme;
import com.embedlab.core.Platform;
import javafx.application.Application;
import javafx.scene.text.Font;
import javafx.stage.Stage;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

/** JavaFX application entry. */
public class EmbedLabApp extends Application {
    private static final Logger LOG = LoggerFactory.getLogger(EmbedLabApp.class);

    private static String[] startArgs = new String[0];

    static void launchWith(String[] args) {
        startArgs = args == null ? new String[0] : args;
        launch(EmbedLabApp.class, startArgs);
    }

    @Override
    public void start(Stage stage) {
        Thread.setDefaultUncaughtExceptionHandler((t, e) -> LOG.error("Uncaught exception on " + t.getName(), e));
        loadFonts();
        AppContext ctx = new AppContext(getHostServices());
        Theme.apply(ctx.settings());
        MainWindow window = new MainWindow(ctx, stage);
        window.show();

        Path toOpen = fileArgument(getParameters().getRaw());
        String debug = System.getProperty("embedlab.debugScript");
        // documents macOS sent before or after start-up (queued by Launcher) open once the window is ready
        javafx.application.Platform.runLater(() -> javafx.application.Platform.runLater(() ->
                OpenFileQueue.setHandler(p -> javafx.application.Platform.runLater(() -> window.fileActions().open(p)))));
        if (debug != null && !debug.isBlank()) {
            ctx.settings().onboardingDone = true;
            javafx.application.Platform.runLater(() -> {
                if (toOpen != null) window.fileActions().open(toOpen);
                new DebugScript(ctx, window, debug).start();
            });
        } else {
            javafx.application.Platform.runLater(() -> window.afterShown(toOpen));
        }
    }

    @Override
    public void stop() {
        AppContext.shutdownHooks().forEach(Runnable::run);
    }

    private static Path fileArgument(List<String> raw) {
        for (String a : raw) {
            if (a.startsWith("-")) continue;
            try {
                Path p = Path.of(a);
                if (Files.isRegularFile(p)) return p;
            } catch (Exception ignored) { /* not a path */ }
        }
        return null;
    }

    private static void loadFonts() {
        for (String f : new String[]{"IBMPlexSans-Regular.ttf", "IBMPlexSans-Medium.ttf", "IBMPlexSans-SemiBold.ttf", "IBMPlexSans-Italic.ttf",
                "IBMPlexMono-Regular.ttf", "IBMPlexMono-Medium.ttf", "IBMPlexMono-SemiBold.ttf"}) {
            try (var in = EmbedLabApp.class.getResourceAsStream("/com/embedlab/fonts/" + f)) {
                if (in != null) Font.loadFont(in, 13);
            } catch (Exception e) {
                LOG.warn("Could not load bundled font {}", f);
            }
        }
    }
}
