package com.embedlab.app;

import com.embedlab.app.session.PracticalSession;
import com.embedlab.assess.progress.ProgressStore;
import com.embedlab.circuit.registry.ComponentRegistry;
import com.embedlab.content.ContentRepository;
import com.embedlab.workspace.io.RecentFiles;
import com.embedlab.workspace.io.RecoveryStore;
import com.embedlab.workspace.settings.AppSettings;
import javafx.application.HostServices;
import javafx.beans.property.ObjectProperty;
import javafx.beans.property.SimpleObjectProperty;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;

/** Application-wide services shared by all views. Created once on the FX thread. */
public final class AppContext {

    public enum ConsoleLevel { INFO, WARN, ERROR }

    public record ConsoleMessage(long time, ConsoleLevel level, String source, String text, Runnable onClick) {}

    private static final List<Runnable> SHUTDOWN = new CopyOnWriteArrayList<>();

    private final HostServices hostServices;
    private final AppSettings settings;
    private final ContentRepository content;
    private final ProgressStore progress;
    private final RecentFiles recent;
    private final RecoveryStore recovery;
    private final ComponentRegistry registry;
    private final ObjectProperty<PracticalSession> session = new SimpleObjectProperty<>();
    private final List<Consumer<ConsoleMessage>> consoleListeners = new CopyOnWriteArrayList<>();

    AppContext(HostServices hostServices) {
        this.hostServices = hostServices;
        this.settings = AppSettings.load();
        this.content = new ContentRepository();
        this.progress = new ProgressStore();
        this.recent = new RecentFiles();
        this.recovery = new RecoveryStore();
        this.registry = ComponentRegistry.loadDefault();
        for (String problem : content.problems()) console(ConsoleLevel.WARN, "Content", problem);
    }

    public static List<Runnable> shutdownHooks() { return SHUTDOWN; }
    public static void onShutdown(Runnable r) { SHUTDOWN.add(r); }

    public HostServices hostServices() { return hostServices; }
    public AppSettings settings() { return settings; }
    public ContentRepository content() { return content; }
    public ProgressStore progress() { return progress; }
    public RecentFiles recent() { return recent; }
    public RecoveryStore recovery() { return recovery; }
    public ComponentRegistry registry() { return registry; }

    public ObjectProperty<PracticalSession> sessionProperty() { return session; }
    public PracticalSession session() { return session.get(); }

    public void console(ConsoleLevel level, String source, String text) { console(level, source, text, null); }

    public void console(ConsoleLevel level, String source, String text, Runnable onClick) {
        ConsoleMessage m = new ConsoleMessage(System.currentTimeMillis(), level, source, text, onClick);
        for (Consumer<ConsoleMessage> l : consoleListeners) l.accept(m);
    }

    public void addConsoleListener(Consumer<ConsoleMessage> l) { consoleListeners.add(l); }
}
