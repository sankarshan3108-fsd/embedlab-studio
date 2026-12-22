package com.embedlab.content;

import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.*;

/** Architecture diagrams and comparison tables: every reference resolves and the data is consistent. */
class ArchitectureContentTest {

    private final ContentRepository repo = new ContentRepository();

    @Test void tablesAreRectangularAndEveryMarkerResolves() {
        assertTrue(repo.tables().size() >= 5);
        boolean course = !repo.allTopics().isEmpty();   // Phase 9 brings the Modules I–V topics back
        for (ComparisonTable t : repo.tables()) {
            assertTrue(t.columns.size() >= 2, t.id);
            for (var row : t.rows) assertEquals(t.columns.size(), row.size(), t.id + ": row " + row.get(0));
            if (course && !t.topic.isBlank()) assertTrue(repo.topic(t.topic).isPresent(), t.id + ": unknown topic " + t.topic);
        }
        Pattern p = Pattern.compile("<!--\\s*table:([a-z0-9-]+)\\s*-->");
        int markers = 0;
        for (Topic t : repo.allTopics()) {
            Matcher m = p.matcher(t.body);
            while (m.find()) {
                markers++;
                assertTrue(repo.table(m.group(1)).isPresent(), t.id + " embeds unknown table " + m.group(1));
            }
        }
        if (course) assertTrue(markers >= 3, "comparison tables should be embedded in topics");
    }

    @Test void logicFamilyTableMatchesPinnedThresholds() {
        ComparisonTable t = repo.table("logic-families").orElseThrow();
        var ls = t.rows.stream().filter(r -> r.get(0).contains("74LS")).findFirst().orElseThrow();
        assertEquals(java.util.List.of("0.8", "2.0", "0.5", "2.7"), ls.subList(2, 6));
        var std = t.rows.stream().filter(r -> r.get(0).startsWith("Standard TTL 74")).findFirst().orElseThrow();
        assertEquals(java.util.List.of("0.8", "2.0", "0.4", "2.4"), std.subList(2, 6));
        for (var r : t.rows) {   // noise margins are consistent with the levels
            double vil = Double.parseDouble(r.get(2)), vih = Double.parseDouble(r.get(3));
            double vol = Double.parseDouble(r.get(4)), voh = Double.parseDouble(r.get(5));
            assertEquals(vil - vol, Double.parseDouble(r.get(6)), 1e-9, r.get(0) + " NML");
            assertEquals(voh - vih, Double.parseDouble(r.get(7)), 1e-9, r.get(0) + " NMH");
        }
    }

    private static boolean overlap(Architecture.Block a, Architecture.Block b) {
        return a.x < b.x + b.w && b.x < a.x + a.w && a.y < b.y + b.h && b.y < a.y + a.h;
    }
}
