package com.embedlab.workspace.io;

import com.embedlab.circuit.model.Schematic;
import com.embedlab.workspace.model.Practical;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class PracticalIOTest {

    @Test void roundTripPreservesEverything(@TempDir Path dir) throws Exception {
        Practical p = new Practical();
        p.title = "Traffic light controller";
        p.schematic.components.add(new Schematic.PlacedComponent("R1", "RESISTOR", 100, 40));
        p.schematic.components.get(0).props.put("resistance", "220");
        p.schematic.wires.add(new Schematic.Wire("W1", List.of(new Schematic.Pt(0, 0), new Schematic.Pt(40, 0))));
        p.sources.add(new Practical.SourceFile("main.c", "c", "int main(void){return 0;}"));
        p.record.practicalNumber = "Ex 3b";
        Path f = dir.resolve("sub folder").resolve("traffic.embl");
        PracticalIO.save(p, f, new byte[]{1, 2, 3});
        assertTrue(Files.exists(f));

        PracticalIO.Loaded l = PracticalIO.load(f);
        assertEquals("Traffic light controller", l.practical().title);
        assertEquals("220", l.practical().schematic.components.get(0).props.get("resistance"));
        assertEquals(2, l.practical().schematic.wires.get(0).points.size());
        assertEquals("main.c", l.practical().sources.get(0).name);
        assertEquals("Ex 3b", l.practical().record.practicalNumber);
        assertArrayEquals(new byte[]{1, 2, 3}, l.thumbnail());
    }

    @Test void rejectsNonPracticalFiles(@TempDir Path dir) throws Exception {
        Path f = dir.resolve("bogus.embl");
        Files.writeString(f, "hello");
        Exception e = assertThrows(java.io.IOException.class, () -> PracticalIO.load(f));
        assertTrue(e.getMessage().contains("bogus.embl"));
    }

    @Test void recentFilesAndRecovery(@TempDir Path dir) throws Exception {
        RecentFiles r = new RecentFiles(dir.resolve("recent.json"));
        r.touch(dir.resolve("a.embl"), "A");
        r.touch(dir.resolve("b.embl"), "B");
        r.touch(dir.resolve("a.embl"), "A");
        assertEquals(2, r.entries().size());
        assertEquals("A", r.entries().get(0).title);
        assertEquals(2, new RecentFiles(dir.resolve("recent.json")).entries().size());

        RecoveryStore rs = new RecoveryStore(dir.resolve("rec"));
        Practical p = new Practical();
        p.title = "Unsaved";
        rs.autosave("s1", p, null);
        assertEquals(1, rs.pending().size());
        assertEquals("Unsaved", rs.pending().get(0).note().title);
        rs.discard("s1");
        assertTrue(rs.pending().isEmpty());
    }

    @Test void fileNames() {
        assertEquals("a_b.embl", PracticalIO.suggestedFileName("a/b"));
        assertTrue(PracticalIO.withExtension(Path.of("x")).toString().endsWith("x.embl"));
    }
}
