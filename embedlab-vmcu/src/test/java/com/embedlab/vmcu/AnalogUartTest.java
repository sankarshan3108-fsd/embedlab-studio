package com.embedlab.vmcu;

import com.embedlab.core.calc.Formulas;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** ADC, DAC and UART accuracy tests (Section 13.3: ADC conversion, UART frame bits). */
class AnalogUartTest {

    private static Vmcu mcu() { return new Vmcu("U1", 16_000_000, 3.3, null); }

    private static long reg(String n) { return VmcuRegisters.byName(n).address(); }

    private static void w(Vmcu m, String n, long v) { m.write(reg(n), 4, v); }

    private static long r(Vmcu m, String n) { return m.read(reg(n), 4); }

    @Test void adcConversionCodeAndTiming() {
        Vmcu m = mcu();
        m.sampleInput(0, 1.65, false);                              // PA0 = CH0
        w(m, "ADC_CTRL", 1 | 2);                                     // EN | START, CH0, Vref = VDD
        assertEquals(2, r(m, "ADC_STAT") & 2, "busy right after START");
        m.advanceTo(Vmcu.ADC_CONVERSION_CYCLES - 1);
        assertEquals(0, r(m, "ADC_STAT") & 1);
        m.advanceTo(Vmcu.ADC_CONVERSION_CYCLES);
        assertEquals(1, r(m, "ADC_STAT") & 1, "EOC after 112 cycles (7 µs at 16 MHz)");
        assertEquals(Formulas.adcCode(1.65, 3.3, 12), r(m, "ADC_DATA"));
        assertEquals(2048, r(m, "ADC_DATA"));

        // internal 2.5 V reference on CH4 (PC0)
        m.sampleInput(32, 1.65, false);
        w(m, "ADC_STAT", 1);
        w(m, "ADC_CTRL", 1 | 2 | (4 << 4) | 0x100);
        m.tick(Vmcu.ADC_CONVERSION_CYCLES);
        assertEquals(2703, r(m, "ADC_DATA"));                        // floor(1.65 / 2.5 × 4096)
        // full scale clamps to 4095
        m.sampleInput(0, 5.0, false);
        w(m, "ADC_CTRL", 1 | 2);
        m.tick(Vmcu.ADC_CONVERSION_CYCLES);
        assertEquals(4095, r(m, "ADC_DATA"));
    }

    @Test void adcInterruptAndContinuousMode() {
        Vmcu m = mcu();
        m.sampleInput(1, 0.825, false);
        w(m, "NVIC_EN", 1L << Irq.ADC.number());
        w(m, "ADC_CTRL", 1 | 2 | 4 | 8 | (1 << 4));                  // EN START CONT EOCIE CH1
        m.tick(Vmcu.ADC_CONVERSION_CYCLES);
        assertEquals(Irq.ADC, m.pendingInterrupt());
        assertEquals(1024, r(m, "ADC_DATA"));
        assertEquals(2, r(m, "ADC_STAT") & 2, "continuous mode started the next conversion");
    }

    @Test void dacDrivesPa4() {
        Vmcu m = mcu();
        w(m, "DAC_DATA", 512);
        w(m, "DAC_CTRL", 1);
        assertEquals(1.65, m.pinDrive(Vmcu.DAC_PIN).voltage(), 1e-9);
        assertEquals(Formulas.dacVoltage(512, 3.3, 10), m.pinDrive(Vmcu.DAC_PIN).voltage(), 1e-12);
    }

    @Test void uartTransmitsExactFrame() {
        Vmcu m = mcu();
        int bit = 16 * (103 + 1);                                     // 1664 cycles at 9615 baud
        assertEquals(9615.38, Formulas.avrBaudFromUbrr(16e6, 103), 0.01);
        List<long[]> edges = new ArrayList<>();
        List<Integer> sent = new ArrayList<>();
        long[] sentAt = {0};
        m.setPinListener((pin, c) -> { if (pin == 9) edges.add(new long[]{c, m.pinDrive(9).voltage() > 1 ? 1 : 0}); });
        m.setUartListener((port, v, c) -> { sent.add(v); sentAt[0] = c; });
        w(m, "UART0_BAUD", 103);
        w(m, "UART0_CTRL", 1 | 2);
        edges.clear();
        assertEquals(1, r(m, "UART0_STAT") & 1, "TXE");
        w(m, "UART0_DATA", 'A');                                     // 0x41 = 0100 0001, LSB first
        m.advanceTo(20 * bit);
        assertEquals(List.of((int) 'A'), sent);
        assertEquals(10L * bit, sentAt[0], "8N1 frame = 10 bit times");
        assertEquals(Formulas.uartFrameBits(8, false, 1), 10);
        // start(0) b0=1 b1..b5=0 b6=1 b7=0 stop=1 → edges at 0, 1, 2, 7, 8, 9 bit times
        long[] expect = {0, bit, 2L * bit, 7L * bit, 8L * bit, 9L * bit};
        int[] levels = {0, 1, 0, 1, 0, 1};
        assertEquals(expect.length, edges.size(), () -> edges.stream().map(e -> e[0] + ":" + e[1]).toList().toString());
        for (int i = 0; i < expect.length; i++) {
            assertEquals(expect[i], edges.get(i)[0], "edge " + i);
            assertEquals(levels[i], edges.get(i)[1], "level after edge " + i);
        }
        assertEquals(2, r(m, "UART0_STAT") & 2, "TC once everything is sent");
    }

    @Test void uartLoopbackReceivesBitByBit() {
        Vmcu m = mcu();
        m.setPinListener((pin, c) -> { if (pin == 9) m.sampleInput(10, m.pinDrive(9).voltage(), false); });
        m.sampleInput(10, 3.3, false);                                // idle high
        w(m, "UART0_CTRL", 1 | 2 | 4);
        w(m, "UART0_DATA", 0x5A);
        w(m, "UART0_DATA", 0xC3);
        m.advanceTo(25L * 1664);
        assertEquals(2, r(m, "UART0_FIFO") & 0x1F);
        assertEquals(0x5A, r(m, "UART0_DATA"));
        assertEquals(0xC3, r(m, "UART0_DATA"));
        assertEquals(0, r(m, "UART0_STAT") & 4, "RX FIFO empty again");
    }

    @Test void injectedBytesArriveOneFrameApart() {
        Vmcu m = mcu();
        w(m, "UART1_CTRL", 1 | 4);
        m.uartReceive(1, "Hi".getBytes());
        m.advanceTo(10L * 1664 - 1);
        assertEquals(0, r(m, "UART1_FIFO") & 0x1F);
        m.advanceTo(10L * 1664);
        assertEquals(1, r(m, "UART1_FIFO") & 0x1F);
        m.advanceTo(20L * 1664);
        assertEquals('H', r(m, "UART1_DATA"));
        assertEquals('i', r(m, "UART1_DATA"));
    }

    @Test void receiverOffWarns() {
        Vmcu m = mcu();
        m.uartReceive(0, new byte[]{1});
        assertTrue(m.drainWarnings().stream().anyMatch(s -> s.contains("receiver is off")));
    }
}
