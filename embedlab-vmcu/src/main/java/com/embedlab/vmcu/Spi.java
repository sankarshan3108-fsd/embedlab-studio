package com.embedlab.vmcu;

/**
 * SPI0 master at 0x40013000: SCK = PB13, MISO = PB14, MOSI = PB15 (chip select is any GPIO, driven by software).
 * Each byte is shifted out bit by bit on the pins with the selected mode (CPOL/CPHA) and bit order;
 * SCK frequency = f_clk / 2^(DIV+1).
 *
 * Registers: CTRL (+0) EN b0, CPOL b2, CPHA b3, LSBFIRST b4, TCIE b5, DIV b8–10 · STAT (+4) TXE b0, BUSY b1, RXNE b2 ·
 * DATA (+8) write = start a transfer, read = last received byte (clears RXNE).
 */
final class Spi implements Vmcu.Periph {
    static final long BASE = 0x4001_3000L;
    static final int SCK = 29, MISO = 30, MOSI = 31;

    private final Vmcu m;
    int ctrl;
    private int tx = -1, queued = -1, rx, rxShift;
    private boolean rxne;
    private long start;
    private int edge;               // half-period edges done (0..16)
    private boolean sck, mosi = true;

    Spi(Vmcu m) { this.m = m; }

    boolean enabled() { return (ctrl & 1) != 0; }
    private boolean cpol() { return (ctrl & 4) != 0; }
    private boolean cpha() { return (ctrl & 8) != 0; }
    private boolean lsb() { return (ctrl & 16) != 0; }
    private long half() { return 1L << ((ctrl >> 8) & 7); }      // half SCK period in CPU cycles
    boolean busy() { return tx >= 0; }

    int read(int off) {
        return switch (off) {
            case 0 -> ctrl;
            case 4 -> (queued < 0 ? 1 : 0) | (busy() ? 2 : 0) | (rxne ? 4 : 0);
            case 8 -> { if (!m.peeking()) rxne = false; yield rx; }
            default -> 0;
        };
    }

    void write(int off, int v, int mask) {
        switch (off) {
            case 0 -> {
                ctrl = Vmcu.merge(ctrl, v, mask) & 0x73D;
                if (!busy()) sck = cpol();
                m.notifyPin(SCK);
                m.notifyPin(MOSI);
            }
            case 8 -> {
                if (!enabled()) { m.warn("SPI0_DATA was written while SPI0 is off. Set EN in SPI0_CTRL first (SPI.begin() does this)."); return; }
                if (busy()) { queued = v & 0xFF; return; }
                begin(v & 0xFF, m.cyc());
            }
            default -> { }
        }
    }

    private int bitOut(int k) { return lsb() ? (tx >> k) & 1 : (tx >> (7 - k)) & 1; }

    private void begin(int b, long at) {
        tx = b;
        start = at;
        edge = 0;
        rxShift = 0;
        sck = cpol();
        if (!cpha()) setMosi(bitOut(0) == 1);       // CPHA 0: first bit valid before the first edge
    }

    private void setMosi(boolean v) { if (v != mosi) { mosi = v; m.notifyPin(MOSI); } }

    @Override public long nextEventCycle() { return busy() ? start + (edge + 1) * half() : Long.MAX_VALUE; }

    @Override public void handleEvent(long c) {
        edge++;
        sck = !sck;
        m.notifyPin(SCK);
        boolean leading = edge % 2 == 1;
        int bit = (edge - 1) / 2;
        boolean sample = leading != cpha();         // CPHA 0 samples on leading edges, CPHA 1 on trailing ones
        if (sample) {
            int in = m.inputLevel(MISO) ? 1 : 0;
            if (lsb()) rxShift |= in << bit; else rxShift = (rxShift << 1) | in;
        } else {
            int next = cpha() ? bit : bit + 1;      // shift out the next bit
            if (next < 8) setMosi(bitOut(next) == 1);
        }
        if (edge == 16) {
            rx = rxShift & 0xFF;
            rxne = true;
            tx = -1;
            if (queued >= 0) { int q = queued; queued = -1; begin(q, c); }
        }
    }

    boolean irqPending() { return rxne && (ctrl & 0x20) != 0; }

    /** Pin levels while enabled. */
    boolean sckLevel() { return sck; }
    boolean mosiLevel() { return mosi; }
}
