package com.embedlab.vmcu;

import com.embedlab.core.PinDrive;
import com.embedlab.core.calc.Formulas;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class VmcuTest {

    private static Vmcu mcu() { return new Vmcu("U1", 16_000_000, 3.3, null); }

    private static long reg(String name) { return VmcuRegisters.byName(name).address(); }

    private static void w(Vmcu m, String name, long v) { m.write(reg(name), 4, v); }

    private static long r(Vmcu m, String name) { return m.read(reg(name), 4); }

    @Test void gpioOutputsPullsAndAtomicSetClear() {
        Vmcu m = mcu();
        w(m, "GPIOA_DIR", 1 << 5);
        assertEquals(PinDrive.Mode.DRIVE, m.pinDrive(5).mode());
        assertEquals(0.0, m.pinDrive(5).voltage());
        w(m, "GPIOA_SET", 1 << 5);
        assertEquals(1 << 5, r(m, "GPIOA_OUT"));
        assertEquals(3.3, m.pinDrive(5).voltage(), 1e-9);
        w(m, "GPIOA_CLR", 1 << 5);
        assertEquals(0, r(m, "GPIOA_OUT"));
        // PC13 input with pull-up: PUPD bits 27:26 = 01
        w(m, "GPIOC_PUPD", 1L << 26);
        assertEquals(PinDrive.Mode.PULL_UP, m.pinDrive(32 + 13).mode());
        assertEquals(PinDrive.Mode.HIGH_Z, m.pinDrive(32 + 12).mode());
        // byte write to the second byte of GPIOA_OUT sets PA8..PA15 only
        w(m, "GPIOA_DIR", 0xFFFF);
        m.write(reg("GPIOA_OUT") + 1, 1, 0x81);
        assertEquals(0x8100, r(m, "GPIOA_OUT"));
    }

    @Test void inputSamplingUsesThresholds() {
        Vmcu m = mcu();
        m.sampleInput(3, 3.0, false);
        assertEquals(1 << 3, r(m, "GPIOA_IN"));
        m.sampleInput(3, 1.6, false);   // between VIL (0.99) and VIH (2.31): undefined → keeps last value
        assertEquals(1 << 3, r(m, "GPIOA_IN"));
        m.sampleInput(3, 0.2, false);
        assertEquals(0, r(m, "GPIOA_IN"));
    }

    @Test void floatingInputWarns() {
        Vmcu m = mcu();
        for (int i = 0; i < 20; i++) m.sampleInput(4, Double.NaN, true, true);
        m.sampleInput(9, Double.NaN, true, false);           // unused pin: silent
        assertTrue(m.drainWarnings().isEmpty(), "no warning until the program reads the pin");
        m.peek(reg("GPIOA_IN"), 4);
        assertTrue(m.drainWarnings().isEmpty(), "the register view does not count as a program read");
        r(m, "GPIOA_IN");
        List<String> w = m.drainWarnings();
        assertEquals(1, w.size(), w.toString());
        assertTrue(w.get(0).contains("PA4") && w.get(0).contains("floating"));
    }

    @Test void timerOverflowPeriodMatchesFormula() {
        Vmcu m = mcu();
        // 16 MHz, PSC = 15, ARR = 999 → 1 ms period (16 000 cycles)
        w(m, "TIM0_PSC", 15);
        w(m, "TIM0_ARR", 999);
        w(m, "TIM0_CTRL", 1);
        assertEquals(16_000, m.nextPeripheralEventCycle());
        m.advanceTo(15_999);
        assertEquals(0, r(m, "TIM0_SR") & 1);
        assertEquals(999, r(m, "TIM0_CNT"));
        m.advanceTo(16_000);
        assertEquals(1, r(m, "TIM0_SR") & 1, "UIF set exactly after (PSC+1)(ARR+1) cycles");
        assertEquals(0, r(m, "TIM0_CNT"));
        w(m, "TIM0_SR", 1);   // write 1 to clear
        assertEquals(0, r(m, "TIM0_SR") & 1);
        assertEquals(1e-3, Formulas.timerPeriod(16e6, 15, 999), 1e-15);
        m.advanceTo(32_000);
        assertEquals(1, r(m, "TIM0_SR") & 1);
    }

    @Test void pwmDutyAndEdgesOnChannelPin() {
        Vmcu m = mcu();
        List<long[]> edges = new ArrayList<>();
        m.setPinListener((pin, cyc) -> { if (pin == 6) edges.add(new long[]{cyc, m.pinDrive(6).voltage() > 1 ? 1 : 0}); });
        w(m, "GPIOA_DIR", 1 << 6);                 // PA6 = TIM0_CH1 as output
        w(m, "TIM0_PSC", 0);
        w(m, "TIM0_ARR", 99);                      // 100 ticks period = 6.25 µs → 160 kHz
        w(m, "TIM0_CCR1", 25);                     // 25 % duty
        w(m, "TIM0_CTRL", 1 | (1 << 3));
        edges.clear();
        m.advanceTo(1000);
        long high = 0, last = -1;
        boolean lvl = true;
        long start = 0;
        for (long[] e : edges) {
            if (lvl) high += e[0] - start;
            start = e[0];
            lvl = e[1] == 1;
        }
        // first falling edge after 25 cycles, rising every 100 cycles
        assertEquals(25, edges.get(0)[0]);
        assertEquals(0, edges.get(0)[1]);
        assertEquals(100, edges.get(1)[0]);
        assertEquals(1, edges.get(1)[1]);
        assertEquals(0.25, Formulas.pwmDuty(25, 99), 1e-12);
        assertTrue(high > 0 && last == -1);
    }

    @Test void compareFlagAndInterruptPending() {
        Vmcu m = mcu();
        w(m, "TIM1_ARR", 999);
        w(m, "TIM1_CCR1", 300);
        w(m, "TIM1_CTRL", 1 | 4);                  // CEN + CC1IE
        w(m, "NVIC_EN", 1L << Irq.TIM1.number());
        m.advanceTo(299);
        assertNull(m.pendingInterrupt());
        m.advanceTo(300);
        assertEquals(2, r(m, "TIM1_SR") & 2);
        assertEquals(Irq.TIM1, m.pendingInterrupt());
        m.enterInterrupt(Irq.TIM1);
        w(m, "TIM1_SR", 2);
        m.exitInterrupt(Irq.TIM1);
        assertNull(m.pendingInterrupt());
        assertEquals(1, m.interruptCount());
    }

    @Test void inputCaptureRecordsCount() {
        Vmcu m = mcu();
        w(m, "TIM2_PSC", 15);                      // 1 MHz tick
        w(m, "TIM2_CTRL", 1 | (1 << 5));           // CEN + IC1EN (rising) on PB0
        m.advanceTo(16 * 580);                     // 580 µs later
        m.sampleInput(16, 3.3, false);             // rising edge on PB0
        assertEquals(580, r(m, "TIM2_CCR1"));
        assertEquals(2, r(m, "TIM2_SR") & 2);
    }

    @Test void extiEdgesSetPendingAndNeedClearing() {
        Vmcu m = mcu();
        w(m, "EXTI_PORTSEL", 2L << (2 * 13));      // line 13 ← port C
        w(m, "EXTI_FTSR", 1 << 13);
        w(m, "EXTI_IMR", 1 << 13);
        w(m, "NVIC_EN", 1L << Irq.EXTI4_15.number());
        m.sampleInput(32 + 13, 3.3, false);        // rising: not selected
        assertNull(m.pendingInterrupt());
        m.sampleInput(32 + 13, 0.0, false);        // falling edge → pending
        assertEquals(Irq.EXTI4_15, m.pendingInterrupt());
        assertEquals(1 << 13, r(m, "EXTI_PR"));
        // an edge on PA13 does not trigger line 13 (port C is selected)
        w(m, "EXTI_PR", 1 << 13);
        m.sampleInput(13, 3.3, false);
        m.sampleInput(13, 0.0, false);
        assertNull(m.pendingInterrupt());
    }

    @Test void nvicPriorityPreemptionAndPrimask() {
        Vmcu m = mcu();
        w(m, "NVIC_EN", (1L << Irq.TIM0.number()) | (1L << Irq.TIM1.number()));
        // TIM0 priority 5, TIM1 priority 1 (more urgent). NVIC_PRI1 holds IRQs 4..7: TIM0 = byte 1, TIM1 = byte 2
        w(m, "NVIC_PRI1", (5L << 8) | (1L << 16));
        w(m, "NVIC_PEND", (1L << Irq.TIM0.number()) | (1L << Irq.TIM1.number()));
        assertEquals(Irq.TIM1, m.pendingInterrupt(), "lower number = higher priority");
        m.enterInterrupt(Irq.TIM1);
        assertNull(m.pendingInterrupt(), "TIM0 (prio 5) cannot preempt TIM1 (prio 1)");
        m.exitInterrupt(Irq.TIM1);
        assertEquals(Irq.TIM0, m.pendingInterrupt());
        m.setGlobalInterrupts(false);
        assertNull(m.pendingInterrupt());
        assertEquals(1, r(m, "SYS_PRIMASK"));
    }

    @Test void unmappedAccessFaults() {
        Vmcu m = mcu();
        assertThrows(Bus.BusFault.class, () -> m.read(0x3000_0000L, 4));
        assertThrows(Bus.BusFault.class, () -> m.write(Vmcu.FLASH_BASE, 4, 1));
        m.write(Vmcu.SRAM_BASE + 100, 4, 0xDEADBEEFL);
        assertEquals(0xEF, m.read(Vmcu.SRAM_BASE + 100, 1));
        assertEquals(0xDEADBEEFL, m.read(Vmcu.SRAM_BASE + 100, 4));
    }

    @Test void headerContainsRegisterMacros() {
        String h = VmcuRegisters.header();
        assertTrue(h.contains("#define GPIOA_OUT        (*(volatile uint32_t *)0x40010004UL)"));
        assertTrue(h.contains("#define TIM0_IRQn"));
        assertTrue(h.contains("#define LED_BUILTIN PA5"));
        assertEquals(0x40010004L, VmcuRegisters.byName("GPIOA_OUT").address());
        assertEquals(0xE000E100L, VmcuRegisters.byName("NVIC_EN").address());
    }
}
