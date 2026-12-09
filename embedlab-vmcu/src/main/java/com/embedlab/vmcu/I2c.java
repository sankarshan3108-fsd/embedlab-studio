package com.embedlab.vmcu;

import java.util.ArrayDeque;

/**
 * I2C0 master at 0x40005400: SCL = PB8, SDA = PB9, both open-drain (external pull-up resistors are required, as on
 * real hardware). Commands are executed bit by bit on the pins at 100 kHz or 400 kHz.
 *
 * Registers: CTRL (+0) EN b0, IE b1 (interrupt when a command is done), FAST b2 (400 kHz) ·
 * CMD (+4) 1 START, 2 STOP, 3 WRITE (byte from DATA), 4 READ + ACK, 5 READ + NACK · DATA (+8) ·
 * STAT (+C) BUSY b0, ACK b1 (slave acknowledged the last byte), BUSERR b3 (a line stayed low / floats), DONE b4 (W1C).
 */
final class I2c implements Vmcu.Periph {
    static final long BASE = 0x4000_5400L;
    static final int SCL = 24, SDA = 25;

    private final Vmcu m;
    int ctrl, data;
    private boolean ack, busErr, done;
    private boolean sclLow, sdaLow;              // what the master drives (true = pulling low)
    private final ArrayDeque<long[]> steps = new ArrayDeque<>();   // {cycle, action, arg}
    private int shift, readBits;
    private boolean warnedPullUp;

    private static final int SET_SDA = 1, SET_SCL = 2, SAMPLE = 3, SAMPLE_ACK = 4, CHECK_IDLE = 5, FINISH = 6;

    I2c(Vmcu m) { this.m = m; }

    boolean enabled() { return (ctrl & 1) != 0; }
    boolean busy() { return !steps.isEmpty(); }
    private long quarter() { return Math.max(1, m.clockHz() / ((ctrl & 4) != 0 ? 400_000L : 100_000L) / 4); }

    int read(int off) {
        return switch (off) {
            case 0 -> ctrl;
            case 8 -> data;
            case 0xC -> (busy() ? 1 : 0) | (ack ? 2 : 0) | (busErr ? 8 : 0) | (done ? 16 : 0);
            default -> 0;
        };
    }

    void write(int off, int v, int mask) {
        switch (off) {
            case 0 -> {
                ctrl = Vmcu.merge(ctrl, v, mask) & 7;
                if (!enabled()) { sclLow = sdaLow = false; steps.clear(); }
                m.notifyPin(SCL);
                m.notifyPin(SDA);
            }
            case 4 -> command(v & mask & 7);
            case 8 -> data = Vmcu.merge(data, v, mask) & 0xFF;
            case 0xC -> { if ((v & mask & 16) != 0) done = false; if ((v & mask & 8) != 0) busErr = false; }
            default -> { }
        }
    }

    private void command(int cmd) {
        if (!enabled()) { m.warn("I2C0_CMD was written while I2C0 is off. Set EN in I2C0_CTRL first (Wire.begin() does this)."); return; }
        if (busy()) { m.warn("I2C0_CMD was written while a command was still running. Wait until BUSY = 0."); return; }
        long q = quarter(), t = m.cyc();
        done = false;
        switch (cmd) {
            case 1 -> {                                  // (repeated) START: SDA high, SCL high, SDA low, SCL low
                add(t + q, SET_SDA, 0);
                add(t + 2 * q, SET_SCL, 0);
                add(t + 2 * q + q / 2, CHECK_IDLE, 0);       // after the released SCL has settled
                add(t + 3 * q, SET_SDA, 1);
                add(t + 4 * q, SET_SCL, 1);
            }
            case 2 -> {                                  // STOP: SDA low, SCL high, SDA high
                add(t + q, SET_SDA, 1);
                add(t + 2 * q, SET_SCL, 0);
                add(t + 3 * q, SET_SDA, 0);
            }
            case 3 -> {
                for (int i = 0; i < 8; i++) {
                    long b = t + i * 4 * q;
                    add(b + q, SET_SDA, ((data >> (7 - i)) & 1) == 1 ? 0 : 1);
                    add(b + 2 * q, SET_SCL, 0);
                    add(b + 4 * q, SET_SCL, 1);
                }
                long b = t + 32 * q;                      // ninth clock: release SDA, read ACK
                add(b + q, SET_SDA, 0);
                add(b + 2 * q, SET_SCL, 0);
                add(b + 3 * q, SAMPLE_ACK, 0);
                add(b + 4 * q, SET_SCL, 1);
            }
            case 4, 5 -> {
                shift = 0;
                readBits = 0;
                add(t + q, SET_SDA, 0);                   // release SDA: the slave drives it
                for (int i = 0; i < 8; i++) {
                    long b = t + i * 4 * q;
                    add(b + 2 * q, SET_SCL, 0);
                    add(b + 3 * q, SAMPLE, 0);
                    add(b + 4 * q, SET_SCL, 1);
                }
                long b = t + 32 * q;                      // master ACK (more bytes wanted) or NACK (last byte)
                add(b + q, SET_SDA, cmd == 4 ? 1 : 0);
                add(b + 2 * q, SET_SCL, 0);
                add(b + 4 * q, SET_SCL, 1);
                add(b + 5 * q, SET_SDA, 0);
            }
            default -> { m.warn("I2C0_CMD " + cmd + " is not a command (1 START, 2 STOP, 3 WRITE, 4 READ+ACK, 5 READ+NACK)."); return; }
        }
        add(steps.peekLast()[0] + q, FINISH, 0);
    }

    private void add(long at, int action, int arg) { steps.add(new long[]{at, action, arg}); }

    @Override public long nextEventCycle() { return steps.isEmpty() ? Long.MAX_VALUE : steps.peek()[0]; }

    @Override public void handleEvent(long c) {
        while (!steps.isEmpty() && steps.peek()[0] <= c) {
            long[] s = steps.poll();
            switch ((int) s[1]) {
                case SET_SDA -> { boolean low = s[2] == 1; if (low != sdaLow) { sdaLow = low; m.notifyPin(SDA); } }
                case SET_SCL -> { boolean low = s[2] == 1; if (low != sclLow) { sclLow = low; m.notifyPin(SCL); } }
                case SAMPLE -> { shift = (shift << 1) | (line(SDA) ? 1 : 0); readBits++; if (readBits == 8) data = shift & 0xFF; }
                case SAMPLE_ACK -> ack = !line(SDA);
                case CHECK_IDLE -> {
                    if (!line(SDA) || !line(SCL)) {
                        busErr = true;
                        if (!warnedPullUp) {
                            warnedPullUp = true;
                            m.warn("I2C0: the bus is not idle-high at START (SDA or SCL reads LOW or floats). I2C lines are open-drain: "
                                    + "add pull-up resistors (e.g. 4.7 kΩ from SDA and SCL to 3V3).");
                        }
                    }
                }
                case FINISH -> done = true;
                default -> { }
            }
        }
    }

    /** Line level as the master sees it (a floating line reads unpredictably and is reported). */
    private boolean line(int pin) {
        if (m.isFloating(pin) && !warnedPullUp) {
            warnedPullUp = true;
            m.warn("I2C0: " + Vmcu.pinName(pin) + " (" + (pin == SDA ? "SDA" : "SCL") + ") is floating. Add a pull-up resistor (4.7 kΩ to 3V3).");
        }
        return m.inputLevel(pin);
    }

    boolean irqPending() { return done && (ctrl & 2) != 0; }

    boolean sclPulledLow() { return sclLow; }
    boolean sdaPulledLow() { return sdaLow; }
}
