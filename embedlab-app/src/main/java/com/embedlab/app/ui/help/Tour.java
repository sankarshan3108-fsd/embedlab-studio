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
                new Step("Welcome to EmbedLab Studio",
                        "An open practical workspace for embedded systems: build circuits, program the VMCU (Embedded C), 8051 or RV32I "
                                + "(assembly), measure with virtual instruments and write your lab record. Everything is SIMULATED — not real hardware.", "HOME"),
                new Step("Course", "Eleven modules with explanations, worked examples, quick checks, viva questions and comparison tables. "
                        + "\"Try it in Workspace\" and \"Open this example\" start a practical from a topic.", "COURSE"),
                new Step("Your practicals", "Create a practical with File → New Practical (" + k + "+N) or start from File → Open Example "
                        + "Practical. A practical is one .embl file with circuit, code, graphs and record.", "WORKSPACE"),
                new Step("Workbench", "Drag parts from the palette, drag between pins to wire them, and press ✓ Check (ERC) to find mistakes. "
                        + "Run ▶ (F5) starts the simulation; wires show HIGH/LOW in colour.", "WORKBENCH"),
                new Step("Code and debugging", "Write C or assembly, Build (" + k + "+B), set breakpoints and step. Registers, memory "
                        + "and the CPU pipeline are in the bottom dock.", "CODE"),
                new Step("Instruments", "Serial Monitor, Logic Analyzer with protocol decoders, Oscilloscope and Plots live in the bottom "
                        + "dock (" + k + "+J shows or hides it). Add captures to Graphs for your record.", "dock:Logic Analyzer"),
                new Step("Look inside the chips", "The Architecture Explorer shows how the three boards are built, follows instructions "
                        + "through them and runs RV32I code in a pipeline lab.", "ARCHITECTURE"),
                new Step("Test yourself", "Module tests, a timed mock exam and viva practice. The Progress page shows completed topics, "
                        + "scores and weak areas.", "ASSESSMENTS"),
                new Step("Tools and help", "Tools → Calculator Toolbox (" + k + "+Shift+C) and RTOS Scheduler Visualizer. Press F1 for "
                        + "\"How do I…\". Put your name and register number in Settings — they appear on your PDF record.", "SETTINGS"));
    }

    private final AppContext ctx;
    private final MainWindow window;
    private final Popup popup = new Popup();
    private final Label counter = new Label(), title = new Label(), text = new Label();
    private final Button back = new Button("◀ Back"), next = new Button("Next ▶"), skip = new Button("Skip tour");
    private final List<Step> steps = steps();
    private int index;

    public static void start(AppContext ctx, MainWindow window) { new Tour(ctx, window).show(0); }

    private Tour(AppContext ctx, MainWindow window) {
        this.ctx = ctx;
        this.window = window;
        title.setStyle("-fx-font-size: 1.25em; -fx-font-weight: bold;");
        title.setWrapText(true);
        text.setWrapText(true);
        counter.setStyle("-fx-opacity: 0.7;");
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
        card.setStyle("-fx-background-color: -color-bg-default; -fx-border-color: -color-accent-emphasis; -fx-border-width: 2; "
                + "-fx-border-radius: 12; -fx-background-radius: 12; -fx-effect: dropshadow(gaussian, rgba(0,0,0,0.35), 18, 0.2, 0, 4); "
                + "-fx-font-size: " + Math.max(13, 13 * ctx.settings().uiScale / 100.0) + "px;");
        popup.getContent().add(card);
        popup.setAutoHide(false);
        com.embedlab.app.DebugScript.register("tour", a -> { if (a.equals("next")) next.fire(); else if (a.equals("skip")) skip.fire(); });
    }

    private void show(int i) {
        index = Math.max(0, Math.min(steps.size() - 1, i));
        Step s = steps.get(index);
        counter.setText("Tour " + (index + 1) + " / " + steps.size());
        title.setText(s.title());
        text.setText(s.text());
        back.setDisable(index == 0);
        next.setText(index == steps.size() - 1 ? "Finish" : "Next ▶");
        HowDoI.go(ctx, window, s.go());
        var st = window.stage();
        double w = 432, h = popup.isShowing() ? popup.getHeight() : 230;
        if (!popup.isShowing()) popup.show(st);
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
