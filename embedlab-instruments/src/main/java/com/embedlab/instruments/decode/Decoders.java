package com.embedlab.instruments.decode;

import com.embedlab.instruments.signal.Trace;

import java.util.ArrayList;
import java.util.List;

/**
 * Protocol decoders working on recorded traces (logic threshold = half the supply). Each returns annotations that
 * the logic analyzer draws above the waveforms.
 */
public final class Decoders {
    private Decoders() {}

    /** One decoded item: [start, end] in ns, a label, and whether it is an error. */
    public record Annotation(long start, long end, String label, boolean error) {}

    private static boolean level(Trace tr, long t, double th) { return tr.valueAt(t) > th; }

    private static String byteLabel(int b) {
        String hex = String.format("0x%02X", b);
        return b >= 32 && b < 127 ? hex + " '" + (char) b + "'" : hex;
    }

    // ------------------------------------------------------------------ UART

    /** UART 8N1 (LSB first, idle high) at the given baud rate. */
    public static List<Annotation> uart(Trace rx, double baud, double threshold, long from, long to) {
        List<Annotation> out = new ArrayList<>();
        if (rx == null || baud <= 0) return out;
        long bit = Math.round(1e9 / baud);
        long t = from;
        for (Trace.Edge e : rx.edges(threshold, from, to)) {
            if (e.rising() || e.time() < t) continue;
            long start = e.time();
            if (level(rx, start + bit / 2, threshold)) continue;          // glitch: not a start bit
            int value = 0;
            for (int i = 0; i < 8; i++) if (level(rx, start + bit * (i + 1) + bit / 2, threshold)) value |= 1 << i;
            boolean stop = level(rx, start + bit * 9 + bit / 2, threshold);
            long end = start + bit * 10;
            if (end > to) break;
            out.add(new Annotation(start, end, stop ? byteLabel(value) : byteLabel(value) + " framing error", !stop));
            t = start + bit * 9 + bit / 2;
        }
        return out;
    }

    // ------------------------------------------------------------------ SPI

    /**
     * SPI with CPOL/CPHA mode 0–3, MSB first. Data are sampled on the leading clock edge when CPHA = 0 and on the
     * trailing edge when CPHA = 1 (mode 0: rising, 1: falling, 2: falling, 3: rising). {@code cs} may be null.
     */
    public static List<Annotation> spi(Trace sck, Trace mosi, Trace miso, Trace cs, int mode, double threshold, long from, long to) {
        List<Annotation> out = new ArrayList<>();
        if (sck == null || mosi == null) return out;
        boolean sampleOnRising = mode == 0 || mode == 3;
        int bits = 0, mo = 0, mi = 0;
        long byteStart = -1;
        for (Trace.Edge e : sck.edges(threshold, from, to)) {
            if (cs != null && level(cs, e.time(), threshold)) { bits = 0; mo = 0; mi = 0; byteStart = -1; continue; }
            if (e.rising() != sampleOnRising) continue;
            if (bits == 0) byteStart = e.time();
            mo = (mo << 1) | (level(mosi, e.time(), threshold) ? 1 : 0);
            if (miso != null) mi = (mi << 1) | (level(miso, e.time(), threshold) ? 1 : 0);
            if (++bits == 8) {
                String label = "MOSI " + byteLabel(mo) + (miso != null ? "  MISO " + byteLabel(mi) : "");
                out.add(new Annotation(byteStart, e.time(), label, false));
                bits = 0; mo = 0; mi = 0;
            }
        }
        return out;
    }

    /** The clock edge on which SPI samples data for a mode (for documentation and tests). */
    public static String spiSampleEdge(int mode) {
        return switch (mode) {
            case 0 -> "rising (CPOL 0, CPHA 0)";
            case 1 -> "falling (CPOL 0, CPHA 1)";
            case 2 -> "falling (CPOL 1, CPHA 0)";
            case 3 -> "rising (CPOL 1, CPHA 1)";
            default -> throw new IllegalArgumentException("SPI mode must be 0–3");
        };
    }

    // ------------------------------------------------------------------ I2C

    /** I2C: START/STOP, address + R/W, data bytes and ACK/NACK (sampled on SCL rising edges). */
    public static List<Annotation> i2c(Trace scl, Trace sda, double threshold, long from, long to) {
        List<Annotation> out = new ArrayList<>();
        if (scl == null || sda == null) return out;
        List<long[]> events = new ArrayList<>();   // {time, type}: 0 = SDA edge, 1 = SCL rising
        for (Trace.Edge e : sda.edges(threshold, from, to)) events.add(new long[]{e.time(), e.rising() ? 2 : 0});
        for (Trace.Edge e : scl.edges(threshold, from, to)) if (e.rising()) events.add(new long[]{e.time(), 1});
        events.sort((a, b) -> a[0] != b[0] ? Long.compare(a[0], b[0]) : Long.compare(a[1], b[1]));
        boolean active = false, first = true;
        int bits = 0, value = 0;
        long start = 0;
        for (long[] ev : events) {
            long t = ev[0];
            boolean sclHigh = level(scl, t, threshold);
            if (ev[1] == 0 && sclHigh) {                                     // SDA falls while SCL high: START
                out.add(new Annotation(t, t, active ? "Sr" : "S", false));
                active = true; first = true; bits = 0; value = 0;
                continue;
            }
            if (ev[1] == 2 && sclHigh) {                                     // SDA rises while SCL high: STOP
                if (active) out.add(new Annotation(t, t, "P", false));
                active = false;
                continue;
            }
            if (ev[1] != 1 || !active) continue;
            boolean bit = level(sda, t, threshold);
            if (bits == 0) start = t;
            if (bits < 8) {
                value = (value << 1) | (bit ? 1 : 0);
                bits++;
            } else {
                String ack = bit ? "NACK" : "ACK";
                String label = first ? String.format("Addr 0x%02X %s %s", value >> 1, (value & 1) == 1 ? "R" : "W", ack)
                        : byteLabel(value) + " " + ack;
                out.add(new Annotation(start, t, label, false));
                first = false;
                bits = 0;
                value = 0;
            }
        }
        return out;
    }

    // ------------------------------------------------------------------ CAN

    /**
     * CAN 2.0A frames on a logic-level line (controller RX/TX or a transceiver's RXD): LOW = dominant. Hard-syncs on the
     * start-of-frame edge after bus idle, resynchronises on every falling edge and samples in the middle of each bit.
     */
    public static List<Annotation> can(Trace line, double bitrate, double threshold, long from, long to) {
        List<Annotation> out = new ArrayList<>();
        if (line == null || bitrate <= 0) return out;
        long bit = Math.round(1e9 / bitrate);
        List<Trace.Edge> edges = line.edges(threshold, from, to);
        int ei = 0;
        long idleSince = from;
        while (ei < edges.size()) {
            Trace.Edge sof = edges.get(ei++);
            if (sof.rising() || sof.time() - idleSince < 7 * bit) { if (sof.rising()) idleSince = sof.time(); continue; }
            com.embedlab.core.can.CanFrame.Decoder dec = new com.embedlab.core.can.CanFrame.Decoder();
            long sample = sof.time() + bit / 2;
            long end = -1;
            String label = null;
            boolean error = false;
            for (int guard = 0; guard < 200 && sample <= to; guard++) {
                while (ei < edges.size() && edges.get(ei).time() <= sample) {              // resync on falling edges
                    Trace.Edge e = edges.get(ei++);
                    if (!e.rising()) sample = e.time() + bit / 2;
                }
                var st = dec.feed(line.valueAt(sample) > threshold);
                if (st == com.embedlab.core.can.CanFrame.Decoder.Status.DONE || st == com.embedlab.core.can.CanFrame.Decoder.Status.ERROR) {
                    end = sample + bit / 2;
                    if (st == com.embedlab.core.can.CanFrame.Decoder.Status.ERROR) { label = "CAN error: " + dec.error(); error = true; }
                    else label = dec.frame() + (dec.crcOk() ? "" : " CRC ERROR") + (dec.acked() ? " ACK" : " no ACK");
                    error |= !dec.crcOk();
                    break;
                }
                sample += bit;
            }
            if (end < 0) break;
            out.add(new Annotation(sof.time(), end, label, error));
            idleSince = end;
            while (ei < edges.size() && edges.get(ei).time() < end) ei++;
        }
        return out;
    }

    // ------------------------------------------------------------------ pulse widths

    /** HIGH pulses (e.g. HC-SR04 echo): width in µs and, optionally, the distance it means. */
    public static List<Annotation> pulses(Trace tr, double threshold, long from, long to, boolean ultrasonic) {
        List<Annotation> out = new ArrayList<>();
        long rise = -1;
        for (Trace.Edge e : tr.edges(threshold, from, to)) {
            if (e.rising()) rise = e.time();
            else if (rise >= 0) {
                double us = (e.time() - rise) / 1e3;
                String label = String.format("%.1f µs", us) + (ultrasonic ? String.format(" → %.1f cm", us / 58.3) : "");
                out.add(new Annotation(rise, e.time(), label, false));
                rise = -1;
            }
        }
        return out;
    }
}
