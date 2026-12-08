package com.embedlab.workspace.io;

import com.embedlab.core.Platform;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * Recently opened practicals: only paths, titles and last-opened times (stored in ~/.embedlab/recent.json).
 * Practicals are not graded or numbered by the app.
 */
public final class RecentFiles {
    private static final int MAX = 20;

    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class Entry {
        public String path;
        public String title;
        public long lastOpened;

        public Entry() {}
        public Entry(String path, String title, long lastOpened) { this.path = path; this.title = title; this.lastOpened = lastOpened; }

        public boolean exists() { return path != null && Files.exists(Path.of(path)); }
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class Data { public List<Entry> entries = new ArrayList<>(); }

    private final Path file;
    private Data data = new Data();

    public RecentFiles() { this(Platform.appDataDir().resolve("recent.json")); }

    public RecentFiles(Path file) {
        this.file = file;
        try {
            if (Files.exists(file)) data = Json.read(file, Data.class);
        } catch (IOException ignored) {
            data = new Data();
        }
    }

    public synchronized List<Entry> entries() { return List.copyOf(data.entries); }

    public synchronized void touch(Path path, String title) {
        String abs = path.toAbsolutePath().normalize().toString();
        data.entries.removeIf(e -> abs.equals(e.path));
        data.entries.add(0, new Entry(abs, title, System.currentTimeMillis()));
        while (data.entries.size() > MAX) data.entries.remove(data.entries.size() - 1);
        save();
    }

    public synchronized void remove(String path) {
        data.entries.removeIf(e -> path.equals(e.path));
        save();
    }

    public synchronized void clearMissing() {
        data.entries.removeIf(e -> !e.exists());
        save();
    }

    private void save() {
        try {
            Json.write(file, data);
        } catch (IOException ignored) { /* recent list is a convenience */ }
    }
}
