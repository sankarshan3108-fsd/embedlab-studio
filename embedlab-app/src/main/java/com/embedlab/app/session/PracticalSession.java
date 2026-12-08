package com.embedlab.app.session;

import com.embedlab.workspace.model.Practical;
import javafx.beans.property.BooleanProperty;
import javafx.beans.property.ObjectProperty;
import javafx.beans.property.SimpleBooleanProperty;
import javafx.beans.property.SimpleObjectProperty;
import javafx.beans.property.SimpleStringProperty;
import javafx.beans.property.StringProperty;

import java.nio.file.Path;
import java.util.UUID;

/** The open practical: its data, the file it belongs to (null until first save) and the dirty flag. */
public final class PracticalSession {
    private final String sessionId = UUID.randomUUID().toString();
    private final Practical practical;
    private final ObjectProperty<Path> file = new SimpleObjectProperty<>();
    private final BooleanProperty dirty = new SimpleBooleanProperty(false);
    private final StringProperty title = new SimpleStringProperty();
    /** Incremented whenever the practical's content is replaced wholesale (undo, reload). */
    private final javafx.beans.property.IntegerProperty revision = new javafx.beans.property.SimpleIntegerProperty();

    public PracticalSession(Practical practical, Path file) {
        this.practical = practical;
        this.file.set(file);
        this.title.set(practical.title);
        this.title.addListener((o, a, b) -> {
            practical.title = b;
            markDirty();
        });
    }

    public String id() { return sessionId; }
    public Practical practical() { return practical; }

    public Path file() { return file.get(); }
    public void setFile(Path p) { file.set(p); }
    public ObjectProperty<Path> fileProperty() { return file; }

    public boolean isDirty() { return dirty.get(); }
    public BooleanProperty dirtyProperty() { return dirty; }
    public void markDirty() { dirty.set(true); }
    public void markClean() { dirty.set(false); }

    public StringProperty titleProperty() { return title; }
    public javafx.beans.property.IntegerProperty revisionProperty() { return revision; }
    public void bumpRevision() { revision.set(revision.get() + 1); }

    /** Name shown in the window title, with * for unsaved changes. */
    public String displayName() {
        String n = practical.title == null || practical.title.isBlank() ? "Untitled practical" : practical.title;
        return (isDirty() ? "*" : "") + n;
    }
}
