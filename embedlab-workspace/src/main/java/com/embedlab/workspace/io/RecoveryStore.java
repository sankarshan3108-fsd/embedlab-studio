package com.embedlab.workspace.io;

import com.embedlab.core.Platform;
import com.embedlab.workspace.model.Practical;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import java.io.IOException;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * Autosave target. Autosave never overwrites the student's own file: it writes a recovery copy to
 * ~/.embedlab/recovery/&lt;session&gt;.embl plus a small JSON note with the original path. Clean exit / save
 * deletes the recovery copy; a crash leaves it for the next start-up.
 */
public final class RecoveryStore {

    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class Note {
        public String originalPath;
        public String title;
        public long savedAt;
    }

    public record Item(Path file, Note note) {}

    private final Path dir;

    public RecoveryStore() { this(Platform.appDataDir().resolve("recovery")); }
    public RecoveryStore(Path dir) { this.dir = dir; }

    public void autosave(String sessionId, Practical p, Path originalPath) throws IOException {
        Files.createDirectories(dir);
        PracticalIO.save(p, dir.resolve(sessionId + PracticalIO.EXTENSION), null);
        Note n = new Note();
        n.originalPath = originalPath == null ? null : originalPath.toAbsolutePath().toString();
        n.title = p.title;
        n.savedAt = System.currentTimeMillis();
        Json.write(dir.resolve(sessionId + ".json"), n);
    }

    public void discard(String sessionId) {
        try {
            Files.deleteIfExists(dir.resolve(sessionId + PracticalIO.EXTENSION));
            Files.deleteIfExists(dir.resolve(sessionId + ".json"));
        } catch (IOException ignored) { /* best effort */ }
    }

    /** Recovery copies left behind by a previous (crashed) session. */
    public List<Item> pending() {
        List<Item> out = new ArrayList<>();
        if (!Files.isDirectory(dir)) return out;
        try (DirectoryStream<Path> ds = Files.newDirectoryStream(dir, "*" + PracticalIO.EXTENSION)) {
            for (Path p : ds) {
                String base = p.getFileName().toString().replace(PracticalIO.EXTENSION, "");
                Path noteFile = dir.resolve(base + ".json");
                Note n = Files.exists(noteFile) ? Json.read(noteFile, Note.class) : new Note();
                out.add(new Item(p, n));
            }
        } catch (IOException ignored) { /* nothing to recover */ }
        return out;
    }

    public void discard(Item item) {
        try {
            Files.deleteIfExists(item.file());
            String base = item.file().getFileName().toString().replace(PracticalIO.EXTENSION, "");
            Files.deleteIfExists(dir.resolve(base + ".json"));
        } catch (IOException ignored) { /* best effort */ }
    }
}
