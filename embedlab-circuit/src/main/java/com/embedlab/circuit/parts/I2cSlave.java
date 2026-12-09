package com.embedlab.circuit.parts;

/**
 * Bit-level I2C slave state machine driven by SCL/SDA edges: START/STOP detection, 7-bit address match, ACK, data
 * receive and transmit with master ACK/NACK. The device supplies the byte handling; SDA is driven open-drain.
 */
public abstract class I2cSlave {

    private enum St { IDLE, ADDR, ACK_ADDR, RX, ACK_RX, TX, TX_ACK }

    private St st = St.IDLE;
    private int shift, bits, txByte;
    private boolean read, masterAck, nack;
    private boolean sdaLow;

    /** Called with (scl, sda) levels after every change; returns whether SDA should be pulled low. */
    public final boolean step(boolean scl, boolean sda, boolean sclRose, boolean sclFell, boolean sdaRose, boolean sdaFell) {
        if (scl && !sclRose && !sclFell) {
            if (sdaFell) { st = St.ADDR; shift = 0; bits = 0; sdaLow = false; started(); return sdaLow; }   // (repeated) START
            if (sdaRose) { if (st != St.IDLE) stopped(); st = St.IDLE; sdaLow = false; return sdaLow; }   // STOP
        }
        if (sclRose) {
            switch (st) {
                case ADDR, RX -> { shift = (shift << 1) | (sda ? 1 : 0); bits++; }
                case TX_ACK -> masterAck = !sda;
                default -> { }
            }
        } else if (sclFell) {
            switch (st) {
                case ADDR -> {
                    if (bits == 8) {
                        int addr = shift >> 1;
                        read = (shift & 1) == 1;
                        if (address(addr) && acceptAddress(read)) { st = St.ACK_ADDR; sdaLow = true; }
                        else { st = St.IDLE; sdaLow = false; }
                    }
                }
                case ACK_ADDR -> {
                    if (read) { txByte = readByte() & 0xFF; bits = 0; st = St.TX; sdaLow = (txByte & 0x80) == 0; }
                    else { st = St.RX; bits = 0; shift = 0; sdaLow = false; }
                }
                case RX -> {
                    if (bits == 8) {
                        nack = !writeByte(shift & 0xFF);
                        st = St.ACK_RX;
                        sdaLow = !nack;
                    }
                }
                case ACK_RX -> { st = nack ? St.IDLE : St.RX; bits = 0; shift = 0; sdaLow = false; }
                case TX -> {
                    bits++;
                    if (bits < 8) sdaLow = ((txByte >> (7 - bits)) & 1) == 0;
                    else { sdaLow = false; st = St.TX_ACK; }
                }
                case TX_ACK -> {
                    if (masterAck) { txByte = readByte() & 0xFF; bits = 0; st = St.TX; sdaLow = (txByte & 0x80) == 0; }
                    else { st = St.IDLE; sdaLow = false; }
                }
                default -> { }
            }
        }
        return sdaLow;
    }

    /** Does this device answer to the 7-bit address? */
    protected abstract boolean address(int addr);

    /** Return false to NACK the address (e.g. an EEPROM busy with a write cycle). */
    protected boolean acceptAddress(boolean read) { return true; }

    /** A byte written by the master; return false to NACK it. */
    protected abstract boolean writeByte(int b);

    /** Next byte to send to the master. */
    protected abstract int readByte();

    protected void started() { }

    protected void stopped() { }
}
