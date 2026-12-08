package com.embedlab.app;

/**
 * Plain main class (does not extend Application) so the app runs from a classpath jar and from jpackage.
 * A file argument (double-clicked .embl) is passed through and opened on start-up.
 */
public final class Launcher {
    private Launcher() {}

    public static void main(String[] args) {
        EmbedLabApp.launchWith(args);
    }
}
