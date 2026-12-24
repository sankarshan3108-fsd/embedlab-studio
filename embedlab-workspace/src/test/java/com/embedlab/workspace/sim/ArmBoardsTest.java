package com.embedlab.workspace.sim;

import com.embedlab.isa.arm.ArmCore;
import com.embedlab.workspace.boards.Lpc2148Board;
import com.embedlab.workspace.boards.Lpc2148BoardModel;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;

/** Module III/IV programs on the ARM7TDMI core and LPC2148 boards, in a circuit (Exp 7 dynamic, 8, 9, 11). */
@Timeout(value = 180, unit = TimeUnit.SECONDS)
class ArmBoardsTest {

    static final String EXP7_DYNAMIC = """
            #include <stdio.h>
            #include <stdint.h>
            int32_t arm_dot_product(const int32_t *samples, const int32_t *weights, int len) {
                int32_t acc = 0;
                for (int i = 0; i < len; i++) {
                    int32_t s = samples[i];
                    int32_t w = weights[i];
                    __asm__ volatile (
                        "MLA %0, %1, %2, %0"
                        : "+r" (acc)
                        : "r" (s), "r" (w)
                    );
                }
                return acc;
            }
            int main(void) {
                int32_t dynamicSamples[4] = {15, 22, 18, 30};
                int32_t coeffs[4] = {1, 2, 2, 1};
                int32_t filteredOut = arm_dot_product(dynamicSamples, coeffs, 4);
                printf("Filtered MAC Output: %ld\\n", (long)filteredOut);
                return 0;
            }
            """;

    static final String EXP9_DYNAMIC = """
            #include <stdint.h>
            volatile uint32_t irq_event_count = 0;
            void __attribute__((interrupt("IRQ"))) EINT0_IRQHandler(void) {
                irq_event_count++;
                *(volatile uint32_t *)0xE01FC140 = 0x01; // Clear EXTINT flag
                *(volatile uint32_t *)0xFFFFF030 = 0x00; // Acknowledge VICVectAddr
            }
            int main(void) {
                while (1) {
                    if (irq_event_count > 0) {
                        // Main background loop reacts dynamically to hardware IRQ count
                    }
                }
            }
            """;

    static final String EXP11_STATIC = """
            #include <lpc214x.h>
            void delay_ms(unsigned int count) {
                for (unsigned int i = 0; i < count * 3000; i++);
            }
            int main(void) {
                PINSEL0 &= ~(0xFF << 16);   // Select GPIO function for P0.8 - P0.11
                IODIR0  |=  (0x0F << 8);    // Set P0.8 - P0.11 as outputs
                while (1) {
                    for (int bit = 8; bit <= 11; bit++) {
                        IOSET0 = (1 << bit);
                        delay_ms(250);
                        IOCLR0 = (1 << bit);
                    }
                }
            }
            """;

    static final String EXP11_DYNAMIC = """
            #include <lpc214x.h>
            int main(void) {
                PINSEL0 = 0x00000000;        // All P0.0 - P0.15 as GPIO
                IODIR0 &= ~(0x0F << 0);      // P0.0 - P0.3 as Inputs (Switches)
                IODIR0 |=  (0x0F << 8);      // P0.8 - P0.11 as Outputs (LEDs)
                while (1) {
                    unsigned int sw_state = (~IOPIN0) & 0x0F;
                    IOCLR0 = (0x0F << 8);
                    IOSET0 = (sw_state << 8);
                }
            }
            """;

    private Bench b;

    @AfterEach void stop() { if (b != null) b.stop(); }

    private Lpc2148BoardModel board() { return (Lpc2148BoardModel) b.engine.model("U1"); }

    @Test void exp7DynamicInlineMlaPrints125() {
        b = new Bench().boardFiles("U1", Lpc2148Board.TYPE_ARM7, 0, 0, "kernel_static.s", ManualArm.EXP7_STATIC, "kernel_dynamic.c", EXP7_DYNAMIC, "dynamic")
                .part("G", "GROUND", 200, 200).net("GND", "U1.GND", "G.GND").start().runMs(5);
        assertTrue(b.reports.stream().noneMatch(SimEnvironment.Report::error), b.reports.toString());
        assertEquals(List.of("Filtered MAC Output: 125"), b.lines("U1"));
        assertEquals("main() returned", board().statusText());
    }

    @Test void exp7StaticOnTheCoreBoardViaCallLabel() {
        b = new Bench().boardFiles("U1", Lpc2148Board.TYPE_ARM7, 0, 0, "kernel_static.s", ManualArm.EXP7_STATIC, null, null, "static",
                "entry", "mac_static_test").part("G", "GROUND", 200, 200).net("GND", "U1.GND", "G.GND").start().runMs(1);
        ArmCore core = board().core();
        assertEquals(76, core.reg(4));
        assertEquals(0, core.reg(5));
        assertEquals("N0 Z1 C1 V0", ArmCore.flags(core.cpsr()).substring(0, 11));
        assertEquals("Returned (BX LR)", board().statusText());
    }

    @Test void exp8DynamicWithInputMemory() {
        b = new Bench().boardFiles("U1", Lpc2148Board.TYPE_ARM7, 0, 0, "buffer.s", ManualArm.EXP8_DYNAMIC, null, null, "static",
                "entry", "dynamic_buffer_scale", "args", "0x40000100, 0x40000200, 4, 2", "memInit", "0x40000100: 10 20 30 40")
                .part("G", "GROUND", 200, 200).net("GND", "U1.GND", "G.GND").start().runMs(1);
        ArmCore core = board().core();
        assertEquals(0x40000110, core.reg(0));
        assertEquals(0x40000210, core.reg(1));
        assertEquals(80, (int) board().lpc().peek(0x4000020CL, 4));
    }

    @Test void exp9StaticOnTheBoard() throws Exception {
        b = new Bench().boardFiles("U1", Lpc2148Board.TYPE_ARM7, 0, 0, "modes.s", ManualArm.EXP9_STATIC, "buffer.s", ManualArm.EXP8_DYNAMIC, "static")
                .part("G", "GROUND", 200, 200).net("GND", "U1.GND", "G.GND");
        b.p.title = "Exp 9 - Processor modes (ARM7TDMI)";
        com.embedlab.workspace.io.PracticalIO.save(b.p, java.nio.file.Path.of("target", "test-practicals", "exp9-arm.embl"), null);
        b.start().runMs(1);
        ArmCore core = board().core();
        assertEquals(0x56, core.reg(0));
        assertEquals(0x10, core.reg(1));
        assertEquals(ArmCore.USR, core.mode());
        assertTrue(board().statusText().startsWith("Waiting (B .)"), board().statusText());
    }

    @Test void exp9DynamicCountsEint0Irqs() {
        b = new Bench().boardFiles("U1", Lpc2148Board.TYPE_LPC2148, 0, 0, "lpc_static.c", "int main(void){while(1){}}", "lpc_dynamic.c", EXP9_DYNAMIC, "dynamic")
                .part("G", "GROUND", 300, 300).net("GND", "U1.GND", "G.GND").start().runMs(5);
        assertTrue(b.reports.stream().noneMatch(SimEnvironment.Report::error), b.reports.toString());
        assertEquals(0, count());
        b.engine.press("U1", true);
        b.runMs(0.02);
        b.engine.press("U1", false);
        b.runMs(2);
        long afterOne = count();
        assertTrue(afterOne >= 1, "the IRQ handler ran: " + afterOne);
        b.runMs(5);
        assertEquals(afterOne, count(), "no more IRQs once the button is released");
        b.engine.press("U1", true);
        b.runMs(0.02);
        b.engine.press("U1", false);
        b.runMs(2);
        assertTrue(count() > afterOne, "a second press counts again");
        assertTrue(board().lpc().interruptCount() >= 2);
    }

    private long count() {
        var m = board();
        var v = m.program().globals().stream().filter(x -> x.name.equals("irq_event_count")).findFirst().orElseThrow();
        return m.lpc().peek(v.address, 4);
    }

    @Test void exp11ChaserOrder() {
        b = new Bench().boardFiles("U1", Lpc2148Board.TYPE_LPC2148, 0, 0, "lpc_static.c", EXP11_STATIC, null, null, "static")
                .part("G", "GROUND", 300, 300).net("GND", "U1.GND", "G.GND");
        for (int k = 0; k < 4; k++) {
            b.part("R" + k, "RESISTOR", 400, -100 + 60 * k, "resistance", "220").part("D" + k, "LED", 500, -100 + 60 * k)
                    .net("O" + k, "U1.P0." + (8 + k), "R" + k + ".1").net("A" + k, "R" + k + ".2", "D" + k + ".A").net("GND", "D" + k + ".K");
        }
        b.start();
        List<Integer> order = new ArrayList<>();
        int last = -1;
        for (int t = 0; t < 2200; t += 10) {
            b.runMs(10);
            int on = -1;
            for (int k = 0; k < 4; k++) if (b.v("U1", "P0." + (8 + k)) > 2.5) on = k;
            if (on >= 0 && on != last) { order.add(on); last = on; }
        }
        assertTrue(order.size() >= 5, order.toString());
        for (int i = 0; i < order.size(); i++) assertEquals(i % 4, order.get(i), "chaser order P0.8 → P0.11: " + order);
    }

    @Test void exp11SwitchesDriveMatchingLeds() {
        b = new Bench().boardFiles("U1", Lpc2148Board.TYPE_LPC2148, 0, 0, "lpc_dynamic.c", EXP11_DYNAMIC, null, null, "static")
                .part("SW", "SWITCH_ARRAY4", -400, 0).part("G", "GROUND", 300, 300).net("GND", "U1.GND", "G.GND", "SW.COM");
        for (int k = 0; k < 4; k++) {
            b.part("P" + k, "RESISTOR", -250, -100 + 60 * k, "resistance", "10k").net("S" + k, "U1.P0." + k, "SW.K" + (k + 1), "P" + k + ".1").net("V33", "P" + k + ".2", "U1.3V3");
            b.part("R" + k, "RESISTOR", 400, -100 + 60 * k, "resistance", "220").part("D" + k, "LED", 500, -100 + 60 * k)
                    .net("O" + k, "U1.P0." + (8 + k), "R" + k + ".1").net("A" + k, "R" + k + ".2", "D" + k + ".A").net("GND", "D" + k + ".K");
        }
        b.start().runMs(2);
        // the manual's loop clears all four LEDs (IOCLR0) and sets the pressed ones again (IOSET0) every pass, so a lit LED
        // dips LOW for a few cycles each iteration: measure the share of time each pin is HIGH, as the eye (and the LED) average it
        for (int k = 0; k < 4; k++) assertTrue(highShare(8 + k) < 0.1, "all off with no switch closed");
        b.engine.setProperty("SW", "k2", "true");
        b.engine.setProperty("SW", "k4", "true");
        b.runMs(2);
        assertTrue(highShare(9) > 0.5, "switch 2 (P0.1) → LED on P0.9: " + highShare(9));
        assertTrue(highShare(11) > 0.5, "switch 4 (P0.3) → LED on P0.11");
        assertTrue(highShare(8) < 0.1 && highShare(10) < 0.1);
    }

    private double highShare(int pin) {
        int high = 0, n = 60;
        for (int i = 0; i < n; i++) {
            b.runMs(0.0137);
            if (b.v("U1", "P0." + pin) > 2.5) high++;
        }
        return high / (double) n;
    }
}
