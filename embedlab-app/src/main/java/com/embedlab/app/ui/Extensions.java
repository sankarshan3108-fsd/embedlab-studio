package com.embedlab.app.ui;

import com.embedlab.app.AppContext;
import com.embedlab.app.ui.views.PlaceholderView;

import java.util.ArrayList;
import java.util.List;

/**
 * Entry points for features that open from menus and the sidebar (architecture explorer, assessments,
 * calculators, tour...). Centralised so the shell does not depend on every feature's internals.
 */
public final class Extensions {
    private Extensions() {}

    private static final List<Runnable> THEME_LISTENERS = new ArrayList<>();

    public static void init(AppContext ctx, MainWindow w) {
        // UI-check scripts: tool:calc | tool:rtos opens a tool window
        com.embedlab.app.DebugScript.register("tool", arg -> {
            if (arg.equals("calc")) calculators(ctx, w);
            else if (arg.equals("rtos")) rtosVisualizer(ctx, w);
            else if (arg.equals("tour")) startTour(ctx, w);
            else if (arg.startsWith("scale=")) { ctx.settings().uiScale = Integer.parseInt(arg.substring(6)); w.refreshTheme(); }
            else if (arg.equals("help")) howDoI(ctx, w);
            else if (arg.startsWith("example=")) com.embedlab.app.ui.tools.ExamplePicker.open(ctx, w, arg.substring(8), false);
        });
    }

    public static void onThemeChanged(Runnable r) { THEME_LISTENERS.add(r); }
    public static void themeChanged() { THEME_LISTENERS.forEach(Runnable::run); }

    public static View architectureView(AppContext ctx, MainWindow w) {
        return new com.embedlab.app.ui.explorer.ArchitectureView(ctx, w);
    }

    public static View assessmentsView(AppContext ctx, MainWindow w) {
        return new com.embedlab.app.ui.assess.AssessmentsView(ctx, w);
    }

    public static View progressView(AppContext ctx, MainWindow w) {
        return new com.embedlab.app.ui.assess.ProgressView(ctx, w);
    }

    public static void calculators(AppContext ctx, MainWindow w) {
        com.embedlab.app.ui.tools.CalculatorToolbox.show(ctx, w);
    }

    public static void rtosVisualizer(AppContext ctx, MainWindow w) {
        com.embedlab.app.ui.tools.RtosVisualizer.show(ctx, w);
    }

    public static void howDoI(AppContext ctx, MainWindow w) {
        com.embedlab.app.ui.help.HowDoI.show(ctx, w);
    }

    public static void startTour(AppContext ctx, MainWindow w) { com.embedlab.app.ui.help.Tour.start(ctx, w); }

    public static void exportPracticalFolder(AppContext ctx, MainWindow w) {
        Dialogs.info("Export Practical Folder", "Export is not available yet.");
    }
}
