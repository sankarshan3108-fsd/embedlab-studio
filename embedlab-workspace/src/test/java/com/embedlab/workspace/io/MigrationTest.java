package com.embedlab.workspace.io;

import com.embedlab.circuit.model.Schematic;
import com.embedlab.circuit.registry.ComponentRegistry;
import com.embedlab.circuit.sim.CircuitEngine;
import com.embedlab.workspace.model.Practical;
import org.junit.jupiter.api.Test;

import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static org.junit.jupiter.api.Assertions.*;

/** 1.x practicals with removed boards open with a notice, keep their contents, and never crash the simulation. */
class MigrationTest {

    @Test void oldPracticalOpensWithNoticeAndKeepsEverything() throws Exception {
        Path f = Path.of("target", "migration", "old-vmcu.embl");
        Files.createDirectories(f.getParent());
        String json = """
                {"formatVersion":1,"title":"Old traffic light",
                 "schematic":{"components":[
                    {"id":"U1","type":"VMCU_BOARD","x":0,"y":0,"props":{"program":"main.c"}},
                    {"id":"U2","type":"I8051_BOARD","x":400,"y":0,"props":{"program":"chaser.asm"}},
                    {"id":"R1","type":"RESISTOR","x":100,"y":300,"props":{"resistance":"220"}},
                    {"id":"DISP1","type":"LCD1602","x":300,"y":300,"props":{}}],
                  "wires":[],"labels":[]},
                 "sources":[{"name":"main.c","language":"c","text":"int main(void){}"},
                            {"name":"chaser.asm","language":"asm8051","text":"SJMP $"}],
                 "pinnedRuns":[{"label":"Run 1","metrics":{"U1 cycles":10.0}}]}
                """;
        try (OutputStream os = Files.newOutputStream(f); ZipOutputStream zip = new ZipOutputStream(os)) {
            zip.putNextEntry(new ZipEntry("practical.json"));
            zip.write(json.getBytes(StandardCharsets.UTF_8));
            zip.closeEntry();
        }
        PracticalIO.Loaded l = PracticalIO.load(f);
        Practical p = l.practical();
        Migration.Report r = l.migration();
        assertFalse(r.isEmpty());
        assertEquals(3, r.removedParts().size(), r.removedParts().toString());
        assertTrue(r.removedParts().get(0).startsWith("U1 — VMCU virtual board"));
        assertEquals(1, r.oldPrograms().size());
        assertTrue(r.hadPinnedRuns());
        assertTrue(r.message().contains("Nothing was deleted"));
        // nothing is lost
        assertEquals(4, p.schematic.components.size());
        assertEquals(2, p.sources.size());
        assertEquals(Practical.FORMAT_VERSION, p.formatVersion);
        // the simulation skips the placeholders instead of failing
        CircuitEngine e = new CircuitEngine(p.schematic, ComponentRegistry.loadDefault());
        assertDoesNotThrow(e::solve);
        assertTrue(e.drainWarnings().stream().anyMatch(w -> w.contains("VMCU_BOARD")));
    }

    @Test void currentPracticalHasNoNotice() {
        Practical p = new Practical();
        p.schematic.components.add(new Schematic.PlacedComponent("R1", "RESISTOR", 0, 0));
        assertTrue(Migration.check(p, false).isEmpty());
    }
}
