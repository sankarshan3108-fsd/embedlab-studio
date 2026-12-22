package com.embedlab.app.ui.help;

import com.embedlab.app.AppContext;
import com.embedlab.app.ui.MainWindow;
import com.embedlab.core.Platform;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.stage.Popup;

import java.util.List;

/**
 * Onboarding tour: a card in the corner of the main window that walks through the main areas, navigating to each one.
 * Shown on the first start; Help → Onboarding Tour shows it again.
 */
public final class Tour {

    /** One stop of the tour: where to go (a help target, see {@link HowDoI#go}) and what to say. */
    public record Step(String title, String text, String go) {}

    public static List<Step> steps() {
        String k = Platform.shortcutKeyName();
        return List.of(
                new Step("1 / Lab Manual",
                        "The 15 experiments of 25CS211, Modules I–V. Each guide has the reference circuit, Static and Dynamic code, "
                                + "expected outcome, troubleshooting and viva questions. Everything is SIMULATED — not real hardware.", "LAB_MANUAL"),
                new Step("2 / Your practical",
                        "\"New practical for this experiment\" opens a blank workspace with the right board. You build the circuit "
                                + "yourself; \"Check my circuit\" tells you what is missing. Practicals are .embl files you save anywhere.", "WORKSPACE"),
                new Step("3 / Workbench and code",
                        "Drag parts from the palette, drag between pins to wire. In Code, switch between the Static and Dynamic "
                                + "program and press Run (F5). Wires show HIGH solid and LOW dashed.", "WORKBENCH"),
                new Step("4 / Instruments",
                        "Serial Monitor, Logic Analyzer, Oscilloscope and Plots live in the instrument dock (" + k + "+J). "
                                + "Captures go to Graphs and into your record.", "dock:Serial Monitor"),
                new Step("5 / Record and settings",
                        "The Record tab fills the OBCFC practicum format for you to edit and export as PDF. Put your name and "
                                + "register number in Settings — they appear on every record.", "SETTINGS"));
    }

    private final AppContext ctx;
    private final MainWindow window;
    private final Popup popup = new Popup();
    private final Label counter = new Label(), title = new Label(), text = new Label();
    private final Button back = new Button("Back"), next = new Button("Next"), skip = new Button("Skip tour");
    private final List<Step> steps = steps();
    private int index;

    public static void start(AppContext ctx, MainWindow window) { new Tour(ctx, window).show(0); }

    private Tour(AppContext ctx, MainWindow window) {
        this.ctx = ctx;
        this.window = window;
        title.getStyleClass().add("tour-title");
        title.setWrapText(true);
        text.setWrapText(true);
        counter.getStyleClass().addAll("eyebrow");
        back.setOnAction(e -> show(index - 1));
        next.setOnAction(e -> { if (index == steps.size() - 1) finish(); else show(index + 1); });
        skip.setOnAction(e -> finish());
        next.setDefaultButton(true);
        Region sp = new Region();
        HBox.setHgrow(sp, Priority.ALWAYS);
        HBox buttons = new HBox(8, skip, sp, back, next);
        buttons.setAlignment(Pos.CENTER_LEFT);
        VBox card = new VBox(10, counter, title, text, buttons);
        card.setPadding(new Insets(16));
        card.setPrefWidth(400);
        card.getStyleClass().add("tour-card");
        card.setStyle("-fx-font-size: " + Math.max(13, 13 * ctx.settings().uiScale / 100.0) + "px;");
        popup.getContent().add(card);
        popup.setAutoHide(false);
        com.embedlab.app.DebugScript.register("tour", a -> { if (a.equals("next")) next.fire(); else if (a.equals("skip")) skip.fire(); });
    }

    private void show(int i) {
        index = Math.max(0, Math.min(steps.size() - 1, i));
        Step s = steps.get(index);
        counter.setText("FIRST-RUN TOUR");
        title.setText(s.title());
        text.setText(s.text());
        back.setDisable(index == 0);
        next.setText(index == steps.size() - 1 ? "Finish" : "Next");
        HowDoI.go(ctx, window, s.go());
        var st = window.stage();
        double w = 432, h = popup.isShowing() ? popup.getHeight() : 230;
        if (!popup.isShowing()) { popup.show(st); com.embedlab.app.ui.Theme.stylePopup(popup, ctx.settings()); }
        popup.setX(st.getX() + st.getWidth() - w - 24);
        popup.setY(st.getY() + st.getHeight() - Math.max(h, popup.getHeight()) - 40);
    }

    private void finish() {
        popup.hide();
        ctx.settings().onboardingDone = true;
        ctx.settings().save();
        window.navigate(MainWindow.Nav.HOME);
    }
}
