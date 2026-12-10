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

        c.add(new Calculator("colour", "Resistor colour code", "Circuits",
                "Colour bands for a resistor value (4-band and 5-band).", "resistors-capacitors",
                List.of(Input.num("r", "Resistance", "Ω", "4.7k", "")),
                v -> {
                    double r = v.num("r");
                    List<ResistorColorCode.Band> b4 = ResistorColorCode.encode(r, 2), b5 = ResistorColorCode.encode(r, 3);
                    return new Result(List.of(
                            new Output("4-band (±5 %)", bands(b4) + " – Gold", colours(b4, ResistorColorCode.Band.GOLD)),
                            new Output("5-band (±1 %)", bands(b5) + " – Brown", colours(b5, ResistorColorCode.Band.BROWN))),
                            "Digits, then the multiplier (number of zeros), then the tolerance band.");
                }));

        // ---------------------------------------------------------- power
        c.add(new Calculator("lm317", "LM317 adjustable regulator", "Power",
                "Output voltage from R1/R2 and the regulator's power loss.", "power-supplies",
                List.of(Input.num("r1", "R1 (OUT → ADJ)", "Ω", "240", ""), Input.num("r2", "R2 (ADJ → GND)", "Ω", "390", ""),
                        Input.num("vin", "Input voltage", "V", "9", ""), Input.num("i", "Load current", "A", "200m", "")),
                v -> {
                    double r1 = v.num("r1"), r2 = v.num("r2"), vin = v.num("vin"), i = v.num("i");
                    double vo = Formulas.lm317Vout(r1, r2);
                    return new Result(List.of(new Output("Vout", f(vo, "V")), new Output("Dissipation", f(Formulas.regulatorDissipation(vin, vo, i), "W")),
                            new Output("Headroom (needs ≥ ~3 V)", f(vin - vo, "V"))),
                            "Vout = 1.25 V × (1 + R2/R1) + I_ADJ × R2 = 1.25 × (1 + " + n(r2 / r1, 3) + ") + 50 µA × " + f(r2, "Ω") + " = " + f(vo, "V")
                                    + "\nP = (Vin − Vout) × I = " + f(vin - vo, "V") + " × " + f(i, "A"));
                }));

        c.add(new Calculator("battery", "Battery life", "Power",
                "Run time from capacity and average current.", "clocks-reset-power",
                List.of(Input.num("cap", "Capacity", "mAh", "2000", ""), Input.num("load", "Average current", "mA", "25", ""),
                        Input.num("derate", "Derating", "", "0.8", "0.7–0.85 for real batteries")),
                v -> {
                    double h = Formulas.batteryLifeHours(v.num("cap"), v.num("load"), v.num("derate"));
                    return new Result(List.of(new Output("Run time", n(h, 1) + " h"), new Output("", n(h / 24, 1) + " days")),
                            "t = capacity / current × derating = " + n(v.num("cap"), 0) + " mAh / " + n(v.num("load"), 2) + " mA × " + n(v.num("derate"), 2)
                                    + " = " + n(h, 1) + " h");
                }));

        // ---------------------------------------------------------- timers & serial
        c.add(new Calculator("vmcu-timer", "VMCU timer: PSC, ARR and PWM", "Timers & serial",
                "Prescaler and auto-reload for a period, and CCR1 for a duty cycle.", "timers-pwm",
                List.of(Input.num("fclk", "Clock", "Hz", "16M", ""), Input.num("period", "Wanted period", "s", "1m", "e.g. 1m = 1 kHz, 20m for servos"),
                        Input.num("duty", "PWM duty", "%", "25", "")),
                v -> {
                    double fclk = v.num("fclk"), per = v.num("period"), duty = v.num("duty");
                    int[] pa = Formulas.timerPscArr(fclk, per);
                    double actual = Formulas.timerPeriod(fclk, pa[0], pa[1]);
                    int ccr = (int) Math.round(duty / 100 * (pa[1] + 1));
                    return new Result(List.of(new Output("TIMn_PSC", String.valueOf(pa[0])), new Output("TIMn_ARR", String.valueOf(pa[1])),
                            new Output("Actual period", f(actual, "s") + " (" + f(1 / actual, "Hz") + ")"),
                            new Output("TIMn_CCR1 for duty", ccr + " → " + n(100.0 * Formulas.pwmDuty(ccr, pa[1]), 2) + " %")),
                            "T = (PSC + 1)(ARR + 1) / f_clk = " + (pa[0] + 1) + " × " + (pa[1] + 1) + " / " + f(fclk, "Hz") + " = " + f(actual, "s")
                                    + "\nThe smallest prescaler is chosen so ARR (≤ 65535) gives the finest PWM resolution."
                                    + "\nDuty = CCR1 / (ARR + 1)");
                }));

        c.add(new Calculator("vmcu-uart", "VMCU UART baud divisor", "Timers & serial",
                "UARTn_BAUD value and the baud-rate error.", "uart-serial",
                List.of(Input.num("fclk", "Clock", "Hz", "16M", ""), Input.num("baud", "Baud rate", "", "9600", "")),
                v -> {
                    double fclk = v.num("fclk"), baud = v.num("baud");
                    int d = Formulas.vmcuUartDivisor(fclk, baud);
                    double act = Formulas.vmcuBaud(fclk, d), err = Formulas.baudErrorPercent(act, baud);
                    return new Result(List.of(new Output("UARTn_BAUD", String.valueOf(d)), new Output("Actual baud", n(act, 1)),
                            new Output("Error", n(err, 2) + " %" + (Math.abs(err) > 2 ? "  ⚠ above ±2 %: unreliable" : "  ✓"))),
                            "BAUD = f_clk / (16 × baud) − 1 = " + f(fclk, "Hz") + " / (16 × " + n(baud, 0) + ") − 1 ≈ " + d
                                    + "\nActual = f_clk / (16 × (BAUD + 1)) = " + n(act, 1));
                }));

        c.add(new Calculator("mcs51-timer", "8051 timer reload", "Timers & serial",
                "TH/TL reload values for a delay (12 clocks per count).", "mcs51-architecture",
                List.of(Input.num("fosc", "Crystal", "Hz", "12M", ""), Input.num("delay", "Delay", "s", "1m", ""),
                        Input.choice("mode", "Timer mode", "1", List.of("0", "1", "2"))),
                v -> {
                    double fosc = v.num("fosc"), d = v.num("delay");
                    int mode = Integer.parseInt(v.text("mode"));
                    int rl = Formulas.mcs51TimerReload(mode, d, fosc);
                    long counts = Math.round(d * fosc / 12);
                    List<Output> o = new ArrayList<>();
                    o.add(new Output("Machine cycles", String.valueOf(counts)));
                    if (mode == 2) o.add(new Output("TH (auto-reload), TL", hex(rl, 2)));
                    else if (mode == 1) { o.add(new Output("Reload (16-bit)", hex(rl, 4))); o.add(new Output("TH, TL", hex(rl >> 8, 2) + ", " + hex(rl & 0xFF, 2))); }
                    else { o.add(new Output("Reload (13-bit)", hex(rl, 4))); o.add(new Output("TH, TL (5-bit)", hex(rl >> 5, 2) + ", " + hex(rl & 0x1F, 2))); }
                    o.add(new Output("Machine cycle", f(Formulas.mcs51MachineCycle(fosc), "s")));
                    int max = mode == 1 ? 65536 : mode == 2 ? 256 : 8192;
                    return new Result(o, "N = delay × f_osc / 12 = " + f(d, "s") + " × " + f(fosc, "Hz") + " / 12 = " + counts
                            + "\nReload = " + max + " − N = " + rl + " = " + hex(rl, 4));
                }));

        c.add(new Calculator("mcs51-baud", "8051 baud rate (Timer 1, mode 2)", "Timers & serial",
                "TH1 reload for a UART baud rate and its error.", "uart-serial",
                List.of(Input.num("fosc", "Crystal", "Hz", "11.0592M", ""), Input.num("baud", "Baud rate", "", "9600", ""),
                        Input.choice("smod", "SMOD (PCON.7)", "0", List.of("0", "1"))),
                v -> {
                    double fosc = v.num("fosc"), baud = v.num("baud");
                    boolean smod = v.text("smod").equals("1");
                    int th1 = Formulas.mcs51Th1ForBaud(fosc, baud, smod);
                    double act = Formulas.mcs51BaudFromTh1(fosc, th1, smod), err = Formulas.baudErrorPercent(act, baud);
                    return new Result(List.of(new Output("TH1", hex(th1, 2) + " (" + th1 + ")"), new Output("Actual baud", n(act, 1)),
                            new Output("Error", n(err, 2) + " %" + (Math.abs(err) > 2 ? "  ⚠ above ±2 %: unreliable" : "  ✓"))),
                            "TH1 = 256 − (2^SMOD × f_osc) / (384 × baud) = 256 − " + n((smod ? 2 : 1) * fosc / (384 * baud), 3) + " → " + th1);
                }));

        c.add(new Calculator("555", "555 astable / monostable", "Timers & serial",
                "Frequency, high/low time and duty of a 555 astable; pulse width of a monostable.", "sequential-logic",
                List.of(Input.num("r1", "R1", "Ω", "1k", ""), Input.num("r2", "R2", "Ω", "10k", ""), Input.num("c", "C", "F", "10u", "")),
                v -> {
                    double r1 = v.num("r1"), r2 = v.num("r2"), cap = v.num("c");
                    double fr = Formulas.astable555Frequency(r1, r2, cap);
                    return new Result(List.of(new Output("Frequency", f(fr, "Hz")),
                            new Output("High time", f(Formulas.astable555High(r1, r2, cap), "s")),
                            new Output("Low time", f(Formulas.astable555Low(r2, cap), "s")),
                            new Output("Duty", n(100 * Formulas.astable555Duty(r1, r2), 1) + " %"),
                            new Output("Monostable pulse (R1, C)", f(Formulas.monostable555(r1, cap), "s"))),
                            "f = 1.44 / ((R1 + 2R2) × C) = 1.44 / (" + f(r1 + 2 * r2, "Ω") + " × " + f(cap, "F") + ") = " + f(fr, "Hz")
                                    + "\nDuty = (R1 + R2) / (R1 + 2R2);  monostable t = 1.1 × R × C");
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

        c.add(new Calculator("ultrasonic", "HC-SR04 echo time ↔ distance", "Analog & sensors",
                "Echo pulse width for a distance (speed of sound 343 m/s).", "sensor-conditioning",
                List.of(Input.num("d", "Distance", "m", "0.5", "")),
                v -> {
                    double d = v.num("d"), t = Formulas.ultrasonicEchoTime(d);
                    return new Result(List.of(new Output("Echo pulse", f(t, "s")), new Output("Per centimetre", "58.3 µs")),
                            "t = 2 × d / 343 m/s = 2 × " + f(d, "m") + " / 343 = " + f(t, "s") + "\nIn code: distance_cm = echo_us / 58.3");
                }));

        c.add(new Calculator("pwm-avg", "PWM average voltage / servo pulse", "Analog & sensors",
                "Average of a PWM signal and the servo pulse for an angle.", "timers-pwm",
                List.of(Input.num("duty", "Duty", "%", "40", ""), Input.num("vh", "High level", "V", "3.3", ""),
                        Input.num("angle", "Servo angle", "°", "90", "")),
                v -> {
                    double avg = Formulas.pwmAverage(v.num("duty") / 100, v.num("vh"));
                    double p = Formulas.servoPulse(v.num("angle"));
                    return new Result(List.of(new Output("Average voltage", f(avg, "V")), new Output("Servo pulse (20 ms period)", f(p, "s"))),
                            "V_avg = duty × V_high = " + n(v.num("duty"), 1) + " % × " + n(v.num("vh"), 2) + " V\nServo: 1 ms = 0°, 2 ms = 180°");
                }));

        // ---------------------------------------------------------- computer organisation
        c.add(new Calculator("cpu-time", "CPU time, CPI and MIPS", "Computer organisation",
                "Execution time from instruction count, CPI and clock.", "performance",
                List.of(Input.num("ic", "Instruction count", "", "1M", ""), Input.num("cpi", "CPI", "", "1.5", ""),
                        Input.num("f", "Clock", "Hz", "50M", "")),
                v -> {
                    double ic = v.num("ic"), cpi = v.num("cpi"), fr = v.num("f");
                    double t = ic * cpi / fr;
                    return new Result(List.of(new Output("CPU time", f(t, "s")), new Output("MIPS", n(fr / cpi / 1e6, 2)),
                            new Output("Clock cycles", n(ic * cpi, 0))),
                            "t = IC × CPI / f = " + n(ic, 0) + " × " + n(cpi, 2) + " / " + f(fr, "Hz") + " = " + f(t, "s")
                                    + "\nMIPS = f / (CPI × 10⁶)");
                }));

        c.add(new Calculator("rm", "Rate-monotonic bound", "Computer organisation",
                "Liu & Layland utilisation bound for n tasks, compared with a task set's utilisation.", "rt-scheduling",
                List.of(Input.num("n", "Number of tasks n", "", "3", ""), Input.num("u", "Task set utilisation U", "", "0.75", "Σ Ci/Ti")),
                v -> {
                    int nn = v.integer("n");
                    double b = Formulas.rmsBound(nn), u = v.num("u");
                    String verdict = u <= b ? "schedulable under RM (sufficient test passed)" : u <= 1 ? "not proven — do a response-time analysis (EDF would work)" : "overloaded: U > 1";
                    return new Result(List.of(new Output("Bound n(2^(1/n) − 1)", n(b, 4)), new Output("Verdict", verdict)),
                            "U_bound = " + nn + " × (2^(1/" + nn + ") − 1) = " + n(b, 4) + "\nU = " + n(u, 3) + (u <= b ? " ≤ " : " > ") + "bound");
                }));
        return List.copyOf(c);
    }

    private static String bands(List<ResistorColorCode.Band> b) {
        List<String> s = new ArrayList<>();
        for (ResistorColorCode.Band x : b) s.add(x.label());
        return String.join(" – ", s);
    }

    private static List<String> colours(List<ResistorColorCode.Band> b, ResistorColorCode.Band tol) {
        List<String> s = new ArrayList<>();
        for (ResistorColorCode.Band x : b) s.add(x.hex);
        s.add(tol.hex);
        return s;
    }
}
