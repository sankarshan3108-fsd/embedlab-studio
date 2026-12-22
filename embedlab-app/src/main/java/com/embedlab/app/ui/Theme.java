package com.embedlab.app.ui;

import atlantafx.base.theme.PrimerDark;
import atlantafx.base.theme.PrimerLight;
import com.embedlab.core.Platform;
import com.embedlab.workspace.settings.AppSettings;
import javafx.application.Application;
import javafx.beans.property.BooleanProperty;
import javafx.beans.property.SimpleBooleanProperty;
import javafx.scene.Parent;
import javafx.scene.Scene;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Paper (light) / Graphite (dark) theme. The colour tokens live in ONE file, {@code theme.css}; this class applies it
 * (with AtlantaFX as the control skin underneath) and parses the same file so canvas drawing uses identical colours.
 * The theme follows the OS by default ("system"), with a manual override in Settings and the status bar.
 */
public final class Theme {
    private Theme() {}

    private static final BooleanProperty DARK = new SimpleBooleanProperty(false);
    private static final double BASE_FONT = 13.0;
    private static final Map<String, String> PAPER = new HashMap<>(), GRAPHITE = new HashMap<>();
    private static boolean reduceMotion;

    private static final Pattern TOKEN = Pattern.compile("-el-([a-z0-9-]+)\\s*:\\s*([^;]+);");

    static { loadTokens(); }

    public static BooleanProperty darkProperty() { return DARK; }
    public static boolean isDark() { return DARK.get(); }
    public static boolean reduceMotion() { return reduceMotion; }

    /** Resolves the "system" setting against the OS appearance. */
    public static boolean wantsDark(AppSettings s) {
        if ("dark".equalsIgnoreCase(s.theme)) return true;
        if ("light".equalsIgnoreCase(s.theme)) return false;
        return Platform.osPrefersDark();
    }

    private static AppSettings current = new AppSettings();

    /** Style any extra scene (dialog, tool window) with the last applied settings. */
    public static void style(Scene scene) { install(scene, current); }

    public static void apply(AppSettings s) {
        current = s;
        boolean dark = wantsDark(s);
        reduceMotion = s.reduceMotion;
        Application.setUserAgentStylesheet(dark ? new PrimerDark().getUserAgentStylesheet()
                : new PrimerLight().getUserAgentStylesheet());
        DARK.set(dark);
    }

    public static void install(Scene scene, AppSettings s) {
        for (String f : new String[]{"theme.css", "app.css"}) {
            String css = Theme.class.getResource("/com/embedlab/app/" + f).toExternalForm();
            if (!scene.getStylesheets().contains(css)) scene.getStylesheets().add(css);
        }
        applyScale(scene.getRoot(), s);
        applyDarkClass(scene.getRoot());
        applyDensity(scene.getRoot(), s);
    }

    /** Style a secondary window (dialog, tool window) like the main window. */
    public static void style(Scene scene, AppSettings s) { install(scene, s); }

    /** Popups have their own scene: give it the stylesheets and the theme class too. */
    public static void stylePopup(javafx.stage.PopupWindow p, AppSettings s) {
        if (p.getScene() != null) install(p.getScene(), s);
    }

    public static void applyScale(Parent root, AppSettings s) {
        int scale = Math.max(100, Math.min(200, s.uiScale));
        root.setStyle("-fx-font-size: " + (BASE_FONT * scale / 100.0) + "px;");
    }

    public static void applyDarkClass(Parent root) {
        root.getStyleClass().remove("theme-dark");
        if (isDark()) root.getStyleClass().add("theme-dark");
    }

    public static void applyDensity(Parent root, AppSettings s) {
        root.getStyleClass().remove("density-comfortable");
        if ("comfortable".equalsIgnoreCase(s.density)) root.getStyleClass().add("density-comfortable");
    }

    // ------------------------------------------------------------------ tokens for canvas drawing

    /** Value of a token ("canvas", "wire-high"…) in the current theme, e.g. "#FBFAF6". */
    public static String c(String token) { return token(isDark(), token); }

    public static String token(boolean dark, String token) {
        String v = (dark ? GRAPHITE : PAPER).get(token);
        if (v == null && dark) v = PAPER.get(token);
        return v == null ? "#FF00FF" : v;
    }

    /** All -el-* tokens of one palette (for the contrast test). */
    public static Map<String, String> tokens(boolean dark) { return Map.copyOf(dark ? GRAPHITE : PAPER); }

    public static String fg() { return c("text"); }
    public static String bg() { return c("canvas"); }
    public static String grid() { return c("grid"); }
    public static String gridMajor() { return c("grid-major"); }
    public static String accent() { return c("accent"); }
    public static String muted() { return c("text-muted"); }

    private static void loadTokens() {
        try (InputStream in = Theme.class.getResourceAsStream("/com/embedlab/app/theme.css")) {
            String css = new String(in.readAllBytes(), StandardCharsets.UTF_8).replaceAll("(?s)/\\*.*?\\*/", "");
            parseBlock(css, "\\.root\\s*\\{", PAPER);
            parseBlock(css, "\\.root\\.theme-dark\\s*\\{", GRAPHITE);
        } catch (Exception e) {
            throw new IllegalStateException("theme.css is missing or unreadable", e);
        }
    }


    private static void parseBlock(String css, String header, Map<String, String> out) {
        Matcher h = Pattern.compile(header).matcher(css);
        if (!h.find()) return;
        int end = css.indexOf('}', h.end());
        Matcher m = TOKEN.matcher(css.substring(h.end(), end));
        while (m.find()) out.put(m.group(1), m.group(2).trim());
    }
}
