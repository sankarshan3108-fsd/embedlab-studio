package com.embedlab.vmcu;

/**
 * DMA controller at 0x40020000 with two channels (each 0x20 apart). A channel copies COUNT units of 1, 2 or 4 bytes
 * from SRC to DST without the CPU, either as fast as possible (memory-to-memory, one unit every 2 cycles) or one
 * unit per peripheral request (UART0 transmit FIFO not full, ADC end of conversion, SPI0 ready).
 *
 * Channel registers: CTRL (+0) EN b0, TCIE b1, SRCINC b3, DSTINC b4, SIZE b5–6 (0 byte, 1 half-word, 2 word),
 * TRIG b8–10 (0 none / memory-to-memory, 1 UART0 TX, 2 ADC, 3 SPI0) · SRC (+4) · DST (+8) · COUNT (+C, counts down).
 * DMA_STAT at +0x40: TCIF0 b0, TCIF1 b1, TEIF0 b2, TEIF1 b3 (write 1 to clear).
 */
final class Dma implements Vmcu.Periph {
    static final long BASE = 0x4002_0000L;
    static final int STAT = 0x40;

    private final Vmcu m;
    final int[] ctrl = new int[2], src = new int[2], dst = new int[2], count = new int[2];
    int stat;
    private final long[] next = {Long.MAX_VALUE, Long.MAX_VALUE};

    Dma(Vmcu m) { this.m = m; }

    int read(int off) {
        if (off == STAT) return stat;
        int ch = off / 0x20, r = off % 0x20;
        if (ch > 1) return 0;
        return switch (r) { case 0 -> ctrl[ch]; case 4 -> src[ch]; case 8 -> dst[ch]; case 0xC -> count[ch]; default -> 0; };
    }

    void write(int off, int v, int mask) {
        if (off == STAT) { stat &= ~(v & mask); return; }
        int ch = off / 0x20, r = off % 0x20;
        if (ch > 1) return;
        switch (r) {
            case 0 -> {
                ctrl[ch] = Vmcu.merge(ctrl[ch], v, mask) & 0x77B;
                next[ch] = (ctrl[ch] & 1) != 0 && count[ch] > 0 ? m.cyc() + 2 : Long.MAX_VALUE;
            }
            case 4 -> src[ch] = Vmcu.merge(src[ch], v, mask);
            case 8 -> dst[ch] = Vmcu.merge(dst[ch], v, mask);
            case 0xC -> count[ch] = Vmcu.merge(count[ch], v, mask) & 0xFFFF;
            default -> { }
        }
    }

    private int size(int ch) { return 1 << Math.min(2, (ctrl[ch] >> 5) & 3); }

    private boolean requestReady(int ch) {
        return switch ((ctrl[ch] >> 8) & 7) {
            case 0 -> true;
            case 1 -> m.uartTxSpace(0);
            case 2 -> m.adcEocForDma();
            case 3 -> !m.spiBusy();
            default -> false;
        };
    }

    @Override public long nextEventCycle() { return Math.min(next[0], next[1]); }

    @Override public void handleEvent(long c) {
        for (int ch = 0; ch < 2; ch++) {
            if (next[ch] != c) continue;
            if ((ctrl[ch] & 1) == 0 || count[ch] == 0) { next[ch] = Long.MAX_VALUE; continue; }
            if (!requestReady(ch)) { next[ch] = c + 16; continue; }     // poll the peripheral request line
            int n = size(ch);
            try {
                long v = m.read(src[ch] & 0xFFFF_FFFFL, n);
                m.write(dst[ch] & 0xFFFF_FFFFL, n, v);
            } catch (Bus.BusFault f) {
                stat |= 4 << ch;
                ctrl[ch] &= ~1;
                next[ch] = Long.MAX_VALUE;
                m.warn("DMA channel " + ch + " stopped: " + f.getMessage() + ". Check DMA_CH" + ch + "_SRC / _DST.");
                continue;
            }
            if ((ctrl[ch] & 8) != 0) src[ch] += n;
            if ((ctrl[ch] & 16) != 0) dst[ch] += n;
            count[ch]--;
            if (count[ch] == 0) {
                stat |= 1 << ch;
                ctrl[ch] &= ~1;
                next[ch] = Long.MAX_VALUE;
            } else next[ch] = c + 2;
        }
    }

    boolean irqPending() { return ((stat & 1) != 0 && (ctrl[0] & 2) != 0) || ((stat & 2) != 0 && (ctrl[1] & 2) != 0); }
}
