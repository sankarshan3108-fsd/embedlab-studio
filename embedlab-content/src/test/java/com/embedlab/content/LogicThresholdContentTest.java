package com.embedlab.content;

import com.embedlab.core.LogicFamily;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Logic-family thresholds quoted in course content must match {@link LogicFamily}
 * (which is itself pinned to datasheet values by LogicFamilyThresholdsTest).
 */
class LogicThresholdContentTest {

    private final ContentRepository repo = new ContentRepository();

    private static String v(double volts) { return String.format(Locale.ROOT, "%.1f V", volts); }

    private static String cardBack(LogicFamily f) {
        return "VIL(max) = " + v(f.vil()) + ", VIH(min) = " + v(f.vih())
                + ", VOL(max) = " + v(f.vol()) + ", VOH(min) = " + v(f.voh());
    }

    private CourseModule m02() { return repo.module("m02-analog-digital").orElseThrow(); }

    private String card(String front) {
        return m02().flashcards.stream().filter(c -> c.front.equals(front)).map(c -> c.back).findFirst()
                .orElseThrow(() -> new AssertionError("Missing flashcard: " + front));
    }

    @Test void ttlFlashcardsMatchLogicFamily() {
        assertEquals(cardBack(LogicFamily.TTL_74LS), card("74LS TTL thresholds"));
        assertEquals(cardBack(LogicFamily.TTL_74), card("Standard 74-series TTL thresholds"));
        // exact wording requested for the record
        assertEquals("VIL(max) = 0.8 V, VIH(min) = 2.0 V, VOL(max) = 0.5 V, VOH(min) = 2.7 V", card("74LS TTL thresholds"));
        assertEquals("VIL(max) = 0.8 V, VIH(min) = 2.0 V, VOL(max) = 0.4 V, VOH(min) = 2.4 V", card("Standard 74-series TTL thresholds"));
    }

    @Test void logicFamiliesTableMatchesLogicFamily() {
        String body = repo.topic("logic-families").orElseThrow().body;
        LogicFamily std = LogicFamily.TTL_74, ls = LogicFamily.TTL_74LS, hc = LogicFamily.CMOS_5V;
        assertTrue(body.contains("| VIL(max) | highest voltage read as LOW | " + v(std.vil()) + " | " + v(ls.vil()) + " | " + v(hc.vil()) + " |"));
        assertTrue(body.contains("| VIH(min) | lowest voltage read as HIGH | " + v(std.vih()) + " | " + v(ls.vih()) + " | " + v(hc.vih()) + " |"));
        assertTrue(body.contains("| VOL(max) | worst-case LOW output | " + v(std.vol()) + " | " + v(ls.vol()) + " |"));
        assertTrue(body.contains("| VOH(min) | worst-case HIGH output | " + v(std.voh()) + " | " + v(ls.voh()) + " |"));
        assertTrue(body.contains("NM_L = 0.8 − 0.5 = **0.3 V**"), "74LS low noise margin");
        assertTrue(body.contains("NM_H = 2.7 − 2.0 = **0.7 V**"), "74LS high noise margin");
        assertTrue(body.contains("NM_H = 2.4 − 2.0 = **0.4 V**"), "standard TTL high noise margin");
    }

    /** The old mistake paired VOL = 0.4 V with VOH = 2.7 V (a mix of 74 and 74LS figures). */
    @Test void noContentMixesStandardAndLsFigures() {
        Pattern mixed = Pattern.compile("VOL[^,;|]*=\\s*0\\.4\\s*V[^\\n]{0,40}VOH[^,;|]*=\\s*2\\.7\\s*V");
        List<String> texts = new ArrayList<>();
        for (CourseModule m : repo.modules()) {
            for (CourseModule.Flashcard f : m.flashcards) texts.add(m.id + " card '" + f.front + "': " + f.back);
            for (Topic t : m.topics) {
                texts.add(t.id + " body: " + t.body);
                for (Topic.Mcq q : t.quiz) texts.add(t.id + " quiz: " + q.q + " " + String.join(" ", q.options) + " " + q.explain);
                for (Topic.Viva q : t.viva) texts.add(t.id + " viva: " + q.q + " " + q.a);
            }
        }
        for (String s : texts) assertFalse(mixed.matcher(s).find(), "Mixed TTL figures in " + s);
    }
}
