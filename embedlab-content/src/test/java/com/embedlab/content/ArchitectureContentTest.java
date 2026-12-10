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

    @Test void threeBoardsWithValidBlocksLinksAndFlows() {
        assertTrue(repo.problems().isEmpty(), () -> String.join("\n", repo.problems()));
        assertEquals(Set.of("vmcu", "mcs51", "rv32i"), new HashSet<>(repo.architectures().stream().map(a -> a.id).toList()));
        for (Architecture a : repo.architectures()) {
            Set<String> ids = new HashSet<>();
            for (Architecture.Block b : a.blocks) {
                assertTrue(ids.add(b.id), a.id + ": duplicate block " + b.id);
                assertFalse(b.description.isBlank(), a.id + "/" + b.id + " has no description");
                assertTrue(b.x >= 0 && b.y >= 0 && b.x + b.w <= a.width && b.y + b.h <= a.height,
                        a.id + "/" + b.id + " lies outside the canvas");
                if (!b.topic.isBlank()) assertTrue(repo.topic(b.topic).isPresent(), a.id + "/" + b.id + ": unknown topic " + b.topic);
            }
            for (int i = 0; i < a.blocks.size(); i++)
                for (int j = i + 1; j < a.blocks.size(); j++)
                    assertFalse(overlap(a.blocks.get(i), a.blocks.get(j)),
                            a.id + ": blocks " + a.blocks.get(i).id + " and " + a.blocks.get(j).id + " overlap");
            for (Architecture.Link l : a.links) {
                assertNotNull(a.block(l.from), a.id + ": link from unknown block " + l.from);
                assertNotNull(a.block(l.to), a.id + ": link to unknown block " + l.to);
            }
            assertFalse(a.flows.isEmpty(), a.id + " has no instruction flows");
            for (Architecture.Flow f : a.flows) {
                assertTrue(f.steps.size() >= 3, a.id + "/" + f.name + " needs at least 3 steps");
                for (Architecture.Step s : f.steps) {
                    assertFalse(s.blocks.isEmpty(), a.id + "/" + f.name + "/" + s.stage + " highlights nothing");
                    for (String b : s.blocks) assertNotNull(a.block(b), a.id + "/" + f.name + ": unknown block " + b);
                }
            }
        }
    }

    @Test void blockFactsMatchTheSimulators() {
        Architecture vmcu = repo.architectures().stream().filter(a -> a.id.equals("vmcu")).findFirst().orElseThrow();
        assertTrue(vmcu.block("flash").facts.contains("0x08000000 – 0x0803FFFF"));
        assertTrue(vmcu.block("sram").facts.contains("0x20000000 – 0x2000FFFF"));
        assertTrue(vmcu.block("uart").facts.contains("baud = f_clk / (16 × (BAUD + 1))"));
        assertTrue(vmcu.block("adc").facts.contains("Conversion time 112 cycles"));
    }

    @Test void tablesAreRectangularAndEveryMarkerResolves() {
        assertTrue(repo.tables().size() >= 6);
        for (ComparisonTable t : repo.tables()) {
            assertTrue(t.columns.size() >= 2, t.id);
            for (var row : t.rows) assertEquals(t.columns.size(), row.size(), t.id + ": row " + row.get(0));
            if (!t.topic.isBlank()) assertTrue(repo.topic(t.topic).isPresent(), t.id + ": unknown topic " + t.topic);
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
        assertTrue(markers >= 6, "comparison tables should be embedded in topics");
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
