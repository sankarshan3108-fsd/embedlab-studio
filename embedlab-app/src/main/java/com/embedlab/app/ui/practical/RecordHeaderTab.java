package com.embedlab.app.ui.practical;

import javafx.scene.Node;
import javafx.scene.control.Label;
import javafx.scene.control.TextField;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.VBox;

/** Minimal record tab: practical details typed by the student (number is never assigned by the app). */
final class RecordHeaderTab implements PracticalTab {
    private final VBox box = new VBox(12);

    RecordHeaderTab(PracticalContext ctx) {
        var rec = ctx.practical().record;
        TextField title = new TextField(ctx.practical().title);
        title.textProperty().addListener((o, a, b) -> {
            ctx.session().titleProperty().set(b);
            rec.practicalTitle = b;
        });
        TextField number = new TextField(rec.practicalNumber);
        number.setPromptText("optional, e.g. 4 or Ex 2b");
        number.textProperty().addListener((o, a, b) -> { rec.practicalNumber = b; ctx.changed(); });
        TextField date = new TextField(rec.date);
        date.textProperty().addListener((o, a, b) -> { rec.date = b; ctx.changed(); });
        GridPane g = new GridPane();
        g.setHgap(10);
        g.setVgap(8);
        g.addRow(0, new Label("Practical title"), title);
        g.addRow(1, new Label("Practical / exercise no."), number);
        g.addRow(2, new Label("Date"), date);
        title.setPrefColumnCount(40);
        Label h = new Label("Record");
        h.getStyleClass().add("page-title");
        box.getChildren().addAll(h, g);
        box.getStyleClass().add("page");
    }

    @Override public String name() { return PracticalView.RECORD; }
    @Override public Node node() { return box; }
}
