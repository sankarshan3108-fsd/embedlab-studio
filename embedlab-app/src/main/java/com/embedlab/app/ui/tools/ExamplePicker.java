package com.embedlab.app.ui.tools;

import com.embedlab.app.AppContext;
import com.embedlab.app.ui.Dialogs;
import com.embedlab.app.ui.MainWindow;
import com.embedlab.workspace.examples.Examples;
import com.embedlab.workspace.model.LabRecord;
import com.embedlab.workspace.model.Practical;
import javafx.geometry.Insets;
import javafx.scene.control.ButtonType;
import javafx.scene.control.Dialog;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.control.ListView;
import javafx.scene.layout.VBox;

/** File → Open Example Practical…, and the "Open this example" buttons on topic pages. */
public final class ExamplePicker {
    private static final ButtonType OPEN = new ButtonType("Open", javafx.scene.control.ButtonBar.ButtonData.OK_DONE);
    private ExamplePicker() {}

    /** Opens example {@code id} as a new unsaved practical and tells the student what to try. */
    public static void open(AppContext ctx, MainWindow window, String id) { open(ctx, window, id, true); }

    public static void open(AppContext ctx, MainWindow window, String id, boolean showHint) {
        Examples.Example x = Examples.byId(id);
        Practical p = x.create(ctx.registry());
        LabRecord.Section notes = new LabRecord.Section(LabRecord.Kind.CUSTOM);
        notes.title = "Things to try";
        notes.text = x.tryThis();
        notes.enabled = false;                    // a hint for the student, not part of the printed record
        p.record.sections.add(notes);
        window.fileActions().openUnsaved(p);
        window.navigate(MainWindow.Nav.WORKBENCH);
        if (showHint) Dialogs.info(x.title(), x.summary() + "\n\nThings to try: " + x.tryThis()
                + "\n\nThis is your own copy — change anything and save it under a new name. SIMULATED — not real hardware.");
    }

    /** Lets the student choose an example. */
    public static void choose(AppContext ctx, MainWindow window) {
        ListView<Examples.Example> list = new ListView<>();
        list.getItems().setAll(Examples.all());
        list.setPrefSize(560, 380);
        list.setCellFactory(v -> new ListCell<>() {
            @Override protected void updateItem(Examples.Example x, boolean empty) {
                super.updateItem(x, empty);
                if (empty || x == null) { setGraphic(null); return; }
                Label t = new Label(x.title());
                t.setStyle("-fx-font-weight: bold;");
                Label s = new Label(x.summary());
                s.setWrapText(true);
                s.setMaxWidth(520);
                s.getStyleClass().add("page-subtitle");
                VBox box = new VBox(2, t, s);
                box.setPadding(new Insets(3, 0, 3, 0));
                setGraphic(box);
            }
        });
        list.getSelectionModel().select(0);
        Dialog<ButtonType> d = new Dialog<>();
        d.setTitle("Open Example Practical");
        d.setHeaderText("Complete circuits with working programs — open one, run it, then change it.");
        d.getDialogPane().setContent(list);
        d.getDialogPane().getButtonTypes().setAll(OPEN, ButtonType.CANCEL);
        d.initOwner(window.stage());
        list.setOnMouseClicked(e -> { if (e.getClickCount() == 2) { d.setResult(OPEN); d.close(); } });
        d.showAndWait().filter(b -> b == OPEN).ifPresent(b -> {
            Examples.Example x = list.getSelectionModel().getSelectedItem();
            if (x != null) open(ctx, window, x.id());
        });
    }
}
