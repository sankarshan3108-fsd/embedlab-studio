package com.embedlab.app.ui;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertTrue;

/** WCAG 2.1 AA contrast of the theme tokens, for Paper and Graphite separately. */
class ThemeContrastTest {

    /** Text pairs need 4.5:1; wires and other graphical objects 3:1 against the canvas. */
    private static final List<String[]> TEXT = List.of(
            new String[]{"text", "panel"}, new String[]{"text", "canvas"}, new String[]{"text", "bar"}, new String[]{"text", "raised"},
            new String[]{"text-muted", "panel"}, new String[]{"text-muted", "bar"}, new String[]{"text-muted", "canvas"},
            new String[]{"accent-text", "panel"}, new String[]{"on-accent", "accent-strong"},
            new String[]{"ok", "panel"}, new String[]{"warn", "panel"}, new String[]{"warn", "warn-subtle"}, new String[]{"error", "panel"},
            new String[]{"info", "panel"}, new String[]{"text", "note-bg"},
            new String[]{"code-keyword", "canvas"}, new String[]{"code-type", "canvas"}, new String[]{"code-string", "canvas"},
            new String[]{"code-comment", "canvas"}, new String[]{"code-number", "canvas"}, new String[]{"code-preproc", "canvas"},
            new String[]{"text", "code-current"}, new String[]{"text", "selection"});
    private static final List<String> GRAPHIC = List.of("wire", "wire-high", "wire-low", "wire-analog", "wire-hiz", "wire-conflict", "accent");

    @Test void paperMeetsAA() { check(false); }

    @Test void graphiteMeetsAA() { check(true); }

    private static void check(boolean dark) {
        Map<String, String> t = Theme.tokens(dark);
        StringBuilder fails = new StringBuilder();
        for (String[] p : TEXT) {
            String bg = p[1].equals("note-bg") ? "info-subtle" : p[1];
            double r = ratio(t.get(p[0]), t.get(bg));
            if (r < 4.5) fails.append(String.format("%s on %s = %.2f%n", p[0], bg, r));
        }
        for (String g : GRAPHIC) {
            double r = ratio(t.get(g), t.get("canvas"));
            if (r < 3.0) fails.append(String.format("%s on canvas = %.2f (graphic)%n", g, r));
        }
        assertTrue(fails.isEmpty(), (dark ? "Graphite" : "Paper") + " contrast below AA:\n" + fails);
    }

    static double ratio(String a, String b) {
        double la = lum(a), lb = lum(b);
        return (Math.max(la, lb) + 0.05) / (Math.min(la, lb) + 0.05);
    }

    private static double lum(String hex) {
        int v = Integer.parseInt(hex.substring(1, 7), 16);
        return 0.2126 * ch(v >> 16 & 255) + 0.7152 * ch(v >> 8 & 255) + 0.0722 * ch(v & 255);
    }

    private static double ch(int c) {
        double s = c / 255.0;
        return s <= 0.03928 ? s / 12.92 : Math.pow((s + 0.055) / 1.055, 2.4);
    }
}
