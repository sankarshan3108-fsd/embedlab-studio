package com.embedlab.content.labmanual;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** The lab-manual index mirrors the 25CS211 manual: Modules I–V, experiments 1–15, CO1–CO5. */
class LabManualTest {

    @Test void fifteenExperimentsInFiveModules() {
        LabManual lm = LabManual.get();
        assertEquals(15, lm.experiments().size());
        assertEquals(List.of("I", "II", "III", "IV", "V"), lm.modules().stream().map(LabManual.Module::roman).toList());
        for (LabManual.Module m : lm.modules()) assertEquals(3, m.experiments().size(), "Module " + m.roman());
        for (int n = 1; n <= 15; n++) {
            Experiment e = lm.byNumber(n).orElseThrow();
            assertEquals(String.format("exp%02d", n), e.id);
            assertEquals("CO" + ((n - 1) / 3 + 1), e.co, "CO mapping of experiment " + n);
            assertFalse(e.title.isBlank());
            assertTrue(e.title.contains(" — "), "OBCFC title format: " + e.title);
            assertFalse(e.boards.isEmpty(), "experiment " + n + " pre-selects a board");
        }
    }
}
