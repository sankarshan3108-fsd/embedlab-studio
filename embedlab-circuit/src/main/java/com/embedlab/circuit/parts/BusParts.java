package com.embedlab.circuit.parts;

import com.embedlab.circuit.api.ComponentDefinition;
import com.embedlab.circuit.api.ComponentModel;
import com.embedlab.circuit.api.Datasheet;
import com.embedlab.circuit.api.DrawContext;
import com.embedlab.circuit.api.PinDef;
import com.embedlab.circuit.api.PropertyDef;
import com.embedlab.circuit.api.SolutionView;
import com.embedlab.circuit.api.Stamper;
import com.embedlab.circuit.api.SymbolPainter;
import com.embedlab.circuit.api.SymbolPainter.Align;
import com.embedlab.circuit.model.Schematic.PlacedComponent;
import com.embedlab.core.SimTime;
import com.embedlab.core.Units;

import java.util.ArrayList;
import java.util.List;

/**
 * Bus devices, simulated bit by bit on their pins: 24C02 I2C EEPROM, TMP102 I2C temperature sensor, DS1307 I2C
 * real-time clock, PCF8574 I2C I/O expander, 74HC595 shift register, MCP3008 SPI ADC and a CAN transceiver.
 */
public final class BusParts {
    private BusParts() {}

    public static List<ComponentDefinition> all() {
        return List.of(new Eeprom(), new Tmp102(), new Ds1307(), new Pcf8574(), new Hc595(), new Mcp3008(), new CanTransceiver());
    }

    /** A DIP-style IC: pins down the left and right sides (top to bottom), 20 apart. */
    abstract static class Chip extends BaseDef {
        final int rows;

        Chip(String type, String name, String prefix, String summary, String[] left, String[] right, PinDef.Kind[] lk, PinDef.Kind[] rk) {
            super(type, name, "Bus devices & ICs", prefix, summary);
            rows = Math.max(left.length, right.length);
            int top = -(rows - 1) * 10;
            for (int i = 0; i < left.length; i++) pin(left[i], -60, top + 20 * i, lk[i], left[i]);
            for (int i = 0; i < right.length; i++) pin(right[i], 60, top + 20 * i, rk[i], right[i]);
            bounds = new Bounds(-60, top - 20, 120, rows * 20 + 20);
        }

        String status(DrawContext dc) { return null; }

        @Override public void draw(SymbolPainter p, DrawContext dc) {
            double top = bounds.y() + 6, h = bounds.h() - 12;
            p.fill("#1F2328");
            p.fillRoundRect(-40, top, 80, h, 4);
            p.stroke(SymbolPainter.FG);
            p.lineWidth(1.4);
            p.roundRect(-40, top, 80, h, 4);
            for (PinDef pin : pins) {
                boolean left = pin.x() < 0;
                p.line(left ? -60 : 40, pin.y(), left ? -40 : 60, pin.y());
                p.fill("#E6EDF3");
                p.text(left ? -37 : 37, pin.y() + 3, pin.name(), 7, left ? Align.LEFT : Align.RIGHT);
            }
            p.fill("#E6EDF3");
            p.text(0, top + 12, displayName().split(" ")[0], 9, Align.CENTER);
            String s = status(dc);
            if (s != null) { p.fill("#FDE68A"); p.text(0, top + h - 6, s, 7, Align.CENTER); }
            p.fill(SymbolPainter.MUTED);
            p.text(0, bounds.y() - 2, dc.id(), 10, Align.CENTER);
        }
    }

    private static PinDef.Kind[] kinds(PinDef.Kind... k) { return k; }

    private static final PinDef.Kind IN = PinDef.Kind.INPUT, OUT = PinDef.Kind.OUTPUT, IO = PinDef.Kind.BIDIR, PWR = PinDef.Kind.POWER_IN,
            GND = PinDef.Kind.GROUND, AN = PinDef.Kind.ANALOG;

    static int addrPins(DigitalModel m, String... pins) {
        int a = 0;
        for (int i = 0; i < pins.length; i++) if (m.in(pins[i])) a |= 1 << i;
        return a;
    }

    /** I2C device model: SCL/SDA handling plus a slave state machine. */
    abstract static class I2cDevice extends DigitalModel {
        final I2cSlave slave;

        I2cDevice(String id, List<String> inputs, I2cSlave slave) {
            super(id, "VCC", inputs);
            this.slave = slave;
            output("SDA", true, Out.RELEASED);
        }

        @Override protected void inputsChanged(long t) {
            boolean low = slave.step(in("SCL"), in("SDA"), rose("SCL"), fell("SCL"), rose("SDA"), fell("SDA"));
            set("SDA", low ? Out.LOW : Out.RELEASED);
        }
    }

    // ================================================================== 24C02 EEPROM

    static final class Eeprom extends Chip {
        Eeprom() {
            super("EEPROM_24C02", "24C02 EEPROM (I2C, 256 bytes)", "U", "2 Kbit serial EEPROM: 8-byte pages, 5 ms write cycle.",
                    new String[]{"A0", "A1", "A2", "GND"}, new String[]{"VCC", "WP", "SCL", "SDA"},
                    kinds(IN, IN, IN, GND), kinds(PWR, IN, IN, IO));
            datasheet = Datasheet.of("24C02", "256 × 8 bit EEPROM with an I2C (two-wire) interface.",
                    List.of("A0–A2 — address select: 7-bit address = 0x50 + A2A1A0 (tie to GND or VCC)", "WP — write protect (HIGH = read only)",
                            "SCL, SDA — I2C (open drain; pull-ups needed)", "VCC 1.8–5.5 V, GND"),
                    List.of("Byte write: START, 0xA0, word address, data, STOP", "Page write: up to 8 bytes (wraps inside the page)",
                            "Write cycle 5 ms: the chip does not ACK its address until it is done (ACK polling)",
                            "Random read: write the word address, repeated START, 0xA1, read; the address auto-increments"),
                    "Storing settings, calibration and counters that must survive power-off.");
        }

        @Override String status(DrawContext dc) { return dc.model() instanceof M m && m.busyUntil > m.now ? "writing…" : null; }

        @Override public ComponentModel createModel(PlacedComponent pc) { return new M(pc.id); }

        static final class M extends I2cDevice {
            final byte[] mem = new byte[256];
            int ptr, bytesInWrite;
            boolean gotAddr;
            long busyUntil = -1;
            final byte[] page = new byte[8];
            final boolean[] pageDirty = new boolean[8];
            int pageBase;

            M(String id) { this(id, new Holder()); }

            private M(String id, Holder h) {
                super(id, List.of("A0", "A1", "A2", "WP", "SCL", "SDA"), h.slave = new I2cSlave() {
                    @Override protected boolean address(int a) { return a == (0x50 | addrPins(h.m, "A0", "A1", "A2")); }
                    @Override protected boolean acceptAddress(boolean read) { return h.m.busyUntil <= h.m.now; }
                    @Override protected void started() { h.m.gotAddr = false; h.m.bytesInWrite = 0; }
                    @Override protected boolean writeByte(int b) { return h.m.write(b); }
                    @Override protected int readByte() { int v = h.m.mem[h.m.ptr] & 0xFF; h.m.ptr = (h.m.ptr + 1) & 0xFF; return v; }
                    @Override protected void stopped() { h.m.commitPage(); }
                });
                h.m = this;
                java.util.Arrays.fill(mem, (byte) 0xFF);
            }

            static final class Holder { M m; I2cSlave slave; }

            boolean write(int b) {
                if (!gotAddr) { ptr = b; gotAddr = true; pageBase = b & 0xF8; java.util.Arrays.fill(pageDirty, false); return true; }
                page[ptr & 7] = (byte) b;
                pageDirty[ptr & 7] = true;
                ptr = (ptr & 0xF8) | ((ptr + 1) & 7);          // wraps inside the 8-byte page
                bytesInWrite++;
                return true;
            }

            void commitPage() {
                if (bytesInWrite == 0) return;
                if (in("WP")) {
                    warnings.add(id + ": WP is HIGH, so the write was ignored (write protect).");
                } else {
                    for (int i = 0; i < 8; i++) if (pageDirty[i]) mem[pageBase + i] = page[i];
                    busyUntil = now + 5 * SimTime.MS;
                }
                bytesInWrite = 0;
                gotAddr = false;
            }

            @Override public List<Readout> readouts(long t) {
                StringBuilder sb = new StringBuilder();
                for (int i = 0; i < 8; i++) sb.append(String.format("%02X ", mem[i] & 0xFF));
                return List.of(new Readout("Address", String.format("0x%02X", 0x50 | addrPins(this, "A0", "A1", "A2"))),
                        new Readout("Pointer", String.format("0x%02X", ptr)), new Readout("Bytes 00–07", sb.toString().trim()),
                        new Readout("Write cycle", busyUntil > t ? "busy" : "ready"));
            }

            public int peek(int a) { return mem[a & 0xFF] & 0xFF; }
        }
    }

    // ================================================================== TMP102

    static final class Tmp102 extends Chip {
        Tmp102() {
            super("TMP102", "TMP102 temperature sensor (I2C)", "U", "12-bit digital temperature sensor, 0.0625 °C per LSB.",
                    new String[]{"SDA", "SCL", "ALERT"}, new String[]{"VCC", "GND", "ADD0"}, kinds(IO, IN, OUT), kinds(PWR, GND, IN));
            props.add(PropertyDef.live("temperature", "Temperature", "25", "°C", -40, 125, "Temperature the sensor measures."));
            datasheet = Datasheet.of("TMP102", "Digital temperature sensor with an I2C interface.",
                    List.of("ADD0 — GND: address 0x48, VCC: 0x49", "SDA, SCL — I2C (pull-ups needed)", "ALERT — not simulated (stays released)", "VCC 1.4–3.6 V"),
                    List.of("Register 0 (temperature): 2 bytes, value = (MSB << 4 | LSB >> 4) × 0.0625 °C (two's complement)",
                            "Write the pointer byte first (0 = temperature, 1 = configuration)", "Accuracy ±0.5 °C (here exact)"),
                    "Room and board temperature; read with Wire.requestFrom(0x48, 2).");
        }

        @Override String status(DrawContext dc) { return Units.format(dc.num("temperature", 25), "°C"); }

        @Override public ComponentModel createModel(PlacedComponent pc) {
            double[] temp = {SensorParts.num(pc, "temperature", 25)};
            int[] ptr = {0}, idx = {0};
            DigitalModel[] self = new DigitalModel[1];
            I2cSlave s = new I2cSlave() {
                boolean first;
                @Override protected boolean address(int a) { return a == (self[0].in("ADD0") ? 0x49 : 0x48); }
                @Override protected void started() { first = true; idx[0] = 0; }
                @Override protected boolean writeByte(int b) { if (first) { ptr[0] = b & 3; first = false; } return true; }
                @Override protected int readByte() {
                    int raw = (int) Math.round(temp[0] / 0.0625) & 0xFFF;
                    int word = ptr[0] == 0 ? raw << 4 : ptr[0] == 1 ? 0x60A0 : 0;
                    return idx[0]++ % 2 == 0 ? word >> 8 : word & 0xFF;
                }
            };
            I2cDevice m = new I2cDevice(pc.id, List.of("SCL", "SDA", "ADD0"), s) {
                @Override public boolean setProperty(String k, String v) { if (k.equals("temperature")) temp[0] = Units.parseOr(v, temp[0]); return false; }
                @Override public List<Readout> readouts(long t) { return List.of(new Readout("Temperature", String.format("%.4f °C", temp[0]))); }
            };
            self[0] = m;
            return m;
        }
    }

    // ================================================================== DS1307

    static final class Ds1307 extends Chip {
        Ds1307() {
            super("DS1307", "DS1307 real-time clock (I2C)", "U", "Clock/calendar in BCD registers, 56 bytes of RAM, address 0x68.",
                    new String[]{"SCL", "SDA", "SQW"}, new String[]{"VCC", "GND"}, kinds(IN, IO, OUT), kinds(PWR, GND));
            props.add(PropertyDef.text("start", "Start time", "2026-01-01 12:00:00", "Time the clock shows when the simulation starts (YYYY-MM-DD HH:MM:SS)."));
            datasheet = Datasheet.of("DS1307", "Real-time clock with a 32.768 kHz crystal and battery backup.",
                    List.of("SCL, SDA — I2C at 100 kHz (pull-ups needed)", "SQW — square-wave output (not simulated)", "VCC 5 V, GND"),
                    List.of("Registers 0–6: seconds, minutes, hours, day, date, month, year — all BCD (0x59 = 59)",
                            "Register 0 bit 7 (CH) = 1 stops the clock", "Registers 8–63: battery-backed RAM",
                            "Write the register pointer, then read: it auto-increments"),
                    "Data loggers, alarms and clocks: decode BCD with (v >> 4) * 10 + (v & 0x0F).");
        }

        @Override public ComponentModel createModel(PlacedComponent pc) {
            java.time.LocalDateTime start;
            try { start = java.time.LocalDateTime.parse(pc.prop("start", "2026-01-01 12:00:00").trim().replace(' ', 'T')); }
            catch (RuntimeException e) { start = java.time.LocalDateTime.of(2026, 1, 1, 12, 0); }
            final java.time.LocalDateTime[] base = {start};
            final long[] baseNs = {0};
            final byte[] ram = new byte[64];
            final int[] ptr = {0};
            final boolean[] halted = {false};
            final long[] nowRef = {0};
            DigitalModel[] self = new DigitalModel[1];
            I2cSlave s = new I2cSlave() {
                boolean first;
                @Override protected boolean address(int a) { return a == 0x68; }
                @Override protected void started() { first = true; }
                @Override protected boolean writeByte(int b) {
                    if (first) { ptr[0] = b & 63; first = false; return true; }
                    if (ptr[0] <= 6) {
                        var t = now();
                        int v = (b >> 4) * 10 + (b & 0xF);
                        try {
                            t = switch (ptr[0]) {
                                case 0 -> { halted[0] = (b & 0x80) != 0; yield t.withSecond(((b & 0x70) >> 4) * 10 + (b & 0xF)); }
                                case 1 -> t.withMinute(v);
                                case 2 -> t.withHour(((b & 0x30) >> 4) * 10 + (b & 0xF));
                                case 4 -> t.withDayOfMonth(Math.max(1, v));
                                case 5 -> t.withMonth(Math.max(1, Math.min(12, v)));
                                case 6 -> t.withYear(2000 + v);
                                default -> t;
                            };
                        } catch (RuntimeException ex) { self[0].warnings.add(self[0].id + ": invalid date/time value written."); }
                        base[0] = t;
                        baseNs[0] = nowRef[0];
                    } else ram[ptr[0]] = (byte) b;
                    ptr[0] = (ptr[0] + 1) & 63;
                    return true;
                }
                @Override protected int readByte() {
                    var t = now();
                    int r = ptr[0];
                    ptr[0] = (ptr[0] + 1) & 63;
                    return switch (r) {
                        case 0 -> bcd(t.getSecond()) | (halted[0] ? 0x80 : 0);
                        case 1 -> bcd(t.getMinute());
                        case 2 -> bcd(t.getHour());
                        case 3 -> t.getDayOfWeek().getValue() % 7 + 1;
                        case 4 -> bcd(t.getDayOfMonth());
                        case 5 -> bcd(t.getMonthValue());
                        case 6 -> bcd(t.getYear() % 100);
                        case 7 -> 0x03;
                        default -> ram[r] & 0xFF;
                    };
                }
                java.time.LocalDateTime now() {
                    if (halted[0]) return base[0];
                    return base[0].plusNanos(nowRef[0] - baseNs[0]);
                }
            };
            I2cDevice m = new I2cDevice(pc.id, List.of("SCL", "SDA"), s) {
                @Override public void commit(SolutionView sol, long t) { nowRef[0] = t; super.commit(sol, t); }
                @Override public List<Readout> readouts(long t) {
                    var c = halted[0] ? base[0] : base[0].plusNanos(t - baseNs[0]);
                    return List.of(new Readout("Time", c.toString().replace('T', ' ').substring(0, 19)), new Readout("Clock", halted[0] ? "halted (CH = 1)" : "running"));
                }
            };
            self[0] = m;
            return m;
        }

        static int bcd(int v) { return ((v / 10) << 4) | (v % 10); }
    }

    // ================================================================== PCF8574

    static final class Pcf8574 extends Chip {
        Pcf8574() {
            super("PCF8574", "PCF8574 I/O expander (I2C)", "U", "8 quasi-bidirectional pins over I2C, address 0x20 + A2A1A0.",
                    new String[]{"A0", "A1", "A2", "P0", "P1", "P2", "P3", "GND"}, new String[]{"VCC", "SDA", "SCL", "INT", "P7", "P6", "P5", "P4"},
                    kinds(IN, IN, IN, IO, IO, IO, IO, GND), kinds(PWR, IO, IN, OUT, IO, IO, IO, IO));
            datasheet = Datasheet.of("PCF8574", "Remote 8-bit I/O expander for I2C (the chip on most LCD 'I2C backpacks').",
                    List.of("P0–P7 — writing 1 gives only a weak pull-up (~100 µA): use the pin as input or to sink current; 0 sinks strongly",
                            "A0–A2 — address 0x20–0x27", "SDA, SCL — I2C (pull-ups needed)", "INT — not simulated"),
                    List.of("Write one byte: all 8 pins", "Read one byte: the pin levels", "Drive LEDs active-low (VCC → R → LED → Pn)"),
                    "More I/O pins over two wires; keypads and LCD backpacks.");
        }

        @Override public ComponentModel createModel(PlacedComponent pc) {
            List<String> ins = new ArrayList<>(List.of("A0", "A1", "A2", "SCL", "SDA"));
            for (int i = 0; i < 8; i++) ins.add("P" + i);
            int[] latch = {0xFF};
            DigitalModel[] self = new DigitalModel[1];
            I2cSlave s = new I2cSlave() {
                @Override protected boolean address(int a) { return a == (0x20 | addrPins(self[0], "A0", "A1", "A2")); }
                @Override protected boolean writeByte(int b) {
                    latch[0] = b;
                    for (int i = 0; i < 8; i++) self[0].set("P" + i, ((b >> i) & 1) == 1 ? DigitalModel.Out.WEAK_HIGH : DigitalModel.Out.LOW);
                    return true;
                }
                @Override protected int readByte() {
                    int v = 0;
                    for (int i = 0; i < 8; i++) if (self[0].in("P" + i)) v |= 1 << i;
                    return v;
                }
            };
            I2cDevice m = new I2cDevice(pc.id, ins, s) {
                { for (int i = 0; i < 8; i++) output("P" + i, false, Out.WEAK_HIGH); }
                @Override public List<Readout> readouts(long t) { return List.of(new Readout("Output latch", String.format("0x%02X", latch[0]))); }
            };
            self[0] = m;
            return m;
        }
    }

    // ================================================================== 74HC595

    static final class Hc595 extends Chip {
        Hc595() {
            super("HC595", "74HC595 shift register", "U", "8-bit serial-in, parallel-out shift register with output latch.",
                    new String[]{"Q1", "Q2", "Q3", "Q4", "Q5", "Q6", "Q7", "GND"}, new String[]{"VCC", "Q0", "SER", "OE", "RCLK", "SRCLK", "SRCLR", "Q7S"},
                    kinds(OUT, OUT, OUT, OUT, OUT, OUT, OUT, GND), kinds(PWR, OUT, IN, IN, IN, IN, IN, OUT));
            datasheet = Datasheet.of("74HC595", "Serial-in shift register with a storage register and 3-state outputs.",
                    List.of("SER — serial data in", "SRCLK — shift clock (rising edge shifts SER in)", "RCLK — latch clock (rising edge copies to Q0–Q7)",
                            "OE — output enable, active LOW (HIGH = outputs off)", "SRCLR — clear, active LOW (tie HIGH)",
                            "Q7S — serial out, to chain several 595s", "VCC 2–6 V"),
                    List.of("shiftOut(dataPin, clockPin, MSBFIRST, value) then pulse RCLK", "Or SPI: MOSI → SER, SCK → SRCLK, a GPIO → RCLK",
                            "Each output ~6 mA comfortably (35 mA absolute max)"),
                    "Driving many LEDs or a 7-segment display from three pins.");
        }

        @Override public ComponentModel createModel(PlacedComponent pc) {
            return new DigitalModel(pc.id, "VCC", List.of("SER", "OE", "RCLK", "SRCLK", "SRCLR")) {
                int shift, latch;
                {
                    for (int i = 0; i < 8; i++) output("Q" + i, false, Out.LOW);
                    output("Q7S", false, Out.LOW);
                }
                @Override protected void inputsChanged(long t) {
                    if (!in("SRCLR")) shift = 0;
                    else if (rose("SRCLK")) shift = ((shift << 1) | (in("SER") ? 1 : 0)) & 0xFF;
                    if (rose("RCLK")) latch = shift;
                    boolean oe = !in("OE");
                    for (int i = 0; i < 8; i++) set("Q" + i, oe ? (((latch >> i) & 1) == 1 ? Out.HIGH : Out.LOW) : Out.RELEASED);
                    set("Q7S", (shift & 0x80) != 0);
                }
                @Override protected double outputResistance() { return 60; }
                @Override public List<Readout> readouts(long t) {
                    return List.of(new Readout("Shift register", String.format("0x%02X", shift)), new Readout("Outputs Q7…Q0",
                            String.format("%8s", Integer.toBinaryString(latch)).replace(' ', '0') + (in("OE") ? " (OE HIGH: off)" : "")));
                }
            };
        }
    }

    // ================================================================== MCP3008

    static final class Mcp3008 extends Chip {
        Mcp3008() {
            super("MCP3008", "MCP3008 10-bit ADC (SPI)", "U", "8-channel 10-bit SAR ADC with an SPI interface.",
                    new String[]{"CH0", "CH1", "CH2", "CH3", "CH4", "CH5", "CH6", "CH7"}, new String[]{"VDD", "VREF", "AGND", "CLK", "DOUT", "DIN", "CS", "DGND"},
                    kinds(AN, AN, AN, AN, AN, AN, AN, AN), kinds(PWR, AN, GND, IN, OUT, IN, IN, GND));
            datasheet = Datasheet.of("MCP3008", "8-channel 10-bit ADC with SPI (modes 0,0 and 1,1).",
                    List.of("CH0–CH7 — analog inputs (0…VREF)", "VREF — reference (often tied to VDD)", "CLK, DIN, DOUT, CS — SPI (CS active LOW)",
                            "VDD 2.7–5.5 V, AGND/DGND — ground"),
                    List.of("Send 0x01, then (0x80 | ch << 4) for single-ended, then 0x00", "Result = ((byte1 & 3) << 8) | byte2",
                            "Code = 1024 × Vin / VREF (0–1023)", "Max clock 3.6 MHz at 5 V (1.35 MHz at 2.7 V)"),
                    "Adding analog inputs to boards that have none (Raspberry Pi) or need more.");
        }

        @Override public ComponentModel createModel(PlacedComponent pc) {
            return new DigitalModel(pc.id, "VDD", List.of("CLK", "DIN", "CS")) {
                boolean started;
                int rises, falls, cfg, code;
                final double[] ch = new double[8];
                double vref;
                { output("DOUT", false, Out.RELEASED); }
                @Override public void commit(SolutionView sol, long t) {
                    double g = sol.v("AGND");
                    for (int i = 0; i < 8; i++) ch[i] = sol.v("CH" + i) - g;
                    vref = sol.v("VREF") - g;
                    super.commit(sol, t);
                }
                @Override public void stamp(Stamper s) {
                    super.stamp(s);
                    s.resistor(s.node("DGND"), s.node("GND"), 0.01);
                    s.resistor(s.node("AGND"), s.node("GND"), 0.01);
                }
                @Override protected void inputsChanged(long t) {
                    if (in("CS")) { started = false; set("DOUT", Out.RELEASED); return; }
                    if (fell("CS")) { started = false; rises = 0; falls = 0; cfg = 0; }
                    if (rose("CLK")) {
                        if (!started) { if (in("DIN")) { started = true; rises = 0; falls = 0; } }
                        else if (++rises <= 4) cfg = (cfg << 1) | (in("DIN") ? 1 : 0);
                    }
                    if (fell("CLK") && started && rises >= 5) {                 // sampling ends on the 5th clock after the start bit
                        falls++;
                        if (falls == 1) {                                     // end of sampling: null bit
                            int c = cfg & 7;
                            double v = (cfg & 8) != 0 ? ch[c] : ch[c] - ch[c ^ 1];
                            code = vref <= 0 ? 0 : (int) Math.max(0, Math.min(1023, Math.floor(v / vref * 1024 + 1e-3)));
                            set("DOUT", false);
                        } else if (falls <= 11) set("DOUT", ((code >> (11 - falls)) & 1) == 1);
                        else set("DOUT", false);
                    }
                }
                @Override public List<Readout> readouts(long t) {
                    return List.of(new Readout("Last conversion", code + " (CH" + (cfg & 7) + ((cfg & 8) != 0 ? "" : " differential") + ")"),
                            new Readout("VREF", String.format("%.2f V", vref)));
                }
            };
        }
    }

    // ================================================================== CAN transceiver

    static final class CanTransceiver extends Chip {
        CanTransceiver() {
            super("CAN_XCVR", "CAN transceiver (TJA1050-type)", "U", "Turns the controller's TX/RX logic levels into the differential CAN bus.",
                    new String[]{"TXD", "GND", "VCC", "RXD"}, new String[]{"CANH", "CANL"}, kinds(IN, GND, PWR, OUT), kinds(IO, IO));
            datasheet = Datasheet.of("TJA1050 (generic CAN transceiver)", "High-speed CAN transceiver, ISO 11898.",
                    List.of("TXD — from the controller (LOW = dominant)", "RXD — to the controller", "CANH, CANL — the twisted pair bus",
                            "VCC 5 V, GND"),
                    List.of("Dominant: CANH ≈ 3.5 V, CANL ≈ 1.5 V (differential ≈ 2 V)", "Recessive: both ≈ 2.5 V (differential 0 V)",
                            "Terminate the bus with 120 Ω between CANH and CANL at BOTH ends", "Any node driving dominant wins (wired-AND)"),
                    "Connecting ECUs, motor controllers and sensors in cars and machines.");
        }

        @Override public ComponentModel createModel(PlacedComponent pc) {
            return new DigitalModel(pc.id, "VCC", List.of("TXD")) {
                double diff;
                { output("RXD", false, Out.HIGH); }
                @Override public void stamp(Stamper s) {
                    super.stamp(s);
                    int gnd = s.node("GND"), h = s.node("CANH"), l = s.node("CANL");
                    if (!powered()) return;
                    s.thevenin(s.node("TXD"), gnd, vcc, 25_000);          // internal pull-up: an open TXD is recessive
                    if (!in("TXD")) { s.thevenin(h, gnd, 3.5, 25); s.thevenin(l, gnd, 1.5, 25); }
                    else { s.thevenin(h, gnd, 2.5, 25_000); s.thevenin(l, gnd, 2.5, 25_000); }
                }
                @Override public void commit(SolutionView sol, long t) {
                    double d = sol.v("CANH") - sol.v("CANL");
                    boolean was = diff > 0.7;
                    diff = d;
                    boolean dominant = d > 0.9 || (was && d > 0.5);
                    super.commit(sol, t);
                    if (powered()) set("RXD", !dominant);
                }
                @Override protected void inputsChanged(long t) { forceSolve(); }
                @Override public List<Readout> readouts(long t) {
                    return List.of(new Readout("Bus", diff > 0.9 ? "dominant (0)" : "recessive (1)"), new Readout("CANH − CANL", String.format("%.2f V", diff)));
                }
            };
        }
    }
}
