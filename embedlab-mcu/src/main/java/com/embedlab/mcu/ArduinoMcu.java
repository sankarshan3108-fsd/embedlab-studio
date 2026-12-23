package com.embedlab.mcu;

import com.embedlab.core.EventLog;
import com.embedlab.core.PinDrive;
import com.embedlab.core.SimEvent;
import com.embedlab.core.bus.I2cSlave;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;

/**
 * Behavioural model of an Arduino-programmed board (ESP32 DevKit V1 or Arduino Uno, see {@link BoardProfile}). The
 * Arduino core functions (pinMode, analogWrite, Serial, Wire, attachInterrupt, ESP32 timers…) act directly on this
 * model; outputs become real pin waveforms (PWM, UART TX, I2C) that the circuit solver and instruments see.
 * SIMULATED — not real hardware: timing comes from an approximate statement cost model.
 */
public final class ArduinoMcu extends AbstractMcu {

    public static final int INPUT = 0x01, OUTPUT = 0x03, INPUT_PULLUP = 0x05, INPUT_PULLDOWN = 0x09, OUTPUT_OPEN_DRAIN = 0x13;
    public static final int RISING = 1, FALLING = 2, CHANGE = 3;

    public interface UartListener { void transmitted(int value, long cycle); }

    private final BoardProfile profile;
    private final int slots;
    private final int[] mode;
    private final boolean[] out, inLevel, floating, connected;
    private final double[] volts;
    private final Pwm[] pwm;
    private final int[] irqMode;
    private final Object[] irqHandler;
    private final boolean[] irqPending;
    private final long[] irqEdgeCycle;
    private final boolean[] pullOverride;            // Wire.begin() pull-ups on the AVR
    private int lfsr = 0xACE1;
    private int adcBits;
    private int writeBits, writeFreq;

    // peripherals
    private final PwmUnit pwmUnit = new PwmUnit();
    private final HwTimer[] timers = {new HwTimer(0), new HwTimer(1), new HwTimer(2), new HwTimer(3)};
    private final Serial serial = new Serial();
    private final I2cMaster i2c;
    private SlaveTwi twi;
    private UartListener uartListener = (v, c) -> { };
    private long inputCycle = -1;

    public ArduinoMcu(BoardProfile profile, String name, EventLog log) {
        super(name, profile.clockHz, profile.vdd, profile.memory, log);
        this.profile = profile;
        slots = profile.pinSlots();
        mode = new int[slots];
        out = new boolean[slots];
        inLevel = new boolean[slots];
        floating = new boolean[slots];
        connected = new boolean[slots];
        volts = new double[slots];
        pwm = new Pwm[slots];
        irqMode = new int[slots];
        irqHandler = new Object[slots];
        irqPending = new boolean[slots];
        irqEdgeCycle = new long[slots];
        pullOverride = new boolean[slots];
        java.util.Arrays.fill(volts, Double.NaN);
        adcBits = profile.adcBits;
        writeBits = profile.pwmBits;
        writeFreq = profile.pwmFrequency;
        i2c = new I2cMaster(new I2cMaster.Lines() {
            @Override public long cycle() { return cycles; }
            @Override public long clockHz() { return clockHz; }
            @Override public boolean level(int pin) { return inLevel[pin]; }
            @Override public boolean floating(int pin) { return floating[pin]; }
            @Override public void changed(int pin) { notifyPin(pin); }
            @Override public void warn(String msg) { ArduinoMcu.this.warn(name + " " + msg); }
            @Override public String pinName(int pin) { return ArduinoMcu.this.pinName(pin); }
        }, profile.sda, profile.scl);
        periphs.add(pwmUnit);
        periphs.addAll(List.of(timers));
        periphs.add(serial);
        periphs.add(i2c);
    }

    public BoardProfile profile() { return profile; }

    private Nvs nvs = new Nvs();

    /** The board's non-volatile storage (kept by the board model across resets and power cycles). */
    public Nvs nvs() { return nvs; }
    public void setNvs(Nvs n) { nvs = n == null ? new Nvs() : n; }

    private com.embedlab.mcu.net.VirtualNetwork network;

    /** The simulated Wi-Fi access point + MQTT broker this board talks to (shared by all boards of a practical). */
    public com.embedlab.mcu.net.VirtualNetwork network() {
        if (network == null) network = new com.embedlab.mcu.net.VirtualNetwork();
        return network;
    }
    public void setNetwork(com.embedlab.mcu.net.VirtualNetwork n) { network = n; }

    /** Wi-Fi / MQTT state shown on the board's readouts (set by the WiFi library). */
    public volatile String wifiStatus = "", mqttStatus = "";
    @Override public int irqEntryCycles() { return profile.irqEntryCycles; }
    @Override public int irqExitCycles() { return profile.irqExitCycles; }

    public String pinName(int pin) {
        BoardProfile.Pin p = profile.pin(pin);
        return p == null ? "pin " + pin : (profile.isEsp32() ? "GPIO" + pin : p.netName());
    }

    /** Throws a friendly error for pins the board does not have. */
    public void checkPin(int pin, String fn) {
        if (pin < 0 || pin >= slots || !profile.exists(pin))
            throw new IllegalArgumentException(fn + "(" + pin + "): " + profile.displayName + " has no pin " + pin + "."
                    + (profile.isEsp32() ? " Use the GPIO number printed on the board (e.g. 25 for D25)." : " Use 0–13 for D0–D13 or A0–A5."));
    }

    // ================================================================== GPIO

    public void pinMode(int pin, int m) {
        checkPin(pin, "pinMode");
        BoardProfile.Pin p = profile.pin(pin);
        if ((m & 0x02) != 0 && p.inputOnly()) {
            warn(name + ": pinMode(" + pin + ", OUTPUT) — " + pinName(pin) + " is input-only on the ESP32 (GPIO34–39 have no output "
                    + "driver). The pin stays an input.");
            m = INPUT;
        }
        if (pwm[pin] != null && (m & 0x02) == 0) pwm[pin] = null;
        mode[pin] = m;
        notifyPin(pin);
    }

    public int pinModeOf(int pin) { return pin >= 0 && pin < slots ? mode[pin] : 0; }

    public void digitalWrite(int pin, boolean high) {
        checkPin(pin, "digitalWrite");
        if (pwm[pin] != null) { pwm[pin] = null; }                  // a digital write stops PWM on that pin
        if ((mode[pin] & 0x02) == 0) {
            // like the real cores: writing an input switches its pull-up on (AVR) or does nothing (ESP32)
            if (!profile.isEsp32()) mode[pin] = high ? INPUT_PULLUP : INPUT;
            warn(name + ": digitalWrite(" + pinNumberText(pin) + ") on a pin that is not an OUTPUT. Call pinMode(" + pinNumberText(pin)
                    + ", OUTPUT) first." + (profile.isEsp32() ? "" : " On the Uno this switches the internal pull-up instead."));
        }
        if (out[pin] != high) { out[pin] = high; }
        notifyPin(pin);
    }

    private String pinNumberText(int pin) { return profile.isEsp32() ? String.valueOf(pin) : profile.pin(pin).netName(); }

    /** The level the input buffer sees (an output reads back its own level, as with Arduino-ESP32's OUTPUT = 0x03). */
    public boolean digitalRead(int pin) {
        checkPin(pin, "digitalRead");
        if ((mode[pin] & 0x02) != 0 && pwm[pin] == null && !connectedConflict(pin)) return out[pin];
        if (floating[pin] && connected[pin] && mode[pin] != INPUT_PULLUP && mode[pin] != INPUT_PULLDOWN)
            warn(name + " reads " + pinName(pin) + ", but nothing drives it (floating input): on real hardware it reads random values. "
                    + "Use pinMode(" + pinNumberText(pin) + ", INPUT_PULLUP) or add a resistor.");
        return inLevel[pin];
    }

    private boolean connectedConflict(int pin) { return false; }

    public boolean outputLevel(int pin) { return pin >= 0 && pin < slots && out[pin]; }

    // ================================================================== PWM (ESP32 LEDC / AVR timers)

    private static final class Pwm {
        long periodCycles, highCycles, start;
        int value, bits, freq;
    }

    /** analogWrite(): ESP32 → LEDC at analogWriteFrequency (1 kHz) with analogWriteResolution (8 bits); Uno → timer PWM. */
    public void analogWrite(int pin, int value) {
        checkPin(pin, "analogWrite");
        BoardProfile.Pin p = profile.pin(pin);
        if (p.inputOnly()) { warn(name + ": analogWrite(" + pin + ") — GPIO" + pin + " is input-only."); return; }
        if (!profile.isEsp32()) {
            int v = Math.max(0, Math.min(255, value));
            if (!p.pwm() || v == 0 || v == 255) {
                if (!p.pwm() && v != 0 && v != 255)
                    warn(name + ": analogWrite(" + p.netName() + ") — this Uno pin has no PWM (PWM pins are D3, D5, D6, D9, D10, D11). It is set "
                            + (v < 128 ? "LOW" : "HIGH") + " instead.");
                mode[pin] = OUTPUT;
                pwm[pin] = null;
                out[pin] = v >= 128;
                notifyPin(pin);
                return;
            }
            mode[pin] = OUTPUT;
            setPwm(pin, profile.pwmFrequencyOf(pin), 8, v);
            return;
        }
        mode[pin] = OUTPUT;
        int max = (1 << writeBits) - 1;
        setPwm(pin, writeFreq, writeBits, Math.max(0, Math.min(max, value)));
    }

    public void analogWriteResolution(int bits) { writeBits = Math.max(1, Math.min(16, bits)); }
    public void analogWriteFrequency(int hz) { writeFreq = Math.max(1, hz); }

    /** ESP32 core 3.x ledcAttach(pin, freq, resolution). */
    public boolean ledcAttach(int pin, int freq, int bits) {
        checkPin(pin, "ledcAttach");
        if (profile.pin(pin).inputOnly()) { warn(name + ": ledcAttach(" + pin + ") — input-only pin."); return false; }
        mode[pin] = OUTPUT;
        setPwm(pin, freq, bits, 0);
        return true;
    }

    public boolean ledcWrite(int pin, int duty) {
        checkPin(pin, "ledcWrite");
        Pwm p = pwm[pin];
        if (p == null) { warn(name + ": ledcWrite(" + pin + ") before ledcAttach(" + pin + ", freq, resolution)."); return false; }
        setPwm(pin, p.freq, p.bits, duty);
        return true;
    }

    private void setPwm(int pin, int freq, int bits, int value) {
        Pwm p = pwm[pin];
        boolean fresh = p == null || p.freq != freq || p.bits != bits;
        if (p == null) p = new Pwm();
        int max = (1 << bits) - 1;
        value = Math.max(0, Math.min(1 << bits, value));
        p.freq = freq;
        p.bits = bits;
        p.value = value;
        p.periodCycles = Math.max(2, clockHz / Math.max(1, freq));
        // LEDC: duty / 2^bits of the period is high (value 2^bits = always on); AVR: (value + 1) / 256, special-cased 0 / 255 above
        p.highCycles = profile.isEsp32() ? p.periodCycles * value / (1L << bits) : p.periodCycles * (value + 1) / 256;
        if (fresh) p.start = cycles;
        pwm[pin] = p;
        pwmUnit.reschedule();
        notifyPin(pin);
        if (max <= 0) warn("PWM resolution too small");
    }

    /** Duty (0–1) of a pin's PWM, or -1 if it is not a PWM output. */
    public double pwmDuty(int pin) {
        Pwm p = pin >= 0 && pin < slots ? pwm[pin] : null;
        return p == null ? -1 : (double) p.highCycles / p.periodCycles;
    }

    public int pwmValue(int pin) { Pwm p = pwm[pin]; return p == null ? -1 : p.value; }
    public int pwmFrequency(int pin) { Pwm p = pwm[pin]; return p == null ? 0 : p.freq; }

    private boolean pwmLevel(Pwm p, long c) {
        if (p.highCycles <= 0) return false;
        if (p.highCycles >= p.periodCycles) return true;
        return Math.floorMod(c - p.start, p.periodCycles) < p.highCycles;
    }

    /** Edges of every PWM output, so the circuit sees the real waveform. */
    private final class PwmUnit implements Periph {
        private long last = -1;
        void reschedule() { last = cycles - 1; }

        @Override public long nextEventCycle() {
            long best = Long.MAX_VALUE;
            for (Pwm p : pwm) {
                if (p == null || p.highCycles <= 0 || p.highCycles >= p.periodCycles) continue;
                long base = Math.max(last + 1, p.start);
                long k = Math.floorDiv(base - p.start, p.periodCycles);
                long rise = p.start + k * p.periodCycles, fall = rise + p.highCycles;
                long e = rise >= base ? rise : fall >= base ? fall : rise + p.periodCycles;
                best = Math.min(best, e);
            }
            return best;
        }

        @Override public void handleEvent(long cycle) {
            last = cycle;
            for (int i = 0; i < slots; i++) {
                Pwm p = pwm[i];
                if (p == null || p.highCycles <= 0 || p.highCycles >= p.periodCycles) continue;
                long ph = Math.floorMod(cycle - p.start, p.periodCycles);
                if (ph == 0 || ph == p.highCycles) notifyPin(i);
            }
        }
    }

    // ================================================================== ADC

    public void analogReadResolution(int bits) { adcBits = Math.max(1, Math.min(16, bits)); }
    public int analogReadResolution() { return adcBits; }

    /** ADC conversion time in CPU cycles (analogRead() waits this long). */
    public long adcCycles() { return Math.round(profile.adcMicros * clockHz / 1e6); }

    /**
     * Ideal linear conversion: ⌊Vin / FS × 2ⁿ⌋ clamped to 2ⁿ − 1 (ESP32: 12-bit, 3.3 V full scale with 11 dB attenuation —
     * the real ESP32 ADC is non-linear near the rails; Uno: 10-bit, 5 V reference). A floating input returns noise.
     */
    public int analogRead(int pin) {
        checkPin(pin, "analogRead");
        BoardProfile.Pin p = profile.pin(pin);
        if (!p.adc()) {
            warn(name + ": analogRead(" + pinNumberText(pin) + ") — this pin has no ADC channel. "
                    + (profile.isEsp32() ? "ESP32 ADC pins: 32–39 (ADC1) and 0, 2, 4, 12–15, 25–27 (ADC2)." : "Use A0–A5.") + " Returned 0.");
            return 0;
        }
        double v = volts[pin];
        int full = 1 << adcBits;
        if (Double.isNaN(v)) {
            lfsr = (lfsr >>> 1) ^ (-(lfsr & 1) & 0xB400);
            return (lfsr & 0xFFFF) % full;
        }
        long code = (long) Math.floor(v / profile.adcFullScale * full);
        return (int) Math.max(0, Math.min(full - 1, code));
    }

    public double pinVolts(int pin) { return pin >= 0 && pin < slots ? volts[pin] : Double.NaN; }

    // ================================================================== pin interrupts

    public void attachInterrupt(int pin, Object handler, int edge) {
        checkPin(pin, "attachInterrupt");
        if (edge < RISING || edge > CHANGE) throw new IllegalArgumentException("attachInterrupt(): mode must be RISING, FALLING or CHANGE.");
        irqMode[pin] = edge;
        irqHandler[pin] = handler;
        irqPending[pin] = false;
        log.add(timeNs(), name, SimEvent.Kind.PERIPHERAL, "attachInterrupt on " + pinName(pin) + " (" + (edge == RISING ? "RISING" : edge == FALLING ? "FALLING" : "CHANGE") + ")");
    }

    public void detachInterrupt(int pin) {
        checkPin(pin, "detachInterrupt");
        irqMode[pin] = 0;
        irqHandler[pin] = null;
        irqPending[pin] = false;
    }

    /** Cycle at which the edge that made the pin's interrupt pending happened (for latency measurements). */
    public long interruptEdgeCycle(int pin) { return irqEdgeCycle[pin]; }

    // ================================================================== electrical interface

    /** Electrical behaviour of a pin for the circuit solver. */
    public PinDrive pinDrive(int pin) {
        if (pin < 0 || pin >= slots || !profile.exists(pin)) return PinDrive.HIGHZ;
        double wpull = profile.pullOhms;
        if (i2c.enabled() && (pin == i2c.sda || pin == i2c.scl)) {
            boolean low = pin == i2c.sda ? i2c.sdaPulledLow() : i2c.sclPulledLow();
            if (low) return PinDrive.openDrainLow();
            return pullOverride[pin] ? PinDrive.pullUp(vdd, wpull) : PinDrive.HIGHZ;
        }
        if (twi != null && (pin == profile.sda || pin == profile.scl)) {
            if (pin == profile.sda && twi.sdaLow) return PinDrive.openDrainLow();
            return pullOverride[pin] ? PinDrive.pullUp(vdd, wpull) : PinDrive.HIGHZ;
        }
        if (pin == profile.txPin && serial.txWaveform()) return PinDrive.level(serial.txLevel(cycles), vdd);
        int m = mode[pin];
        if ((m & 0x02) != 0) {
            Pwm p = pwm[pin];
            boolean lvl = p != null ? pwmLevel(p, cycles) : out[pin];
            if (m == OUTPUT_OPEN_DRAIN) return lvl ? PinDrive.HIGHZ : PinDrive.openDrainLow();
            return PinDrive.level(lvl, vdd);
        }
        if (m == INPUT_PULLUP) return PinDrive.pullUp(vdd, wpull);
        if (m == INPUT_PULLDOWN) return new PinDrive(PinDrive.Mode.PULL_DOWN, 0, wpull);
        return PinDrive.HIGHZ;
    }

    /** The circuit solve that delivers the next sampleInput() calls happened at this cycle. */
    public void setInputTime(long cycle) { inputCycle = cycle; }

    /** Cycle of the circuit solve that delivered the current input (the board may be ahead of or behind it). */
    private long edgeCycle() { return inputCycle >= 0 ? inputCycle : cycles; }

    /** Thresholds: ESP32 V_IH 0.75·VDD / V_IL 0.25·VDD; ATmega328P V_IH 0.6·VCC / V_IL 0.3·VCC (hysteresis between). */
    private boolean classify(double v, boolean old) {
        double vih = profile.isEsp32() ? 0.75 * vdd : 0.6 * vdd, vil = profile.isEsp32() ? 0.25 * vdd : 0.3 * vdd;
        if (v >= vih) return true;
        if (v <= vil) return false;
        return old;
    }

    /** Feed the solved pin voltage (called after every circuit solve). Detects edges for interrupts and the I2C slave. */
    public void sampleInput(int pin, double v, boolean isFloating, boolean isConnected) {
        if (pin < 0 || pin >= slots || !profile.exists(pin)) return;
        boolean old = inLevel[pin];
        boolean fl = isFloating && (mode[pin] & 0x02) == 0 && mode[pin] != INPUT_PULLUP && mode[pin] != INPUT_PULLDOWN;
        volts[pin] = isFloating ? Double.NaN : v;
        floating[pin] = fl;
        connected[pin] = isConnected;
        boolean level;
        if (fl) {
            lfsr = (lfsr >>> 1) ^ (-(lfsr & 1) & 0xB400);
            level = isConnected && (lfsr & 1) == 1;
        } else level = classify(v, old);
        if (level == old) return;
        inLevel[pin] = level;
        int im = irqMode[pin];
        if (im != 0 && ((level && (im & RISING) != 0) || (!level && (im & FALLING) != 0))) {
            if (!irqPending[pin]) irqEdgeCycle[pin] = edgeCycle();
            irqPending[pin] = true;
            pinListener.pinChanged(-2, cycles);           // wake a waiting CPU: an interrupt is pending
        }
        if (twi != null && (pin == profile.sda || pin == profile.scl)) twi.edge(pin, level);
    }

    public boolean inputLevel(int pin) { return pin >= 0 && pin < slots && inLevel[pin]; }

    // ================================================================== interrupts

    private static final int ID_PIN = 100, ID_TIMER = 200, ID_TWI = 300;

    @Override public Irq pendingInterrupt() {
        if (!globalIrq || inInterrupt()) return null;              // Arduino ISRs do not nest
        for (int pin = 0; pin < slots; pin++)
            if (irqPending[pin] && irqHandler[pin] != null)
                return Irq.handler(ID_PIN + pin, pinName(pin) + (irqMode[pin] == RISING ? " RISING" : irqMode[pin] == FALLING ? " FALLING" : " CHANGE"), 1, irqHandler[pin]);
        for (HwTimer t : timers)
            if (t.pending && t.handler != null) return Irq.handler(ID_TIMER + t.index, "hardware timer " + t.index + " alarm", 1, t.handler);
        if (twi != null && twi.pendingCount >= 0 && twi.onReceive != null)
            return new Irq(ID_TWI, "I2C (TWI) receive", 1, twi.onReceive, null, twi.pendingCount);
        return null;
    }

    @Override protected void acknowledge(Irq irq) {
        int id = irq.id();
        if (id >= ID_PIN && id < ID_PIN + slots) irqPending[id - ID_PIN] = false;
        else if (id >= ID_TIMER && id < ID_TIMER + 4) timers[id - ID_TIMER].pending = false;
        else if (id == ID_TWI && twi != null) { twi.deliver(); twi.pendingCount = -1; }
    }

    @Override public void disableInterrupt(Irq irq) {
        int id = irq.id();
        if (id >= ID_PIN && id < ID_PIN + slots) detachInterrupt(id - ID_PIN);
        else if (id >= ID_TIMER && id < ID_TIMER + 4) timers[id - ID_TIMER].handler = null;
    }

    // ================================================================== ESP32 hardware timers (Arduino-ESP32 3.x API)

    private final class HwTimer implements Periph {
        final int index;
        boolean used, running, autoreload, pending;
        long freq, startCycle, baseCount, alarm, reloadCount, firedCount;
        long nextAlarm = Long.MAX_VALUE;
        Object handler;

        HwTimer(int index) { this.index = index; }

        long count(long c) { return running ? baseCount + (long) Math.floor((c - startCycle) * (double) freq / clockHz) : baseCount; }

        long cycleOfCount(long n) { return startCycle + (long) Math.ceil((n - baseCount) * (double) clockHz / freq); }

        void schedule() {
            nextAlarm = running && alarm > 0 && count(cycles) < alarm ? cycleOfCount(alarm) : Long.MAX_VALUE;
            if (running && alarm > 0 && count(cycles) >= alarm && nextAlarm == Long.MAX_VALUE && autoreload) nextAlarm = cycles + 1;
        }

        @Override public long nextEventCycle() { return nextAlarm; }

        @Override public void handleEvent(long cycle) {
            pending = true;
            firedCount++;
            log.add(cyclesToNs(cycle), name, SimEvent.Kind.PERIPHERAL, "Timer " + index + " alarm (count " + alarm + ")");
            if (autoreload && (reloadCount == 0 || firedCount < reloadCount)) {
                baseCount = 0;
                startCycle = cycle;
                nextAlarm = cycleOfCount(alarm);
            } else nextAlarm = Long.MAX_VALUE;
        }
    }

    /** timerBegin(frequency): returns a timer number 0–3, or -1 when all four are in use or the frequency is impossible. */
    public int timerBegin(long frequency) {
        if (frequency <= 0 || frequency > 40_000_000L) {
            warn(name + ": timerBegin(" + frequency + ") — the tick frequency must be 1 Hz … 40 MHz (80 MHz APB clock / prescaler 2…65536).");
            return -1;
        }
        long prescaler = Math.round(80_000_000.0 / frequency);
        if (prescaler < 2 || prescaler > 65536)
            warn(name + ": timerBegin(" + frequency + ") — 80 MHz / " + frequency + " needs a prescaler of " + prescaler
                    + "; the real ESP32 supports 2…65536, so the actual tick rate would differ.");
        for (HwTimer t : timers) {
            if (t.used) continue;
            t.used = true;
            t.running = true;
            t.freq = frequency;
            t.startCycle = cycles;
            t.baseCount = 0;
            t.alarm = 0;
            t.schedule();
            log.add(timeNs(), name, SimEvent.Kind.PERIPHERAL, "Timer " + t.index + " started at " + frequency + " Hz");
            return t.index;
        }
        warn(name + ": timerBegin() — all four hardware timers are already in use.");
        return -1;
    }

    private HwTimer timer(int t, String fn) {
        if (t < 0 || t > 3 || !timers[t].used) throw new IllegalArgumentException(fn + "(): the timer handle is not valid. Use the value returned by timerBegin().");
        return timers[t];
    }

    public void timerAttachInterrupt(int t, Object handler) { timer(t, "timerAttachInterrupt").handler = handler; }

    public void timerAlarm(int t, long value, boolean autoreload, long reloadCount) {
        HwTimer h = timer(t, "timerAlarm");
        h.alarm = value;
        h.autoreload = autoreload;
        h.reloadCount = reloadCount;
        h.firedCount = 0;
        h.schedule();
    }

    public void timerStart(int t) { HwTimer h = timer(t, "timerStart"); if (!h.running) { h.running = true; h.startCycle = cycles; h.schedule(); } }
    public void timerStop(int t) { HwTimer h = timer(t, "timerStop"); h.baseCount = h.count(cycles); h.running = false; h.nextAlarm = Long.MAX_VALUE; }
    public void timerWrite(int t, long v) { HwTimer h = timer(t, "timerWrite"); h.baseCount = v; h.startCycle = cycles; h.schedule(); }
    public void timerRestart(int t) { timerWrite(t, 0); }
    public long timerRead(int t) { return timer(t, "timerRead").count(cycles); }
    public long timerFrequency(int t) { return timer(t, "timerGetFrequency").freq; }
    public void timerEnd(int t) { HwTimer h = timer(t, "timerEnd"); h.used = false; h.running = false; h.handler = null; h.nextAlarm = Long.MAX_VALUE; }

    // ================================================================== Serial (UART0 to the Serial Monitor)

    public void setUartListener(UartListener l) { uartListener = l == null ? (v, c) -> { } : l; }

    public void serialBegin(long baud) { serial.begin(baud); }
    public boolean serialStarted() { return serial.baud > 0; }
    public long serialBaud() { return serial.baud; }
    /** Free space in the TX buffer (print() waits while it is full). */
    public int serialTxSpace() { return profile.serialTxBuffer - serial.tx.size(); }
    public void serialWrite(int b) { serial.enqueue(b & 0xFF); }
    public boolean serialTxIdle() { return serial.tx.isEmpty() && serial.shifting < 0; }
    public long serialBitCycles() { return serial.bit(); }
    public int serialAvailable() { return serial.rx.size(); }
    public int serialRead() { Integer b = serial.rx.poll(); return b == null ? -1 : b; }
    public int serialPeek() { Integer b = serial.rx.peek(); return b == null ? -1 : b; }

    /** Bytes from the Serial Monitor or a stimulus arrive one frame time apart. */
    public void uartReceive(byte[] data) { serial.inject(data); }

    private final class Serial implements Periph {
        long baud;
        final ArrayDeque<Integer> tx = new ArrayDeque<>(), rx = new ArrayDeque<>();
        final ArrayDeque<long[]> injected = new ArrayDeque<>();
        int shifting = -1, txBit;
        long frameStart, lastArrival;
        boolean lastTx = true;

        void begin(long b) {
            baud = Math.max(1, b);
            log.add(timeNs(), name, SimEvent.Kind.PERIPHERAL, "Serial.begin(" + baud + ")");
        }

        long bit() { return Math.max(1, clockHz / Math.max(1, baud)); }

        /** The TX waveform is only produced when something is wired to the TX pin (saves solves otherwise). */
        boolean txWaveform() { return baud > 0 && connected[profile.txPin]; }

        boolean txLevel(long c) {
            if (shifting < 0) return true;
            long k = (c - frameStart) / bit();
            if (k <= 0) return false;
            if (k <= 8) return ((shifting >> (k - 1)) & 1) == 1;
            return true;
        }

        void enqueue(int b) {
            tx.add(b);
            if (shifting < 0) startNext(cycles);
        }

        void startNext(long at) {
            Integer b = tx.poll();
            if (b == null) { shifting = -1; return; }
            shifting = b;
            frameStart = at;
            txBit = 1;
            changeTx(at);
        }

        private void changeTx(long at) {
            boolean lvl = txLevel(at);
            if (lvl != lastTx) { lastTx = lvl; if (txWaveform()) notifyPin(profile.txPin); }
        }

        void inject(byte[] data) {
            if (baud <= 0) { warn(name + " received serial data but Serial.begin() was not called — the bytes are lost."); return; }
            for (byte d : data) {
                long arrival = Math.max(cycles, lastArrival) + 10 * bit();
                lastArrival = arrival;
                injected.add(new long[]{arrival, d & 0xFF});
            }
        }

        private long nextTx() { return shifting >= 0 ? frameStart + txBit * bit() : Long.MAX_VALUE; }
        private long nextInjected() { return injected.isEmpty() ? Long.MAX_VALUE : injected.peek()[0]; }

        @Override public long nextEventCycle() { return Math.min(nextTx(), nextInjected()); }

        @Override public void handleEvent(long c) {
            if (nextTx() == c) {
                if (txBit >= 10) {
                    uartListener.transmitted(shifting, c);
                    shifting = -1;
                    startNext(c);
                    if (shifting < 0) changeTx(c);
                } else {
                    txBit++;
                    changeTx(c);
                }
            }
            if (nextInjected() == c) {
                int b = (int) injected.poll()[1];
                if (rx.size() < profile.serialRxBuffer) rx.add(b);
                else warn(name + ": the Serial receive buffer (" + profile.serialRxBuffer + " bytes) overflowed — read the data faster.");
            }
        }
    }

    // ================================================================== Wire (I2C master)

    /** Wire.begin(): I2C master on SDA/SCL. On the Uno the Wire library also switches on the AVR internal pull-ups (to 5 V). */
    public void wireBeginMaster() {
        if (twi != null) { warn(name + ": Wire.begin() after Wire.begin(address) — the board was a slave; it is now a master."); twi = null; }
        if (profile.wirePullUps) { pullOverride[profile.sda] = true; pullOverride[profile.scl] = true; }
        i2c.enable(true);
        log.add(timeNs(), name, SimEvent.Kind.PERIPHERAL, "Wire.begin() — I2C master on " + pinName(profile.sda) + " (SDA) / " + pinName(profile.scl) + " (SCL)");
    }

    public boolean wireMasterEnabled() { return i2c.enabled(); }
    public void wireSetClock(long hz) { i2c.setFast(hz >= 400_000); }
    public void wireCommand(int cmd, int data) { i2c.command(cmd, data); }
    public boolean wireBusy() { return i2c.busy(); }
    public boolean wireAck() { return i2c.ack(); }
    public boolean wireBusError() { return i2c.busError(); }
    public int wireData() { return i2c.data(); }

    // ================================================================== Wire (I2C slave, AVR TWI)

    /** Wire.begin(address): the board answers to a 7-bit address; received bytes are handed to onReceive(n) after STOP. */
    public void wireBeginSlave(int address) {
        if (profile.wirePullUps) { pullOverride[profile.sda] = true; pullOverride[profile.scl] = true; }
        i2c.enable(false);
        twi = new SlaveTwi(address & 0x7F);
        notifyPin(profile.sda);
        notifyPin(profile.scl);
        log.add(timeNs(), name, SimEvent.Kind.PERIPHERAL, String.format("Wire.begin(0x%02X) — I2C slave", address & 0x7F));
    }

    public void wireOnReceive(Object handler) {
        if (twi == null) { warn(name + ": Wire.onReceive() before Wire.begin(address)."); return; }
        twi.onReceive = handler;
    }

    /** Bytes of the current receive event that the program has not read yet (Wire.available() inside onReceive). */
    public int slaveAvailable() { return twi == null ? 0 : twi.delivered.size(); }
    public int slaveRead() { if (twi == null) return -1; Integer b = twi.delivered.poll(); return b == null ? -1 : b; }

    private final class SlaveTwi {
        final int address;
        boolean sdaLow;
        boolean scl = true, sda = true;
        final List<Integer> receiving = new ArrayList<>();
        final ArrayDeque<Integer> completed = new ArrayDeque<>(), delivered = new ArrayDeque<>();
        int pendingCount = -1;
        Object onReceive;
        final I2cSlave fsm;

        SlaveTwi(int address) {
            this.address = address;
            fsm = new I2cSlave() {
                @Override protected boolean address(int a) { return a == SlaveTwi.this.address; }
                @Override protected boolean writeByte(int b) {
                    if (receiving.size() >= 32) return false;                 // Wire buffer: 32 bytes
                    receiving.add(b);
                    return true;
                }
                @Override protected int readByte() { return 0xFF; }
                @Override protected void started() { flushReceived(); }
                @Override protected void stopped() { flushReceived(); }
            };
        }

        void flushReceived() {
            if (receiving.isEmpty()) return;
            completed.clear();
            completed.addAll(receiving);
            pendingCount = receiving.size();
            log.add(cyclesToNs(edgeCycle()), name, SimEvent.Kind.PERIPHERAL, String.format("I2C slave 0x%02X received %d byte(s)", address, receiving.size()));
            receiving.clear();
            if (onReceive == null) pendingCount = -1;
        }

        void deliver() {
            delivered.clear();
            delivered.addAll(completed);
            completed.clear();
        }

        void edge(int pin, boolean level) {
            boolean sclRose = false, sclFell = false, sdaRose = false, sdaFell = false;
            if (pin == profile.scl) { sclRose = level && !scl; sclFell = !level && scl; scl = level; }
            else { sdaRose = level && !sda; sdaFell = !level && sda; sda = level; }
            boolean low = fsm.step(scl, sda, sclRose, sclFell, sdaRose, sdaFell);
            if (low != sdaLow) { sdaLow = low; notifyPin(profile.sda); }
        }
    }

    public boolean isI2cSlave() { return twi != null; }

    // ================================================================== timing helpers

    /** Time since this board last came out of reset (Reset and Power cycle restart it from 0, as on real hardware). */
    public long micros() { return (cycles - bootCycle) * 1_000_000L / clockHz; }
    public long millis() { return (cycles - bootCycle) * 1_000L / clockHz; }

    @Override protected String mapDescription() {
        return String.format("%s SRAM 0x%08X–0x%08X", profile.displayName, map.sramBase(), map.sramEnd() - 1);
    }
}
