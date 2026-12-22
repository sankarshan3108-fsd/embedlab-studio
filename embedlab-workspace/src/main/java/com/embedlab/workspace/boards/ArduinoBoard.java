package com.embedlab.workspace.boards;

import com.embedlab.circuit.api.ComponentModel;
import com.embedlab.circuit.api.Datasheet;
import com.embedlab.circuit.api.DrawContext;
import com.embedlab.circuit.api.ModelContext;
import com.embedlab.circuit.api.PinDef;
import com.embedlab.circuit.api.PropertyDef;
import com.embedlab.circuit.api.SymbolPainter;
import com.embedlab.circuit.api.SymbolPainter.Align;
import com.embedlab.circuit.model.Schematic.PlacedComponent;
import com.embedlab.circuit.parts.BaseDef;
import com.embedlab.mcu.BoardProfile;

import java.util.List;
import java.util.Set;

/**
 * A real development board on the Workbench: the 30-pin ESP32 DevKit V1 or the Arduino Uno. Pins carry the names used
 * in code (ESP32 "GPIO25", Uno "D8"/"A4"); each board holds a Static and a Dynamic program (the lab manual's format).
 */
public final class ArduinoBoard extends BaseDef {

    public static final String TYPE_ESP32 = "ESP32_DEVKIT", TYPE_UNO = "ARDUINO_UNO";

    private final BoardProfile profile;

    public static ArduinoBoard esp32() { return new ArduinoBoard(BoardProfile.ESP32); }
    public static ArduinoBoard uno() { return new ArduinoBoard(BoardProfile.UNO); }

    private ArduinoBoard(BoardProfile p) {
        super(p.isEsp32() ? TYPE_ESP32 : TYPE_UNO, p.isEsp32() ? "ESP32 DevKit V1" : "Arduino Uno", "Boards", "U",
                p.isEsp32() ? "ESP32-WROOM-32 development board (30 pins), 3.3 V logic, Arduino core 3.x. SIMULATED."
                        : "ATmega328P board, 5 V logic, 10-bit ADC; I2C slave in Exp 5. SIMULATED.");
        this.profile = p;
        if (p.isEsp32()) layoutEsp32(); else layoutUno();
        props.add(PropertyDef.program());
        props.add(new PropertyDef("programDynamic", "Dynamic program", PropertyDef.Type.PROGRAM, "", "", List.of(), false,
                Double.NaN, Double.NaN, "The source file of the Dynamic program."));
        props.add(PropertyDef.choice("active", "Runs", "static", List.of("static", "dynamic"),
                "Which program the board runs: the Static or the Dynamic one (toggle in the Code tab)."));
        datasheet = p.isEsp32() ? esp32Datasheet() : unoDatasheet();
    }

    public BoardProfile profile() { return profile; }

    // ------------------------------------------------------------------ pin-out

    static final String[] ESP_LEFT = {"EN", "GPIO36", "GPIO39", "GPIO34", "GPIO35", "GPIO32", "GPIO33", "GPIO25", "GPIO26", "GPIO27",
            "GPIO14", "GPIO12", "GPIO13", "GND", "VIN"};
    static final String[] ESP_RIGHT = {"GPIO23", "GPIO22", "GPIO1", "GPIO3", "GPIO21", "GPIO19", "GPIO18", "GPIO5", "GPIO17", "GPIO16",
            "GPIO4", "GPIO2", "GPIO15", "GND2", "3V3"};
    static final String[] UNO_LEFT = {"IOREF", "5V", "3V3", "GND", "GND2", "VIN", "A0", "A1", "A2", "A3", "A4", "A5"};
    static final String[] UNO_RIGHT = {"D13", "D12", "D11", "D10", "D9", "D8", "D7", "D6", "D5", "D4", "D3", "D2", "D1", "D0"};

    private void layoutEsp32() {
        for (int i = 0; i < 15; i++) {
            addPin(ESP_LEFT[i], -100, -140 + 20 * i);
            addPin(ESP_RIGHT[i], 100, -140 + 20 * i);
        }
        bounds = new Bounds(-100, -190, 200, 380);
    }

    private void layoutUno() {
        for (int i = 0; i < UNO_LEFT.length; i++) addPin(UNO_LEFT[i], -120, -120 + 20 * i);
        for (int i = 0; i < UNO_RIGHT.length; i++) addPin(UNO_RIGHT[i], 120, -140 + 20 * i);
        bounds = new Bounds(-120, -170, 240, 320);
    }

    private void addPin(String n, int x, int y) {
        BoardProfile.Pin bp = profile.byNetName(n);
        if (bp != null) {
            pin(n, x, y, bp.inputOnly() ? PinDef.Kind.INPUT : PinDef.Kind.BIDIR, displayLabel(bp) + " — " + bp.function());
            return;
        }
        switch (n) {
            case "3V3" -> pin(n, x, y, PinDef.Kind.POWER_OUT, "3.3 V regulator output");
            case "5V" -> pin(n, x, y, PinDef.Kind.POWER_OUT, "5 V (from USB)");
            case "VIN" -> pin(n, x, y, PinDef.Kind.POWER_OUT, profile.isEsp32() ? "5 V from USB (VIN)" : "VIN (≈ 5 V when USB powered)");
            case "IOREF" -> pin(n, x, y, PinDef.Kind.POWER_OUT, "I/O reference voltage (5 V)");
            case "EN" -> pin(n, x, y, PinDef.Kind.PASSIVE, "Enable / reset (pulled up on the board; not modelled)");
            default -> pin(n, x, y, PinDef.Kind.GROUND, "Ground");
        }
    }

    private String displayLabel(BoardProfile.Pin bp) {
        return profile.isEsp32() ? (bp.number() == 1 ? "TX0" : bp.number() == 3 ? "RX0" : "D" + bp.number()) + " (GPIO" + bp.number() + ")" : bp.netName();
    }

    /** Label printed next to the pin on the symbol. */
    static String shortLabel(BoardProfile p, String net) {
        if (net.equals("GND2")) return "GND";
        if (!p.isEsp32() || !net.startsWith("GPIO")) return net;
        int g = Integer.parseInt(net.substring(4));
        return switch (g) {
            case 36 -> "VP 36"; case 39 -> "VN 39"; case 1 -> "TX0 1"; case 3 -> "RX0 3"; case 17 -> "TX2 17"; case 16 -> "RX2 16";
            default -> "D" + g;
        };
    }

    // ------------------------------------------------------------------ circuit facts

    @Override public Set<String> capabilities() { return Set.of(CAP_SERIAL, CAP_PROGRAMMABLE); }

    @Override public boolean requiresConnection(PinDef p) { return p.name().equals("GND"); }

    @Override public double nominalVoltage(PlacedComponent pc, String pin) {
        return switch (pin) {
            case "3V3" -> 3.3;
            case "5V", "VIN", "IOREF" -> 5.0;
            default -> Double.NaN;
        };
    }

    /** ESP32 GPIOs are not 5 V tolerant (absolute maximum VDD + 0.3 V = 3.6 V); Uno pins take up to 5.5 V. */
    @Override public double pinMaxVoltage(PlacedComponent pc, String pin) {
        if (profile.byNetName(pin) == null) return Double.POSITIVE_INFINITY;
        return profile.isEsp32() ? 3.6 : 5.5;
    }

    @Override public ComponentModel createModel(PlacedComponent pc) { return createModel(pc, null); }

    @Override public ComponentModel createModel(PlacedComponent pc, ModelContext ctx) { return new ArduinoBoardModel(pc, ctx, profile); }

    // ------------------------------------------------------------------ symbol

    @Override public void draw(SymbolPainter p, DrawContext dc) {
        boolean esp = profile.isEsp32();
        int half = esp ? 100 : 120, top = esp ? -170 : -160, bottom = esp ? 170 : 140;
        p.stroke(SymbolPainter.FG);
        p.lineWidth(1.4);
        for (PinDef pin : pins) p.line(pin.x(), pin.y(), pin.x() < 0 ? -half + 16 : half - 16, pin.y());
        // board outline: plain engineering drawing (body + header strips), not a photo
        p.fill(esp ? "#23292E" : "#145A63");
        p.fillRoundRect(-half + 16, top, 2 * half - 32, bottom - top, 6);
        p.stroke(SymbolPainter.FG);
        p.lineWidth(1.2);
        p.roundRect(-half + 16, top, 2 * half - 32, bottom - top, 6);
        // module / chip
        if (esp) {
            p.fill("#B9BEC4");
            p.fillRoundRect(-48, -166, 96, 70, 3);
            p.fill("#3A3F44");
            p.text(0, -134, "ESP32-WROOM-32", 8, Align.CENTER);
            p.text(0, -122, "240 MHz · 3.3 V", 7, Align.CENTER);
        } else {
            p.fill("#1C1F22");
            p.fillRoundRect(-30, -10, 60, 120, 3);
            p.fill("#C8CCD0");
            p.text(0, 40, "ATmega", 7, Align.CENTER);
            p.text(0, 50, "328P", 7, Align.CENTER);
        }
        // pin labels inside the outline
        p.fill("#E8E6E1");
        for (PinDef pin : pins) {
            String l = shortLabel(profile, pin.name());
            if (pin.x() < 0) p.text(-half + 20, pin.y() + 3, l, 7.5, Align.LEFT);
            else p.text(half - 20, pin.y() + 3, l, 7.5, Align.RIGHT);
        }
        // title, program and state
        String active = dc.prop("active", "static");
        String file = dc.prop(active.equals("dynamic") ? "programDynamic" : "program", "");
        p.fill("#E8E6E1");
        p.text(0, esp ? -80 : -140, esp ? "DevKit V1" : "UNO", 10, Align.CENTER);
        p.text(0, esp ? 120 : -126, (active.equals("dynamic") ? "Dynamic" : "Static") + ": " + (file.isBlank() ? "(none)" : file), 7.5, Align.CENTER);
        boolean led = false;
        if (dc.model() instanceof ArduinoBoardModel m) {
            p.fill(m.statusToken());
            p.text(0, esp ? 134 : 128, m.statusText(), 8, Align.CENTER);
            led = m.builtinLedOn();
        }
        // on-board LED (ESP32 GPIO2 blue, Uno D13 'L')
        double lx = esp ? 40 : 60, ly = esp ? 150 : -100;
        p.fill(led ? (esp ? "#4FA3FF" : "#FFB020") : "#4A4F55");
        p.fillCircle(lx, ly, 4);
        p.fill("#E8E6E1");
        p.text(lx + 8, ly + 3, esp ? "GPIO2" : "L", 7, Align.LEFT);
        p.fill(SymbolPainter.MUTED);
        p.text(0, top - 8, dc.id(), 11, Align.CENTER);
    }

    // ------------------------------------------------------------------ datasheet cards

    private static Datasheet esp32Datasheet() {
        return Datasheet.of("ESP32 DevKit V1 (ESP32-WROOM-32, 30 pins)",
                "Dual-core Xtensa LX6 at 240 MHz, 520 KB SRAM, Wi-Fi + Bluetooth. Programmed with the Arduino-ESP32 core 3.x. "
                        + "SIMULATED — a behavioural model with approximate timing.",
                List.of("GPIO34, 35, 36 (VP), 39 (VN) — input only (no output driver, no pull-ups)",
                        "ADC1: GPIO32–39 · ADC2: GPIO0, 2, 4, 12–15, 25–27 (ADC2 is unavailable while Wi-Fi is on)",
                        "GPIO21 SDA / GPIO22 SCL — Wire (I2C) · GPIO1 TX0 / GPIO3 RX0 — Serial (USB)",
                        "GPIO2 — on-board blue LED · GPIO0, 2, 5, 12, 15 — strapping pins (avoid driving them at boot)",
                        "3V3 — regulator output · VIN — 5 V from USB · GND"),
                List.of("Logic 3.3 V, NOT 5 V tolerant (max 3.6 V)", "V_IH ≥ 0.75·VDD, V_IL ≤ 0.25·VDD",
                        "ADC 12-bit, 0–4095 for 0–3.3 V (EmbedLab: linear; the real ADC is non-linear near the rails)",
                        "analogWrite(): LEDC PWM, 1 kHz, 8-bit by default", "Internal pull-up/down ≈ 45 kΩ",
                        "4 × 64-bit hardware timers (timerBegin / timerAlarm)", "Recommended ≤ 20 mA per pin"),
                "Modules I, II and V of 25CS211: PWM pump control, interrupts, NVS, timer sampling, I2C master, MQTT, TinyML.");
    }

    private static Datasheet unoDatasheet() {
        return Datasheet.of("Arduino Uno (ATmega328P)",
                "8-bit AVR at 16 MHz, 2 KB SRAM, 32 KB flash, 1 KB EEPROM. SIMULATED — a behavioural model with approximate timing. "
                        + "EmbedLab uses 32-bit int on all boards (AVR-GCC uses 16-bit int).",
                List.of("D0 RX / D1 TX — Serial (USB)", "D2, D3 — external interrupts INT0, INT1",
                        "D3, D5, D6, D9, D10, D11 — PWM (490 Hz; 980 Hz on D5/D6)",
                        "A0–A5 — 10-bit ADC · A4 SDA / A5 SCL — Wire (I2C)", "D13 — on-board LED 'L'",
                        "5V, 3V3, VIN, IOREF — supplies · GND"),
                List.of("Logic 5 V (V_IH ≥ 3.0 V, V_IL ≤ 1.5 V)", "ADC 10-bit, 0–1023 for 0–5 V",
                        "Wire.begin() switches on the internal pull-ups (≈ 35 kΩ to 5 V) on A4/A5",
                        "On a bus with a 3.3 V ESP32 those pull-ups pull SDA/SCL towards 5 V: use a level shifter",
                        "Recommended ≤ 20 mA per pin (40 mA absolute maximum)"),
                "Exp 5: I2C slave at address 0x08 driving the lighting-zone LEDs on D8 and D9.");
    }
}
