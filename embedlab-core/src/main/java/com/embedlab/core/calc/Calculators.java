package com.embedlab.core.calc;

import com.embedlab.core.Units;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Function;

/**
 * The calculator toolbox: each calculator has inputs (engineering notation such as "4.7k" or "100n"), computes its
 * results with {@link Formulas} and shows the working (formula → substitution → result) so students can copy it into a
 * record. No UI code here, so every calculator is unit-tested.
 */
public final class Calculators {
    private Calculators() {}

    /** One input: a number with a unit, or a choice from {@code options}. */
    public record Input(String key, String label, String unit, String defaultValue, List<String> options, String hint) {
        public static Input num(String key, String label, String unit, String def, String hint) {
            return new Input(key, label, unit, def, List.of(), hint);
        }
        public static Input choice(String key, String label, String def, List<String> options) {
            return new Input(key, label, "", def, options, "");
        }
        public boolean isChoice() { return !options.isEmpty(); }
    }

    /** One result line; {@code colours} (hex) is used by the colour-code calculator to draw bands. */
    public record Output(String label, String value, List<String> colours) {
        public Output(String label, String value) { this(label, value, List.of()); }
    }

    public record Result(List<Output> outputs, String working) {}

    /** Parsed input values; choices keep their text. */
    public static final class Values {
        private final Map<String, String> raw;
        Values(Map<String, String> raw) { this.raw = raw; }
        public double num(String key) {
            String s = raw.get(key);
            try {
                return Units.parse(s);
            } catch (NumberFormatException e) {
                throw new IllegalArgumentException("'" + (s == null ? "" : s) + "' is not a number (" + key + "). Use e.g. 4.7k, 100n, 3.3.");
            }
        }
        public int integer(String key) { return (int) Math.round(num(key)); }
        public String text(String key) { return raw.getOrDefault(key, ""); }
    }

    public record Calculator(String id, String title, String group, String description, String topic,
                             List<Input> inputs, Function<Values, Result> compute) {
        /** Computes from raw text values; missing keys take their defaults. */
        public Result run(Map<String, String> values) {
            Map<String, String> m = new LinkedHashMap<>();
            for (Input i : inputs) m.put(i.key(), values.getOrDefault(i.key(), i.defaultValue()));
            return compute.apply(new Values(m));
        }

        public Result runDefaults() { return run(Map.of()); }

        @Override public String toString() { return title; }
    }

    private static final List<Calculator> ALL = build();

    public static List<Calculator> all() { return ALL; }

    public static Calculator byId(String id) {
        return ALL.stream().filter(c -> c.id().equals(id)).findFirst().orElseThrow(() -> new IllegalArgumentException(id));
    }

    // ------------------------------------------------------------------ helpers

    private static String f(double v, String unit) { return Units.format(v, unit); }
    private static String n(double v, int decimals) { return String.format(Locale.ROOT, "%." + decimals + "f", v); }
    private static String hex(int v, int digits) { return String.format(Locale.ROOT, "%0" + digits + "XH", v); }

    private static List<Calculator> build() {
        List<Calculator> c = new ArrayList<>();

        // ---------------------------------------------------------- circuits
        c.add(new Calculator("ohm", "Ohm's law & power", "Circuits",
                "Current and power for a voltage across a resistance.", "ohm-kirchhoff",
                List.of(Input.num("v", "Voltage V", "V", "5", ""), Input.num("r", "Resistance R", "Ω", "220", "")),
                v -> {
                    double V = v.num("v"), R = v.num("r");
                    if (R <= 0) throw new IllegalArgumentException("Resistance must be greater than zero.");
                    double I = V / R, P = V * I;
                    return new Result(List.of(new Output("Current I", f(I, "A")), new Output("Power P", f(P, "W"))),
                            "I = V / R = " + f(V, "V") + " / " + f(R, "Ω") + " = " + f(I, "A") + "\nP = V × I = " + f(P, "W"));
                }));

        c.add(new Calculator("led", "LED series resistor", "Circuits",
                "Resistor that sets an LED's current, the next standard value and the resulting current.", "diodes-leds",
                List.of(Input.num("vs", "Supply / pin voltage", "V", "3.3", ""),
                        Input.num("vf", "LED forward voltage Vf", "V", "2.0", "red ≈ 2.0 V, green ≈ 2.1 V, blue/white ≈ 3.0 V"),
                        Input.num("if", "LED current If", "A", "10m", "5–20 mA for indicator LEDs"),
                        Input.choice("series", "Standard series", "E12", List.of("E12", "E24"))),
                v -> {
                    double vs = v.num("vs"), vf = v.num("vf"), i = v.num("if");
                    double r = Formulas.ledResistor(vs, vf, i);
                    double std = Formulas.standardAtLeast(r, v.text("series").equals("E24") ? 24 : 12);
                    double iStd = (vs - vf) / std;
                    return new Result(List.of(new Output("Exact R", f(r, "Ω")), new Output("Standard R (≥ exact)", f(std, "Ω")),
                            new Output("Current with standard R", f(iStd, "A")), new Output("Resistor power", f(iStd * iStd * std, "W"))),
                            "R = (Vs − Vf) / If = (" + n(vs, 2) + " − " + n(vf, 2) + ") V / " + f(i, "A") + " = " + f(r, "Ω")
                                    + "\nChoose the next higher standard value " + f(std, "Ω") + " → If = " + f(iStd, "A"));
                }));

        c.add(new Calculator("divider", "Voltage divider", "Circuits",
                "Unloaded output of R1 (top) and R2 (bottom).", "ohm-kirchhoff",
                List.of(Input.num("vin", "Input voltage", "V", "5", ""), Input.num("r1", "R1 (top)", "Ω", "10k", ""),
                        Input.num("r2", "R2 (bottom)", "Ω", "20k", "")),
                v -> {
                    double vin = v.num("vin"), r1 = v.num("r1"), r2 = v.num("r2");
                    double out = Formulas.dividerVout(vin, r1, r2);
                    return new Result(List.of(new Output("Vout", f(out, "V")), new Output("Divider current", f(vin / (r1 + r2), "A"))),
                            "Vout = Vin × R2 / (R1 + R2) = " + n(vin, 2) + " V × " + f(r2, "Ω") + " / " + f(r1 + r2, "Ω") + " = " + f(out, "V")
                                    + "\nValid when the load is much larger than R2 (e.g. an ADC input).");
                }));

        c.add(new Calculator("divider-r2", "Divider: find R2 (e.g. 5 V → 3.3 V)", "Circuits",
                "Bottom resistor for a wanted output, with the nearest standard value.", "interfacing-protection",
                List.of(Input.num("vin", "Input voltage", "V", "5", ""), Input.num("vout", "Wanted output", "V", "3.3", ""),
                        Input.num("r1", "R1 (top)", "Ω", "10k", "")),
                v -> {
                    double vin = v.num("vin"), vo = v.num("vout"), r1 = v.num("r1");
                    double r2 = Formulas.dividerR2(vin, vo, r1);
                    double std = Formulas.nearestStandard(r2, 24);
                    return new Result(List.of(new Output("Exact R2", f(r2, "Ω")), new Output("Nearest E24", f(std, "Ω")),
                            new Output("Vout with E24", f(Formulas.dividerVout(vin, r1, std), "V"))),
                            "R2 = R1 × Vout / (Vin − Vout) = " + f(r1, "Ω") + " × " + n(vo, 2) + " / " + n(vin - vo, 2) + " = " + f(r2, "Ω"));
                }));

        c.add(new Calculator("rc", "RC time constant", "Circuits",
                "Charging time, time to a threshold and the corner frequency of an RC network.", "resistors-capacitors",
                List.of(Input.num("r", "R", "Ω", "10k", ""), Input.num("c", "C", "F", "100u", ""),
                        Input.num("vs", "Step voltage Vs", "V", "5", ""), Input.num("vth", "Threshold Vth", "V", "2.5", "")),
                v -> {
                    double r = v.num("r"), cap = v.num("c"), vs = v.num("vs"), vth = v.num("vth");
                    double tau = Formulas.rcTau(r, cap);
                    double t = Formulas.rcTimeToCharge(vs, vth, tau);
                    double fc = 1 / (2 * Math.PI * tau);
                    return new Result(List.of(new Output("τ = RC", f(tau, "s")), new Output("Time to Vth", f(t, "s")),
                            new Output("≈ fully charged (5τ)", f(5 * tau, "s")), new Output("Corner frequency 1/(2πRC)", f(fc, "Hz"))),
                            "τ = R × C = " + f(r, "Ω") + " × " + f(cap, "F") + " = " + f(tau, "s")
                                    + "\nt = −τ × ln(1 − Vth/Vs) = −" + f(tau, "s") + " × ln(1 − " + n(vth / vs, 3) + ") = " + f(t, "s"));
                }));

        c.add(new Calculator("base", "Transistor switch base resistor", "Circuits",
                "Base resistor that saturates an NPN switch (forced β ≈ 10).", "transistor-switches",
                List.of(Input.num("vd", "Drive voltage (pin)", "V", "3.3", ""), Input.num("ic", "Load (collector) current", "A", "100m", ""),
                        Input.num("beta", "Forced β", "", "10", "10 for hard saturation"), Input.num("vbe", "V_BE", "V", "0.7", "")),
                v -> {
                    double vd = v.num("vd"), ic = v.num("ic"), b = v.num("beta"), vbe = v.num("vbe");
                    double rb = Formulas.baseResistor(vd, vbe, ic, b);
                    double std = Formulas.nearestStandard(rb, 12);
                    if (std > rb) std = Formulas.nearestStandard(rb * 0.8, 12);   // round down: more base current, still saturated
                    return new Result(List.of(new Output("Base current", f(ic / b, "A")), new Output("Exact R_B", f(rb, "Ω")),
                            new Output("Standard R_B (rounded down)", f(std, "Ω")), new Output("Pin current", f((vd - vbe) / std, "A"))),
                            "I_B = I_C / β = " + f(ic, "A") + " / " + n(b, 0) + " = " + f(ic / b, "A")
                                    + "\nR_B = (V_drive − V_BE) / I_B = " + n(vd - vbe, 2) + " V / " + f(ic / b, "A") + " = " + f(rb, "Ω"));
                }));

        // ---------------------------------------------------------- analog & sensors
        c.add(new Calculator("adc", "ADC code and resolution", "Analog & sensors",
                "LSB size and the code an ideal ADC returns for an input voltage.", "adc-dac-principles",
                List.of(Input.num("vref", "Vref", "V", "3.3", ""), Input.choice("bits", "Resolution", "12", List.of("8", "10", "12", "16")),
                        Input.num("vin", "Input voltage", "V", "1.65", "")),
                v -> {
                    double vref = v.num("vref"), vin = v.num("vin");
                    int bits = Integer.parseInt(v.text("bits"));
                    int code = Formulas.adcCode(vin, vref, bits);
                    return new Result(List.of(new Output("LSB", f(Formulas.adcLsb(vref, bits), "V")), new Output("Code", code + "  (" + hex(code, 4) + ")"),
                            new Output("Code back to volts", f(Formulas.adcVoltage(code, vref, bits), "V")),
                            new Output("Full-scale code", String.valueOf((1 << bits) - 1))),
                            "LSB = Vref / 2^n = " + n(vref, 3) + " / " + (1 << bits) + " = " + f(Formulas.adcLsb(vref, bits), "V")
                                    + "\ncode = ⌊Vin / Vref × 2^n⌋ = ⌊" + n(vin / vref * (1 << bits), 2) + "⌋ = " + code);
                }));

        c.add(new Calculator("ledc-duty", "PWM duty value (analogWrite / LEDC)", "Analog & sensors",
                "Duty value for a resolution, the duty in percent and the average output voltage (Exp 1: 191/255).", "pwm-actuators",
                List.of(Input.num("value", "Duty value", "", "191", "0 … 2^bits − 1"), Input.choice("bits", "Resolution", "8", List.of("8", "10", "12")),
                        Input.num("vh", "High level", "V", "3.3", "ESP32 3.3 V, Uno 5 V")),
                v -> {
                    int bits = Integer.parseInt(v.text("bits"));
                    double max = (1 << bits) - 1, val = Math.max(0, Math.min(max, v.num("value")));
                    double duty = val / max;
                    return new Result(List.of(new Output("Duty", n(100 * duty, 2) + " %"), new Output("Average voltage", f(Formulas.pwmAverage(duty, v.num("vh")), "V")),
                            new Output("Value for 75 %", String.valueOf(Math.round(0.75 * max)))),
                            "duty = value / (2^" + bits + " − 1) = " + n(val, 0) + " / " + n(max, 0) + " = " + n(100 * duty, 2) + " %"
                                    + "\nV_avg = duty × V_high = " + f(Formulas.pwmAverage(duty, v.num("vh")), "V"));
                }));

        c.add(new Calculator("temp-sensor", "TMP36 / LM35 voltage ↔ temperature", "Analog & sensors",
                "Sensor output for a temperature and the 12-bit ESP32 ADC reading (linear model, 3.3 V full scale).", "analog-sensors",
                List.of(Input.choice("sensor", "Sensor", "TMP36", List.of("TMP36", "LM35")), Input.num("t", "Temperature", "°C", "8", ""),
                        Input.num("vref", "ADC full scale", "V", "3.3", "")),
                v -> {
                    boolean tmp36 = v.text("sensor").equals("TMP36");
                    double t = v.num("t"), vout = tmp36 ? 0.5 + 0.01 * t : 0.01 * t;
                    int code = Formulas.adcCode(vout, v.num("vref"), 12);
                    double back = Formulas.adcVoltage(code, v.num("vref"), 12);
                    return new Result(List.of(new Output("Vout", f(vout, "V")), new Output("ADC code (12-bit)", String.valueOf(code)),
                            new Output("Code → °C", n(tmp36 ? (back - 0.5) * 100 : back * 100, 2) + " °C")),
                            (tmp36 ? "TMP36: Vout = 0.5 V + 10 mV/°C × T" : "LM35: Vout = 10 mV/°C × T") + " = " + f(vout, "V")
                                    + "\nT = " + (tmp36 ? "(V − 0.5) × 100" : "V × 100") + "  ← the Exp 4 code uses the TMP36 formula");
                }));

        c.add(new Calculator("i2c-pullup", "I2C pull-up resistor range", "Buses",
                "Smallest pull-up (3 mA sink limit at V_OL 0.4 V) and largest (rise time t_r = 0.8473 × R × C_bus).", "i2c-bus",
                List.of(Input.num("vdd", "Pull-up supply", "V", "3.3", ""), Input.num("cb", "Bus capacitance", "F", "100p", "≈10 pF per device + wiring"),
                        Input.choice("mode", "Mode", "Standard 100 kHz", List.of("Standard 100 kHz", "Fast 400 kHz"))),
                v -> {
                    double vdd = v.num("vdd"), cb = v.num("cb");
                    double tr = v.text("mode").startsWith("Fast") ? 300e-9 : 1000e-9;
                    double rmin = (vdd - 0.4) / 3e-3, rmax = tr / (0.8473 * cb);
                    return new Result(List.of(new Output("R_min", f(rmin, "Ω")), new Output("R_max", f(rmax, "Ω")),
                            new Output("4.7 kΩ OK?", 4700 >= rmin && 4700 <= rmax ? "yes" : "no")),
                            "R_min = (V_DD − 0.4 V) / 3 mA = " + f(rmin, "Ω") + "\nR_max = t_r / (0.8473 × C_b) = " + f(tr, "s") + " / (0.8473 × " + f(cb, "F") + ") = " + f(rmax, "Ω"));
                }));

        c.add(new Calculator("esp32-timer", "ESP32 timer alarm period", "Timers",
                "Arduino-ESP32 3.x: timerBegin(frequency) sets the tick rate; timerAlarm(t, count, …) fires every count ticks.", "timers-interrupts",
                List.of(Input.num("freq", "timerBegin frequency", "Hz", "1M", "1 MHz = 1 µs per tick"), Input.num("count", "Alarm value", "", "1000000", "")),
                v -> {
                    double fr = v.num("freq"), cnt = v.num("count");
                    double period = cnt / fr;
                    return new Result(List.of(new Output("Alarm period", f(period, "s")), new Output("Interrupt rate", f(1 / period, "Hz")),
                            new Output("Prescaler from 80 MHz APB", n(80e6 / fr, 0))),
                            "period = alarm value / tick frequency = " + n(cnt, 0) + " / " + f(fr, "Hz") + " = " + f(period, "s"));
                }));

        return List.copyOf(c);
    }

}
