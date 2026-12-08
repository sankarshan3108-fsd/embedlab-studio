package com.embedlab.core;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;

/**
 * The single place for OS-specific behaviour. Everything else in EmbedLab uses
 * {@link Path}/{@link Files} and asks this class for well-known folders.
 */
public final class Platform {

    public enum Os { WINDOWS, MAC, LINUX, OTHER }

    private static final Os OS = detect();

    private Platform() {}

    private static Os detect() {
        String n = System.getProperty("os.name", "").toLowerCase(Locale.ROOT);
        if (n.contains("win")) return Os.WINDOWS;
        if (n.contains("mac") || n.contains("darwin")) return Os.MAC;
        if (n.contains("nux") || n.contains("nix")) return Os.LINUX;
        return Os.OTHER;
    }

    public static Os os() { return OS; }
    public static boolean isWindows() { return OS == Os.WINDOWS; }
    public static boolean isMac() { return OS == Os.MAC; }
    public static boolean isLinux() { return OS == Os.LINUX; }

    /** The user's home folder. */
    public static Path home() {
        return Path.of(System.getProperty("user.home"));
    }

    /** Per-user application data: {@code ~/.embedlab}. Overridable with -Dembedlab.home (used by tests). */
    public static Path appDataDir() {
        String override = System.getProperty("embedlab.home");
        Path p = override != null ? Path.of(override) : home().resolve(".embedlab");
        ensureDir(p);
        return p;
    }

    /** The user's Documents folder (falls back to home if none exists). */
    public static Path documentsDir() {
        Path docs = home().resolve("Documents");
        if (Files.isDirectory(docs)) return docs;
        Path oneDrive = home().resolve("OneDrive").resolve("Documents");
        if (isWindows() && Files.isDirectory(oneDrive)) return oneDrive;
        return home();
    }

    /** Default folder for practical files: {@code Documents/EmbedLab}. */
    public static Path defaultPracticalsDir() {
        Path p = documentsDir().resolve("EmbedLab");
        ensureDir(p);
        return p;
    }

    /** Human-readable name of the primary shortcut modifier ("Ctrl" or "Cmd"). */
    public static String shortcutKeyName() {
        return isMac() ? "Cmd" : "Ctrl";
    }

    /**
     * On macOS, double-clicking an associated file sends an "open file" Apple event instead of a command-line
     * argument. Installs a handler for it (no-op on Windows/Linux, where the path arrives as an argument).
     */
    public static void installOpenFileHandler(java.util.function.Consumer<Path> handler) {
        if (!isMac()) return;
        try {
            java.awt.Desktop d = java.awt.Desktop.getDesktop();
            if (d.isSupported(java.awt.Desktop.Action.APP_OPEN_FILE)) {
                d.setOpenFileHandler(e -> e.getFiles().forEach(f -> handler.accept(f.toPath())));
            }
        } catch (Throwable ignored) {
            // headless or unsupported: the command-line path still works
        }
    }

    private static void ensureDir(Path p) {
        try {
            Files.createDirectories(p);
        } catch (Exception ignored) {
            // read-only home etc.: callers handle missing folders gracefully
        }
    }
}
