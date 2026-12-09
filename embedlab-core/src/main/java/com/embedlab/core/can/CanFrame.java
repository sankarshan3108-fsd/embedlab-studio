package com.embedlab.core.can;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * A classical CAN 2.0A data frame (11-bit identifier, 0–8 data bytes) and its bit-level encoding: SOF, identifier,
 * RTR, IDE, r0, DLC, data, CRC-15 (polynomial 0x4599), bit stuffing after five equal bits, CRC delimiter, ACK slot,
 * ACK delimiter and 7-bit EOF. Bits are levels on the bus: {@code false} = dominant (0), {@code true} = recessive (1).
 * Shared by the VMCU CAN controller and the logic-analyzer decoder.
 */
public record CanFrame(int id, byte[] data) {

    public CanFrame {
        if (id < 0 || id > 0x7FF) throw new IllegalArgumentException("standard CAN identifiers are 0–0x7FF");
        if (data.length > 8) throw new IllegalArgumentException("a CAN frame carries at most 8 data bytes");
        data = data.clone();
    }

    public int dlc() { return data.length; }

    @Override public String toString() {
        StringBuilder sb = new StringBuilder(String.format("ID 0x%03X [%d]", id, data.length));
        for (byte b : data) sb.append(String.format(" %02X", b & 0xFF));
        return sb.toString();
    }

    @Override public boolean equals(Object o) { return o instanceof CanFrame f && f.id == id && Arrays.equals(f.data, data); }
    @Override public int hashCode() { return id * 31 + Arrays.hashCode(data); }

    /** Unstuffed bits from SOF to the end of the data field (the part covered by the CRC). */
    public boolean[] headerAndData() {
        List<Boolean> b = new ArrayList<>();
        b.add(false);                                            // SOF (dominant)
        for (int i = 10; i >= 0; i--) b.add(((id >> i) & 1) == 1);
        b.add(false);                                            // RTR = 0: data frame
        b.add(false);                                            // IDE = 0: standard frame
        b.add(false);                                            // r0
        for (int i = 3; i >= 0; i--) b.add(((data.length >> i) & 1) == 1);
        for (byte d : data) for (int i = 7; i >= 0; i--) b.add(((d >> i) & 1) == 1);
        boolean[] out = new boolean[b.size()];
        for (int i = 0; i < out.length; i++) out[i] = b.get(i);
        return out;
    }

    /** CAN CRC-15 over a bit sequence. */
    public static int crc15(boolean[] bits, int length) {
        int crc = 0;
        for (int i = 0; i < length; i++) {
            boolean next = bits[i] ^ ((crc >> 14) & 1) == 1;
            crc = (crc << 1) & 0x7FFF;
            if (next) crc ^= 0x4599;
        }
        return crc;
    }

    /**
     * The complete frame as transmitted: stuffed SOF…CRC, then CRC delimiter (1), ACK slot (sent recessive; receivers
     * overwrite it with dominant), ACK delimiter (1), EOF (7 × 1). {@code stuffedLength[0]} receives the number of
     * bits before the CRC delimiter.
     */
    public boolean[] transmitBits(int[] stuffedLength) {
        boolean[] hd = headerAndData();
        int crc = crc15(hd, hd.length);
        boolean[] raw = Arrays.copyOf(hd, hd.length + 15);
        for (int i = 0; i < 15; i++) raw[hd.length + i] = ((crc >> (14 - i)) & 1) == 1;
        List<Boolean> out = new ArrayList<>();
        int run = 0;
        boolean last = true;
        for (boolean bit : raw) {
            out.add(bit);
            run = bit == last ? run + 1 : 1;
            last = bit;
            if (run == 5) { out.add(!bit); last = !bit; run = 1; }
        }
        if (stuffedLength != null) stuffedLength[0] = out.size();
        out.add(true);                                           // CRC delimiter
        out.add(true);                                           // ACK slot (recessive from the transmitter)
        out.add(true);                                           // ACK delimiter
        for (int i = 0; i < 7; i++) out.add(true);               // EOF
        boolean[] r = new boolean[out.size()];
        for (int i = 0; i < r.length; i++) r[i] = out.get(i);
        return r;
    }

    /** Incremental receiver: feed sampled bus levels from SOF; reports when the frame (or an error) is complete. */
    public static final class Decoder {
        public enum Status { MORE, ACK_SLOT, DONE, ERROR }

        private final List<Boolean> raw = new ArrayList<>();     // destuffed bits
        private int run;
        private boolean last = true;
        private boolean inStuffRegion = true;
        private boolean finalStuff;                              // a stuff bit follows the last CRC bit
        private int dlc = -1;
        private int tail = -1;                                   // bits after the CRC: delimiter, ACK, delimiter, EOF
        private CanFrame frame;
        private boolean crcOk;
        private boolean acked;
        private String error;

        /** Number of destuffed bits needed before the CRC delimiter (known once the DLC is read). */
        private int needed() { return dlc < 0 ? Integer.MAX_VALUE : 19 + 8 * Math.min(8, dlc) + 15; }

        public Status feed(boolean bit) {
            if (error != null) return Status.ERROR;
            if (inStuffRegion) {
                if (run == 5) {                                  // this must be a stuff bit
                    if (bit == last) { error = "stuff error (six equal bits)"; return Status.ERROR; }
                    last = bit;
                    run = 1;
                    return Status.MORE;
                }
                raw.add(bit);
                run = bit == last ? run + 1 : 1;
                last = bit;
                if (raw.size() == 1 && bit) { error = "missing start of frame"; return Status.ERROR; }
                if (raw.size() == 19) {
                    dlc = 0;
                    for (int i = 15; i < 19; i++) dlc = dlc << 1 | (raw.get(i) ? 1 : 0);
                }
                if (raw.size() == needed()) {
                    inStuffRegion = false;
                    finalStuff = run == 5;
                    tail = 0;
                    finish();
                }
                return Status.MORE;
            }
            if (finalStuff) {
                finalStuff = false;
                if (bit == last) { error = "stuff error after the CRC"; return Status.ERROR; }
                return Status.MORE;
            }
            tail++;
            switch (tail) {
                case 1 -> { if (!bit) { error = "CRC delimiter not recessive"; return Status.ERROR; } return Status.ACK_SLOT; }
                case 2 -> { acked = !bit; return Status.MORE; }
                case 3 -> { if (!bit) { error = "ACK delimiter not recessive"; return Status.ERROR; } return Status.MORE; }
                default -> {
                    if (!bit) { error = "EOF not recessive"; return Status.ERROR; }
                    return tail >= 10 ? Status.DONE : Status.MORE;
                }
            }
        }

        private void finish() {
            boolean[] b = new boolean[raw.size()];
            for (int i = 0; i < b.length; i++) b[i] = raw.get(i);
            int id = 0;
            for (int i = 1; i <= 11; i++) id = id << 1 | (b[i] ? 1 : 0);
            int n = Math.min(8, dlc);
            byte[] data = new byte[n];
            for (int k = 0; k < n; k++) {
                int v = 0;
                for (int i = 0; i < 8; i++) v = v << 1 | (b[19 + 8 * k + i] ? 1 : 0);
                data[k] = (byte) v;
            }
            int dataEnd = 19 + 8 * n;
            int crc = 0;
            for (int i = dataEnd; i < dataEnd + 15; i++) crc = crc << 1 | (b[i] ? 1 : 0);
            crcOk = crc15(b, dataEnd) == crc;
            frame = new CanFrame(id, data);
        }

        /** True once the CRC field has been received (before the ACK slot). */
        public boolean headerComplete() { return frame != null; }
        public boolean crcOk() { return crcOk; }
        public boolean acked() { return acked; }
        public CanFrame frame() { return frame; }
        public String error() { return error; }
        /** Destuffed bits received so far (for arbitration: the identifier is bits 1–11). */
        public int bitsReceived() { return raw.size(); }
    }
}
