package com.embedlab.clang.hal;

import com.embedlab.clang.interp.RuntimeFault;
import com.embedlab.clang.rt.Builtin;
import com.embedlab.clang.rt.Builtins;
import com.embedlab.clang.rt.Runtime;
import com.embedlab.clang.rt.Val;
import com.embedlab.vmcu.Vmcu;
import com.embedlab.vmcu.VmcuRegisters;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static com.embedlab.clang.ast.CType.*;

/**
 * Arduino device libraries for the VMCU, implemented the way the real libraries work — on GPIO, timer and I2C
 * registers, with the same timing: LiquidCrystal (HD44780, 4-bit), Servo (50 Hz PWM on a timer pin), Stepper
 * (4-wire sequence), SSD1306 (framebuffer pushed over I2C), tone()/noTone() (timer PWM).
 */
public final class DeviceHal {
    private DeviceHal() {}

    /** Per-run state: one entry per declared object. */
    public static final class State {
        public State() { }
        final Map<String, Object> objects = new HashMap<>();
    }

    private static long reg(String name) { return VmcuRegisters.byName(name).address(); }

    private static String port(int pin) { return "GPIO" + (char) ('A' + pin / 16); }

    static void output(Runtime rt, int pin) {
        long dir = reg(port(pin) + "_DIR");
        rt.store(dir, 4, rt.load(dir, 4) | (1L << (pin % 16)));
    }

    static void write(Runtime rt, int pin, boolean high) {
        rt.store(reg(port(pin) + (high ? "_SET" : "_CLR")), 4, 1L << (pin % 16));
    }

    static void delayUs(Runtime rt, double us) { rt.idle(Math.max(1, (long) (us * rt.mcu().clockHz() / 1e6))); }

    private static int pin(Runtime rt, long p, String what) {
        if (p < 0 || p >= Vmcu.PINS) throw new RuntimeFault(null, 0, what + ": pin " + p + " does not exist.", "Use PA0..PC15.");
        return (int) p;
    }

    @SuppressWarnings("unchecked")
    private static <T> T obj(Runtime rt, Class<T> type) {
        Object o = rt.state(State.class).objects.get(rt.self());
        if (!type.isInstance(o)) throw new RuntimeFault(null, 0, rt.self() + " was not created properly.", "Declare it at file level, e.g. LiquidCrystal lcd(PA0, PA1, PA2, PA3, PA4, PA5);");
        return (T) o;
    }

    static void install(Builtins b) {
        lcd(b);
        servo(b);
        stepper(b);
        oled(b);
        tone(b);
    }

    // ------------------------------------------------------------------ LiquidCrystal

    static final class Lcd {
        int rs, rw = -1, en;
        int[] d;
        int cols = 16, rows = 2;
        int displayCtrl = 0x04;
    }

    private static void pulseEnable(Runtime rt, Lcd l) {
        write(rt, l.en, false);
        delayUs(rt, 1);
        write(rt, l.en, true);
        delayUs(rt, 1);                 // enable pulse must be > 450 ns
        write(rt, l.en, false);
        delayUs(rt, 100);               // commands need > 37 µs to settle
    }

    private static void write4(Runtime rt, Lcd l, int v) {
        for (int i = 0; i < 4; i++) write(rt, l.d[i], ((v >> i) & 1) == 1);
        pulseEnable(rt, l);
    }

    private static void send(Runtime rt, Lcd l, int v, boolean data) {
        write(rt, l.rs, data);
        if (l.rw >= 0) write(rt, l.rw, false);
        write4(rt, l, v >> 4);
        write4(rt, l, v & 0xF);
    }

    private static void lcd(Builtins b) {
        String C = "LiquidCrystal";
        b.addClass(C);
        b.method(C, "<init>", VOID, List.of(), true, 0, "LiquidCrystal lcd(rs, en, d4, d5, d6, d7) or (rs, rw, en, d4, d5, d6, d7): 4-bit mode.", (rt, a) -> {
            Lcd l = new Lcd();
            int n = a.length - 1;
            if (n != 6 && n != 7) throw new RuntimeFault(null, 0, "LiquidCrystal needs 6 pins (rs, en, d4–d7) or 7 (rs, rw, en, d4–d7).", "EmbedLab supports the 4-bit wiring.");
            int k = 1;
            l.rs = pin(rt, a[k++].i, "LiquidCrystal");
            if (n == 7) l.rw = pin(rt, a[k++].i, "LiquidCrystal");
            l.en = pin(rt, a[k++].i, "LiquidCrystal");
            l.d = new int[]{pin(rt, a[k].i, "LiquidCrystal"), pin(rt, a[k + 1].i, "LiquidCrystal"), pin(rt, a[k + 2].i, "LiquidCrystal"), pin(rt, a[k + 3].i, "LiquidCrystal")};
            rt.state(State.class).objects.put(a[0].obj.toString(), l);
            return Val.VOID;
        });
        b.method(C, "begin", VOID, List.of(INT, INT), false, 40,
                "Initialises the HD44780 in 4-bit mode (datasheet sequence: 0x3, 0x3, 0x3, 0x2, then 0x28, 0x0C, 0x01, 0x06).", (rt, a) -> {
                    Lcd l = obj(rt, Lcd.class);
                    l.cols = (int) a[0].i;
                    l.rows = (int) a[1].i;
                    output(rt, l.rs);
                    output(rt, l.en);
                    if (l.rw >= 0) output(rt, l.rw);
                    for (int p : l.d) output(rt, p);
                    write(rt, l.rs, false);
                    write(rt, l.en, false);
                    delayUs(rt, 50_000);                      // power-up: wait > 40 ms
                    write4(rt, l, 0x3); delayUs(rt, 4500);
                    write4(rt, l, 0x3); delayUs(rt, 4500);
                    write4(rt, l, 0x3); delayUs(rt, 150);
                    write4(rt, l, 0x2);                       // now in 4-bit mode
                    send(rt, l, 0x20 | (l.rows > 1 ? 0x08 : 0), false);
                    l.displayCtrl = 0x04;
                    send(rt, l, 0x08 | l.displayCtrl, false);
                    send(rt, l, 0x01, false);
                    delayUs(rt, 2000);
                    send(rt, l, 0x06, false);
                    return Val.VOID;
                });
        b.method(C, "clear", VOID, List.of(), false, 10, "Clears the display (command 0x01, waits 2 ms).", (rt, a) -> {
            send(rt, obj(rt, Lcd.class), 0x01, false);
            delayUs(rt, 2000);
            return Val.VOID;
        });
        b.method(C, "home", VOID, List.of(), false, 10, "Cursor to 0,0 (command 0x02, waits 2 ms).", (rt, a) -> {
            send(rt, obj(rt, Lcd.class), 0x02, false);
            delayUs(rt, 2000);
            return Val.VOID;
        });
        b.method(C, "setCursor", VOID, List.of(INT, INT), false, 10, "Sets the DDRAM address: 0x80 | (col + {0x00, 0x40, 0x14, 0x54}[row]).", (rt, a) -> {
            Lcd l = obj(rt, Lcd.class);
            int[] off = {0x00, 0x40, 0x14, 0x54};
            int row = (int) Math.max(0, Math.min(l.rows - 1, a[1].i));
            send(rt, l, 0x80 | ((int) a[0].i + off[row]), false);
            return Val.VOID;
        });
        b.method(C, "print", INT, List.of(Builtin.ANY), true, 20, "Writes text or a number at the cursor (RS = 1 for each character).", (rt, a) -> {
            Lcd l = obj(rt, Lcd.class);
            String s = Printf.printValue(rt, a);
            for (char c : s.toCharArray()) send(rt, l, c & 0xFF, true);
            return Val.ofInt(s.length());
        });
        b.method(C, "write", INT, List.of(INT), false, 10, "Writes one character code (0–7 = custom characters).", (rt, a) -> {
            send(rt, obj(rt, Lcd.class), (int) (a[0].i & 0xFF), true);
            return Val.ofInt(1);
        });
        Object[][] ctrl = {{"display", 0x04, true}, {"noDisplay", 0x04, false}, {"cursor", 0x02, true}, {"noCursor", 0x02, false},
                {"blink", 0x01, true}, {"noBlink", 0x01, false}};
        for (Object[] c : ctrl) {
            int bit = (Integer) c[1];
            boolean on = (Boolean) c[2];
            b.method(C, (String) c[0], VOID, List.of(), false, 10, "Display control command 0x08 | D C B.", (rt, a) -> {
                Lcd l = obj(rt, Lcd.class);
                l.displayCtrl = on ? l.displayCtrl | bit : l.displayCtrl & ~bit;
                send(rt, l, 0x08 | l.displayCtrl, false);
                return Val.VOID;
            });
        }
        b.method(C, "scrollDisplayLeft", VOID, List.of(), false, 10, "Shifts the whole display left (command 0x18).", (rt, a) -> { send(rt, obj(rt, Lcd.class), 0x18, false); return Val.VOID; });
        b.method(C, "scrollDisplayRight", VOID, List.of(), false, 10, "Shifts the whole display right (command 0x1C).", (rt, a) -> { send(rt, obj(rt, Lcd.class), 0x1C, false); return Val.VOID; });
        b.method(C, "createChar", VOID, List.of(INT, Builtin.ANY), false, 40,
                "createChar(n, rows[8]): writes 8 rows of 5 dots into CGRAM (command 0x40 | n << 3).", (rt, a) -> {
                    Lcd l = obj(rt, Lcd.class);
                    send(rt, l, 0x40 | (int) ((a[0].i & 7) << 3), false);
                    for (int i = 0; i < 8; i++) send(rt, l, (int) rt.load(a[1].i + i, 1) & 0x1F, true);
                    return Val.VOID;
                });
    }

    // ------------------------------------------------------------------ Servo

    static final class Servo { int pin = -1, timer = -1, min = 544, max = 2400, us = 1500; }

    private static void servo(Builtins b) {
        String C = "Servo";
        b.addClass(C);
        b.method(C, "<init>", VOID, List.of(), true, 0, "Servo s;", (rt, a) -> {
            rt.state(State.class).objects.put(a[0].obj.toString(), new Servo());
            return Val.VOID;
        });
        b.method(C, "attach", INT, List.of(INT), true, 30,
                "attach(pin[, minUs, maxUs]): 50 Hz PWM on the pin's timer: PSC = f/1 MHz − 1 (1 µs ticks), ARR = 19999 (20 ms).", (rt, a) -> {
                    Servo s = obj(rt, Servo.class);
                    int p = pin(rt, a[0].i, "Servo.attach");
                    int t = -1;
                    for (int i = 0; i < 4; i++) if (Vmcu.TIMER_PIN[i] == p) t = i;
                    if (t < 0) throw new RuntimeFault(null, 0, "Servo.attach(" + Vmcu.pinName(p) + "): this pin has no PWM timer.",
                            "Use PA6, PA7, PB0 or PB1 (timer channel pins).");
                    s.pin = p;
                    s.timer = t;
                    if (a.length > 2) { s.min = (int) a[1].i; s.max = (int) a[2].i; }
                    output(rt, p);
                    rt.store(reg("TIM" + t + "_PSC"), 4, rt.mcu().clockHz() / 1_000_000 - 1);
                    rt.store(reg("TIM" + t + "_ARR"), 4, 19_999);
                    rt.store(reg("TIM" + t + "_CCR1"), 4, s.us);
                    rt.store(reg("TIM" + t + "_CTRL"), 4, 0x9);
                    return Val.ofInt(t);
                });
        Builtin.Impl setUs = (rt, a) -> {
            Servo s = obj(rt, Servo.class);
            if (s.timer < 0) throw new RuntimeFault(null, 0, rt.self() + " is not attached.", "Call " + rt.self() + ".attach(PA6) in setup().");
            s.us = (int) Math.max(s.min, Math.min(s.max, a[0].i));
            rt.store(reg("TIM" + s.timer + "_CCR1"), 4, s.us);
            return Val.VOID;
        };
        b.method(C, "writeMicroseconds", VOID, List.of(INT), false, 10, "Pulse width in µs (TIMn_CCR1).", setUs);
        b.method(C, "write", VOID, List.of(INT), false, 12, "Angle 0–180° → pulse minUs…maxUs (default 544–2400 µs).", (rt, a) -> {
            Servo s = obj(rt, Servo.class);
            long angle = Math.max(0, Math.min(180, a[0].i));
            return setUs.call(rt, new Val[]{Val.ofInt(s.min + angle * (s.max - s.min) / 180)});
        });
        b.method(C, "read", INT, List.of(), false, 6, "Last angle written.", (rt, a) -> {
            Servo s = obj(rt, Servo.class);
            return Val.ofInt(Math.round((s.us - s.min) * 180.0 / (s.max - s.min)));
        });
        b.method(C, "attached", INT, List.of(), false, 2, "1 if attached.", (rt, a) -> Val.ofInt(obj(rt, Servo.class).timer >= 0 ? 1 : 0));
        b.method(C, "detach", VOID, List.of(), false, 6, "Stops the pulses (TIMn_CTRL = 0).", (rt, a) -> {
            Servo s = obj(rt, Servo.class);
            if (s.timer >= 0) rt.store(reg("TIM" + s.timer + "_CTRL"), 4, 0);
            s.timer = -1;
            return Val.VOID;
        });
    }

    // ------------------------------------------------------------------ Stepper

    static final class Stepper { int steps; int[] pins; long stepDelayUs = 10_000; int phase; }

    private static void stepper(Builtins b) {
        String C = "Stepper";
        b.addClass(C);
        b.method(C, "<init>", VOID, List.of(), true, 0, "Stepper motor(stepsPerRevolution, in1, in2, in3, in4);", (rt, a) -> {
            if (a.length != 6) throw new RuntimeFault(null, 0, "Stepper needs steps per revolution and 4 pins.", "e.g. Stepper motor(2048, PA0, PA2, PA1, PA3);");
            Stepper s = new Stepper();
            s.steps = (int) a[1].i;
            s.pins = new int[]{pin(rt, a[2].i, "Stepper"), pin(rt, a[3].i, "Stepper"), pin(rt, a[4].i, "Stepper"), pin(rt, a[5].i, "Stepper")};
            for (int p : s.pins) output(rt, p);
            rt.state(State.class).objects.put(a[0].obj.toString(), s);
            return Val.VOID;
        });
        b.method(C, "setSpeed", VOID, List.of(LONG), false, 6, "Speed in rpm: step delay = 60 000 000 / (steps × rpm) µs.", (rt, a) -> {
            Stepper s = obj(rt, Stepper.class);
            s.stepDelayUs = 60_000_000L / Math.max(1, s.steps * Math.max(1, a[0].i));
            return Val.VOID;
        });
        b.method(C, "step", VOID, List.of(INT), false, 10,
                "Moves n steps (negative = backwards), blocking, with the Arduino 4-wire sequence 1010, 0110, 0101, 1001 on in1..in4.", (rt, a) -> {
                    Stepper s = obj(rt, Stepper.class);
                    int[][] seq = {{1, 0, 1, 0}, {0, 1, 1, 0}, {0, 1, 0, 1}, {1, 0, 0, 1}};
                    long n = Math.abs(a[0].i);
                    int dir = a[0].i >= 0 ? 1 : -1;
                    for (long k = 0; k < n; k++) {
                        s.phase = Math.floorMod(s.phase + dir, 4);
                        for (int i = 0; i < 4; i++) write(rt, s.pins[i], seq[s.phase][i] == 1);
                        delayUs(rt, s.stepDelayUs);
                    }
                    return Val.VOID;
                });
    }

    // ------------------------------------------------------------------ SSD1306

    static final class Oled { int addr = 0x3C; final byte[] buf = new byte[1024]; int cx, cy, size = 1; }

    private static void i2cBytes(Runtime rt, int addr, int control, byte[] data, int from, int len) {
        BusHal.i2cWrite(rt, addr, control, data, from, len);
    }

    private static void oled(Builtins b) {
        String C = "SSD1306";
        b.addClass(C);
        b.method(C, "<init>", VOID, List.of(), true, 0, "SSD1306 display;  (128 × 64, I2C)", (rt, a) -> {
            rt.state(State.class).objects.put(a[0].obj.toString(), new Oled());
            return Val.VOID;
        });
        b.method(C, "begin", INT, List.of(), true, 40,
                "begin([address]): Wire.begin(), then the init commands: AE, D5 80, A8 3F, D3 00, 40, 8D 14, 20 00, A1, C8, DA 12, 81 CF, D9 F1, DB 40, A4, A6, AF.", (rt, a) -> {
                    Oled o = obj(rt, Oled.class);
                    if (a.length > 0) o.addr = (int) a[0].i;
                    if ((rt.load(reg("I2C0_CTRL"), 4) & 1) == 0) rt.store(reg("I2C0_CTRL"), 4, 1 | 4);   // 400 kHz
                    byte[] init = {(byte) 0xAE, (byte) 0xD5, (byte) 0x80, (byte) 0xA8, 0x3F, (byte) 0xD3, 0x00, 0x40, (byte) 0x8D, 0x14, 0x20, 0x00,
                            (byte) 0xA1, (byte) 0xC8, (byte) 0xDA, 0x12, (byte) 0x81, (byte) 0xCF, (byte) 0xD9, (byte) 0xF1, (byte) 0xDB, 0x40,
                            (byte) 0xA4, (byte) 0xA6, (byte) 0xAF};
                    return Val.ofInt(BusHal.i2cWrite(rt, o.addr, 0x00, init, 0, init.length) ? 1 : 0);
                });
        b.method(C, "clearDisplay", VOID, List.of(), false, 20, "Clears the framebuffer in RAM (call display() to show it).", (rt, a) -> {
            Oled o = obj(rt, Oled.class);
            java.util.Arrays.fill(o.buf, (byte) 0);
            o.cx = o.cy = 0;
            return Val.VOID;
        });
        b.method(C, "display", VOID, List.of(), false, 40, "Sends the 1 KB framebuffer: 21 00 7F, 22 00 07, then 0x40 + data.", (rt, a) -> {
            Oled o = obj(rt, Oled.class);
            byte[] range = {0x21, 0x00, 0x7F, 0x22, 0x00, 0x07};
            BusHal.i2cWrite(rt, o.addr, 0x00, range, 0, range.length);
            for (int i = 0; i < 1024; i += 32) i2cBytes(rt, o.addr, 0x40, o.buf, i, 32);
            return Val.VOID;
        });
        b.method(C, "drawPixel", VOID, List.of(INT, INT, INT), false, 6, "Sets one pixel in the framebuffer (1 = on).", (rt, a) -> {
            px(obj(rt, Oled.class), (int) a[0].i, (int) a[1].i, a[2].i != 0);
            return Val.VOID;
        });
        b.method(C, "drawLine", VOID, List.of(INT, INT, INT, INT, INT), false, 20, "Bresenham line in the framebuffer.", (rt, a) -> {
            Oled o = obj(rt, Oled.class);
            int x0 = (int) a[0].i, y0 = (int) a[1].i, x1 = (int) a[2].i, y1 = (int) a[3].i;
            int dx = Math.abs(x1 - x0), dy = -Math.abs(y1 - y0), sx = x0 < x1 ? 1 : -1, sy = y0 < y1 ? 1 : -1, err = dx + dy;
            for (int guard = 0; guard < 1000; guard++) {
                px(o, x0, y0, a[4].i != 0);
                if (x0 == x1 && y0 == y1) break;
                int e2 = 2 * err;
                if (e2 >= dy) { err += dy; x0 += sx; }
                if (e2 <= dx) { err += dx; y0 += sy; }
            }
            return Val.VOID;
        });
        b.method(C, "fillRect", VOID, List.of(INT, INT, INT, INT, INT), false, 20, "Filled rectangle x, y, w, h, colour.", (rt, a) -> {
            Oled o = obj(rt, Oled.class);
            for (long y = a[1].i; y < a[1].i + a[3].i; y++) for (long x = a[0].i; x < a[0].i + a[2].i; x++) px(o, (int) x, (int) y, a[4].i != 0);
            return Val.VOID;
        });
        b.method(C, "drawRect", VOID, List.of(INT, INT, INT, INT, INT), false, 20, "Rectangle outline x, y, w, h, colour.", (rt, a) -> {
            Oled o = obj(rt, Oled.class);
            int x = (int) a[0].i, y = (int) a[1].i, w = (int) a[2].i, h = (int) a[3].i;
            boolean c = a[4].i != 0;
            for (int i = 0; i < w; i++) { px(o, x + i, y, c); px(o, x + i, y + h - 1, c); }
            for (int i = 0; i < h; i++) { px(o, x, y + i, c); px(o, x + w - 1, y + i, c); }
            return Val.VOID;
        });
        b.method(C, "setCursor", VOID, List.of(INT, INT), false, 4, "Text position in pixels.", (rt, a) -> {
            Oled o = obj(rt, Oled.class);
            o.cx = (int) a[0].i;
            o.cy = (int) a[1].i;
            return Val.VOID;
        });
        b.method(C, "setTextSize", VOID, List.of(INT), false, 4, "1 = 6×8 pixel characters, 2 = 12×16, …", (rt, a) -> {
            obj(rt, Oled.class).size = (int) Math.max(1, Math.min(4, a[0].i));
            return Val.VOID;
        });
        b.method(C, "print", INT, List.of(Builtin.ANY), true, 30, "Draws text into the framebuffer with the 5×7 font.", (rt, a) -> {
            Oled o = obj(rt, Oled.class);
            String s = Printf.printValue(rt, a);
            text(o, s);
            return Val.ofInt(s.length());
        });
        b.method(C, "println", INT, List.of(), true, 30, "Like print, then moves to the next text line.", (rt, a) -> {
            Oled o = obj(rt, Oled.class);
            String s = a.length == 0 ? "" : Printf.printValue(rt, a);
            text(o, s + "\n");
            return Val.ofInt(s.length());
        });
    }

    static void px(Oled o, int x, int y, boolean on) {
        if (x < 0 || x >= 128 || y < 0 || y >= 64) return;
        int i = (y >> 3) * 128 + x;
        if (on) o.buf[i] |= (byte) (1 << (y & 7)); else o.buf[i] &= (byte) ~(1 << (y & 7));
    }

    static void text(Oled o, String s) {
        for (char c : s.toCharArray()) {
            if (c == '\n') { o.cx = 0; o.cy += 8 * o.size; continue; }
            int[] g = Font5x7.glyph(c);
            for (int col = 0; col < 5; col++)
                for (int row = 0; row < 7; row++)
                    if (((g[col] >> row) & 1) != 0)
                        for (int dy = 0; dy < o.size; dy++) for (int dx = 0; dx < o.size; dx++) px(o, o.cx + col * o.size + dx, o.cy + row * o.size + dy, true);
            o.cx += 6 * o.size;
            if (o.cx > 128 - 6 * o.size) { o.cx = 0; o.cy += 8 * o.size; }
        }
    }

    // ------------------------------------------------------------------ tone

    private static void tone(Builtins b) {
        b.fn("tone", VOID, List.of(INT, ULONG), 30,
                "tone(pin, frequency[, ms]): 50 % square wave from the pin's timer (PA6, PA7, PB0, PB1) — for a passive buzzer.", (rt, a) -> {
                    int p = pin(rt, a[0].i, "tone");
                    int t = -1;
                    for (int i = 0; i < 4; i++) if (Vmcu.TIMER_PIN[i] == p) t = i;
                    if (t < 0) throw new RuntimeFault(null, 0, "tone(" + Vmcu.pinName(p) + "): this pin has no timer.", "Use PA6, PA7, PB0 or PB1.");
                    long f = Math.max(31, a[1].asLong());
                    output(rt, p);
                    long ticks = rt.mcu().clockHz() / 1_000_000 * 1_000_000 / f;   // 1 µs ticks
                    rt.store(reg("TIM" + t + "_PSC"), 4, rt.mcu().clockHz() / 1_000_000 - 1);
                    rt.store(reg("TIM" + t + "_ARR"), 4, Math.max(1, 1_000_000 / f - 1));
                    rt.store(reg("TIM" + t + "_CCR1"), 4, Math.max(1, 1_000_000 / f / 2));
                    rt.store(reg("TIM" + t + "_CTRL"), 4, 0x9);
                    if (a.length > 2) { delayUs(rt, a[2].asLong() * 1000.0); rt.store(reg("TIM" + t + "_CTRL"), 4, 0); write(rt, p, false); }
                    return Val.VOID;
                });
        b.fn("noTone", VOID, List.of(INT), 10, "Stops tone() on the pin.", (rt, a) -> {
            int p = pin(rt, a[0].i, "noTone");
            for (int i = 0; i < 4; i++) if (Vmcu.TIMER_PIN[i] == p) rt.store(reg("TIM" + i + "_CTRL"), 4, 0);
            write(rt, p, false);
            return Val.VOID;
        });
    }
}
