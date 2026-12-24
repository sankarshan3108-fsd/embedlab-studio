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

    @Test void fourBoardsWithValidBlocksLinksAndFlows() {
        assertTrue(repo.problems().isEmpty(), () -> String.join("\n", repo.problems()));
        assertEquals(java.util.List.of("esp32", "uno", "lpc2148", "fpga"), repo.architectures().stream().map(a -> a.id).toList(),
                "the 25CS211 platforms, in course order");
        for (Architecture a : repo.architectures()) {
            Set<String> ids = new HashSet<>();
            for (Architecture.Block b : a.blocks) {
                assertTrue(ids.add(b.id), a.id + ": duplicate block " + b.id);
                assertFalse(b.description.isBlank(), a.id + "/" + b.id + " has no description");
                assertTrue(b.x >= 0 && b.y >= 0 && b.x + b.w <= a.width && b.y + b.h <= a.height, a.id + "/" + b.id + " is outside the canvas");
                assertTrue(b.topic.isBlank() || repo.topic(b.topic).isPresent(), a.id + "/" + b.id + ": unknown topic " + b.topic);
            }
            for (int i = 0; i < a.blocks.size(); i++)
                for (int j = i + 1; j < a.blocks.size(); j++)
                    assertFalse(overlap(a.blocks.get(i), a.blocks.get(j)), a.id + ": " + a.blocks.get(i).id + " overlaps " + a.blocks.get(j).id);
            for (Architecture.Link l : a.links) {
                assertNotNull(a.block(l.from), a.id + ": link from unknown block " + l.from);
                assertNotNull(a.block(l.to), a.id + ": link to unknown block " + l.to);
            }
            assertTrue(a.flows.size() >= 3, a.id + " needs at least 3 data flows");
            for (Architecture.Flow f : a.flows) {
                assertTrue(f.steps.size() >= 3, a.id + "/" + f.name + " needs at least 3 steps");
                for (Architecture.Step s : f.steps) {
                    assertFalse(s.blocks.isEmpty(), a.id + "/" + f.name + "/" + s.stage + " highlights nothing");
                    for (String b : s.blocks) assertNotNull(a.block(b), a.id + "/" + f.name + ": unknown block " + b);
                }
            }
        }
    }

    /** Addresses and sizes the diagrams state agree with the simulators and the manual's programs. */
    @Test void blockFactsMatchTheSimulatorsAndTheManual() {
        Architecture lpc = repo.architectures().stream().filter(a -> a.id.equals("lpc2148")).findFirst().orElseThrow();
        assertTrue(lpc.block("sram").facts.contains("0x40000000 – 0x40007FFF"), "Exp 8 buffers at 0x40000100");
        assertTrue(lpc.block("vic").facts.contains("VICVectAddr 0xFFFFF030"), "acknowledged by exp09_dynamic.c");
        assertTrue(lpc.block("syscon").facts.contains("EXTINT 0xE01FC140 (write 1 to clear)"), "cleared by exp09_dynamic.c");
        Architecture esp = repo.architectures().stream().filter(a -> a.id.equals("esp32")).findFirst().orElseThrow();
        assertTrue(esp.block("adc").facts.contains("12-bit: 0 – 4095"));
        Architecture uno = repo.architectures().stream().filter(a -> a.id.equals("uno")).findFirst().orElseThrow();
        assertTrue(uno.block("adc").facts.contains("10-bit: 0 – 1023"));
    }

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
