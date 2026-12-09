package com.embedlab.instruments.decode;

import java.io.ByteArrayOutputStream;

/**
 * What a UART receiver set to one baud rate reads from a line driven at another. The bytes are turned into an
 * 8N1 waveform at the transmitter's rate (frames back to back, idle HIGH before and after) and sampled like a real
 * receiver: wait for a falling edge, sample each bit in the middle of its bit time at the receiver's rate, check
 * the stop bit. A wrong baud rate therefore produces the same kind of garbage a real terminal shows.
 */
public final class SerialLine {
    private SerialLine() {}

    /** Baud rates closer than this (relative) are read correctly, like real UARTs (±2 % per side is typical). */
    public static final double TOLERANCE = 0.03;

    public static boolean compatible(double txBaud, double rxBaud) {
        if (txBaud <= 0 || rxBaud <= 0) return true;
        return Math.abs(rxBaud / txBaud - 1) <= TOLERANCE;
    }

    /** Decoded result: the bytes read and how many of them had a framing error (stop bit LOW). */
    public record Result(byte[] bytes, int framingErrors) {}

    public static Result receive(byte[] data, double txBaud, double rxBaud) {
        if (compatible(txBaud, rxBaud)) return new Result(data.clone(), 0);
        double tb = 1.0 / txBaud, rb = 1.0 / rxBaud;
        double end = (data.length * 10 + 2) * tb;            // one idle bit before, one after
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        int errors = 0;
        double t = 0;
        while (t < end) {
            // hunt for a falling edge (line LOW after HIGH), scanning in small steps of the receiver clock (16×)
            double step = rb / 16;
            boolean prev = level(data, t, tb);
            double start = -1;
            for (double s = t + step; s < end; s += step) {
                boolean now = level(data, s, tb);
                if (prev && !now) { start = s; break; }
                prev = now;
            }
            if (start < 0) break;
            if (level(data, start + rb / 2, tb)) { t = start + rb / 2; continue; }   // false start bit
            int value = 0;
            for (int i = 0; i < 8; i++) if (level(data, start + rb * (i + 1.5), tb)) value |= 1 << i;
            boolean stop = level(data, start + rb * 9.5, tb);
            if (!stop) errors++;
            out.write(value);
            t = start + rb * 9.5;
        }
        return new Result(out.toByteArray(), errors);
    }

    /** Line level at time t of the waveform for {@code data} (idle bit, then 10-bit frames). */
    private static boolean level(byte[] data, double t, double bit) {
        int idx = (int) Math.floor(t / bit) - 1;           // bit index after the leading idle bit
        if (idx < 0) return true;
        int frame = idx / 10, pos = idx % 10;
        if (frame >= data.length) return true;
        if (pos == 0) return false;                        // start bit
        if (pos == 9) return true;                         // stop bit
        return ((data[frame] >> (pos - 1)) & 1) == 1;
    }

    /** Bytes as monitor text: printable ASCII, newlines and tabs kept; anything else shown as U+FFFD. */
    public static String display(byte[] bytes) {
        StringBuilder sb = new StringBuilder(bytes.length);
        for (byte b : bytes) {
            int c = b & 0xFF;
            sb.append(c == '\n' || c == '\r' || c == '\t' || (c >= 32 && c < 127) ? (char) c : '�');
        }
        return sb.toString();
    }
}
