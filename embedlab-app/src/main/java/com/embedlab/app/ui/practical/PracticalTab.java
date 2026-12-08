package com.embedlab.app.ui.practical;

import javafx.scene.Node;

/** One tab inside an open practical (Circuit, Code, Stimulus, Instruments, Graphs, Compare, Record). */
public interface PracticalTab {
    String name();

    Node node();

    /** The tab became visible. */
    default void onSelected() {}

    /** Copy any un-committed editor state into the practical model (before save/run). */
    default void flush() {}

    /** The practical was closed. */
    default void dispose() {}

    /** The practical content was replaced (e.g. a file added from a topic page). */
    default void reload() {}
}
