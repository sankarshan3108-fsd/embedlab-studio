package com.embedlab.hdl;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/** Clock generator + stimulus table drive the Exp 10 FSM; the generated GHDL testbench is well formed. */
class VhdlTestbenchTest {

    @Test void fsmWithClockAndTable() {
        VhdlTestbench tb = new VhdlTestbench(VhdlSim.elaborate(VhdlManualTest.EXP10_DYNAMIC))
                .clock("clk", 20)
                .table("""
                        # reset, then a car arrives
                        0  rst=1 car_sensor=0
                        25 rst=0
                        45 car_sensor=1
                        """);
        tb.runUntil(200);
        Waveform w = tb.waveform();
        // rising edges at 10, 30, 50, 70, 90 …: car seen at 50 → green, 70 → yellow, 90 → red, 110 → green
        assertEquals("100", w.traces().get("lights").valueAt(55 - 10));
        assertEquals("001", w.traces().get("lights").valueAt(55));
        assertEquals("010", w.traces().get("lights").valueAt(75));
        assertEquals("100", w.traces().get("lights").valueAt(95));
        assertEquals("001", w.traces().get("lights").valueAt(115));
        assertEquals("s_green", w.traces().get("current_state").valueAt(55));
        String vcd = w.toVcd("traffic_fsm");
        assertTrue(vcd.contains("$var string 1"), "enumeration traced as string");
    }

    @Test void generatedTestbenchIsVhdl() {
        VhdlTestbench tb = new VhdlTestbench(VhdlSim.elaborate(VhdlManualTest.EXP12_STATIC))
                .clock("pulse_in", 10).table("0 rst=1\n15 rst=0");
        tb.runUntil(100);
        String src = tb.toVhdl(100);
        assertTrue(src.contains("uut: entity work.pulse_counter port map (pulse_in => pulse_in"), src);
        assertTrue(src.contains("wait for 15 ns;"), src);
        assertTrue(src.contains("rst <= '0';"), src);
        assertEquals("1001", tb.sim().text("count_out"), "rising edges at 25, 35 … 95 after reset → 9");
    }
}
