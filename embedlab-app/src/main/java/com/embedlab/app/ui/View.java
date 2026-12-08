package com.embedlab.app.ui;

import javafx.scene.Node;

/** A page shown in the main content area. */
public interface View {
    Node node();

    /** Called every time the view becomes visible. */
    default void onShow() {}
}
