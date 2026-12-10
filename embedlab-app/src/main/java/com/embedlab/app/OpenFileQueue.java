package com.embedlab.app;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

/**
 * Files the operating system asks us to open (macOS sends an "open documents" event when a .embl is double-clicked,
 * often before the window exists). They are queued until the window installs its handler, then delivered in order.
 */
public final class OpenFileQueue {
    private OpenFileQueue() {}

    private static final List<Path> pending = new ArrayList<>();
    private static Consumer<Path> handler;

    public static synchronized void offer(Path p) {
        if (p == null) return;
        if (handler != null) handler.accept(p);
        else pending.add(p);
    }

    /** Sets the handler and delivers everything queued so far. */
    public static synchronized void setHandler(Consumer<Path> h) {
        handler = h;
        for (Path p : pending) h.accept(p);
        pending.clear();
    }
}
