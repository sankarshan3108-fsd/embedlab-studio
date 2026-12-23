package com.embedlab.clang.hal;

import com.embedlab.clang.ast.Ast;
import com.embedlab.clang.ast.CType;
import com.embedlab.clang.interp.RuntimeFault;
import com.embedlab.clang.rt.Builtin;
import com.embedlab.clang.rt.Builtins;
import com.embedlab.clang.rt.Runtime;
import com.embedlab.clang.rt.Val;
import com.embedlab.mcu.ArduinoMcu;
import com.embedlab.mcu.BoardProfile;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;

import static com.embedlab.clang.ast.CType.*;

/**
 * The Arduino core API (Arduino-ESP32 3.x and Arduino AVR) acting directly on an {@link ArduinoMcu}. Behaviour follows the
 * real cores where students can observe it: analogWrite defaults, Serial.parseInt() timeouts, Wire return codes,
 * input-only pins, interrupt numbers on the Uno.
 */
public final class ArduinoHal {
    private ArduinoHal() {}

    /** Per-run library state. */
    public static final class State {
        Random random = new Random(1);
        long serialTimeoutMs = 1000;
        int wireAddr = -1;
        final List<Integer> wireTx = new ArrayList<>();
        final ArrayDeque<Integer> wireRx = new ArrayDeque<>();
        boolean warnedNoBegin;
    }

    static ArduinoMcu mcu(Runtime rt) { return (ArduinoMcu) rt.mcu(); }

    static State st(Runtime rt) { return rt.state(State.class); }

    /** Validates a pin number and returns it (friendly error for pins the board does not have). */
    static int pin(Runtime rt, long p, String fn) {
        ArduinoMcu m = mcu(rt);
        try {
            m.checkPin((int) p, fn);
        } catch (IllegalArgumentException e) {
            throw new RuntimeFault(null, 0, e.getMessage(), "Check the pin numbers against the board's pin-out (hover a pin on the Workbench).");
        }
        return (int) p;
    }

    public static Builtins create(BoardProfile profile) {
        Builtins b = new Builtins();
        gpio(b);
        timing(b);
        interrupts(b, profile);
        pwm(b, profile);
        analog(b, profile);
        util(b);
        CommonLib.install(b, ArduinoHal::print);
        serial(b);
        wire(b);
        if (profile.isEsp32()) {
            timers(b);
            PreferencesLib.install(b);
            NetLib.install(b);
        }
        Extensions.install(b, profile);
        b.unsupported("tone", "tone() is not part of the 25CS211 experiments in EmbedLab; drive the buzzer with digitalWrite() or analogWrite().");
        b.unsupported("pulseIn", "pulseIn() is not available in EmbedLab 2.0; measure pulses with attachInterrupt() and micros().");
        return b;
    }

    /** Hook for libraries added by later features (Preferences, WiFi, PubSubClient). */
    public static final class Extensions {
        private static final List<java.util.function.BiConsumer<Builtins, BoardProfile>> EXT = new java.util.concurrent.CopyOnWriteArrayList<>();
        public static void register(java.util.function.BiConsumer<Builtins, BoardProfile> e) { if (!EXT.contains(e)) EXT.add(e); }
        static void install(Builtins b, BoardProfile p) { for (var e : EXT) e.accept(b, p); }
    }

    // ------------------------------------------------------------------ GPIO

    private static void gpio(Builtins b) {
        b.fn("pinMode", VOID, List.of(INT, INT), 20, "Configures a pin: INPUT, OUTPUT, INPUT_PULLUP (ESP32 also INPUT_PULLDOWN).", (rt, a) -> {
            int mode = (int) a[1].i;
            if (!mcu(rt).profile().isEsp32()) mode = switch (mode) {      // AVR constants → the model's mode bits
                case 0 -> ArduinoMcu.INPUT;
                case 1 -> ArduinoMcu.OUTPUT;
                case 2 -> ArduinoMcu.INPUT_PULLUP;
                default -> throw new RuntimeFault(null, 0, "pinMode(): the mode must be INPUT, OUTPUT or INPUT_PULLUP on the Uno.", "");
            };
            mcu(rt).pinMode(pin(rt, a[0].i, "pinMode"), mode);
            return Val.VOID;
        });
        b.fn("digitalWrite", VOID, List.of(INT, INT), 12, "Drives an OUTPUT pin HIGH (3.3 V on the ESP32, 5 V on the Uno) or LOW.", (rt, a) -> {
            mcu(rt).digitalWrite(pin(rt, a[0].i, "digitalWrite"), a[1].i != 0);
            return Val.VOID;
        });
        b.fn("digitalRead", INT, List.of(INT), 10, "Reads a pin: HIGH (1) or LOW (0). An OUTPUT pin reads back its own level.", (rt, a) ->
                Val.ofInt(mcu(rt).digitalRead(pin(rt, a[0].i, "digitalRead")) ? 1 : 0));
    }

    // ------------------------------------------------------------------ timing

    private static void timing(Builtins b) {
        b.fn("delay", VOID, List.of(ULONG), 4, "Waits the given number of milliseconds (interrupts still run).", (rt, a) -> {
            rt.idle(a[0].i * rt.mcu().clockHz() / 1000);
            return Val.VOID;
        });
        b.fn("delayMicroseconds", VOID, List.of(UINT), 4, "Waits the given number of microseconds.", (rt, a) -> {
            rt.idle(a[0].i * rt.mcu().clockHz() / 1_000_000);
            return Val.VOID;
        });
        b.fn("millis", ULONG, List.of(), 6, "Milliseconds since reset (wraps after ~49.7 days).",
                (rt, a) -> Val.ofInt(ULONG, ULONG.normalize(mcu(rt).millis())));
        b.fn("micros", ULONG, List.of(), 6, "Microseconds since reset (wraps after ~71.6 minutes).",
                (rt, a) -> Val.ofInt(ULONG, ULONG.normalize(mcu(rt).micros())));
        b.fn("yield", VOID, List.of(), 4, "Lets background tasks run (no effect in EmbedLab).", (rt, a) -> Val.VOID);
    }

    // ------------------------------------------------------------------ interrupts

    private static void interrupts(Builtins b, BoardProfile profile) {
        boolean esp = profile.isEsp32();
        b.fn("digitalPinToInterrupt", INT, List.of(INT), 1,
                esp ? "On the ESP32 every GPIO can interrupt: returns the pin number." : "Uno: pin 2 → interrupt 0, pin 3 → interrupt 1, other pins → -1.",
                (rt, a) -> Val.ofInt(esp ? a[0].i : a[0].i == 2 ? 0 : a[0].i == 3 ? 1 : -1));
        b.fn("attachInterrupt", VOID, List.of(INT, Builtin.FUNCTION, INT), 40,
                "Runs the function when the pin sees a RISING, FALLING or CHANGE edge (the ISR should only set flags).", (rt, a) -> {
                    int p = esp ? (int) a[0].i : unoInterruptPin(a[0].i);
                    if (p < 0) throw new RuntimeFault(null, 0, "attachInterrupt(" + a[0].i + ", …): the Uno has external interrupts only on pins 2 and 3.",
                            "Use attachInterrupt(digitalPinToInterrupt(2), handler, FALLING).");
                    pin(rt, p, "attachInterrupt");
                    if (a[2].i < 1 || a[2].i > 3) throw new RuntimeFault(null, 0, "attachInterrupt(): the mode must be RISING, FALLING or CHANGE.", "");
                    mcu(rt).attachInterrupt(p, a[1].obj, (int) a[2].i);
                    return Val.VOID;
                });
        b.fn("detachInterrupt", VOID, List.of(INT), 10, "Stops the pin's interrupt.", (rt, a) -> {
            int p = esp ? (int) a[0].i : unoInterruptPin(a[0].i);
            if (p >= 0) mcu(rt).detachInterrupt(p);
            return Val.VOID;
        });
        for (String n : List.of("interrupts", "sei")) b.fn(n, VOID, List.of(), 1, "Allows interrupts again.", (rt, a) -> { rt.mcu().setGlobalInterrupts(true); return Val.VOID; });
        for (String n : List.of("noInterrupts", "cli")) b.fn(n, VOID, List.of(), 1, "Holds off all interrupts (keep this short).", (rt, a) -> { rt.mcu().setGlobalInterrupts(false); return Val.VOID; });
    }

    private static int unoInterruptPin(long num) { return num == 0 ? 2 : num == 1 ? 3 : (num == 2 || num == 3 ? (int) num : -1); }

    // ------------------------------------------------------------------ PWM

    private static void pwm(Builtins b, BoardProfile profile) {
        b.fn("analogWrite", VOID, List.of(INT, INT), 30, profile.isEsp32()
                        ? "PWM through the LEDC peripheral: 1 kHz, 8-bit by default (0 = off … 255 = 255/256 high)."
                        : "PWM on D3, D5, D6, D9, D10, D11 (490 Hz; 980 Hz on D5/D6); 0 and 255 give a steady LOW/HIGH.",
                (rt, a) -> { mcu(rt).analogWrite(pin(rt, a[0].i, "analogWrite"), (int) a[1].i); return Val.VOID; });
        if (profile.isEsp32()) {
            b.fn("analogWriteResolution", VOID, List.of(INT), 4, "Bits of analogWrite() values (default 8).", (rt, a) -> { mcu(rt).analogWriteResolution((int) a[0].i); return Val.VOID; });
            b.fn("analogWriteFrequency", VOID, List.of(INT), 4, "PWM frequency of analogWrite() (default 1000 Hz).", (rt, a) -> { mcu(rt).analogWriteFrequency((int) a[0].i); return Val.VOID; });
            b.fn("ledcAttach", BOOL, List.of(INT, INT, INT), 30, "ESP32 core 3.x: attach a LEDC PWM channel to a pin with a frequency and resolution.",
                    (rt, a) -> Val.ofInt(BOOL, mcu(rt).ledcAttach(pin(rt, a[0].i, "ledcAttach"), (int) a[1].i, (int) a[2].i) ? 1 : 0));
            b.fn("ledcWrite", BOOL, List.of(INT, UINT), 12, "ESP32 core 3.x: set the duty of a pin attached with ledcAttach().",
                    (rt, a) -> Val.ofInt(BOOL, mcu(rt).ledcWrite(pin(rt, a[0].i, "ledcWrite"), (int) a[1].i) ? 1 : 0));
        }
    }

    // ------------------------------------------------------------------ ADC

    private static void analog(Builtins b, BoardProfile profile) {
        b.fn("analogRead", INT, List.of(INT), 20, profile.isEsp32()
                        ? "12-bit ADC: 0–4095 for 0–3.3 V (linear model — the real ESP32 ADC is non-linear near the rails). Takes ≈10 µs."
                        : "10-bit ADC: 0–1023 for 0–5 V. Takes ≈112 µs.", (rt, a) -> {
                    int p = pin(rt, a[0].i, "analogRead");
                    rt.idle(mcu(rt).adcCycles());
                    return Val.ofInt(mcu(rt).analogRead(p));
                });
        if (profile.isEsp32()) {
            b.fn("analogReadResolution", VOID, List.of(INT), 4, "Bits returned by analogRead() (default 12).", (rt, a) -> { mcu(rt).analogReadResolution((int) a[0].i); return Val.VOID; });
            b.fn("analogReadMilliVolts", UINT, List.of(INT), 20, "Pin voltage in millivolts.", (rt, a) -> {
                int p = pin(rt, a[0].i, "analogReadMilliVolts");
                rt.idle(mcu(rt).adcCycles());
                double v = mcu(rt).pinVolts(p);
                return Val.ofUInt(Double.isNaN(v) ? 0 : Math.round(Math.max(0, Math.min(3.3, v)) * 1000));
            });
            b.fn("analogSetAttenuation", VOID, List.of(INT), 2, "Input range (EmbedLab always models 11 dB: 0–3.3 V).", (rt, a) -> Val.VOID);
        }
    }

    // ------------------------------------------------------------------ utilities

    private static void util(Builtins b) {
        b.fn("map", LONG, List.of(LONG, LONG, LONG, LONG, LONG), 30,
                "Re-maps x from [inMin, inMax] to [outMin, outMax] with integer maths: (x − inMin) × (outMax − outMin) / (inMax − inMin) + outMin.",
                (rt, a) -> {
                    long inSpan = a[2].i - a[1].i;
                    if (inSpan == 0) throw new RuntimeFault(null, 0, "map(): inMin and inMax are equal (division by zero).", "");
                    return Val.ofInt(LONG, LONG.normalize((a[0].i - a[1].i) * (a[4].i - a[3].i) / inSpan + a[3].i));
                });
        b.add(new Builtin(null, "random", LONG, List.of(), true, 20, "random(max) → 0..max-1, random(min, max) → min..max-1.", (rt, a) -> {
            State s = st(rt);
            if (a.length == 1) return Val.ofInt(LONG, a[0].i <= 0 ? 0 : (long) (s.random.nextDouble() * a[0].i));
            if (a.length == 2) return Val.ofInt(LONG, a[1].i <= a[0].i ? a[0].i : a[0].i + (long) (s.random.nextDouble() * (a[1].i - a[0].i)));
            throw new RuntimeFault(null, 0, "random() takes 1 or 2 arguments.", "");
        }));
        b.fn("randomSeed", VOID, List.of(ULONG), 4, "Seeds random().", (rt, a) -> { st(rt).random = new Random(a[0].i); return Val.VOID; });
    }

    // ------------------------------------------------------------------ Serial

    /** Queue text for UART0, waiting while the TX buffer is full (as the real driver does). */
    static void print(Runtime rt, String text) {
        ArduinoMcu m = mcu(rt);
        if (!m.serialStarted()) {
            State s = st(rt);
            if (m.profile().isEsp32()) {
                if (!s.warnedNoBegin) rt.warn("Serial.begin() was not called — the ESP32 boot loader left UART0 at 115200 baud, so the text still appears. "
                        + "Call Serial.begin(115200) in setup().");
                s.warnedNoBegin = true;
                m.serialBegin(115200);
            } else {
                if (!s.warnedNoBegin) rt.warn("Serial.begin() was not called, so nothing is sent. Call Serial.begin(9600) (or another baud) in setup().");
                s.warnedNoBegin = true;
                return;
            }
        }
        for (int i = 0; i < text.length(); i++) {
            while (m.serialTxSpace() <= 0) rt.idle(10 * m.serialBitCycles());
            m.serialWrite(text.charAt(i));
            rt.work(4);
        }
    }

    /** Stream::timedPeek: the next byte, waiting up to the timeout; -1 on timeout. */
    private static int timedPeek(Runtime rt) {
        ArduinoMcu m = mcu(rt);
        long start = m.millis();
        long step = rt.mcu().clockHz() / 10_000;       // poll every 100 µs
        while (true) {
            int c = m.serialPeek();
            if (c >= 0) return c;
            if (m.millis() - start >= st(rt).serialTimeoutMs) return -1;
            rt.idle(step);
        }
    }

    /** Arduino Stream::parseInt() (SKIP_ALL): skip non-digits, read digits; returns 0 if the timeout passes first. */
    static long parseInt(Runtime rt) {
        ArduinoMcu m = mcu(rt);
        int c;
        while (true) {                                   // peekNextDigit
            c = timedPeek(rt);
            if (c < 0) return 0;                         // timeout → 0 (the "extra 0" after a lone line ending)
            if (c == '-' || (c >= '0' && c <= '9')) break;
            m.serialRead();
        }
        boolean neg = false;
        long v = 0;
        do {
            if (c == '-') neg = true;
            else if (c >= '0' && c <= '9') v = v * 10 + (c - '0');
            m.serialRead();
            c = timedPeek(rt);
        } while (c >= '0' && c <= '9');
        return neg ? -v : v;
    }

    private static void serial(Builtins b) {
        String obj = "Serial";
        b.addObject(obj);
        CType charPtr = new CType.Ptr(CHAR);
        b.method(obj, "begin", VOID, List.of(ULONG), true, 20, "Starts UART0 (the USB serial port / Serial Monitor) at the baud rate, 8N1.", (rt, a) -> {
            if (a[0].i <= 0) throw new RuntimeFault(null, 0, "Serial.begin(): the baud rate must be positive.", "e.g. Serial.begin(115200);");
            mcu(rt).serialBegin(a[0].i);
            return Val.VOID;
        });
        b.method(obj, "end", VOID, List.of(), false, 4, "Stops the serial port.", (rt, a) -> Val.VOID);
        b.method(obj, "print", INT, List.of(Builtin.ANY), true, 40, "Sends a value as text (floats with 2 decimals; print(x, HEX) etc.).",
                (rt, a) -> { String s = Printf.printValue(rt, a); print(rt, s); return Val.ofInt(s.length()); });
        b.method(obj, "println", INT, List.of(), true, 40, "Like print, then sends \\r\\n.",
                (rt, a) -> { String s = (a.length == 0 ? "" : Printf.printValue(rt, a)) + "\r\n"; print(rt, s); return Val.ofInt(s.length()); });
        b.method(obj, "printf", INT, List.of(charPtr), true, 200, "Formatted output like printf (%d %u %lu %f %.2f %02X %s …).", (rt, a) -> {
            String s = Printf.format(rt, rt.readString(a[0].i), a, 1);
            print(rt, s);
            return Val.ofInt(s.length());
        });
        b.method(obj, "write", INT, List.of(INT), false, 10, "Sends one raw byte.", (rt, a) -> {
            print(rt, String.valueOf((char) (a[0].i & 0xFF)));
            return Val.ofInt(1);
        });
        b.method(obj, "available", INT, List.of(), false, 6, "Number of received bytes waiting to be read.", (rt, a) -> {
            if (mcu(rt).profile().isEsp32()) rt.work(150);              // HardwareSerial takes a mutex (≈ 0.6 µs)
            return Val.ofInt(mcu(rt).serialAvailable());
        });
        b.method(obj, "read", INT, List.of(), false, 8, "Next received byte, or -1 if none.", (rt, a) -> Val.ofInt(mcu(rt).serialRead()));
        b.method(obj, "peek", INT, List.of(), false, 6, "Next received byte without removing it, or -1.", (rt, a) -> Val.ofInt(mcu(rt).serialPeek()));
        b.method(obj, "parseInt", LONG, List.of(), false, 40,
                "Skips characters until a digit or '-', reads the number and stops at the next non-digit. Waits up to the timeout (1 s) "
                        + "for data and returns 0 if none arrives — so a lone line ending left in the buffer produces an extra 0.",
                (rt, a) -> Val.ofInt(LONG, parseInt(rt)));
        b.method(obj, "setTimeout", VOID, List.of(ULONG), false, 4, "Timeout of parseInt()/readString() in ms (default 1000).",
                (rt, a) -> { st(rt).serialTimeoutMs = a[0].i; return Val.VOID; });
        b.method(obj, "flush", VOID, List.of(), false, 6, "Waits until every queued byte has been sent.", (rt, a) -> {
            ArduinoMcu m = mcu(rt);
            while (m.serialStarted() && !m.serialTxIdle()) rt.idle(10 * m.serialBitCycles());
            return Val.VOID;
        });
    }

    // ------------------------------------------------------------------ Wire (I2C)

    /** Run one I2C master command and wait until the bus operation is finished. */
    private static void cmd(Runtime rt, int command, int data) {
        ArduinoMcu m = mcu(rt);
        m.wireCommand(command, data);
        long q = Math.max(1, rt.mcu().clockHz() / 400_000);
        while (m.wireBusy()) rt.idle(q);
    }

    private static void wire(Builtins b) {
        String obj = "Wire";
        b.addObject(obj);
        b.method(obj, "begin", BOOL, List.of(), true, 20,
                "Wire.begin(): I2C master on the board's SDA/SCL pins (ESP32 21/22, Uno A4/A5); ESP32 also Wire.begin(21, 22). Wire.begin(address): I2C slave. "
                        + "External pull-ups (4.7 kΩ) are needed on SDA and SCL.", (rt, a) -> {
                    ArduinoMcu m = mcu(rt);
                    if (a.length >= 2 && m.profile().isEsp32()) {           // ESP32: Wire.begin(sda, scl[, frequency])
                        if (a[0].i != m.profile().sda || a[1].i != m.profile().scl)
                            rt.warn("Wire.begin(" + a[0].i + ", " + a[1].i + "): EmbedLab routes I2C to the default pins GPIO" + m.profile().sda
                                    + " (SDA) / GPIO" + m.profile().scl + " (SCL); wire the sensor there.");
                        m.wireBeginMaster();
                        if (a.length >= 3 && a[2].i > 0) m.wireSetClock(a[2].i);
                    } else if (a.length >= 1) m.wireBeginSlave((int) a[0].i);
                    else m.wireBeginMaster();
                    return Val.ofInt(BOOL, 1);
                });
        b.method(obj, "setClock", VOID, List.of(ULONG), false, 6, "100000 (standard) or 400000 Hz (fast mode).",
                (rt, a) -> { mcu(rt).wireSetClock(a[0].i); return Val.VOID; });
        b.method(obj, "beginTransmission", VOID, List.of(INT), false, 4, "Starts collecting bytes for the 7-bit slave address.", (rt, a) -> {
            st(rt).wireAddr = (int) (a[0].i & 0x7F);
            st(rt).wireTx.clear();
            return Val.VOID;
        });
        b.method(obj, "write", INT, List.of(INT), false, 4, "Master: queues a byte for endTransmission(). Max 128 bytes (ESP32) / 32 (Uno).", (rt, a) -> {
            State s = st(rt);
            if (s.wireTx.size() >= (mcu(rt).profile().isEsp32() ? 128 : 32)) return Val.ofInt(0);
            s.wireTx.add((int) (a[0].i & 0xFF));
            return Val.ofInt(1);
        });
        b.method(obj, "endTransmission", INT, List.of(), true, 20,
                "Sends START, address + W, the queued bytes and STOP. Returns 0 = ACK, 2 = NACK on the address (no slave), "
                        + "3 = NACK on data, 4 = bus error (e.g. no pull-ups).", (rt, a) -> {
                    ArduinoMcu m = mcu(rt);
                    if (!m.wireMasterEnabled()) throw new RuntimeFault(null, 0, "Wire.endTransmission() before Wire.begin().", "Call Wire.begin() in setup().");
                    State s = st(rt);
                    if (s.wireAddr < 0) throw new RuntimeFault(null, 0, "Wire.endTransmission() without beginTransmission().", "Call Wire.beginTransmission(address) first.");
                    boolean stop = a.length == 0 || a[0].i != 0;
                    cmd(rt, 1, 0);
                    int result = 0;
                    if (m.wireBusError()) result = 4;
                    else {
                        cmd(rt, 3, s.wireAddr << 1);
                        if (!m.wireAck()) result = 2;
                        else for (int v : s.wireTx) {
                            cmd(rt, 3, v);
                            if (!m.wireAck()) { result = 3; break; }
                        }
                    }
                    if (stop || result != 0) cmd(rt, 2, 0);
                    s.wireTx.clear();
                    s.wireAddr = -1;
                    return Val.ofInt(result);
                });
        b.method(obj, "requestFrom", INT, List.of(INT, INT), true, 20,
                "Reads n bytes from a slave (ACK all but the last). Returns the number of bytes read (0 if nobody answered).", (rt, a) -> {
                    ArduinoMcu m = mcu(rt);
                    if (!m.wireMasterEnabled()) throw new RuntimeFault(null, 0, "Wire.requestFrom() before Wire.begin().", "Call Wire.begin() in setup().");
                    State s = st(rt);
                    s.wireRx.clear();
                    int n = (int) Math.max(0, Math.min(32, a[1].i));
                    cmd(rt, 1, 0);
                    if (m.wireBusError()) { cmd(rt, 2, 0); return Val.ofInt(0); }
                    cmd(rt, 3, (int) (((a[0].i & 0x7F) << 1) | 1));
                    if (!m.wireAck()) { cmd(rt, 2, 0); return Val.ofInt(0); }
                    for (int i = 0; i < n; i++) {
                        cmd(rt, i == n - 1 ? 5 : 4, 0);
                        s.wireRx.add(m.wireData());
                    }
                    cmd(rt, 2, 0);
                    return Val.ofInt(n);
                });
        b.method(obj, "available", INT, List.of(), false, 4, "Bytes left to read (after requestFrom(), or inside onReceive()).", (rt, a) -> {
            ArduinoMcu m = mcu(rt);
            return Val.ofInt(m.isI2cSlave() ? m.slaveAvailable() : st(rt).wireRx.size());
        });
        b.method(obj, "read", INT, List.of(), false, 4, "Next received byte, or -1.", (rt, a) -> {
            ArduinoMcu m = mcu(rt);
            if (m.isI2cSlave()) return Val.ofInt(m.slaveRead());
            Integer v = st(rt).wireRx.poll();
            return Val.ofInt(v == null ? -1 : v);
        });
        b.method(obj, "onReceive", VOID, List.of(Builtin.FUNCTION), false, 6,
                "Slave: the function (void handler(int howMany)) runs after the master's STOP with the received bytes.", (rt, a) -> {
                    mcu(rt).wireOnReceive(a[0].obj);
                    return Val.VOID;
                });
        b.unsupported("onRequest", "Wire.onRequest() (slave transmit) is not used by the 25CS211 experiments and is not simulated; use onReceive().");
    }

    // ------------------------------------------------------------------ ESP32 hardware timers (core 3.x)

    private static void timers(Builtins b) {
        CType ptr = new CType.Ptr(VOID);
        b.fn("timerBegin", ptr, List.of(UINT), 60,
                "Starts a 64-bit hardware timer counting at the given frequency (80 MHz APB / prescaler); returns its handle, or NULL.",
                (rt, a) -> { int t = mcu(rt).timerBegin(a[0].i); return Val.ofInt(ptr, t < 0 ? 0 : t + 1); });
        b.fn("timerAttachInterrupt", VOID, List.of(ptr, Builtin.FUNCTION), 20, "Runs the function on every alarm of the timer.",
                (rt, a) -> { mcu(rt).timerAttachInterrupt(handle(a[0]), a[1].obj); return Val.VOID; });
        b.fn("timerAlarm", VOID, List.of(ptr, ULLONG, BOOL, ULLONG), 20,
                "timerAlarm(timer, count, autoreload, reloadCount): interrupt when the counter reaches count; autoreload restarts it "
                        + "(reloadCount 0 = forever).", (rt, a) -> {
                    mcu(rt).timerAlarm(handle(a[0]), a[1].i, a[2].i != 0, a[3].i);
                    return Val.VOID;
                });
        b.fn("timerStart", VOID, List.of(ptr), 6, "Resumes counting.", (rt, a) -> { mcu(rt).timerStart(handle(a[0])); return Val.VOID; });
        b.fn("timerStop", VOID, List.of(ptr), 6, "Pauses counting.", (rt, a) -> { mcu(rt).timerStop(handle(a[0])); return Val.VOID; });
        b.fn("timerRestart", VOID, List.of(ptr), 6, "Sets the counter to 0.", (rt, a) -> { mcu(rt).timerRestart(handle(a[0])); return Val.VOID; });
        b.fn("timerWrite", VOID, List.of(ptr, ULLONG), 6, "Sets the counter.", (rt, a) -> { mcu(rt).timerWrite(handle(a[0]), a[1].i); return Val.VOID; });
        b.fn("timerRead", ULLONG, List.of(ptr), 6, "Current counter value.", (rt, a) -> Val.ofInt(ULLONG, mcu(rt).timerRead(handle(a[0]))));
        b.fn("timerReadMicros", ULLONG, List.of(ptr), 8, "Counter converted to microseconds.", (rt, a) -> {
            int t = handle(a[0]);
            return Val.ofInt(ULLONG, mcu(rt).timerRead(t) * 1_000_000L / mcu(rt).timerFrequency(t));
        });
        b.fn("timerEnd", VOID, List.of(ptr), 10, "Stops the timer and frees it.", (rt, a) -> { mcu(rt).timerEnd(handle(a[0])); return Val.VOID; });
        for (String old : List.of("timerAlarmWrite", "timerAlarmEnable", "timerAlarmDisable"))
            b.unsupported(old, old + "() is the Arduino-ESP32 2.x API. Core 3.x (used by the lab manual) uses timerBegin(frequency), "
                    + "timerAttachInterrupt(timer, isr) and timerAlarm(timer, count, autoreload, reloadCount).");
    }

    private static int handle(Val v) {
        if (v.i <= 0 || v.i > 4) throw new RuntimeFault(null, 0, "The timer handle is NULL or invalid.", "Check that timerBegin() returned a timer (it returns NULL when no timer is free).");
        return (int) v.i - 1;
    }

    /** Header text: macros of the Arduino core for this board. */
    public static String arduinoHeader(BoardProfile p) {
        StringBuilder h = new StringBuilder("""
                #ifndef ARDUINO_H
                #define ARDUINO_H
                #include <stdint.h>
                typedef unsigned char byte;
                typedef bool boolean;
                typedef unsigned int word;
                #define HIGH 0x1
                #define LOW 0x0
                #define CHANGE 3
                #define FALLING 2
                #define RISING 1
                #define DEC 10
                #define HEX 16
                #define OCT 8
                #define BIN 2
                #define PI 3.14159265358979323846
                #define HALF_PI 1.57079632679489661923
                #define TWO_PI 6.283185307179586476925
                #define DEG_TO_RAD 0.017453292519943295769
                #define RAD_TO_DEG 57.295779513082320876798
                #define min(a, b) ((a) < (b) ? (a) : (b))
                #define max(a, b) ((a) > (b) ? (a) : (b))
                #define abs(x) ((x) > 0 ? (x) : -(x))
                #define constrain(amt, low, high) ((amt) < (low) ? (low) : ((amt) > (high) ? (high) : (amt)))
                #define sq(x) ((x) * (x))
                #define radians(deg) ((deg) * DEG_TO_RAD)
                #define degrees(rad) ((rad) * RAD_TO_DEG)
                #define bit(n) (1UL << (n))
                #define bitRead(value, n) (((value) >> (n)) & 1)
                #define bitSet(value, n) ((value) |= (1UL << (n)))
                #define bitClear(value, n) ((value) &= ~(1UL << (n)))
                #define bitWrite(value, n, b) ((b) ? bitSet(value, n) : bitClear(value, n))
                #define lowByte(w) ((uint8_t) ((w) & 0xff))
                #define highByte(w) ((uint8_t) ((w) >> 8))
                #define NOT_AN_INTERRUPT -1
                #define IRAM_ATTR
                #define ARDUINO_ISR_ATTR
                #define PROGMEM
                """);
        if (p.isEsp32()) {
            h.append("""
                    #define INPUT 0x01
                    #define OUTPUT 0x03
                    #define PULLUP 0x04
                    #define INPUT_PULLUP 0x05
                    #define PULLDOWN 0x08
                    #define INPUT_PULLDOWN 0x09
                    #define OPEN_DRAIN 0x10
                    #define OUTPUT_OPEN_DRAIN 0x13
                    #define LED_BUILTIN 2
                    #define BUILTIN_LED 2
                    #define SDA 21
                    #define SCL 22
                    #define A0 36
                    #define A3 39
                    #define A4 32
                    #define A5 33
                    #define A6 34
                    #define A7 35
                    #define ADC_11db 3
                    typedef struct hw_timer_s hw_timer_t;
                    """);
        } else {
            h.append("""
                    #define INPUT 0x0
                    #define OUTPUT 0x1
                    #define INPUT_PULLUP 0x2
                    #define LED_BUILTIN 13
                    #define A0 14
                    #define A1 15
                    #define A2 16
                    #define A3 17
                    #define A4 18
                    #define A5 19
                    #define SDA 18
                    #define SCL 19
                    """);
        }
        h.append("#endif\n");
        return h.toString();
    }

    @SuppressWarnings("unused")
    private static Ast.Function fn(Val v) { return (Ast.Function) v.obj; }
}
