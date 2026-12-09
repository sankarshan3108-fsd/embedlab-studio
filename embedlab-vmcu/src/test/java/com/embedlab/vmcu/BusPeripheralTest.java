package com.embedlab.vmcu;

import com.embedlab.core.PinDrive;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class BusPeripheralTest {

    static Vmcu mcu(String n) { return new Vmcu(n, 16_000_000, 3.3, null); }

    static void w(Vmcu m, String reg, long v) { m.writeRegister(VmcuRegisters.byName(reg).address(), (int) v, -1); }
    static int r(Vmcu m, String reg) { return m.readRegister(VmcuRegisters.byName(reg).address()); }

    static boolean high(PinDrive d) {
        return switch (d.mode()) { case DRIVE -> d.voltage() > 1.5; case OPEN_DRAIN_LOW, PULL_DOWN -> false; default -> true; };
    }

    @Test void spiLoopbackAllModes() {
        for (int mode = 0; mode < 4; mode++) {
            Vmcu m = mcu("U1");
            w(m, "SPI0_CTRL", 1 | ((mode >> 1) << 2) | ((mode & 1) << 3));   // EN, CPOL = mode b1, CPHA = mode b0, DIV 0
            w(m, "SPI0_DATA", 0xA5);
            assertTrue((r(m, "SPI0_STAT") & 2) != 0, "busy");
            int edges = 0;
            boolean last = high(m.pinDrive(Spi.SCK));
            assertEquals((mode & 2) != 0, last, "SCK idles at CPOL");
            for (int c = 0; c < 64; c++) {
                m.sampleInput(Spi.MISO, high(m.pinDrive(Spi.MOSI)) ? 3.3 : 0, false);   // MOSI wired to MISO
                m.advanceTo(m.cycles() + 1);
                boolean s = high(m.pinDrive(Spi.SCK));
                if (s != last) edges++;
                last = s;
            }
            assertEquals(16, edges, "8 clock pulses, mode " + mode);
            assertEquals(0xA5, r(m, "SPI0_DATA"), "loopback, mode " + mode);
            assertEquals(1, r(m, "SPI0_STAT") & 3, "idle and ready");
        }
    }

    @Test void i2cAckNackAndPullUpWarning() {
        Vmcu m = mcu("U1");
        w(m, "I2C0_CTRL", 1);
        // nobody on the bus, lines pulled up: the address byte is not acknowledged
        Runnable lines = () -> {
            m.sampleInput(I2c.SCL, high(m.pinDrive(I2c.SCL)) ? 3.3 : 0, false);
            m.sampleInput(I2c.SDA, high(m.pinDrive(I2c.SDA)) ? 3.3 : 0, false);
        };
        lines.run();
        w(m, "I2C0_CMD", 1);
        for (int i = 0; i < 1000; i++) { m.advanceTo(m.cycles() + 10); lines.run(); }
        assertEquals(16, r(m, "I2C0_STAT") & 0x11, "START done, not busy");
        w(m, "I2C0_DATA", 0x50 << 1);
        w(m, "I2C0_CMD", 3);
        for (int i = 0; i < 2000; i++) { m.advanceTo(m.cycles() + 10); lines.run(); }
        assertEquals(0, r(m, "I2C0_STAT") & 2, "NACK: no device answered");
        // a device holding SDA low during the 9th clock acknowledges
        w(m, "I2C0_CMD", 3);
        for (int i = 0; i < 2000; i++) {
            m.advanceTo(m.cycles() + 10);
            m.sampleInput(I2c.SCL, high(m.pinDrive(I2c.SCL)) ? 3.3 : 0, false);
            m.sampleInput(I2c.SDA, 0, false);
        }
        assertEquals(2, r(m, "I2C0_STAT") & 2, "ACK");
        // floating lines (no pull-up resistors) are reported
        Vmcu m2 = mcu("U2");
        w(m2, "I2C0_CTRL", 1);
        assertEquals(PinDrive.Mode.HIGH_Z, m2.pinDrive(I2c.SDA).mode(), "released open-drain line");
        m2.sampleInput(I2c.SDA, 0, true);
        m2.sampleInput(I2c.SCL, 0, true);
        w(m2, "I2C0_CMD", 1);
        m2.advanceTo(m2.cycles() + 2000);
        assertTrue(m2.drainWarnings().stream().anyMatch(s -> s.contains("pull-up")));
    }

    @Test void dmaCopiesMemory() {
        Vmcu m = mcu("U1");
        for (int i = 0; i < 16; i++) m.write(Vmcu.SRAM_BASE + i, 1, i * 3);
        w(m, "DMA_CH0_SRC", Vmcu.SRAM_BASE);
        w(m, "DMA_CH0_DST", Vmcu.SRAM_BASE + 0x100);
        w(m, "DMA_CH0_COUNT", 16);
        w(m, "DMA_CH0_CTRL", 1 | 8 | 16);                 // EN, SRCINC, DSTINC, bytes, memory-to-memory
        m.advanceTo(m.cycles() + 100);
        for (int i = 0; i < 16; i++) assertEquals(i * 3, m.read(Vmcu.SRAM_BASE + 0x100 + i, 1));
        assertEquals(1, r(m, "DMA_STAT") & 1, "TCIF0");
        assertEquals(0, r(m, "DMA_CH0_COUNT"));
        // a bad address stops the channel with an error flag
        w(m, "DMA_CH1_SRC", 0x1000);
        w(m, "DMA_CH1_DST", Vmcu.SRAM_BASE);
        w(m, "DMA_CH1_COUNT", 4);
        w(m, "DMA_CH1_CTRL", 1);
        m.advanceTo(m.cycles() + 100);
        assertEquals(8, r(m, "DMA_STAT") & 8, "TEIF1");
    }

    @Test void watchdogResetsUnlessRefreshed() {
        Vmcu m = mcu("U1");
        w(m, "WDT_KEY", 0x5555);
        w(m, "WDT_PR", 0);
        w(m, "WDT_RLR", 31);                               // 32 counts × 125 µs = 4 ms
        w(m, "WDT_KEY", 0xCCCC);
        for (int i = 0; i < 5; i++) { m.advanceTo(m.cycles() + 16_000 * 2); w(m, "WDT_KEY", 0xAAAA); }   // refresh every 2 ms
        assertEquals(0, m.pendingReset(), "refreshed in time");
        m.advanceTo(m.cycles() + 16_000 * 5);
        assertEquals(Vmcu.RESET_WDT, m.pendingReset(), "not refreshed for 5 ms → reset");
        Vmcu after = new Vmcu("U1", 16_000_000, 3.3, null, Vmcu.RESET_WDT);
        assertEquals(Vmcu.RESET_WDT, r(after, "SYS_RSTCAUSE"));
        w(after, "SYS_SWRESET", 0x5FA);
        assertEquals(Vmcu.RESET_SW, after.pendingReset());
    }

    /** Two or more controllers on a wired-AND bus (what transceivers + CANH/CANL do electrically). */
    static void runBus(long cycles, Vmcu... ms) {
        for (long c = 0; c < cycles; c++) {
            for (Vmcu m : ms) m.advanceTo(m.cycles() + 1);
            boolean bus = true;
            for (Vmcu m : ms) bus &= high(m.pinDrive(Can.TX));
            for (Vmcu m : ms) m.sampleInput(Can.RX, bus ? 3.3 : 0, false);
        }
    }

    @Test void canFrameAndArbitration() {
        Vmcu a = mcu("A"), b = mcu("B");
        for (Vmcu m : new Vmcu[]{a, b}) { w(m, "CAN0_CTRL", 1); m.sampleInput(Can.RX, 3.3, false); }
        runBus(32 * 20, a, b);                             // bus idle
        w(a, "CAN0_TXID", 0x123);
        w(a, "CAN0_TXDLC", 3);
        w(a, "CAN0_TXDATA0", 0x030201);
        w(a, "CAN0_TXREQ", 1);
        runBus(32 * 200, a, b);
        assertEquals(2, r(a, "CAN0_STAT") & 2, "TXOK: B acknowledged");
        assertEquals(4, r(b, "CAN0_STAT") & 4, "B has a message");
        assertEquals(0x123, r(b, "CAN0_RXID"));
        assertEquals(3, r(b, "CAN0_RXDLC"));
        assertEquals(0x030201, r(b, "CAN0_RXDATA0"));
        w(b, "CAN0_RXPOP", 1);
        w(a, "CAN0_STAT", 2);
        // both start at the same moment: the lower identifier (B, 0x0F0) wins; A retries afterwards
        w(a, "CAN0_TXID", 0x100);
        w(a, "CAN0_TXDLC", 1);
        w(a, "CAN0_TXDATA0", 0xAA);
        w(b, "CAN0_TXID", 0x0F0);
        w(b, "CAN0_TXDLC", 1);
        w(b, "CAN0_TXDATA0", 0xBB);
        w(a, "CAN0_TXREQ", 1);
        w(b, "CAN0_TXREQ", 1);
        runBus(32 * 400, a, b);
        assertEquals(16, r(a, "CAN0_STAT") & 16, "A lost arbitration");
        assertEquals(0x0F0, r(a, "CAN0_RXID"), "A received B's frame first");
        assertEquals(2, r(a, "CAN0_STAT") & 2, "then A's own frame went out");
        assertEquals(0x100, r(b, "CAN0_RXID"));
        assertEquals(0xAA, r(b, "CAN0_RXDATA0") & 0xFF);
        // alone on the bus nobody acknowledges
        Vmcu c = mcu("C");
        w(c, "CAN0_CTRL", 1);
        c.sampleInput(Can.RX, 3.3, false);
        runBus(32 * 20, c);
        w(c, "CAN0_TXID", 1);
        w(c, "CAN0_TXREQ", 1);
        runBus(32 * 2500, c);
        assertEquals(8, r(c, "CAN0_STAT") & 8, "ACKERR");
        assertTrue(c.drainWarnings().stream().anyMatch(s -> s.contains("acknowledged")));
    }
}
