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

    public static void init(AppContext ctx, MainWindow w) { /* reserved for feature registration */ }

    public static void onThemeChanged(Runnable r) { THEME_LISTENERS.add(r); }
    public static void themeChanged() { THEME_LISTENERS.forEach(Runnable::run); }

    public static View architectureView(AppContext ctx, MainWindow w) {
        return new PlaceholderView("Architecture Explorer", "Platform block diagrams and comparison tables.");
    }

    public static View assessmentsView(AppContext ctx, MainWindow w) {
        return new PlaceholderView("Assessments", "Quizzes, module tests, mock exam and viva practice.");
    }

    public static View progressView(AppContext ctx, MainWindow w) {
        return new PlaceholderView("Progress", "Module completion, weak topics and recent activity.");
    }

    public static void calculators(AppContext ctx, MainWindow w) {
        Dialogs.info("Calculator Toolbox", "The calculator toolbox is not available yet.");
    }

    public static void rtosVisualizer(AppContext ctx, MainWindow w) {
        Dialogs.info("RTOS Scheduler Visualizer", "The scheduler visualizer is not available yet.");
    }

    public static void howDoI(AppContext ctx, MainWindow w) {
        Dialogs.info("How do I…", "Help topics are not available yet.");
    }

    public static void startTour(AppContext ctx, MainWindow w) { /* onboarding tour added in a later phase */ }

    public static void exportPracticalFolder(AppContext ctx, MainWindow w) {
        Dialogs.info("Export Practical Folder", "Export is not available yet.");
    }
}
