package com.embedlab.app.ui;

import javafx.scene.control.ButtonBase;
import javafx.scene.control.Labeled;
import org.kordamp.ikonli.Ikon;
import org.kordamp.ikonli.feather.Feather;
import org.kordamp.ikonli.javafx.FontIcon;

/**
 * The one icon set of the app: Feather line icons (24 px grid, 2 px stroke — Lucide is the Feather fork), via Ikonli.
 * Icons take their colour from CSS ({@code -fx-icon-color}), so they follow the theme automatically.
 */
public final class Icons {
    private Icons() {}

    public static final int SMALL = 14, NORMAL = 16, LARGE = 20, HUGE = 40;

    public static FontIcon of(Ikon ikon) { return of(ikon, NORMAL); }

    public static FontIcon of(Ikon ikon, int size) {
        FontIcon i = new FontIcon(ikon);
        i.setIconSize(size);
        return i;
    }

    /** Puts an icon on a button/label; returns it for chaining. */
    public static <T extends Labeled> T on(T l, Ikon ikon) {
        l.setGraphic(of(ikon));
        return l;
    }

    /** Icon-only button with tooltip and accessible name. */
    public static <T extends ButtonBase> T iconOnly(T b, Ikon ikon, String name) {
        b.setGraphic(of(ikon));
        b.setText(null);
        b.setAccessibleText(name);
        b.setTooltip(new javafx.scene.control.Tooltip(name));
        return b;
    }

    // names used across the app, so every screen picks the same glyph for the same idea
    public static final Feather HOME = Feather.HOME, LAB_MANUAL = Feather.BOOK_OPEN, WORKSPACE = Feather.LAYERS,
            COURSE = Feather.BOOK, PROGRESS = Feather.BAR_CHART_2, SETTINGS = Feather.SETTINGS,
            RUN = Feather.PLAY, PAUSE = Feather.PAUSE, STEP = Feather.SKIP_FORWARD, RESET = Feather.ROTATE_CCW,
            POWER = Feather.POWER, NEW = Feather.PLUS, OPEN = Feather.FOLDER, SAVE = Feather.SAVE,
            SEARCH = Feather.SEARCH, SUN = Feather.SUN, MOON = Feather.MOON, ALERT = Feather.ALERT_TRIANGLE,
            ERROR = Feather.X_OCTAGON, INFO = Feather.INFO, OK = Feather.CHECK_CIRCLE, CHIP = Feather.CPU,
            CHECK = Feather.CHECK_SQUARE, COPY = Feather.COPY, EXPORT = Feather.DOWNLOAD, FILE = Feather.FILE_TEXT,
            WAVE = Feather.ACTIVITY, TERMINAL = Feather.TERMINAL, CODE = Feather.CODE, CIRCUIT = Feather.GRID,
            CLOCK = Feather.CLOCK, WIFI = Feather.WIFI, CLOSE = Feather.X, CHEVRON_RIGHT = Feather.CHEVRON_RIGHT,
            HELP = Feather.HELP_CIRCLE, EXTERNAL = Feather.EXTERNAL_LINK, PRINTER = Feather.PRINTER,
            ZAP = Feather.ZAP, SLIDERS = Feather.SLIDERS, TRASH = Feather.TRASH_2, EDIT = Feather.EDIT_3, SEND = Feather.SEND,
            WIFI_OFF = Feather.WIFI_OFF;
}
