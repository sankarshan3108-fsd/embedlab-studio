package com.embedlab.app.ui;

import javafx.scene.control.Alert;
import javafx.scene.control.ButtonBar;
import javafx.scene.control.ButtonType;
import javafx.scene.control.Label;
import javafx.scene.control.TextArea;
import javafx.scene.control.TextInputDialog;
import javafx.scene.layout.VBox;
import javafx.stage.Window;

import java.util.Optional;

/** Small helpers for plain-English dialogs. */
public final class Dialogs {
    private Dialogs() {}

    private static Window owner;

    public static void setOwner(Window w) { owner = w; }
    public static Window owner() { return owner; }

    public static void info(String title, String message) {
        Alert a = new Alert(Alert.AlertType.INFORMATION, message, ButtonType.OK);
        prepare(a, title);
        a.showAndWait();
    }

    /** Information that does not block the caller (window stays open until the user closes it). */
    public static void notice(String title, String message) {
        Alert a = new Alert(Alert.AlertType.INFORMATION, message, ButtonType.OK);
        prepare(a, title);
        a.initModality(javafx.stage.Modality.NONE);
        a.show();
    }

    public static void error(String title, String message) {
        Alert a = new Alert(Alert.AlertType.ERROR, message, ButtonType.OK);
        prepare(a, title);
        a.showAndWait();
    }

    /** Error with expandable technical details. */
    public static void error(String title, String message, Throwable t) {
        Alert a = new Alert(Alert.AlertType.ERROR, message, ButtonType.OK);
        prepare(a, title);
        if (t != null) {
            java.io.StringWriter sw = new java.io.StringWriter();
            t.printStackTrace(new java.io.PrintWriter(sw));
            TextArea ta = new TextArea(sw.toString());
            ta.setEditable(false);
            ta.setPrefRowCount(10);
            a.getDialogPane().setExpandableContent(new VBox(new Label("Technical details:"), ta));
        }
        a.showAndWait();
    }

    public static boolean confirm(String title, String message) {
        Alert a = new Alert(Alert.AlertType.CONFIRMATION, message, ButtonType.OK, ButtonType.CANCEL);
        prepare(a, title);
        return a.showAndWait().filter(b -> b == ButtonType.OK).isPresent();
    }

    public enum SaveChoice { SAVE, DISCARD, CANCEL }

    public static SaveChoice askSave(String name) {
        ButtonType save = new ButtonType("Save", ButtonBar.ButtonData.YES);
        ButtonType discard = new ButtonType("Don't save", ButtonBar.ButtonData.NO);
        ButtonType cancel = new ButtonType("Cancel", ButtonBar.ButtonData.CANCEL_CLOSE);
        Alert a = new Alert(Alert.AlertType.WARNING,
                "\"" + name + "\" has unsaved changes. Save them before continuing?", save, discard, cancel);
        prepare(a, "Unsaved changes");
        Optional<ButtonType> r = a.showAndWait();
        if (r.isEmpty() || r.get() == cancel) return SaveChoice.CANCEL;
        return r.get() == save ? SaveChoice.SAVE : SaveChoice.DISCARD;
    }

    public static Optional<String> prompt(String title, String header, String initial) {
        TextInputDialog d = new TextInputDialog(initial);
        d.setTitle(title);
        d.setHeaderText(header);
        if (owner != null) d.initOwner(owner);
        Theme.style(d.getDialogPane().getScene());
        return d.showAndWait().map(String::trim);
    }

    private static void prepare(Alert a, String title) {
        a.setTitle(title);
        a.setHeaderText(title);
        if (owner != null) a.initOwner(owner);
        a.getDialogPane().setMinWidth(420);
        Theme.style(a.getDialogPane().getScene());
        a.setResizable(true);
    }
}
