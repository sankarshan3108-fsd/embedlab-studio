package com.embedlab.mcu;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * The electrical and Arduino-core facts of one real development board. Pin numbers are the numbers used in Arduino
 * code (ESP32 GPIO numbers; Uno 0–13 for D0–D13 and 14–19 for A0–A5).
 */
public final class BoardProfile {

    /** One exposed pin. {@code netName} is the pin name in the schematic ("GPIO25", "D8", "A4"). */
    public record Pin(int number, String netName, String label, boolean adc, boolean pwm, boolean inputOnly, String function) {}

    public final String id, displayName;
    public final long clockHz;
    public final double vdd;
    public final int adcBits;
    public final double adcFullScale;
    /** ADC conversion time used by analogRead(), in µs. */
    public final double adcMicros;
    public final int pwmFrequency, pwmBits;
    public final int sda, scl, txPin, rxPin, builtinLed;
    /** Internal pull-up/-down resistance (Ω). */
    public final double pullOhms;
    /** True if Wire.begin() switches on internal pull-ups on SDA/SCL (AVR: to 5 V). */
    public final boolean wirePullUps;
    public final MemoryMap memory;
    public final int irqEntryCycles, irqExitCycles;
    public final int serialTxBuffer, serialRxBuffer;
    public final String timingNote;
    private final Map<Integer, Pin> pins = new LinkedHashMap<>();
    private final Set<Integer> uartPwmFrequency980;

    private BoardProfile(String id, String displayName, long clockHz, double vdd, int adcBits, double adcFullScale, double adcMicros,
                         int pwmFrequency, int pwmBits, int sda, int scl, int txPin, int rxPin, int builtinLed, double pullOhms,
                         boolean wirePullUps, MemoryMap memory, int irqEntryCycles, int irqExitCycles, int txBuf, int rxBuf,
                         String timingNote, List<Pin> pinList, Set<Integer> pwm980) {
        this.id = id; this.displayName = displayName; this.clockHz = clockHz; this.vdd = vdd; this.adcBits = adcBits;
        this.adcFullScale = adcFullScale; this.adcMicros = adcMicros; this.pwmFrequency = pwmFrequency; this.pwmBits = pwmBits;
        this.sda = sda; this.scl = scl; this.txPin = txPin; this.rxPin = rxPin; this.builtinLed = builtinLed; this.pullOhms = pullOhms;
        this.wirePullUps = wirePullUps; this.memory = memory; this.irqEntryCycles = irqEntryCycles; this.irqExitCycles = irqExitCycles;
        this.serialTxBuffer = txBuf; this.serialRxBuffer = rxBuf; this.timingNote = timingNote;
        for (Pin p : pinList) pins.put(p.number(), p);
        this.uartPwmFrequency980 = pwm980;
    }

    public List<Pin> pins() { return List.copyOf(pins.values()); }
    public Pin pin(int number) { return pins.get(number); }
    public boolean exists(int number) { return pins.containsKey(number); }
    /** Highest pin number + 1 (size of per-pin arrays). */
    public int pinSlots() { return Collections.max(pins.keySet()) + 1; }

    public Pin byNetName(String net) {
        for (Pin p : pins.values()) if (p.netName().equals(net)) return p;
        return null;
    }

    /** PWM frequency of analogWrite() on a pin (Uno: 980 Hz on D5/D6, 490 Hz elsewhere). */
    public int pwmFrequencyOf(int pin) { return uartPwmFrequency980.contains(pin) ? 980 : pwmFrequency; }

    public boolean isEsp32() { return id.equals("ESP32"); }

    // ================================================================== ESP32 DevKit V1 (DOIT, 30 pins)

    /** ESP32-WROOM-32 on the 30-pin DevKit V1 at 240 MHz, Arduino-ESP32 core 3.x behaviour. */
    public static final BoardProfile ESP32 = esp32();

    private static BoardProfile esp32() {
        List<Pin> l = new ArrayList<>();
        // exposed GPIOs of the 30-pin DOIT DevKit V1
        int[] gpios = {36, 39, 34, 35, 32, 33, 25, 26, 27, 14, 12, 13, 23, 22, 1, 3, 21, 19, 18, 5, 17, 16, 4, 2, 15};
        Set<Integer> adc = Set.of(36, 39, 34, 35, 32, 33, 25, 26, 27, 14, 12, 13, 4, 2, 15);
        Map<Integer, String> fn = Map.ofEntries(
                Map.entry(36, "VP · ADC1_0 · input only"), Map.entry(39, "VN · ADC1_3 · input only"),
                Map.entry(34, "ADC1_6 · input only"), Map.entry(35, "ADC1_7 · input only"),
                Map.entry(32, "ADC1_4 · touch 9"), Map.entry(33, "ADC1_5 · touch 8"),
                Map.entry(25, "ADC2_8 · DAC1"), Map.entry(26, "ADC2_9 · DAC2"), Map.entry(27, "ADC2_7 · touch 7"),
                Map.entry(14, "ADC2_6 · touch 6"), Map.entry(12, "ADC2_5 · strapping (keep low at boot)"), Map.entry(13, "ADC2_4 · touch 4"),
                Map.entry(23, "VSPI MOSI"), Map.entry(22, "I2C SCL (Wire)"), Map.entry(1, "TX0 · Serial (USB)"), Map.entry(3, "RX0 · Serial (USB)"),
                Map.entry(21, "I2C SDA (Wire)"), Map.entry(19, "VSPI MISO"), Map.entry(18, "VSPI SCK"), Map.entry(5, "VSPI SS · strapping"),
                Map.entry(17, "TX2 · Serial2"), Map.entry(16, "RX2 · Serial2"), Map.entry(4, "ADC2_0 · touch 0"),
                Map.entry(2, "ADC2_2 · on-board LED · strapping"), Map.entry(15, "ADC2_3 · strapping"));
        for (int g : gpios) {
            boolean inOnly = g >= 34 && g <= 39;
            String label = g == 1 ? "TX0" : g == 3 ? "RX0" : g == 36 ? "VP" : g == 39 ? "VN" : "D" + g;
            l.add(new Pin(g, "GPIO" + g, label, adc.contains(g), !inOnly, inOnly, fn.getOrDefault(g, "GPIO")));
        }
        // 0x3FFB0000: internal DRAM; 0x3F400000: flash-mapped read-only data (DROM)
        MemoryMap mm = new MemoryMap(0x3FFB_0000L, 192 * 1024, 0x3F40_0000L, 256 * 1024, 0x3FF0_0000L);
        return new BoardProfile("ESP32", "ESP32 DevKit V1", 240_000_000L, 3.3, 12, 3.3, 10.0, 1000, 8,
                21, 22, 1, 3, 2, 45_000, false, mm, 480, 240, 128, 256,
                "ESP32 at 240 MHz, approximate statement timing (single-precision FPU; attachInterrupt dispatch ≈ 2 µs).",
                l, Set.of());
    }

    // ================================================================== Arduino Uno (ATmega328P)

    public static final BoardProfile UNO = uno();

    private static BoardProfile uno() {
        List<Pin> l = new ArrayList<>();
        Set<Integer> pwm = Set.of(3, 5, 6, 9, 10, 11);
        for (int d = 0; d <= 13; d++) {
            String f = switch (d) {
                case 0 -> "RX · Serial (USB)";
                case 1 -> "TX · Serial (USB)";
                case 2, 3 -> "INT" + (d - 2) + (d == 3 ? " · PWM" : "");
                case 10 -> "SS · PWM";
                case 11 -> "MOSI · PWM";
                case 12 -> "MISO";
                case 13 -> "SCK · on-board LED";
                default -> pwm.contains(d) ? "PWM" : "digital";
            };
            l.add(new Pin(d, "D" + d, "D" + d, false, pwm.contains(d), false, f));
        }
        for (int a = 0; a <= 5; a++)
            l.add(new Pin(14 + a, "A" + a, "A" + a, true, false, false, a == 4 ? "ADC4 · I2C SDA (Wire)" : a == 5 ? "ADC5 · I2C SCL (Wire)" : "ADC" + a));
        // AVR data space: SRAM 0x0100–0x08FF (2 KB); program-memory constants modelled in a separate area
        MemoryMap mm = new MemoryMap(0x0100L, 2048, 0x1_0000L, 32 * 1024, 0x2_0000L);
        return new BoardProfile("UNO", "Arduino Uno (ATmega328P)", 16_000_000L, 5.0, 10, 5.0, 112.0, 490, 8,
                18, 19, 1, 0, 13, 35_000, true, mm, 70, 60, 64, 64,
                "ATmega328P at 16 MHz, approximate statement timing (8-bit core: 32-bit and float maths are slow).",
                l, Set.of(5, 6));
    }

    public static BoardProfile byId(String id) {
        return switch (id) {
            case "ESP32" -> ESP32;
            case "UNO" -> UNO;
            default -> throw new IllegalArgumentException("unknown board profile " + id);
        };
    }
}
