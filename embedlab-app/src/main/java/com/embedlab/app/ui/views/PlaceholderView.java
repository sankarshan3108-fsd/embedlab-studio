package com.embedlab.app.ui.views;

import com.embedlab.app.ui.View;
import javafx.scene.Node;
import javafx.scene.control.Label;
import javafx.scene.layout.VBox;

/** Simple titled page used for features that are not built yet. */
public final class PlaceholderView implements View {
    private final VBox box;

    public PlaceholderView(String title, String subtitle) {
        Label t = new Label(title);
        t.getStyleClass().add("page-title");
        Label s = new Label(subtitle);
        s.getStyleClass().add("page-subtitle");
        s.setWrapText(true);
        box = new VBox(t, s);
        box.getStyleClass().add("page");
    }

    @Override public Node node() { return box; }
}
