package com.embedlab.mcu;

import java.util.ArrayDeque;

/**
 * Bit-level I2C master on two open-drain pins (Arduino Wire in master mode). Commands are executed bit by bit at
 * 100 kHz (or 400 kHz): START, STOP, WRITE a byte (sampling the slave's ACK), READ a byte (with master ACK/NACK).
 * External pull-up resistors (or the AVR's weak internal ones) define the idle-high level, as on real hardware.
 */
final class I2cMaster implements AbstractMcu.Periph {

    interface Lines {
        long cycle();
        long clockHz();
        boolean level(int pin);
        boolean floating(int pin);
        void changed(int pin);
        void warn(String msg);
        String pinName(int pin);
    }

    static final int START = 1, STOP = 2, WRITE = 3, READ_ACK = 4, READ_NACK = 5;
    private static final int SET_SDA = 1, SET_SCL = 2, SAMPLE = 3, SAMPLE_ACK = 4, CHECK_IDLE = 5, FINISH = 6;

    final int sda, scl;
    private final Lines m;
    private boolean enabled, fast;
    private int data;
    private boolean ack, busErr;
    private boolean sclLow, sdaLow;
    private final ArrayDeque<long[]> steps = new ArrayDeque<>();
    private int shift, readBits;
    private boolean warnedPullUp;

    I2cMaster(Lines m, int sda, int scl) { this.m = m; this.sda = sda; this.scl = scl; }

    boolean enabled() { return enabled; }
    void enable(boolean on) {
        enabled = on;
        if (!on) { sclLow = sdaLow = false; steps.clear(); }
        m.changed(scl);
        m.changed(sda);
    }
    void setFast(boolean f) { fast = f; }
    boolean busy() { return !steps.isEmpty(); }
    boolean ack() { return ack; }
    boolean busError() { return busErr; }
    int data() { return data; }
    boolean sclPulledLow() { return sclLow; }
    boolean sdaPulledLow() { return sdaLow; }
    private long quarter() { return Math.max(1, m.clockHz() / (fast ? 400_000L : 100_000L) / 4); }

    /** Start one bus operation; poll {@link #busy()} until it is done. */
    void command(int cmd, int byteToWrite) {
        if (!enabled || busy()) return;
        long q = quarter(), t = m.cycle();
        if (cmd == START) busErr = false;
        data = byteToWrite & 0xFF;
        switch (cmd) {
            case START -> {                          // (repeated) START: SDA high, SCL high, SDA low, SCL low
                add(t + q, SET_SDA, 0);
                add(t + 2 * q, SET_SCL, 0);
                add(t + 2 * q + q / 2, CHECK_IDLE, 0);
                add(t + 3 * q, SET_SDA, 1);
                add(t + 4 * q, SET_SCL, 1);
            }
            case STOP -> {
                add(t + q, SET_SDA, 1);
                add(t + 2 * q, SET_SCL, 0);
                add(t + 3 * q, SET_SDA, 0);
            }
            case WRITE -> {
                for (int i = 0; i < 8; i++) {
                    long b = t + i * 4 * q;
                    add(b + q, SET_SDA, ((data >> (7 - i)) & 1) == 1 ? 0 : 1);
                    add(b + 2 * q, SET_SCL, 0);
                    add(b + 4 * q, SET_SCL, 1);
                }
                long b = t + 32 * q;                 // ninth clock: release SDA, read the slave's ACK
                add(b + q, SET_SDA, 0);
                add(b + 2 * q, SET_SCL, 0);
                add(b + 3 * q, SAMPLE_ACK, 0);
                add(b + 4 * q, SET_SCL, 1);
            }
            case READ_ACK, READ_NACK -> {
                shift = 0;
                readBits = 0;
                add(t + q, SET_SDA, 0);
                for (int i = 0; i < 8; i++) {
                    long b = t + i * 4 * q;
                    add(b + 2 * q, SET_SCL, 0);
                    add(b + 3 * q, SAMPLE, 0);
                    add(b + 4 * q, SET_SCL, 1);
                }
                long b = t + 32 * q;
                add(b + q, SET_SDA, cmd == READ_ACK ? 1 : 0);
                add(b + 2 * q, SET_SCL, 0);
                add(b + 4 * q, SET_SCL, 1);
                add(b + 5 * q, SET_SDA, 0);
            }
            default -> { return; }
        }
        add(steps.peekLast()[0] + q, FINISH, 0);
    }

    private void add(long at, int action, int arg) { steps.add(new long[]{at, action, arg}); }

    @Override public long nextEventCycle() { return steps.isEmpty() ? Long.MAX_VALUE : steps.peek()[0]; }

    @Override public void handleEvent(long c) {
        while (!steps.isEmpty() && steps.peek()[0] <= c) {
            long[] s = steps.poll();
            switch ((int) s[1]) {
                case SET_SDA -> { boolean low = s[2] == 1; if (low != sdaLow) { sdaLow = low; m.changed(sda); } }
                case SET_SCL -> { boolean low = s[2] == 1; if (low != sclLow) { sclLow = low; m.changed(scl); } }
                case SAMPLE -> { shift = (shift << 1) | (line(sda) ? 1 : 0); readBits++; if (readBits == 8) data = shift & 0xFF; }
                case SAMPLE_ACK -> ack = !line(sda) && !m.floating(sda);
                case CHECK_IDLE -> {
                    if (!line(sda) || !line(scl) || m.floating(sda) || m.floating(scl)) {
                        busErr = true;
                        if (!warnedPullUp) {
                            warnedPullUp = true;
                            m.warn("I2C: the bus is not idle-high at START (SDA or SCL is LOW or floating). I2C lines are open-drain: "
                                    + "add pull-up resistors (e.g. 4.7 kΩ from SDA and SCL to 3V3). Without them every transfer is NACKed.");
                        }
                    }
                }
                default -> { }
            }
        }
    }

    private boolean line(int pin) {
        if (m.floating(pin) && !warnedPullUp) {
            warnedPullUp = true;
            m.warn("I2C: " + m.pinName(pin) + " (" + (pin == sda ? "SDA" : "SCL") + ") is floating. Add a pull-up resistor (4.7 kΩ to 3V3).");
        }
        return m.level(pin);
    }
}
