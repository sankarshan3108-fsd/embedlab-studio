package com.embedlab.app.ui;

import javafx.animation.FadeTransition;
import javafx.animation.Interpolator;
import javafx.animation.PauseTransition;
import javafx.animation.SequentialTransition;
import javafx.geometry.Pos;
import javafx.scene.control.Label;
import javafx.scene.layout.HBox;
import javafx.scene.layout.VBox;
import javafx.util.Duration;
import org.kordamp.ikonli.Ikon;

/**
 * Short, non-blocking notifications in the bottom-right corner of the window (instead of console spam or modal
 * dialogs for routine feedback). At most four are shown; each fades out after a few seconds.
 */
public final class Toasts {
    private Toasts() {}

    public enum Kind { INFO, OK, WARN, ERROR }

    private static VBox layer;

    /** The overlay the main window stacks above its content. */
    static VBox layer() {
        if (layer == null) {
            layer = new VBox();
            layer.getStyleClass().add("toast-layer");
            layer.setAlignment(Pos.BOTTOM_RIGHT);
            layer.setPickOnBounds(false);
            layer.setMouseTransparent(false);
        }
        return layer;
    }

    public static void info(String text) { show(Kind.INFO, text); }
    public static void ok(String text) { show(Kind.OK, text); }
    public static void warn(String text) { show(Kind.WARN, text); }
    public static void error(String text) { show(Kind.ERROR, text); }

    public static void show(Kind kind, String text) {
        if (layer == null) return;
        if (!javafx.application.Platform.isFxApplicationThread()) {
            javafx.application.Platform.runLater(() -> show(kind, text));
            return;
        }
        Ikon icon = switch (kind) {
            case INFO -> Icons.INFO;
            case OK -> Icons.OK;
            case WARN -> Icons.ALERT;
            case ERROR -> Icons.ERROR;
        };
        Label l = new Label(text);
        l.setWrapText(true);
        HBox box = new HBox(Icons.of(icon), l);
        box.getStyleClass().addAll("toast", kind.name().toLowerCase(java.util.Locale.ROOT));
        box.setMaxWidth(javafx.scene.layout.Region.USE_PREF_SIZE);
        box.setOnMouseClicked(e -> layer.getChildren().remove(box));
        while (layer.getChildren().size() >= 4) layer.getChildren().remove(0);
        layer.getChildren().add(box);
        boolean motion = !Theme.reduceMotion();
        FadeTransition in = new FadeTransition(Duration.millis(motion ? 160 : 1), box);
        in.setFromValue(0);
        in.setToValue(1);
        in.setInterpolator(Interpolator.EASE_OUT);
        PauseTransition hold = new PauseTransition(Duration.seconds(kind == Kind.ERROR ? 7 : 4));
        FadeTransition out = new FadeTransition(Duration.millis(motion ? 180 : 1), box);
        out.setToValue(0);
        SequentialTransition t = new SequentialTransition(in, hold, out);
        t.setOnFinished(e -> layer.getChildren().remove(box));
        t.play();
    }
}
