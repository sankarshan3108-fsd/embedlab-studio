package com.embedlab.app.ui;

/** A view that supports Edit-menu commands (undo/redo/clipboard). The focused one receives the commands. */
public interface EditTarget {
    default void undo() {}
    default void redo() {}
    default void cut() {}
    default void copy() {}
    default void paste() {}
    default void delete() {}
    default void selectAll() {}
}
