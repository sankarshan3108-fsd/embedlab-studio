package com.embedlab.app.ui.practical;

import com.embedlab.app.AppContext;
import com.embedlab.app.session.PracticalSession;
import com.embedlab.app.ui.MainWindow;
import com.embedlab.workspace.model.Practical;

import java.util.ArrayList;
import java.util.List;

/** Shared state for the tabs of one open practical. */
public final class PracticalContext {
    private final AppContext app;
    private final MainWindow window;
    private final PracticalSession session;
    private final PracticalView view;
    private final List<Runnable> disposers = new ArrayList<>();

    PracticalContext(AppContext app, MainWindow window, PracticalSession session, PracticalView view) {
        this.app = app;
        this.window = window;
        this.session = session;
        this.view = view;
    }

    public AppContext app() { return app; }
    public MainWindow window() { return window; }
    public PracticalSession session() { return session; }
    public Practical practical() { return session.practical(); }
    public PracticalView view() { return view; }

    public void changed() { session.markDirty(); }

    public void onDispose(Runnable r) { disposers.add(r); }

    void start() { }

    void dispose() { disposers.forEach(Runnable::run); }
}
