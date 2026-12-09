package com.embedlab.isa;

import java.util.ArrayDeque;

/**
 * Bit-level 8N1 serial line for instruction-set boards, timed in CPU clocks. The transmitter produces the TX pin
 * level frame by frame; the receiver decodes the RX pin like a real UART (falling edge → sample mid-bit) and also
 * accepts bytes injected from the Serial Monitor (delivered one frame apart).
 */
public final class UartLine {

    public interface Sink { void byteReceived(int value, boolean framingOk); }

    private long bitClocks = 1;
    // transmitter
    private int txShift;
    private long txStart = -1;
    private final ArrayDeque<Integer> txQueue = new ArrayDeque<>();
    // receiver (pin)
    private boolean rxLevel = true;
    private long rxStart = -1;
    private int rxValue;
    private int rxBit;
    // injected bytes
    private final ArrayDeque<Integer> injected = new ArrayDeque<>();
    private long nextInject = 0;

    public void setBitClocks(long clocks) { bitClocks = Math.max(1, clocks); }
    public long bitClocks() { return bitClocks; }

    // ------------------------------------------------------------------ TX

    public boolean txBusy() { return txStart >= 0; }

    /** Start sending a byte at {@code now} (queued if a frame is in progress). */
    public void send(int value, long now) {
        if (txStart < 0) { txShift = value & 0xFF; txStart = now; }
        else txQueue.add(value & 0xFF);
    }

    /** TX pin level at a time (idle HIGH). */
    public boolean txLevel(long now) {
        if (txStart < 0 || now < txStart) return true;
        long bit = (now - txStart) / bitClocks;
        if (bit == 0) return false;
        if (bit <= 8) return ((txShift >> (bit - 1)) & 1) == 1;
        return true;
    }

    /** Clock at which the current frame's stop bit begins (TI time on an 8051), or -1. */
    public long stopBitStart() { return txStart < 0 ? -1 : txStart + 9 * bitClocks; }

    /** Next clock at which the TX level may change, or Long.MAX_VALUE. */
    public long nextTxEdge(long now) {
        if (txStart < 0) return Long.MAX_VALUE;
        long bit = Math.max(0, (now - txStart) / bitClocks + 1);
        return txStart + Math.min(bit, 10) * bitClocks;
    }

    /** Advance the transmitter to {@code now}; returns true when a frame finished (end of stop bit). */
    public boolean advanceTx(long now) {
        if (txStart < 0) return false;
        long end = txStart + 10 * bitClocks;
        if (now < end) return false;
        if (txQueue.isEmpty()) txStart = -1;
        else { txShift = txQueue.poll(); txStart = end; }
        return true;
    }

    // ------------------------------------------------------------------ RX

    /** The RX pin level as last seen; call when it changes (time {@code now}). */
    public void rxPin(boolean level, long now, Sink sink) {
        advanceRx(now, sink);
        if (rxStart < 0 && rxLevel && !level) { rxStart = now; rxBit = 0; rxValue = 0; }
        rxLevel = level;
    }

    /** Process mid-bit sample points up to {@code now} using the held RX level, and injected bytes. */
    public void advanceRx(long now, Sink sink) {
        while (rxStart >= 0) {
            long sampleAt = rxStart + bitClocks / 2 + rxBit * bitClocks;
            if (sampleAt > now) break;
            if (rxBit == 0) {
                if (rxLevel) { rxStart = -1; break; }          // glitch, not a start bit
            } else if (rxBit <= 8) {
                if (rxLevel) rxValue |= 1 << (rxBit - 1);
            } else {
                sink.byteReceived(rxValue, rxLevel);
                rxStart = -1;
                break;
            }
            rxBit++;
        }
        while (!injected.isEmpty() && nextInject <= now) {
            sink.byteReceived(injected.poll(), true);
            nextInject += 10 * bitClocks;
        }
    }

    public void inject(byte[] data, long now) {
        if (injected.isEmpty()) nextInject = now + 10 * bitClocks;
        for (byte b : data) injected.add(b & 0xFF);
    }

    /** Next clock at which the receiver has something to do, or Long.MAX_VALUE. */
    public long nextRxEvent() {
        long n = Long.MAX_VALUE;
        if (rxStart >= 0) n = rxStart + bitClocks / 2 + rxBit * bitClocks;
        if (!injected.isEmpty()) n = Math.min(n, nextInject);
        return n;
    }
}
