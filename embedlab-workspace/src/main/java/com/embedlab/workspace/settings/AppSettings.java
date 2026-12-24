package com.embedlab.workspace.settings;

import com.embedlab.core.Platform;
import com.embedlab.workspace.io.Json;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

/** User settings stored in ~/.embedlab/settings.json. The record header comes from here. */
@JsonIgnoreProperties(ignoreUnknown = true)
public class AppSettings {
    public String studentName = "";
    public String registerNumber = "";
    public String department = "";
    public String course = "Embedded Systems Engineering";
    public String institution = "";
    /** Practicum record header/footer (OBCFC format), editable in Settings. */
    public String recordHeaderLeft = "OBCFC - Practicum Manual (2026-27)";
    public String recordHeaderRight = "Division of Computer Science and Engineering";
    public String recordFooterLeft = "Karunya Institute of Technology and Sciences";
    /** Custom watermark image (PNG/JPEG); blank = the bundled Karunya watermark of the reference practicum manual. */
    public String recordWatermark = "";
    /** True when the student removed the watermark. */
    public boolean recordWatermarkOff = false;

    /** The watermark bytes for the record: none, the chosen image, or (default, or when the chosen file is gone) the bundled one. */
    public byte[] recordWatermarkBytes() {
        if (recordWatermarkOff) return null;
        if (recordWatermark != null && !recordWatermark.isBlank()) {
            try { return java.nio.file.Files.readAllBytes(java.nio.file.Path.of(recordWatermark)); } catch (Exception ignored) { /* fall back */ }
        }
        return com.embedlab.workspace.record.RecordPage.defaultWatermark();
    }
    /** Course code used in export file names: "ES PR-01 <RegisterNo>.pdf". */
    public String recordFilePrefix = "ES PR";
    /** "system" (follow the OS), "light" (Paper) or "dark" (Graphite). */
    public String theme = "system";
    /** UI scale in percent, 100..200. */
    public int uiScale = 100;
    /** "compact" (default) or "comfortable". */
    public String density = "compact";
    /** Turn panel/toast animations off. */
    public boolean reduceMotion = false;
    /** Saved panel layout: split-pane divider positions and collapsed panels, by key. */
    public java.util.Map<String, Double> panelLayout = new java.util.LinkedHashMap<>();
    public boolean onboardingDone = false;
    public String lastDirectory = "";
    public int autosaveSeconds = 30;
    public boolean showTooltips = true;
    public double editorFontSize = 14;

    private static Path file() { return Platform.appDataDir().resolve("settings.json"); }

    public static AppSettings load() {
        Path f = file();
        try {
            if (Files.exists(f)) return Json.read(f, AppSettings.class);
        } catch (IOException ignored) { /* fall back to defaults */ }
        return new AppSettings();
    }

    public void save() {
        try {
            uiScale = Math.max(100, Math.min(200, uiScale));
            Json.write(file(), this);
        } catch (IOException ignored) { /* settings are best-effort */ }
    }
}
