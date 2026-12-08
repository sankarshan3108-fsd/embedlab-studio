package com.embedlab.app.ui.practical;

import com.embedlab.app.AppContext;
import com.embedlab.app.session.PracticalSession;
import com.embedlab.app.ui.MainWindow;
import com.embedlab.circuit.registry.ComponentRegistry;
import com.embedlab.workspace.model.Practical;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

/** Shared state for the tabs of one open practical. */
public final class PracticalContext {
    private final AppContext app;
    private final MainWindow window;
    private final PracticalSession session;
    private final PracticalView view;
    private final SimulationController sim;
    private final List<Runnable> disposers = new ArrayList<>();
    private Consumer<String> componentFocuser = id -> {};

    PracticalContext(AppContext app, MainWindow window, PracticalSession session, PracticalView view) {
        this.app = app;
        this.window = window;
        this.session = session;
        this.view = view;
        this.sim = new SimulationController(this);
    }

    public AppContext app() { return app; }
    public MainWindow window() { return window; }
    public PracticalSession session() { return session; }
    public Practical practical() { return session.practical(); }
    public PracticalView view() { return view; }
    public SimulationController sim() { return sim; }
    public ComponentRegistry registry() { return app.registry(); }

    public void changed() { session.markDirty(); }

    public void onDispose(Runnable r) { disposers.add(r); }

    /** Show the Circuit tab with the given component selected (used by console/ERC links). */
    public void focusComponent(String id) {
        window.navigate(MainWindow.Nav.WORKBENCH);
        componentFocuser.accept(id);
    }

    public void setComponentFocuser(Consumer<String> c) { componentFocuser = c; }

    void start() {
        window.simControls().setHandler(sim);
        sim.refreshDock();
    }

    void dispose() {
        sim.dispose();
        if (window.simControls().handler() == sim) window.simControls().setHandler(null);
        window.simControls().simTimeProperty().set(0);
        window.dock().updateContext(com.embedlab.app.ui.Dock.Context.NONE);
        disposers.forEach(Runnable::run);
    }
}
