package com.embedlab.clang.hal;

import com.embedlab.clang.interp.RuntimeFault;
import com.embedlab.clang.rt.Builtin;
import com.embedlab.clang.rt.Builtins;
import com.embedlab.clang.rt.Runtime;
import com.embedlab.clang.rt.Val;
import com.embedlab.vmcu.VmcuRegisters;

import java.util.ArrayDeque;
import java.util.List;

import static com.embedlab.clang.ast.CType.*;

/**
 * Arduino-style bus libraries on the VMCU registers: SPI (SPI0), Wire (I2C0), CAN (CAN0, API of the popular
 * arduino-CAN library) and the watchdog (wdt_enable / wdt_reset). Everything goes through the documented registers,
 * so the Registers view and the logic analyzer show exactly what the library does.
 */
public final class BusHal {
    private BusHal() {}

    /** Per-run state of the bus libraries. */
    public static final class State {
        public State() { }
        final ArrayDeque<Integer> wireTx = new ArrayDeque<>(), wireRx = new ArrayDeque<>();
        int wireAddr = -1;
        int canId = -1;
        final byte[] canTx = new byte[8];
        int canLen;
        int canRxId = -1, canRxLen, canRxPos;
        final byte[] canRx = new byte[8];
    }

    private static long reg(String name) { return VmcuRegisters.byName(name).address(); }

    private static State st(Runtime rt) { return rt.state(State.class); }

    static void install(Builtins b) {
        spi(b);
        wire(b);
        can(b);
        watchdog(b);
    }

    // ------------------------------------------------------------------ SPI

    private static int divFor(Runtime rt, long hz) {
        long f = rt.mcu().clockHz();
        for (int d = 0; d < 8; d++) if (f / (1L << (d + 1)) <= hz) return d;
        return 7;
    }

    private static void spi(Builtins b) {
        b.method("SPI", "begin", VOID, List.of(), false, 20,
                "Enables SPI0 (SCK PB13, MISO PB14, MOSI PB15) in mode 0, MSB first, at f_clk/4. Drive your chip-select pin yourself.",
                (rt, a) -> { rt.store(reg("SPI0_CTRL"), 4, 1 | (1 << 8)); return Val.VOID; });
        b.method("SPI", "end", VOID, List.of(), false, 6, "Disables SPI0 (SPI0_CTRL.EN = 0).", (rt, a) -> { rt.store(reg("SPI0_CTRL"), 4, 0); return Val.VOID; });
        b.fn("SPISettings", ULONG, List.of(ULONG, INT, INT), 2,
                "SPISettings(clockHz, MSBFIRST|LSBFIRST, SPI_MODE0..3) — packs the settings for SPI.beginTransaction().", (rt, a) -> {
                    long hz = Math.max(1, Math.min(a[0].asLong(), 0x3FFFFFFFL));
                    int dv = divFor(rt, hz);
                    return Val.ofInt(ULONG, dv | ((a[1].i == 0 ? 1L : 0) << 4) | ((a[2].i & 3) << 5));
                });
        b.method("SPI", "beginTransaction", VOID, List.of(ULONG), false, 20,
                "Applies SPISettings: SPI0_CTRL.DIV, LSBFIRST, CPOL and CPHA.", (rt, a) -> {
                    long s = a[0].asLong();
                    int mode = (int) (s >> 5) & 3;
                    long ctrl = 1 | (((mode >> 1) & 1) << 2) | ((mode & 1) << 3) | (((s >> 4) & 1) << 4) | ((s & 7) << 8);
                    rt.store(reg("SPI0_CTRL"), 4, ctrl);
                    return Val.VOID;
                });
        b.method("SPI", "endTransaction", VOID, List.of(), false, 2, "Ends a transaction (nothing to do on the VMCU).", (rt, a) -> Val.VOID);
        b.method("SPI", "transfer", UCHAR, List.of(INT), false, 10,
                "Writes the byte to SPI0_DATA, waits while SPI0_STAT.BUSY, returns the byte received at the same time.", (rt, a) -> {
                    if ((rt.load(reg("SPI0_CTRL"), 4) & 1) == 0)
                        throw new RuntimeFault(null, 0, "SPI.transfer() before SPI.begin().", "Call SPI.begin() in setup().");
                    rt.store(reg("SPI0_DATA"), 4, a[0].i & 0xFF);
                    long half = 1L << ((rt.load(reg("SPI0_CTRL"), 4) >> 8) & 7);
                    while ((rt.load(reg("SPI0_STAT"), 4) & 2) != 0) rt.idle(half);
                    return Val.ofInt(UCHAR, rt.load(reg("SPI0_DATA"), 4) & 0xFF);
                });
    }

    // ------------------------------------------------------------------ Wire (I2C)

    /** Run one I2C0 command and wait until it is done; returns STAT. */
    private static int cmd(Runtime rt, int c) {
        rt.store(reg("I2C0_STAT"), 4, 16);
        rt.store(reg("I2C0_CMD"), 4, c);
        long q = Math.max(1, rt.mcu().clockHz() / 100_000 / 4);
        while ((rt.load(reg("I2C0_STAT"), 4) & 1) != 0) rt.idle(q * 4);
        return (int) rt.load(reg("I2C0_STAT"), 4);
    }

    private static void needWire(Runtime rt, String fn) {
        if ((rt.load(reg("I2C0_CTRL"), 4) & 1) == 0)
            throw new RuntimeFault(null, 0, "Wire." + fn + "() before Wire.begin().", "Call Wire.begin() in setup().");
    }

    private static void wire(Builtins b) {
        b.method("Wire", "begin", VOID, List.of(), false, 20,
                "Enables I2C0 as master at 100 kHz (SCL PB8, SDA PB9). The bus needs pull-up resistors (e.g. 4.7 kΩ to 3V3).",
                (rt, a) -> { rt.store(reg("I2C0_CTRL"), 4, 1); return Val.VOID; });
        b.method("Wire", "setClock", VOID, List.of(ULONG), false, 6, "100000 or 400000 Hz (I2C0_CTRL.FAST).", (rt, a) -> {
            long c = rt.load(reg("I2C0_CTRL"), 4);
            rt.store(reg("I2C0_CTRL"), 4, a[0].asLong() >= 400_000 ? c | 4 : c & ~4);
            return Val.VOID;
        });
        b.method("Wire", "beginTransmission", VOID, List.of(INT), false, 4, "Starts collecting bytes for the 7-bit address.", (rt, a) -> {
            st(rt).wireAddr = (int) (a[0].i & 0x7F);
            st(rt).wireTx.clear();
            return Val.VOID;
        });
        b.method("Wire", "write", INT, List.of(INT), false, 4, "Queues a byte; it is sent by endTransmission().", (rt, a) -> {
            if (st(rt).wireTx.size() >= 32) return Val.ofInt(0);
            st(rt).wireTx.add((int) (a[0].i & 0xFF));
            return Val.ofInt(1);
        });
        b.method("Wire", "endTransmission", INT, List.of(), true, 20,
                "START, address + W, the queued bytes, STOP (or no STOP with endTransmission(false)). Returns 0 OK, 2 address NACK, 3 data NACK, 4 bus error.",
                (rt, a) -> {
                    needWire(rt, "endTransmission");
                    State s = st(rt);
                    if (s.wireAddr < 0) throw new RuntimeFault(null, 0, "Wire.endTransmission() without beginTransmission().", "Call Wire.beginTransmission(address) first.");
                    boolean stop = a.length == 0 || a[0].i != 0;
                    int stat = cmd(rt, 1);
                    if ((stat & 8) != 0) { cmd(rt, 2); return Val.ofInt(4); }
                    rt.store(reg("I2C0_DATA"), 4, s.wireAddr << 1);
                    int result = 0;
                    if ((cmd(rt, 3) & 2) == 0) result = 2;
                    else {
                        for (int v : s.wireTx) {
                            rt.store(reg("I2C0_DATA"), 4, v);
                            if ((cmd(rt, 3) & 2) == 0) { result = 3; break; }
                        }
                    }
                    if (stop || result != 0) cmd(rt, 2);
                    s.wireTx.clear();
                    s.wireAddr = -1;
                    return Val.ofInt(result);
                });
        b.method("Wire", "requestFrom", INT, List.of(INT, INT), true, 20,
                "START, address + R, reads n bytes (ACK all but the last), STOP. Returns the number of bytes read (0 if nobody answered).",
                (rt, a) -> {
                    needWire(rt, "requestFrom");
                    State s = st(rt);
                    s.wireRx.clear();
                    int n = (int) Math.max(0, Math.min(32, a[1].i));
                    cmd(rt, 1);
                    rt.store(reg("I2C0_DATA"), 4, ((a[0].i & 0x7F) << 1) | 1);
                    if ((cmd(rt, 3) & 2) == 0) { cmd(rt, 2); return Val.ofInt(0); }
                    for (int i = 0; i < n; i++) {
                        cmd(rt, i == n - 1 ? 5 : 4);
                        s.wireRx.add((int) (rt.load(reg("I2C0_DATA"), 4) & 0xFF));
                    }
                    cmd(rt, 2);
                    return Val.ofInt(n);
                });
        b.method("Wire", "available", INT, List.of(), false, 4, "Bytes left from the last requestFrom().", (rt, a) -> Val.ofInt(st(rt).wireRx.size()));
        b.method("Wire", "read", INT, List.of(), false, 4, "Next byte from the last requestFrom(), or -1.", (rt, a) -> {
            Integer v = st(rt).wireRx.poll();
            return Val.ofInt(v == null ? -1 : v);
        });
    }

    /** START, address + W, a control byte, len data bytes, STOP. Returns true if every byte was acknowledged. */
    static boolean i2cWrite(Runtime rt, int addr, int control, byte[] data, int from, int len) {
        cmd(rt, 1);
        rt.store(reg("I2C0_DATA"), 4, (addr & 0x7F) << 1);
        boolean ok = (cmd(rt, 3) & 2) != 0;
        if (ok) {
            rt.store(reg("I2C0_DATA"), 4, control & 0xFF);
            ok = (cmd(rt, 3) & 2) != 0;
        }
        for (int i = 0; ok && i < len; i++) {
            rt.store(reg("I2C0_DATA"), 4, data[from + i] & 0xFF);
            ok = (cmd(rt, 3) & 2) != 0;
        }
        cmd(rt, 2);
        return ok;
    }

    // ------------------------------------------------------------------ CAN (arduino-CAN API)

    private static void can(Builtins b) {
        b.method("CAN", "begin", INT, List.of(ULONG), false, 20,
                "CAN.begin(500E3): enables CAN0 (TX PA12, RX PA11) at the bit rate (CAN0_BTR = f_clk / rate). Returns 1.", (rt, a) -> {
                    long rate = a[0].asLong() > 0 ? a[0].asLong() : (long) a[0].d;
                    if (rate <= 0) rate = 500_000;
                    rt.store(reg("CAN0_BTR"), 4, Math.max(4, rt.mcu().clockHz() / rate));
                    rt.store(reg("CAN0_CTRL"), 4, 1);
                    return Val.ofInt(1);
                });
        b.method("CAN", "filter", INT, List.of(INT, INT), true, 6, "CAN.filter(id[, mask]): accept only matching identifiers.", (rt, a) -> {
            rt.store(reg("CAN0_FILTER"), 4, a[0].i & 0x7FF);
            rt.store(reg("CAN0_MASK"), 4, a.length > 1 ? a[1].i & 0x7FF : 0x7FF);
            return Val.ofInt(1);
        });
        b.method("CAN", "beginPacket", INT, List.of(INT), false, 4, "Starts a frame with an 11-bit identifier.", (rt, a) -> {
            if (a[0].i < 0 || a[0].i > 0x7FF) throw new RuntimeFault(null, 0, "CAN.beginPacket(" + a[0].i + "): standard identifiers are 0–0x7FF.", null);
            st(rt).canId = (int) a[0].i;
            st(rt).canLen = 0;
            return Val.ofInt(1);
        });
        b.method("CAN", "write", INT, List.of(INT), false, 4, "Adds a data byte (at most 8).", (rt, a) -> {
            State s = st(rt);
            if (s.canId < 0 || s.canLen >= 8) return Val.ofInt(0);
            s.canTx[s.canLen++] = (byte) a[0].i;
            return Val.ofInt(1);
        });
        b.method("CAN", "endPacket", INT, List.of(), false, 20,
                "Loads TXID/TXDLC/TXDATA, sets TXREQ and waits until the frame is acknowledged (1) or failed (0).", (rt, a) -> {
                    State s = st(rt);
                    if (s.canId < 0) throw new RuntimeFault(null, 0, "CAN.endPacket() without beginPacket().", null);
                    if ((rt.load(reg("CAN0_CTRL"), 4) & 1) == 0) throw new RuntimeFault(null, 0, "CAN.endPacket() before CAN.begin().", "Call CAN.begin(500E3) in setup().");
                    long d0 = 0, d1 = 0;
                    for (int i = 0; i < s.canLen; i++) { if (i < 4) d0 |= (s.canTx[i] & 0xFFL) << (8 * i); else d1 |= (s.canTx[i] & 0xFFL) << (8 * (i - 4)); }
                    rt.store(reg("CAN0_STAT"), 4, 2 | 8 | 16);
                    rt.store(reg("CAN0_TXID"), 4, s.canId);
                    rt.store(reg("CAN0_TXDLC"), 4, s.canLen);
                    rt.store(reg("CAN0_TXDATA0"), 4, d0);
                    rt.store(reg("CAN0_TXDATA1"), 4, d1);
                    rt.store(reg("CAN0_TXREQ"), 4, 1);
                    long bit = rt.load(reg("CAN0_BTR"), 4);
                    while ((rt.load(reg("CAN0_STAT"), 4) & 1) != 0) rt.idle(bit * 8);
                    s.canId = -1;
                    return Val.ofInt((rt.load(reg("CAN0_STAT"), 4) & 2) != 0 ? 1 : 0);
                });
        b.method("CAN", "parsePacket", INT, List.of(), false, 10,
                "If a message is waiting, takes it out of the RX FIFO and returns its length (0 if none).", (rt, a) -> {
                    if ((rt.load(reg("CAN0_STAT"), 4) & 4) == 0) return Val.ofInt(0);
                    State s = st(rt);
                    s.canRxId = (int) rt.load(reg("CAN0_RXID"), 4);
                    s.canRxLen = (int) rt.load(reg("CAN0_RXDLC"), 4);
                    long d0 = rt.load(reg("CAN0_RXDATA0"), 4), d1 = rt.load(reg("CAN0_RXDATA1"), 4);
                    for (int i = 0; i < 8; i++) s.canRx[i] = (byte) (i < 4 ? d0 >> (8 * i) : d1 >> (8 * (i - 4)));
                    s.canRxPos = 0;
                    rt.store(reg("CAN0_RXPOP"), 4, 1);
                    return Val.ofInt(Math.max(s.canRxLen, 1) == 0 ? 0 : s.canRxLen == 0 ? 1 : s.canRxLen);
                });
        b.method("CAN", "packetId", LONG, List.of(), false, 2, "Identifier of the parsed message.", (rt, a) -> Val.ofInt(st(rt).canRxId));
        b.method("CAN", "available", INT, List.of(), false, 2, "Data bytes left in the parsed message.",
                (rt, a) -> Val.ofInt(Math.max(0, st(rt).canRxLen - st(rt).canRxPos)));
        b.method("CAN", "read", INT, List.of(), false, 2, "Next data byte of the parsed message, or -1.", (rt, a) -> {
            State s = st(rt);
            return Val.ofInt(s.canRxPos < s.canRxLen ? s.canRx[s.canRxPos++] & 0xFF : -1);
        });
    }

    // ------------------------------------------------------------------ watchdog

    private static void watchdog(Builtins b) {
        b.fn("wdt_enable", VOID, List.of(ULONG), 20,
                "wdt_enable(ms): unlocks the watchdog, picks WDT_PR/WDT_RLR for the timeout and starts it (0xCCCC). Cannot be stopped.",
                (rt, a) -> {
                    double ms = Math.max(1, a[0].asLong());
                    int pr = 0;
                    while (pr < 6 && ms / (4.0 * (1 << pr) / 32.0) > 4096) pr++;
                    long rlr = Math.min(4095, Math.round(ms / (4.0 * (1 << pr) / 32.0)) - 1);
                    rt.store(reg("WDT_KEY"), 4, 0x5555);
                    rt.store(reg("WDT_PR"), 4, pr);
                    rt.store(reg("WDT_KEY"), 4, 0x5555);
                    rt.store(reg("WDT_RLR"), 4, Math.max(0, rlr));
                    rt.store(reg("WDT_KEY"), 4, 0xCCCC);
                    return Val.VOID;
                });
        b.fn("wdt_reset", VOID, List.of(), 4, "Refreshes (\"kicks\") the watchdog: WDT_KEY = 0xAAAA.", (rt, a) -> {
            rt.store(reg("WDT_KEY"), 4, 0xAAAA);
            return Val.VOID;
        });
        b.fn("resetCause", INT, List.of(), 2, "SYS_RSTCAUSE: 1 power-on, 2 watchdog, 4 software reset.", (rt, a) -> Val.ofInt(rt.load(reg("SYS_RSTCAUSE"), 4)));
        b.fn("systemReset", VOID, List.of(), 4, "Software reset: SYS_SWRESET = 0x5FA. The program starts again.", (rt, a) -> {
            rt.store(reg("SYS_SWRESET"), 4, 0x5FA);
            rt.idle(100);
            return Val.VOID;
        });
    }

    static Builtin.Impl none() { return (rt, a) -> Val.VOID; }
}
