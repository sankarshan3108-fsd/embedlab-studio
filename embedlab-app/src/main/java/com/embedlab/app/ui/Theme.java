package com.embedlab.app.ui;

import atlantafx.base.theme.PrimerDark;
import atlantafx.base.theme.PrimerLight;
import com.embedlab.workspace.settings.AppSettings;
import javafx.application.Application;
import javafx.beans.property.BooleanProperty;
import javafx.beans.property.SimpleBooleanProperty;
import javafx.scene.Parent;
import javafx.scene.Scene;

/** Light/dark theme (AtlantaFX Primer) plus app stylesheet and UI scaling (100–200 %). */
public final class Theme {
    private Theme() {}

    private static final BooleanProperty DARK = new SimpleBooleanProperty(false);
    private static final double BASE_FONT = 13.0;

    public static BooleanProperty darkProperty() { return DARK; }
    public static boolean isDark() { return DARK.get(); }

    public static void apply(AppSettings s) {
        boolean dark = "dark".equalsIgnoreCase(s.theme);
        Application.setUserAgentStylesheet(dark ? new PrimerDark().getUserAgentStylesheet()
                : new PrimerLight().getUserAgentStylesheet());
        DARK.set(dark);
    }

    public static void install(Scene scene, AppSettings s) {
        String css = Theme.class.getResource("/com/embedlab/app/app.css").toExternalForm();
        if (!scene.getStylesheets().contains(css)) scene.getStylesheets().add(css);
        applyScale(scene.getRoot(), s);
        applyDarkClass(scene.getRoot());
    }

    public static void applyScale(Parent root, AppSettings s) {
        int scale = Math.max(100, Math.min(200, s.uiScale));
        root.setStyle("-fx-font-size: " + (BASE_FONT * scale / 100.0) + "px;");
    }

    public static void applyDarkClass(Parent root) {
        root.getStyleClass().remove("theme-dark");
        if (isDark()) root.getStyleClass().add("theme-dark");
    }

    /** Colours for canvas drawing (schematic, instruments) that follow the theme. */
    public static String fg() { return isDark() ? "#E6EDF3" : "#1F2328"; }
    public static String bg() { return isDark() ? "#0D1117" : "#FFFFFF"; }
    public static String grid() { return isDark() ? "#30363D" : "#E5E7EB"; }
    public static String accent() { return isDark() ? "#58A6FF" : "#0969DA"; }
    public static String muted() { return isDark() ? "#8B949E" : "#656D76"; }
}
