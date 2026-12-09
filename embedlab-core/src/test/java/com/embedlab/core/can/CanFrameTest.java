package com.embedlab.core.can;

import org.junit.jupiter.api.Test;

import java.util.Random;

import static org.junit.jupiter.api.Assertions.*;

class CanFrameTest {

    private static CanFrame decode(boolean[] bits, boolean ackByReceiver) {
        CanFrame.Decoder d = new CanFrame.Decoder();
        for (int i = 0; i < bits.length; i++) {
            boolean b = bits[i];
            CanFrame.Decoder.Status s = d.feed(b);
            if (s == CanFrame.Decoder.Status.ACK_SLOT && ackByReceiver) bits[i + 1] = false;   // a receiver drives ACK
            if (s == CanFrame.Decoder.Status.ERROR) fail(d.error() + " at bit " + i);
            if (s == CanFrame.Decoder.Status.DONE) { assertTrue(d.crcOk()); assertEquals(ackByReceiver, d.acked()); return d.frame(); }
        }
        fail("frame did not complete");
        return null;
    }

    @Test void roundTripAndStuffing() {
        Random r = new Random(1);
        for (int k = 0; k < 500; k++) {
            int n = r.nextInt(9);
            byte[] data = new byte[n];
            r.nextBytes(data);
            if (k % 7 == 0) java.util.Arrays.fill(data, (byte) 0);           // long runs → many stuff bits
            if (k % 11 == 0) java.util.Arrays.fill(data, (byte) 0xFF);
            CanFrame f = new CanFrame(k == 0 ? 0 : r.nextInt(0x800), data);
            int[] len = new int[1];
            boolean[] bits = f.transmitBits(len);
            int run = 1;
            for (int i = 1; i < len[0]; i++) {
                run = bits[i] == bits[i - 1] ? run + 1 : 1;
                assertTrue(run <= 5, "six equal bits in the stuffed region of " + f);
            }
            assertEquals(f, decode(bits, true));
        }
    }

    @Test void stuffingExample() {
        // ID 0 with no data: SOF + eleven 0s needs stuff bits after every five equal bits
        boolean[] bits = new CanFrame(0, new byte[0]).transmitBits(null);
        assertFalse(bits[0]);
        for (int i = 1; i < 5; i++) assertFalse(bits[i]);
        assertTrue(bits[5], "stuff bit after five dominant bits");
        assertEquals(0x7FF, new CanFrame(0x7FF, new byte[]{1}).id());
        assertThrows(IllegalArgumentException.class, () -> new CanFrame(0x800, new byte[0]));
    }

    @Test void corruptedFrameFailsCrc() {
        CanFrame f = new CanFrame(0x123, new byte[]{1, 2, 3});
        boolean[] bits = f.transmitBits(null);
        bits[25] = !bits[25];
        CanFrame.Decoder d = new CanFrame.Decoder();
        boolean crcBad = false;
        for (boolean b : bits) {
            var s = d.feed(b);
            if (s == CanFrame.Decoder.Status.ERROR) { crcBad = true; break; }
            if (d.headerComplete() && !d.crcOk()) { crcBad = true; break; }
        }
        assertTrue(crcBad);
    }
}
