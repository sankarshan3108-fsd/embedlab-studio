package com.embedlab.core.rtos;

import com.embedlab.core.rtos.RtosSim.Policy;
import com.embedlab.core.rtos.RtosSim.Protocol;
import com.embedlab.core.rtos.RtosSim.State;
import com.embedlab.core.rtos.RtosSim.Task;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class RtosSimTest {

    private static RtosSim.Preset preset(String start) {
        return RtosSim.presets().stream().filter(p -> p.name().startsWith(start)).findFirst().orElseThrow();
    }

    private static String row(RtosSim.Result r, int task, int from, int to) {
        StringBuilder s = new StringBuilder();
        for (int t = from; t < to; t++) s.append(switch (r.timeline()[task][t]) {
            case IDLE -> '.'; case READY -> 'r'; case RUNNING -> 'X'; case CRITICAL -> 'C'; case BLOCKED -> 'B';
        });
        return s.toString();
    }

    @Test void rmSchedulableSetMeetsAllDeadlines() {
        var p = preset("RM schedulable");
        var r = RtosSim.run(p.tasks(), p.policy(), p.protocol(), p.horizon());
        assertFalse(r.anyMiss());
        assertEquals(0.70, RtosSim.utilisation(p.tasks()), 1e-12);
        assertEquals(40, RtosSim.hyperperiod(p.tasks(), 1000));
        // T1 (C=1, T=4) always runs first in each of its periods
        assertEquals("X...X...X...", row(r, 0, 0, 12));
        assertArrayEquals(new int[]{1, 3, 6}, RtosSim.responseTimes(p.tasks(), p.policy(), p.protocol()));
        assertArrayEquals(new int[]{1, 3, 6}, r.worstResponse());
    }

    @Test void rmMissesWhereEdfSucceeds() {
        var p = preset("RM misses");
        var rm = RtosSim.run(p.tasks(), Policy.RATE_MONOTONIC, Protocol.NONE, p.horizon());
        assertTrue(rm.anyMiss());
        assertArrayEquals(new int[]{1, 7}, rm.misses().get(0), "T2 misses its first deadline at t = 7");
        assertEquals(-1, RtosSim.responseTimes(p.tasks(), Policy.RATE_MONOTONIC, Protocol.NONE)[1]);
        var edf = RtosSim.run(p.tasks(), Policy.EDF, Protocol.NONE, p.horizon());
        assertFalse(edf.anyMiss(), "EDF schedules U = 0.971");
        assertTrue(RtosSim.analysis(p.tasks(), Policy.EDF, Protocol.NONE).contains("schedulable"));
    }

    @Test void priorityInversionAndInheritance() {
        var p = preset("Priority inversion");
        var r = RtosSim.run(p.tasks(), p.policy(), Protocol.NONE, p.horizon());
        //                        t: 0123456789012
        assertEquals("..XBBBBBBBBCX", row(r, 0, 0, 13), "High blocks from t=3 until Low unlocks at t=11");
        assertEquals("...XXXXXX....", row(r, 1, 0, 13), "Medium runs while High waits: unbounded inversion");
        assertEquals("XCrrrrrrrCCrr", row(r, 2, 0, 13));
        assertTrue(r.anyMiss());
        assertEquals(11, r.worstResponse()[0]);

        var pip = RtosSim.run(p.tasks(), p.policy(), Protocol.PRIORITY_INHERITANCE, p.horizon());
        assertEquals("..XBBCX......", row(pip, 0, 0, 13));
        assertEquals("XCrCCrrrrrrrr", row(pip, 2, 0, 13), "Low inherits High's priority and finishes its critical section");
        assertFalse(pip.anyMiss());
        assertEquals(5, pip.worstResponse()[0]);
        assertTrue(pip.events().stream().anyMatch(e -> e.text().contains("inherited priority")));
        // RTA with blocking B = 3 (Low's critical section): R_High = 3 + 3 = 6 ≤ 10
        assertEquals(6, RtosSim.responseTimes(p.tasks(), p.policy(), Protocol.PRIORITY_INHERITANCE)[0]);
    }

    @Test void inputValidation() {
        assertThrows(IllegalArgumentException.class, () -> Task.of("x", 1, 0, 5));
        assertThrows(IllegalArgumentException.class, () -> new Task("x", 1, 0, 2, 5, 5, "M", 1, 3));
        assertThrows(IllegalArgumentException.class, () -> RtosSim.run(List.of(), Policy.EDF, Protocol.NONE, 10));
        assertEquals(State.IDLE, RtosSim.run(List.of(new Task("x", 1, 3, 1, 10, 10, "", 0, 0)), Policy.EDF, Protocol.NONE, 5).timeline()[0][0]);
    }
}
