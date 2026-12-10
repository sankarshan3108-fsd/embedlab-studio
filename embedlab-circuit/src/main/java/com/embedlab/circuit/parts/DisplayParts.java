package com.embedlab.circuit.parts;

import com.embedlab.circuit.api.ComponentDefinition;
import com.embedlab.circuit.api.ComponentModel;
import com.embedlab.circuit.api.ComponentModel.Readout;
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

import java.util.ArrayList;
import java.util.List;

/**
 * Displays: HD44780 16×2 character LCD (parallel, 4- or 8-bit), SSD1306 128×64 OLED (I2C), single and 4-digit
 * seven-segment displays, RGB LED and buzzer. The LCD and OLED execute the real command sets.
 */
public final class DisplayParts {
    private DisplayParts() {}

    public static List<ComponentDefinition> all() {
        return List.of(new Lcd1602(), new Oled(), new SevenSeg(), new SevenSeg4(), new RgbLed(), new Buzzer());
    }

    // ================================================================== HD44780 LCD

    public static final class Lcd1602 extends BaseDef {
        static final String[] PINS = {"VSS", "VDD", "V0", "RS", "RW", "E", "D0", "D1", "D2", "D3", "D4", "D5", "D6", "D7", "A", "K"};

        Lcd1602() {
            super("LCD1602", "16×2 character LCD (HD44780)", "Displays", "LCD",
                    "HD44780-compatible character display; 4-bit or 8-bit parallel interface, backlight on A/K.");
            for (int i = 0; i < PINS.length; i++) {
                PinDef.Kind k = switch (PINS[i]) { case "VSS" -> PinDef.Kind.GROUND; case "VDD" -> PinDef.Kind.POWER_IN; case "V0", "A", "K" -> PinDef.Kind.PASSIVE;
                    default -> PinDef.Kind.INPUT; };
                pin(PINS[i], -150 + 20 * i, 60, k, PINS[i]);
            }
            bounds = new Bounds(-170, -60, 340, 120);
            datasheet = Datasheet.of("HD44780 16×2 LCD", "Character LCD with a built-in controller (80-byte display RAM, 8 custom characters).",
                    List.of("VSS GND, VDD 5 V, V0 contrast (≈0.3–1 V: use a 10 kΩ pot)", "RS — 0 command, 1 data", "RW — 0 write (tie to GND)",
                            "E — falling edge latches the data", "D0–D7 — data (4-bit mode uses D4–D7 only)", "A, K — backlight LED (A to 5 V via the module resistor, K to GND)"),
                    List.of("Clear display takes 1.52 ms, other commands 37 µs — sending faster is ignored",
                            "Line 1 = DDRAM 0x00–0x0F, line 2 = 0x40–0x4F (set address: command 0x80 | addr)",
                            "4-bit mode: send the high nibble then the low nibble on D4–D7"),
                    "LiquidCrystal lcd(rs, en, d4, d5, d6, d7); lcd.begin(16, 2); lcd.print(\"Hello\");");
        }

        @Override public boolean requiresConnection(PinDef p) { return p.name().equals("VSS") || p.name().equals("VDD"); }

        @Override public ComponentModel createModel(PlacedComponent pc) { return new M(pc.id); }

        public static final class M extends DigitalModel {
            final byte[] ddram = new byte[128];
            final byte[][] cgram = new byte[8][8];
            int addr, shift, cgAddr = -1;
            boolean eightBit = true, twoLines = true, displayOn, cursorOn, blinkOn, increment = true, shiftDisplay;
            Integer pendingHigh;
            long busyUntil;
            double v0 = 0, vdd;
            boolean backlight, warnedBusy, warnedRw, warnedContrast;

            M(String id) {
                super(id, "VDD", List.of("RS", "RW", "E", "D0", "D1", "D2", "D3", "D4", "D5", "D6", "D7"));
                java.util.Arrays.fill(ddram, (byte) ' ');
            }

            // HD44780 inputs are TTL-compatible: a 3.3 V MCU can drive a 5 V module
            @Override protected double vih() { return 2.2; }
            @Override protected double vil() { return 0.6; }

            @Override public void stamp(Stamper s) {
                super.stamp(s);
                int gnd = s.node("VSS");
                s.resistor(s.node("GND"), gnd, 0.01);
                s.resistor(s.node("V0"), gnd, 1e6);
                s.resistor(s.node("A"), s.node("K"), 220);          // backlight LED + module resistor (simplified)
            }

            @Override public void commit(SolutionView sol, long t) {
                v0 = sol.v("V0") - sol.v("VSS");
                vdd = sol.v("VDD") - sol.v("VSS");
                backlight = sol.v("A") - sol.v("K") > 2.0;
                super.commit(sol, t);
                if (powered() && v0 > 0.7 * vdd && !warnedContrast) {
                    warnedContrast = true;
                    warnings.add(id + ": V0 is " + String.format("%.1f V", v0) + " — the characters are invisible. Turn the contrast pot so V0 is about 0.5 V.");
                }
            }

            @Override protected void inputsChanged(long t) {
                if (!fell("E")) return;
                if (in("RW")) {
                    if (!warnedRw) { warnedRw = true; warnings.add(id + ": RW is HIGH (read mode). Tie RW to GND to write to the LCD."); }
                    return;
                }
                int v = 0;
                for (int i = 0; i < 8; i++) if (in("D" + i)) v |= 1 << i;
                if (!eightBit) {
                    int nib = v >> 4;
                    if (pendingHigh == null) { pendingHigh = nib; return; }
                    v = (pendingHigh << 4) | nib;
                    pendingHigh = null;
                }
                if (t < busyUntil) {
                    if (!warnedBusy) {
                        warnedBusy = true;
                        warnings.add(id + ": a byte arrived while the LCD was still busy (" + SimTime.format(busyUntil - t)
                                + " early) and was ignored. Wait ≥ 37 µs after commands and ≥ 1.52 ms after clear().");
                    }
                    return;
                }
                if (in("RS")) data(v); else command(v);
            }

            private void command(int c) {
                busyUntil = now + 37 * SimTime.US;
                if (c >= 0x80) { addr = c & 0x7F; cgAddr = -1; }
                else if (c >= 0x40) cgAddr = c & 0x3F;
                else if (c >= 0x20) {
                    boolean dl = (c & 0x10) != 0;
                    if (eightBit && !dl) { eightBit = false; pendingHigh = null; }
                    else if (!eightBit && dl) eightBit = true;
                    twoLines = (c & 8) != 0;
                } else if (c >= 0x10) {
                    boolean sc = (c & 8) != 0, right = (c & 4) != 0;
                    if (sc) shift += right ? -1 : 1;
                    else addr = (addr + (right ? 1 : -1)) & 0x7F;
                } else if (c >= 0x08) { displayOn = (c & 4) != 0; cursorOn = (c & 2) != 0; blinkOn = (c & 1) != 0; }
                else if (c >= 0x04) { increment = (c & 2) != 0; shiftDisplay = (c & 1) != 0; }
                else if (c >= 0x02) { addr = 0; shift = 0; busyUntil = now + 1520 * SimTime.US; }
                else if (c == 0x01) { java.util.Arrays.fill(ddram, (byte) ' '); addr = 0; shift = 0; increment = true; busyUntil = now + 1520 * SimTime.US; }
            }

            private void data(int v) {
                busyUntil = now + 41 * SimTime.US;
                if (cgAddr >= 0) {
                    cgram[(cgAddr >> 3) & 7][cgAddr & 7] = (byte) (v & 0x1F);
                    cgAddr = (cgAddr + 1) & 0x3F;
                    return;
                }
                ddram[addr & 0x7F] = (byte) v;
                addr = (addr + (increment ? 1 : -1)) & 0x7F;
                if (shiftDisplay) shift += increment ? 1 : -1;
            }

            /** Character shown at a row/column (after display shift). */
            public int charAt(int row, int col) {
                int base = row == 0 ? 0x00 : 0x40;
                int a = Math.floorMod(col + shift, 40);
                return ddram[base + a] & 0xFF;
            }

            public String line(int row) {
                StringBuilder sb = new StringBuilder();
                for (int c = 0; c < 16; c++) { int ch = charAt(row, c); sb.append(ch >= 32 && ch < 127 ? (char) ch : ch < 8 ? '▒' : '?'); }
                return sb.toString();
            }

            public boolean visible() { return powered() && displayOn && v0 <= 0.7 * vdd; }

            @Override public List<Readout> readouts(long t) {
                return List.of(new Readout("Line 1", "\"" + line(0) + "\""), new Readout("Line 2", "\"" + line(1) + "\""),
                        new Readout("Mode", (eightBit ? "8-bit" : "4-bit") + (displayOn ? ", display on" : ", display off")),
                        new Readout("Contrast V0", String.format("%.2f V", v0)));
            }
        }

        @Override public void draw(SymbolPainter p, DrawContext dc) {
            p.fill("#14532D");
            p.fillRoundRect(-170, -50, 340, 100, 6);
            M m = dc.model() instanceof M x ? x : null;
            boolean lit = m != null && m.backlight;
            p.fill(lit ? "#86EFAC" : "#4D7C0F");
            p.fillRoundRect(-150, -36, 300, 64, 3);
            for (int r = 0; r < 2; r++) for (int c = 0; c < 16; c++) {
                double x = -146 + c * 18.5, y = -32 + r * 30;
                p.fill(lit ? "#7BD88F" : "#55801A");
                p.fillRect(x, y, 16, 26);
                if (m == null || !m.visible()) continue;
                int ch = m.charAt(r, c);
                p.fill("#0B2E13");
                if (ch < 8) {                                   // custom character: 5×8 dots
                    for (int yy = 0; yy < 8; yy++) for (int xx = 0; xx < 5; xx++)
                        if (((m.cgram[ch][yy] >> (4 - xx)) & 1) != 0) p.fillRect(x + 2 + xx * 2.4, y + 2 + yy * 2.8, 2.2, 2.6);
                } else if (ch > 32 && ch < 127) p.text(x + 8, y + 19, String.valueOf((char) ch), 16, Align.CENTER);
                if (m.cursorOn && ((m.addr & 0x40) != 0 ? 1 : 0) == r && (m.addr & 0x3F) - m.shift == c) p.fillRect(x, y + 23, 16, 2);
            }
            p.stroke(SymbolPainter.FG);
            p.lineWidth(1.2);
            for (PinDef pin : pins) {
                p.line(pin.x(), 50, pin.x(), 60);
                p.fill("#DCFCE7");
                p.text(pin.x(), 46, pin.name(), 6, Align.CENTER);
            }
            p.fill(SymbolPainter.MUTED);
            p.text(0, -56, dc.id(), 10, Align.CENTER);
        }
    }

    // ================================================================== SSD1306 OLED

    public static final class Oled extends BaseDef {
        Oled() {
            super("SSD1306", "SSD1306 OLED 128×64 (I2C)", "Displays", "OLED", "Monochrome graphic OLED with an SSD1306 controller on I2C (0x3C).");
            pin("GND", -30, 60, PinDef.Kind.GROUND, "Ground");
            pin("VCC", -10, 60, PinDef.Kind.POWER_IN, "3.3–5 V");
            pin("SCL", 10, 60, PinDef.Kind.INPUT, "I2C clock");
            pin("SDA", 30, 60, PinDef.Kind.BIDIR, "I2C data");
            props.add(PropertyDef.choice("address", "I2C address", "0x3C", List.of("0x3C", "0x3D"), "Set by a solder jumper on the module."));
            bounds = new Bounds(-80, -60, 160, 120);
            datasheet = Datasheet.of("SSD1306", "128×64 dot-matrix OLED controller (1 KB graphics RAM: 8 pages × 128 columns, 1 bit per pixel).",
                    List.of("GND, VCC — supply (module has its own regulator)", "SCL, SDA — I2C, address 0x3C (0x3D)"),
                    List.of("After the address send a control byte: 0x00 = commands follow, 0x40 = display data follows",
                            "0xAF display on, 0xAE off, 0x8D 0x14 charge pump on (required), 0x20 0x00 horizontal addressing",
                            "0x21 c0 c1 column range, 0x22 p0 p1 page range; each data byte = 8 vertical pixels (bit 0 at the top)"),
                    "SSD1306 display; display.begin(); display.print(\"Hi\"); display.display();");
        }

        @Override public ComponentModel createModel(PlacedComponent pc) {
            int address = pc.prop("address", "0x3C").endsWith("D") ? 0x3D : 0x3C;
            return new OledModel(pc.id, address);
        }

        public static final class OledModel extends BusParts.I2cDevice {
            public final byte[] ram = new byte[1024];
            final State st;

            static final class State {
                boolean on, pump, first, dataMode, single;
                int mode = 2, col, page, c0, c1 = 127, p0, p1 = 7;
                int[] args = new int[3];
                int need, got, cmd;
            }

            final int addr;

            OledModel(String id, int address) { this(id, address, new State()); }

            private OledModel(String id, int address, State s) {
                super(id, List.of("SCL", "SDA"), new I2cSlave() {
                    @Override protected boolean address(int a) { return a == address; }
                    @Override protected void started() { s.first = true; }
                    @Override protected boolean writeByte(int b) { return true; }
                    @Override protected int readByte() { return 0; }
                });
                st = s;
                addr = address;
            }

            // the slave above cannot reach 'ram' during construction, so bytes are routed through this hook
            @Override protected void inputsChanged(long t) {
                boolean low = slaveStep();
                set("SDA", low ? Out.LOW : Out.RELEASED);
            }

            private final I2cSlave router = new I2cSlave() {
                @Override protected boolean address(int a) { return a == addr; }
                @Override protected boolean writeByte(int b) { byteIn(b); return true; }
                @Override protected int readByte() { return 0; }
                @Override protected void started() { st.first = true; }
            };

            private boolean slaveStep() { return router.step(in("SCL"), in("SDA"), rose("SCL"), fell("SCL"), rose("SDA"), fell("SDA")); }

            void byteIn(int b) {
                State s = st;
                if (s.first) { s.first = false; s.dataMode = (b & 0x40) != 0; s.single = (b & 0x80) != 0; return; }
                if (s.dataMode) { pixelByte(b); if (s.single) s.first = true; return; }
                command(b);
                if (s.single && s.need == 0) s.first = true;
            }

            void command(int b) {
                State s = st;
                if (s.need > 0) {
                    s.args[s.got++] = b;
                    if (--s.need == 0) apply(s.cmd);
                    return;
                }
                s.cmd = b;
                s.got = 0;
                s.need = switch (b) { case 0x20, 0x81, 0x8D, 0xA8, 0xD3, 0xD5, 0xD9, 0xDA, 0xDB -> 1; case 0x21, 0x22 -> 2; default -> 0; };
                if (s.need == 0) apply(b);
            }

            void apply(int c) {
                State s = st;
                switch (c) {
                    case 0xAE -> s.on = false;
                    case 0xAF -> s.on = true;
                    case 0x8D -> s.pump = (s.args[0] & 4) != 0;
                    case 0x20 -> s.mode = s.args[0] & 3;
                    case 0x21 -> { s.c0 = s.args[0] & 127; s.c1 = s.args[1] & 127; s.col = s.c0; }
                    case 0x22 -> { s.p0 = s.args[0] & 7; s.p1 = s.args[1] & 7; s.page = s.p0; }
                    default -> {
                        if (c >= 0xB0 && c <= 0xB7) s.page = c & 7;
                        else if (c <= 0x0F) s.col = (s.col & 0xF0) | c;
                        else if (c >= 0x10 && c <= 0x1F) s.col = ((c & 0xF) << 4) | (s.col & 0xF);
                    }
                }
            }

            void pixelByte(int b) {
                State s = st;
                ram[s.page * 128 + s.col] = (byte) b;
                if (s.mode == 0) {                                  // horizontal addressing
                    if (++s.col > s.c1) { s.col = s.c0; if (++s.page > s.p1) s.page = s.p0; }
                } else if (s.mode == 1) {                           // vertical
                    if (++s.page > s.p1) { s.page = s.p0; if (++s.col > s.c1) s.col = s.c0; }
                } else s.col = Math.min(127, s.col + 1);            // page addressing
            }

            public boolean pixel(int x, int y) { return ((ram[(y >> 3) * 128 + x] >> (y & 7)) & 1) != 0; }
            public boolean shown() { return powered() && st.on && st.pump; }

            @Override public List<Readout> readouts(long t) {
                int lit = 0;
                for (byte b : ram) lit += Integer.bitCount(b & 0xFF);
                return List.of(new Readout("Display", st.on ? (st.pump ? "on" : "on, but the charge pump is off (send 0x8D 0x14)") : "off"),
                        new Readout("Pixels lit", String.valueOf(lit)));
            }
        }

        @Override public void draw(SymbolPainter p, DrawContext dc) {
            p.fill("#1E3A8A");
            p.fillRoundRect(-80, -50, 160, 100, 6);
            p.fill("#000000");
            p.fillRect(-66, -40, 132, 68);
            if (dc.model() instanceof OledModel m && m.shown()) {
                p.fill("#7DD3FC");
                for (int y = 0; y < 64; y++) {
                    int x = 0;
                    while (x < 128) {
                        if (!m.pixel(x, y)) { x++; continue; }
                        int s = x;
                        while (x < 128 && m.pixel(x, y)) x++;
                        p.fillRect(-64 + s, -38 + y, x - s, 1);
                    }
                }
            }
            p.stroke(SymbolPainter.FG);
            p.lineWidth(1.2);
            for (PinDef pin : pins) { p.line(pin.x(), 50, pin.x(), 60); p.fill("#DBEAFE"); p.text(pin.x(), 46, pin.name(), 6, Align.CENTER); }
            p.fill(SymbolPainter.MUTED);
            p.text(0, -56, dc.id(), 10, Align.CENTER);
        }
    }

    // ================================================================== seven-segment

    static final String SEGS = "ABCDEFG";

    /** Segment drawing for one digit at (x, y), height h; on[i] = segment A..G, dp. */
    static void digit(SymbolPainter p, double x, double y, double h, boolean[] on, boolean dp) {
        double w = h * 0.55, t = h * 0.09;
        double[][] seg = {{x + t, y, w - 2 * t, t}, {x + w - t, y + t, t, h / 2 - 1.5 * t}, {x + w - t, y + h / 2 + 0.5 * t, t, h / 2 - 1.5 * t},
                {x + t, y + h - t, w - 2 * t, t}, {x, y + h / 2 + 0.5 * t, t, h / 2 - 1.5 * t}, {x, y + t, t, h / 2 - 1.5 * t}, {x + t, y + h / 2 - t / 2, w - 2 * t, t}};
        for (int i = 0; i < 7; i++) { p.fill(on[i] ? "#FF3B30" : "#3A1512"); p.fillRect(seg[i][0], seg[i][1], seg[i][2], seg[i][3]); }
        p.fill(dp ? "#FF3B30" : "#3A1512");
        p.fillRect(x + w + t * 0.6, y + h - t, t, t);
    }

    /** Average segment current over a window → lit (multiplexing works because the eye averages). */
    static final class SegmentState {
        final double[] charge;
        final double[] last;
        long lastT;
        SegmentState(int n) { charge = new double[n]; last = new double[n]; }
        void update(long t, double[] currents) {
            double dt = Math.max(0, (t - lastT) / 1e9);
            double a = 1 - Math.exp(-dt / 0.02);                     // 20 ms persistence of vision
            for (int i = 0; i < charge.length; i++) charge[i] += (last[i] - charge[i]) * a;
            System.arraycopy(currents, 0, last, 0, currents.length);
            lastT = t;
        }
        boolean lit(int i) { return charge[i] > 0.5e-3; }
    }

    static final class SevenSeg extends BaseDef {
        SevenSeg() {
            super("SEVEN_SEG", "7-segment display (1 digit)", "Displays", "DS", "One LED digit: segments A–G and DP, common cathode or anode.");
            String[] pinsTop = {"G", "F", "COM1", "A", "B"}, pinsBottom = {"E", "D", "COM2", "C", "DP"};
            for (int i = 0; i < 5; i++) pin(pinsTop[i], -40 + 20 * i, -60, PinDef.Kind.PASSIVE, pinsTop[i]);
            for (int i = 0; i < 5; i++) pin(pinsBottom[i], -40 + 20 * i, 60, PinDef.Kind.PASSIVE, pinsBottom[i]);
            props.add(PropertyDef.choice("common", "Common", "cathode", List.of("cathode", "anode"), "Common cathode: COM to GND, segments HIGH. Common anode: COM to VCC, segments LOW."));
            bounds = new Bounds(-50, -60, 100, 120);
            datasheet = Datasheet.of("7-segment LED display", "Eight LEDs (A–G, DP) sharing one common pin (COM1 = COM2).",
                    List.of("A top, B top-right, C bottom-right, D bottom, E bottom-left, F top-left, G middle, DP decimal point",
                            "COM — common cathode (to GND) or common anode (to VCC)"),
                    List.of("Each segment is an LED: Vf ≈ 1.9 V, use one resistor PER SEGMENT (220–470 Ω)", "Digit codes (CC, gfedcba): 0=0x3F 1=0x06 2=0x5B 3=0x4F 4=0x66 5=0x6D 6=0x7D 7=0x07 8=0x7F 9=0x6F"),
                    "Counters and clocks; drive with a 74HC595 to save pins.");
        }

        @Override public ComponentModel createModel(PlacedComponent pc) {
            boolean anode = pc.prop("common", "cathode").equals("anode");
            List<String> segs = List.of("A", "B", "C", "D", "E", "F", "G", "DP");
            return new ComponentModel() {
                final PwlDiode[] d = new PwlDiode[8];
                final SegmentState st = new SegmentState(8);
                double[] cur = new double[8];
                { for (int i = 0; i < 8; i++) d[i] = anode ? new PwlDiode("COM1", segs.get(i), 1.9, 20) : new PwlDiode(segs.get(i), "COM1", 1.9, 20); }
                @Override public void stamp(Stamper s) {
                    s.resistor(s.node("COM1"), s.node("COM2"), 0.01);
                    for (int i = 0; i < 8; i++) d[i].stamp(s);
                }
                @Override public boolean update(SolutionView sol) {
                    boolean ch = false;
                    for (int i = 0; i < 8; i++) ch |= d[i].update(sol);
                    return ch;
                }
                @Override public void commit(SolutionView sol, long t) {
                    double[] c = new double[8];
                    for (int i = 0; i < 8; i++) c[i] = d[i].current(sol);
                    cur = c;
                    st.update(t, c);
                }
                @Override public boolean dynamic() { return true; }
                @Override public List<Readout> readouts(long t) {
                    StringBuilder sb = new StringBuilder();
                    for (int i = 0; i < 8; i++) if (st.lit(i)) sb.append(segs.get(i)).append(' ');
                    double max = 0;
                    for (double c : cur) max = Math.max(max, c);
                    return List.of(new Readout("Lit segments", sb.length() == 0 ? "none" : sb.toString().trim()),
                            new Readout("Max segment current", String.format("%.1f mA", max * 1e3)));
                }
                boolean lit(int i) { return st.lit(i); }
            };
        }

        @Override public void draw(SymbolPainter p, DrawContext dc) {
            p.fill("#111827");
            p.fillRoundRect(-40, -50, 80, 100, 4);
            boolean[] on = new boolean[7];
            boolean dp = false;
            if (dc.model() != null) {
                for (Readout r : dc.model().readouts(0)) if (r.label().equals("Lit segments")) {
                    for (String s : r.value().split(" ")) { int i = SEGS.indexOf(s); if (s.length() == 1 && i >= 0) on[i] = true; if (s.equals("DP")) dp = true; }
                }
            }
            digit(p, -22, -36, 70, on, dp);
            p.stroke(SymbolPainter.FG);
            p.lineWidth(1.2);
            for (PinDef pin : pins) {
                boolean top = pin.y() < 0;
                p.line(pin.x(), top ? -60 : 50, pin.x(), top ? -50 : 60);
                p.fill(SymbolPainter.MUTED);
                p.text(pin.x(), top ? -63 : 70, pin.name(), 6, Align.CENTER);
            }
        }
    }

    static final class SevenSeg4 extends BaseDef {
        SevenSeg4() {
            super("SEVEN_SEG4", "4-digit 7-segment display (multiplexed)", "Displays", "DS",
                    "Four digits sharing segment lines A–G, DP; one common cathode per digit (D1–D4). Light one digit at a time, fast.");
            String[] top = {"D1", "A", "F", "D2", "D3", "B"}, bot = {"E", "D", "DP", "C", "G", "D4"};
            for (int i = 0; i < 6; i++) pin(top[i], -50 + 20 * i, -60, PinDef.Kind.PASSIVE, top[i]);
            for (int i = 0; i < 6; i++) pin(bot[i], -50 + 20 * i, 60, PinDef.Kind.PASSIVE, bot[i]);
            bounds = new Bounds(-110, -60, 220, 120);
            datasheet = Datasheet.of("4-digit 7-segment display (common cathode)", "Segments are shared; each digit has its own common cathode.",
                    List.of("A–G, DP — segment anodes (shared by all digits)", "D1–D4 — digit common cathodes (LOW = that digit may light)"),
                    List.of("Multiplex: select one digit, output its segments, wait ~2–5 ms, next digit", "Above ~50 Hz per digit the eye sees all four lit",
                            "Use 220–470 Ω on the segment lines; a digit's cathode carries up to 8 segment currents"),
                    "Clocks, counters, timers — the classic multiplexing exercise.");
        }

        @Override public ComponentModel createModel(PlacedComponent pc) {
            List<String> segs = List.of("A", "B", "C", "D", "E", "F", "G", "DP");
            return new ComponentModel() {
                final PwlDiode[][] d = new PwlDiode[4][8];
                final SegmentState st = new SegmentState(32);
                { for (int k = 0; k < 4; k++) for (int i = 0; i < 8; i++) d[k][i] = new PwlDiode(segs.get(i), "D" + (k + 1), 1.9, 20); }
                @Override public void stamp(Stamper s) {
                    for (int k = 0; k < 4; k++) for (int i = 0; i < 8; i++) d[k][i].stamp(s);
                }
                @Override public boolean update(SolutionView sol) {
                    boolean ch = false;
                    for (int k = 0; k < 4; k++) for (int i = 0; i < 8; i++) ch |= d[k][i].update(sol);
                    return ch;
                }
                @Override public void commit(SolutionView sol, long t) {
                    double[] c = new double[32];
                    for (int k = 0; k < 4; k++) for (int i = 0; i < 8; i++) c[k * 8 + i] = d[k][i].current(sol);
                    st.update(t, c);
                }
                @Override public long nextEvent(long now) { return now + 2 * SimTime.MS; }     // keep fading while idle
                @Override public boolean onTime(long now) { return false; }
                @Override public List<Readout> readouts(long t) {
                    List<Readout> r = new ArrayList<>();
                    for (int k = 0; k < 4; k++) {
                        StringBuilder sb = new StringBuilder();
                        for (int i = 0; i < 8; i++) if (st.lit(k * 8 + i)) sb.append(segs.get(i)).append(' ');
                        r.add(new Readout("Digit " + (k + 1), sb.length() == 0 ? "off" : sb.toString().trim()));
                    }
                    return r;
                }
            };
        }

        @Override public void draw(SymbolPainter p, DrawContext dc) {
            p.fill("#111827");
            p.fillRoundRect(-100, -50, 200, 100, 4);
            List<Readout> r = dc.model() == null ? List.of() : dc.model().readouts(0);
            for (int k = 0; k < 4; k++) {
                boolean[] on = new boolean[7];
                boolean dp = false;
                if (k < r.size()) for (String s : r.get(k).value().split(" ")) { int i = SEGS.indexOf(s); if (s.length() == 1 && i >= 0) on[i] = true; if (s.equals("DP")) dp = true; }
                digit(p, -88 + k * 46, -34, 64, on, dp);
            }
            p.stroke(SymbolPainter.FG);
            p.lineWidth(1.2);
            for (PinDef pin : pins) {
                boolean top = pin.y() < 0;
                p.line(pin.x(), top ? -60 : 50, pin.x(), top ? -50 : 60);
                p.fill(SymbolPainter.MUTED);
                p.text(pin.x(), top ? -63 : 70, pin.name(), 6, Align.CENTER);
            }
        }
    }

    // ================================================================== RGB LED

    static final class RgbLed extends BaseDef {
        RgbLed() {
            super("RGB_LED", "RGB LED", "Displays", "D", "Three LEDs (red, green, blue) in one package with a common cathode or anode.");
            pin("R", -30, 40, PinDef.Kind.PASSIVE, "Red");
            pin("COM", -10, 40, PinDef.Kind.PASSIVE, "Common (longest leg)");
            pin("G", 10, 40, PinDef.Kind.PASSIVE, "Green");
            pin("B", 30, 40, PinDef.Kind.PASSIVE, "Blue");
            props.add(PropertyDef.choice("common", "Common", "cathode", List.of("cathode", "anode"), "Common cathode: COM to GND. Common anode: COM to VCC."));
            bounds = new Bounds(-40, -40, 80, 80);
            datasheet = Datasheet.of("RGB LED", "Red (Vf ≈ 2.0 V), green and blue (Vf ≈ 3.0 V) LEDs sharing one pin.",
                    List.of("R, G, B — the three LEDs (one resistor each!)", "COM — common cathode or anode"),
                    List.of("Mix colours with PWM on each channel (analogWrite)", "Blue and green need ≈ 3 V: at 3.3 V only a small current flows"),
                    "Status lights and colour mixing with PWM.");
        }

        @Override public ComponentModel createModel(PlacedComponent pc) {
            boolean anode = pc.prop("common", "cathode").equals("anode");
            String[] ch = {"R", "G", "B"};
            double[] vf = {2.0, 3.0, 3.0};
            return new ComponentModel() {
                final PwlDiode[] d = new PwlDiode[3];
                { for (int i = 0; i < 3; i++) d[i] = anode ? new PwlDiode("COM", ch[i], vf[i], 15) : new PwlDiode(ch[i], "COM", vf[i], 15); }
                final SegmentState st = new SegmentState(3);
                @Override public void stamp(Stamper s) {
                    for (int i = 0; i < 3; i++) d[i].stamp(s);
                }
                @Override public boolean update(SolutionView sol) { boolean c = false; for (int i = 0; i < 3; i++) c |= d[i].update(sol); return c; }
                @Override public void commit(SolutionView sol, long t) {
                    double[] c = new double[3];
                    for (int i = 0; i < 3; i++) c[i] = d[i].current(sol);
                    st.update(t, c);
                }
                @Override public long nextEvent(long now) { return now + 2 * SimTime.MS; }
                @Override public boolean onTime(long now) { return false; }
                @Override public List<Readout> readouts(long t) {
                    return List.of(new Readout("Colour (R,G,B)", String.format("%d, %d, %d", lvl(0), lvl(1), lvl(2))));
                }
                int lvl(int i) { return (int) Math.min(255, Math.round(st.charge[i] / 15e-3 * 255)); }
            };
        }

        @Override public void draw(SymbolPainter p, DrawContext dc) {
            String col = "#E5E7EB";
            if (dc.model() != null) {
                String[] v = dc.model().readouts(0).get(0).value().split(",\\s*");
                int r = Integer.parseInt(v[0].trim()), g = Integer.parseInt(v[1].trim()), b = Integer.parseInt(v[2].trim());
                if (r + g + b > 0) col = String.format("#%02X%02X%02X", Math.min(255, r * 2), Math.min(255, g * 2), Math.min(255, b * 2));
            }
            p.fill(col);
            p.fillCircle(0, -8, 22);
            p.stroke(SymbolPainter.FG);
            p.lineWidth(1.2);
            p.circle(0, -8, 22);
            for (PinDef pin : pins) { p.line(pin.x(), 14, pin.x(), 40); p.fill(SymbolPainter.MUTED); p.text(pin.x(), 50, pin.name(), 7, Align.CENTER); }
        }
    }

    // ================================================================== buzzer

    static final class Buzzer extends BaseDef {
        Buzzer() {
            super("BUZZER", "Buzzer", "Displays", "BZ", "Active buzzer (beeps when powered) or passive buzzer (sounds at the frequency you toggle it).");
            pin("+", -20, 40, PinDef.Kind.PASSIVE, "Positive");
            pin("-", 20, 40, PinDef.Kind.PASSIVE, "Negative");
            props.add(PropertyDef.choice("kind", "Type", "active", List.of("active", "passive"),
                    "Active: has its own oscillator (2.3 kHz) — just apply voltage. Passive: needs a square wave (tone())."));
            bounds = new Bounds(-30, -36, 60, 76);
            datasheet = Datasheet.of("Piezo buzzer", "Small sounder, ≈ 30 mA at 5 V (active) / ≈ 16 Ω coil or piezo (passive).",
                    List.of("+ — to the signal / supply", "- — to GND"),
                    List.of("Active: HIGH = beep (fixed tone)", "Passive: tone(pin, f) toggles the pin at f Hz", "A pin can drive it directly; for > 20 mA use a transistor"),
                    "Alarms, key clicks, simple melodies.");
        }

        @Override public ComponentModel createModel(PlacedComponent pc) {
            boolean active = pc.prop("kind", "active").equals("active");
            return new ComponentModel() {
                boolean high;
                long lastRise = -1, period = -1, lastEdge;
                @Override public void stamp(Stamper s) { s.resistor(s.node("+"), s.node("-"), active ? 160 : 300); }
                @Override public void commit(SolutionView sol, long t) {
                    boolean h = sol.v("+") - sol.v("-") > 1.5;
                    if (h && !high) { if (lastRise >= 0) period = t - lastRise; lastRise = t; }
                    if (h != high) lastEdge = t;
                    high = h;
                }
                @Override public long nextEvent(long now) { return now + 5 * SimTime.MS; }
                @Override public boolean onTime(long now) { return false; }
                boolean sounding(long now) {
                    if (active) return high;
                    return period > 0 && now - lastEdge < 3 * period && now - lastEdge < 50 * SimTime.MS;
                }
                @Override public List<Readout> readouts(long t) {
                    String f = active ? (high ? "≈ 2.3 kHz (built-in)" : "silent")
                            : sounding(t) ? String.format("%.0f Hz", 1e9 / period) : "silent";
                    return List.of(new Readout("Sound", f));
                }
            };
        }

        @Override public void draw(SymbolPainter p, DrawContext dc) {
            String s = dc.model() == null ? "silent" : dc.model().readouts(0).get(0).value();
            boolean on = !s.equals("silent");
            p.fill("#111827");
            p.fillCircle(0, -8, 24);
            p.fill("#374151");
            p.fillCircle(0, -8, 6);
            p.stroke(SymbolPainter.FG);
            p.lineWidth(1.2);
            p.line(-20, 16, -20, 40);
            p.line(20, 16, 20, 40);
            if (on) {
                p.stroke("#F59E0B");
                p.circle(0, -8, 30);
                p.circle(0, -8, 36);
                p.fill("#F59E0B");
                p.text(0, -40, "♪ " + s, 8, Align.CENTER);
            }
            p.fill(SymbolPainter.MUTED);
            p.text(-20, 50, "+", 8, Align.CENTER);
            p.text(20, 50, "−", 8, Align.CENTER);
        }
    }
}
