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

    private static volatile Boolean osDark;

    /**
     * True if the operating system is set to a dark appearance (Windows "apps use dark theme", macOS Dark mode,
     * GNOME "prefer-dark"). Asked once and cached; false when it cannot be determined.
     */
    public static boolean osPrefersDark() {
        Boolean d = osDark;
        if (d == null) osDark = d = queryOsDark();
        return d;
    }

    private static boolean queryOsDark() {
        try {
            return switch (OS) {
                case WINDOWS -> run("reg", "query", "HKCU\\Software\\Microsoft\\Windows\\CurrentVersion\\Themes\\Personalize",
                        "/v", "AppsUseLightTheme").matches("(?s).*AppsUseLightTheme\\s+REG_DWORD\\s+0x0+\\b.*");
                case MAC -> run("defaults", "read", "-g", "AppleInterfaceStyle").trim().equalsIgnoreCase("Dark");
                case LINUX -> {
                    String s = run("gsettings", "get", "org.gnome.desktop.interface", "color-scheme");
                    if (s.contains("dark")) yield true;
                    yield run("gsettings", "get", "org.gnome.desktop.interface", "gtk-theme").toLowerCase(Locale.ROOT).contains("dark");
                }
                default -> false;
            };
        } catch (Exception e) {
            return false;
        }
    }

    private static String run(String... cmd) throws Exception {
        Process p = new ProcessBuilder(cmd).redirectErrorStream(true).start();
        if (!p.waitFor(2, java.util.concurrent.TimeUnit.SECONDS)) { p.destroyForcibly(); return ""; }
        return new String(p.getInputStream().readAllBytes(), java.nio.charset.StandardCharsets.UTF_8);
    }

    private static void ensureDir(Path p) {
        try {
            Files.createDirectories(p);
        } catch (Exception ignored) {
            // read-only home etc.: callers handle missing folders gracefully
        }
    }
}
