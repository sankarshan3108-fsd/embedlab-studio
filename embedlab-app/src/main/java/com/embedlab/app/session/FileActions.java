package com.embedlab.app.session;

import com.embedlab.app.AppContext;
import com.embedlab.app.ui.Dialogs;
import com.embedlab.core.Platform;
import com.embedlab.workspace.io.Json;
import com.embedlab.workspace.io.PracticalIO;
import com.embedlab.workspace.model.Practical;
import javafx.animation.KeyFrame;
import javafx.animation.Timeline;
import javafx.scene.control.ButtonBar;
import javafx.scene.control.ButtonType;
import javafx.scene.control.CheckBox;
import javafx.scene.control.Dialog;
import javafx.scene.control.Label;
import javafx.scene.control.TextField;
import javafx.scene.layout.HBox;
import javafx.scene.layout.VBox;
import javafx.stage.FileChooser;
import javafx.util.Duration;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.function.Consumer;
import java.util.function.Supplier;

/** New / Open / Save / Save As / Duplicate / Close / Recent, autosave and crash recovery. */
public final class FileActions {

    private final AppContext ctx;
    private Supplier<byte[]> thumbnailSupplier = () -> null;
    /** Called before saving so views can flush editor contents into the model. */
    private final List<Runnable> beforeSave = new ArrayList<>();
    private Consumer<PracticalSession> onOpened = s -> {};
    private final Timeline autosave;

    public FileActions(AppContext ctx) {
        this.ctx = ctx;
        int secs = Math.max(10, ctx.settings().autosaveSeconds);
        autosave = new Timeline(new KeyFrame(Duration.seconds(secs), e -> autosaveNow()));
        autosave.setCycleCount(Timeline.INDEFINITE);
        autosave.play();
        AppContext.onShutdown(() -> {
            PracticalSession s = ctx.session();
            // a clean shutdown with no unsaved changes needs no recovery copy
            if (s != null && !s.isDirty()) ctx.recovery().discard(s.id());
        });
    }

    public void setThumbnailSupplier(Supplier<byte[]> s) { thumbnailSupplier = s; }
    public void addBeforeSave(Runnable r) { beforeSave.add(r); }
    public void removeBeforeSave(Runnable r) { beforeSave.remove(r); }
    public void setOnOpened(Consumer<PracticalSession> c) { onOpened = c; }

    // ------------------------------------------------------------------ new

    public void newPractical() {
        if (!closeCurrent()) return;
        Dialog<ButtonType> d = new Dialog<>();
        d.setTitle("New Practical");
        d.setHeaderText("Create a blank practical");
        if (Dialogs.owner() != null) d.initOwner(Dialogs.owner());
        TextField title = new TextField();
        title.setPromptText("e.g. PWM pump control");
        title.setPrefColumnCount(30);
        List<CheckBox> checks = new ArrayList<>();
        HBox boardRow = new HBox(14);
        for (NewPracticals.Board b : NewPracticals.available(ctx.registry())) {
            CheckBox cb = new CheckBox(b.label);
            cb.setUserData(b);
            checks.add(cb);
            boardRow.getChildren().add(cb);
        }
        Label note = new Label(checks.isEmpty() ? "No boards are available in this build yet — the practical starts empty."
                : "Boards are optional — you can add or remove parts at any time from the palette. Each board gets a Static and a Dynamic program.");
        note.setWrapText(true);
        note.getStyleClass().add("muted");
        VBox box = new VBox(10, new Label("Title"), title, new Label("Place board(s):"), boardRow, note);
        d.getDialogPane().setContent(box);
        com.embedlab.app.ui.Theme.style(d.getDialogPane().getScene());
        ButtonType create = new ButtonType("Create", ButtonBar.ButtonData.OK_DONE);
        d.getDialogPane().getButtonTypes().addAll(create, ButtonType.CANCEL);
        javafx.application.Platform.runLater(title::requestFocus);
        if (d.showAndWait().filter(b -> b == create).isEmpty()) return;
        List<NewPracticals.Board> boards = new ArrayList<>();
        for (CheckBox cb : checks) if (cb.isSelected()) boards.add((NewPracticals.Board) cb.getUserData());
        openSession(new PracticalSession(NewPracticals.blank(title.getText(), boards), null));
        ctx.console(AppContext.ConsoleLevel.INFO, "Workspace", "New practical created. Use File → Save to choose where to keep it.");
    }

    /** Open a prepared practical (e.g. from a topic's "Try it in Workspace"). */
    public void openUnsaved(Practical p) {
        if (!closeCurrent()) return;
        openSession(new PracticalSession(p, null));
    }

    // ------------------------------------------------------------------ open

    public void open() {
        FileChooser fc = chooser("Open Practical");
        File f = fc.showOpenDialog(Dialogs.owner());
        if (f != null) open(f.toPath());
    }

    public void open(Path file) {
        if (file == null) return;
        PracticalSession cur = ctx.session();
        if (cur != null && cur.file() != null && sameFile(cur.file(), file)) return;
        if (!Files.exists(file)) {
            Dialogs.error("File not found", "The practical file\n" + file + "\nno longer exists. It may have been moved or deleted.");
            ctx.recent().remove(file.toAbsolutePath().normalize().toString());
            return;
        }
        if (!closeCurrent()) return;
        try {
            PracticalIO.Loaded l = PracticalIO.load(file);
            rememberDir(file);
            ctx.recent().touch(file, l.practical().title);
            openSession(new PracticalSession(l.practical(), file));
            ctx.console(AppContext.ConsoleLevel.INFO, "Workspace", "Opened " + file);
            if (l.migration() != null && !l.migration().isEmpty()) {
                ctx.console(AppContext.ConsoleLevel.WARN, "Workspace", "Opened a 1.x practical: removed boards/parts are kept as placeholders.");
                javafx.application.Platform.runLater(() -> Dialogs.notice("Practical from EmbedLab 1.x", l.migration().message()));
            }
            org.slf4j.LoggerFactory.getLogger(FileActions.class).info("Opened practical {}", file.toAbsolutePath());
        } catch (IOException e) {
            Dialogs.error("Could not open practical", e.getMessage(), e);
        }
    }

    // ------------------------------------------------------------------ save

    public boolean save() {
        PracticalSession s = ctx.session();
        if (s == null) return false;
        if (s.file() == null) return saveAs();
        return writeTo(s, s.file());
    }

    public boolean saveAs() {
        PracticalSession s = ctx.session();
        if (s == null) return false;
        FileChooser fc = chooser("Save Practical As");
        fc.setInitialFileName(s.file() != null ? s.file().getFileName().toString()
                : PracticalIO.suggestedFileName(s.practical().title));
        File f = fc.showSaveDialog(Dialogs.owner());
        if (f == null) return false;
        Path target = PracticalIO.withExtension(f.toPath());
        if (writeTo(s, target)) {
            s.setFile(target);
            return true;
        }
        return false;
    }

    /** Save a copy under a new name and continue editing the copy. */
    public void duplicate() {
        PracticalSession s = ctx.session();
        if (s == null) return;
        flush();
        try {
            byte[] bytes = Json.MAPPER.writeValueAsBytes(s.practical());
            Practical copy = Json.MAPPER.readValue(bytes, Practical.class);
            copy.title = s.practical().title + " (copy)";
            copy.created = System.currentTimeMillis();
            PracticalSession ns = new PracticalSession(copy, null);
            if (s.isDirty()) {
                Dialogs.SaveChoice c = Dialogs.askSave(s.displayName().replace("*", ""));
                if (c == Dialogs.SaveChoice.CANCEL) return;
                if (c == Dialogs.SaveChoice.SAVE && !save()) return;
            }
            ctx.recovery().discard(s.id());
            openSession(ns);
            ns.markDirty();
            saveAs();
        } catch (IOException e) {
            Dialogs.error("Duplicate failed", e.getMessage(), e);
        }
    }

    private boolean writeTo(PracticalSession s, Path target) {
        flush();
        try {
            PracticalIO.save(s.practical(), target, safeThumbnail());
            s.markClean();
            rememberDir(target);
            ctx.recent().touch(target, s.practical().title);
            ctx.recovery().discard(s.id());
            ctx.console(AppContext.ConsoleLevel.INFO, "Workspace", "Saved " + target);
            return true;
        } catch (IOException e) {
            Dialogs.error("Could not save", "The practical could not be saved to\n" + target
                    + "\n\nCheck that the folder exists and is not read-only, or use Save As to pick another place.", e);
            return false;
        }
    }

    private byte[] safeThumbnail() {
        try {
            return thumbnailSupplier.get();
        } catch (Exception e) {
            return null;
        }
    }

    public void flush() { beforeSave.forEach(Runnable::run); }

    // ------------------------------------------------------------------ close

    /** @return false if the user cancelled */
    public boolean closeCurrent() {
        PracticalSession s = ctx.session();
        if (s == null) return true;
        flush();
        if (s.isDirty()) {
            Dialogs.SaveChoice c = Dialogs.askSave(s.displayName().replace("*", ""));
            if (c == Dialogs.SaveChoice.CANCEL) return false;
            if (c == Dialogs.SaveChoice.SAVE && !save()) return false;
        }
        ctx.recovery().discard(s.id());
        ctx.sessionProperty().set(null);
        return true;
    }

    private void openSession(PracticalSession s) {
        ctx.sessionProperty().set(s);
        onOpened.accept(s);
    }

    // ------------------------------------------------------------------ autosave & recovery

    public void autosaveNow() {
        PracticalSession s = ctx.session();
        if (s == null || !s.isDirty()) return;
        try {
            flush();
            ctx.recovery().autosave(s.id(), s.practical(), s.file());
        } catch (IOException e) {
            ctx.console(AppContext.ConsoleLevel.WARN, "Autosave", "Recovery copy could not be written: " + e.getMessage());
        }
    }

    /** Offer to restore recovery copies left by a crash. */
    public void offerRecovery() {
        var pending = ctx.recovery().pending();
        for (var item : pending) {
            String name = item.note().title == null ? "Untitled practical" : item.note().title;
            String where = item.note().originalPath == null ? "(never saved)" : item.note().originalPath;
            boolean restore = Dialogs.confirm("Recover unsaved work",
                    "EmbedLab did not close normally. A recovery copy of \"" + name + "\" was found.\n\nOriginal file: "
                            + where + "\n\nRestore it? (Your original file has not been changed.)");
            if (restore) {
                try {
                    PracticalIO.Loaded l = PracticalIO.load(item.file());
                    Path orig = item.note().originalPath == null ? null : Path.of(item.note().originalPath);
                    PracticalSession s = new PracticalSession(l.practical(), orig);
                    openSession(s);
                    s.markDirty();
                    ctx.recovery().discard(item);
                    return;
                } catch (IOException e) {
                    Dialogs.error("Recovery failed", e.getMessage(), e);
                }
            }
            ctx.recovery().discard(item);
        }
    }

    // ------------------------------------------------------------------ helpers

    private FileChooser chooser(String title) {
        FileChooser fc = new FileChooser();
        fc.setTitle(title);
        fc.getExtensionFilters().add(new FileChooser.ExtensionFilter("EmbedLab practical (*.embl)", "*.embl"));
        Path dir = initialDir();
        if (dir != null) fc.setInitialDirectory(dir.toFile());
        return fc;
    }

    private Path initialDir() {
        String last = ctx.settings().lastDirectory;
        if (last != null && !last.isBlank() && Files.isDirectory(Path.of(last))) return Path.of(last);
        Path d = Platform.defaultPracticalsDir();
        return Files.isDirectory(d) ? d : null;
    }

    private void rememberDir(Path file) {
        Path parent = file.toAbsolutePath().getParent();
        if (parent != null) {
            ctx.settings().lastDirectory = parent.toString();
            ctx.settings().save();
        }
    }

    private static boolean sameFile(Path a, Path b) {
        try {
            return Files.isSameFile(a, b);
        } catch (IOException e) {
            return a.toAbsolutePath().normalize().equals(b.toAbsolutePath().normalize());
        }
    }

    public Optional<PracticalSession> current() { return Optional.ofNullable(ctx.session()); }
}
