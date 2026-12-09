package com.embedlab.vmcu;

import com.embedlab.core.SimEvent;
import com.embedlab.core.can.CanFrame;

import java.util.ArrayDeque;

/**
 * CAN0 controller at 0x40006400 with TX = PA12, RX = PA11 (connect a CAN transceiver). Classical CAN 2.0A frames at
 * bit level: the controller watches RX, waits for 11 recessive bits of bus idle, transmits with bit stuffing and
 * CRC, checks every bit it sends (losing arbitration to a lower identifier), and acknowledges correct frames from
 * other nodes. A frame nobody acknowledges is retried up to 16 times.
 *
 * Registers: CTRL (+00) EN b0, RXIE b1, TXIE b2 · BTR (+04) bit time in CPU cycles (default f/500 kbit/s) ·
 * TXID (+08) · TXDLC (+0C) · TXDATA0/1 (+10/+14, bytes 0–3 / 4–7, byte 0 in bits 0–7) · TXREQ (+18) write 1 ·
 * STAT (+1C) TXBUSY b0, TXOK b1, RXPEND b2, ACKERR b3, ARBLOST b4, RXOVR b5 (b1, b3–b5 W1C) ·
 * RXID (+20) · RXDLC (+24) · RXDATA0/1 (+28/+2C) · RXPOP (+30) write 1 = next message · FILTER (+34) · MASK (+38).
 */
final class Can implements Vmcu.Periph {
    static final long BASE = 0x4000_6400L;
    static final int RX = 11, TX = 12;

    private final Vmcu m;
    int ctrl, btr, txId, txDlc, filter, mask;
    private final byte[] txData = new byte[8];
    private boolean txReq, txOk, ackErr, arbLost, rxOvr;
    private final ArrayDeque<CanFrame> rxFifo = new ArrayDeque<>();

    // bit engine
    private long nextSample = Long.MAX_VALUE;     // mid-bit sample time
    private int idleBits = 11;                    // consecutive recessive bits seen while idle
    private boolean receiving;
    private CanFrame.Decoder dec;
    private boolean[] txBits;                     // frame being sent (null if not transmitting)
    private int txIndex;
    private boolean txLevel = true;               // what we drive (true = recessive)
    private long ackOnAt = Long.MAX_VALUE, ackOffAt = Long.MAX_VALUE;   // receiver drives the ACK slot
    private long txStart;
    private int retries;
    private boolean warnedRetry;

    Can(Vmcu m) { this.m = m; btr = (int) Math.max(4, m.clockHz() / 500_000); }

    boolean enabled() { return (ctrl & 1) != 0; }
    boolean txPinLevel() { return txLevel; }

    int read(int off) {
        CanFrame h = rxFifo.peek();
        return switch (off) {
            case 0x00 -> ctrl;
            case 0x04 -> btr;
            case 0x08 -> txId;
            case 0x0C -> txDlc;
            case 0x10 -> pack(txData, 0);
            case 0x14 -> pack(txData, 4);
            case 0x1C -> (txReq || txBits != null ? 1 : 0) | (txOk ? 2 : 0) | (!rxFifo.isEmpty() ? 4 : 0) | (ackErr ? 8 : 0)
                    | (arbLost ? 16 : 0) | (rxOvr ? 32 : 0);
            case 0x20 -> h == null ? 0 : h.id();
            case 0x24 -> h == null ? 0 : h.dlc();
            case 0x28 -> h == null ? 0 : pack(h.data(), 0);
            case 0x2C -> h == null ? 0 : pack(h.data(), 4);
            case 0x34 -> filter;
            case 0x38 -> mask;
            default -> 0;
        };
    }

    private static int pack(byte[] d, int from) {
        int v = 0;
        for (int i = 0; i < 4 && from + i < d.length; i++) v |= (d[from + i] & 0xFF) << (8 * i);
        return v;
    }

    void write(int off, int v, int mk) {
        switch (off) {
            case 0x00 -> {
                boolean was = enabled();
                ctrl = Vmcu.merge(ctrl, v, mk) & 7;
                if (enabled() && !was) { idleBits = 0; nextSample = m.cyc() + btr; }
                if (!enabled()) { nextSample = Long.MAX_VALUE; txBits = null; setTx(true); }
            }
            case 0x04 -> btr = Math.max(4, Vmcu.merge(btr, v, mk));
            case 0x08 -> txId = Vmcu.merge(txId, v, mk) & 0x7FF;
            case 0x0C -> txDlc = Math.min(8, Vmcu.merge(txDlc, v, mk) & 0xF);
            case 0x10, 0x14 -> {
                int base = off == 0x10 ? 0 : 4;
                int old = pack(txData, base), nv = Vmcu.merge(old, v, mk);
                for (int i = 0; i < 4; i++) txData[base + i] = (byte) (nv >> (8 * i));
            }
            case 0x18 -> {
                if ((v & mk & 1) == 0) return;
                if (!enabled()) { m.warn("CAN0_TXREQ was set while CAN0 is off. Set EN in CAN0_CTRL first (CAN.begin() does this)."); return; }
                txReq = true;
                retries = 0;
            }
            case 0x1C -> {
                int c = v & mk;
                if ((c & 2) != 0) txOk = false;
                if ((c & 8) != 0) ackErr = false;
                if ((c & 16) != 0) arbLost = false;
                if ((c & 32) != 0) rxOvr = false;
            }
            case 0x30 -> { if ((v & mk & 1) != 0) rxFifo.poll(); }
            case 0x34 -> filter = Vmcu.merge(filter, v, mk) & 0x7FF;
            case 0x38 -> mask = Vmcu.merge(mask, v, mk) & 0x7FF;
            default -> { }
        }
    }

    private void setTx(boolean level) {
        if (level != txLevel) { txLevel = level; m.notifyPin(TX); }
    }

    /** A falling edge on RX: hard-sync at the start of a frame; receivers resynchronise on every falling edge. */
    void rxEdge(boolean level) {
        if (!enabled() || level) return;
        if (txBits != null) return;               // the transmitter keeps its own bit clock
        long now = m.edgeCycle();
        if (!receiving && idleBits >= 11) {
            receiving = true;
            dec = new CanFrame.Decoder();
        }
        nextSample = now + btr / 2;               // sample the middle of this bit
    }

    private long nextTxEdge() { return txBits == null ? Long.MAX_VALUE : txStart + (long) (txIndex + 1) * btr; }

    @Override public long nextEventCycle() {
        if (!enabled()) return Long.MAX_VALUE;
        return Math.min(nextSample, Math.min(nextTxEdge(), Math.min(ackOnAt, ackOffAt)));
    }

    @Override public void handleEvent(long c) {
        if (c == ackOnAt) { ackOnAt = Long.MAX_VALUE; setTx(false); }
        if (c == ackOffAt) { ackOffAt = Long.MAX_VALUE; setTx(true); }
        if (c == nextTxEdge()) {                   // bit boundary of our own frame
            txIndex++;
            setTx(txIndex < txBits.length ? txBits[txIndex] : true);
        }
        if (c != nextSample) return;
        boolean bus = m.inputLevel(RX);            // sampled level (dominant = false)
        nextSample = c + btr;
        if (!receiving) {
            idleBits = bus ? idleBits + 1 : 0;
            if (txReq && idleBits >= 11 && txBits == null) startTx(c + btr / 2);
            return;
        }
        if (txBits != null) {
            boolean sent = txIndex < txBits.length ? txBits[txIndex] : true;
            boolean inArbitration = dec.bitsReceived() < 12;        // SOF + 11 identifier bits
            if (sent && !bus && inArbitration) {
                txBits = null;                                       // lost arbitration: listen to the winner
                arbLost = true;
                setTx(true);
                m.log().add(m.timeNs(), m.mcuName(), SimEvent.Kind.PERIPHERAL, "CAN0 lost arbitration (another node has a lower ID)");
            }
        }
        CanFrame.Decoder.Status st = dec.feed(bus);
        switch (st) {
            case ACK_SLOT -> {
                // acknowledge another node's correct frame: dominant for the whole ACK slot (the next bit)
                if (txBits == null && dec.crcOk()) { ackOnAt = c + btr / 2; ackOffAt = c + btr / 2 + btr; }
            }
            case DONE -> endFrame(true);
            case ERROR -> endFrame(false);
            default -> { }
        }
    }

    private void startTx(long t0) {
        CanFrame f = new CanFrame(txId, java.util.Arrays.copyOf(txData, txDlc));
        txBits = f.transmitBits(null);
        receiving = true;
        dec = new CanFrame.Decoder();
        ackOnAt = Long.MAX_VALUE;
        txIndex = -1;                              // the first boundary (t0) drives SOF
        txStart = t0;
        nextSample = t0 + btr / 2;
    }

    private void endFrame(boolean ok) {
        boolean wasTx = txBits != null;
        CanFrame f = dec.frame();
        if (wasTx) {
            if (ok && dec.acked()) {
                txOk = true;
                txReq = false;
                m.log().add(m.timeNs(), m.mcuName(), SimEvent.Kind.PERIPHERAL, "CAN0 sent " + f);
            } else {
                ackErr = true;
                m.log().add(m.timeNs(), m.mcuName(), SimEvent.Kind.PERIPHERAL, "CAN0 transmit failed: " + (ok ? "no ACK from another node" : dec.error()) + " (retry " + (retries + 1) + ")");
                if (++retries >= 16) {
                    txReq = false;
                    if (!warnedRetry) {
                        warnedRetry = true;
                        m.warn("CAN0: no other node acknowledged the frame (16 tries). A CAN bus needs at least two nodes, each with a "
                                + "transceiver, CANH-to-CANH and CANL-to-CANL, and 120 Ω terminations at both ends.");
                    }
                }
            }
        } else if (!ok) {
            m.log().add(m.timeNs(), m.mcuName(), SimEvent.Kind.PERIPHERAL, "CAN0 receive error: " + dec.error());
        } else if (ok && f != null && dec.crcOk() && ((f.id() & mask) == (filter & mask))) {
            if (rxFifo.size() >= 4) rxOvr = true;
            else rxFifo.add(f);
            m.log().add(m.timeNs(), m.mcuName(), SimEvent.Kind.PERIPHERAL, "CAN0 received " + f);
        }
        txBits = null;
        setTx(true);
        receiving = false;
        dec = null;
        idleBits = ok ? 0 : 0;                      // need 11 recessive bits (intermission) before the next frame
    }

    boolean irqPending() { return (!rxFifo.isEmpty() && (ctrl & 2) != 0) || (txOk && (ctrl & 4) != 0); }
}
