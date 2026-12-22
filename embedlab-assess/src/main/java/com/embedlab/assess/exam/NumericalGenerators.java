package com.embedlab.assess.exam;

import com.embedlab.core.calc.Formulas;

import java.util.List;
import java.util.Locale;
import java.util.Random;
import java.util.function.BiConsumer;
import java.util.function.Function;

/**
 * Numerical questions with fresh values each time, one group per 25CS211 module. Every answer is computed with the
 * same formulas the simulators and calculators use.
 */
final class NumericalGenerators {
    private NumericalGenerators() {}

    static final String MOD1 = "mod1-foundations", MOD2 = "mod2-interfacing", MOD3 = "mod3-processors",
            MOD4 = "mod4-programmable-logic", MOD5 = "mod5-ai-integration";

    static void register(BiConsumer<String, Function<Random, Question>> gen) {
        // ---------------- Module I: PWM duty, LED resistor, real-time latency
        gen.accept(MOD1, r -> {
            int bits = pick(r, List.of(8, 10));
            double pct = pick(r, List.of(25.0, 50.0, 75.0, 90.0));
            double max = (1 << bits) - 1;
            double v = Math.round(pct / 100 * max);
            return new Question.Numeric(uid("pwm", r), MOD1, "pwm-actuators",
                    "A " + bits + "-bit PWM channel should run a pump at " + fmt(pct) + " % duty. Which duty value do you pass to analogWrite()?",
                    v, "", 0.0, "value = round(duty × (2^" + bits + " − 1)) = round(" + fmt(pct / 100) + " × " + fmt(max) + ") = " + fmt(v));
        });
        gen.accept(MOD1, r -> {
            double vs = pick(r, List.of(3.3, 5.0));
            double vf = pick(r, List.of(1.8, 2.0, 2.1));
            double ma = pick(r, List.of(5.0, 8.0, 10.0));
            double R = Formulas.ledResistor(vs, vf, ma / 1000);
            return new Question.Numeric(uid("led", r), MOD1, "realtime-interrupts",
                    "An alarm LED (Vf = " + fmt(vf) + " V) is driven by a " + fmt(vs) + " V GPIO at " + fmt(ma) + " mA. Calculate the series resistor.",
                    R, "Ω", 0.02, "R = (V_GPIO − Vf) / If = (" + fmt(vs) + " − " + fmt(vf) + ") / " + fmt(ma / 1000) + " A = " + fmt(R) + " Ω");
        });
        gen.accept(MOD1, r -> {
            double load = pick(r, List.of(1.2, 2.5, 3.0, 4.2));
            int samples = pick(r, List.of(60, 120, 3600));
            double kwh = load * samples / 3600.0;
            return new Question.Numeric(uid("nvm", r), MOD1, "memory-nvm",
                    "The Exp 3 energy logger adds instantPower / 3600 every second. With a constant " + fmt(load) + " kW load, what is the "
                            + "cumulative energy after " + samples + " s, in kWh?", kwh, "kWh", 0.01,
                    "E = P × t / 3600 = " + fmt(load) + " × " + samples + " / 3600 = " + fmt(kwh) + " kWh");
        });
        // ---------------- Module II: ADC, TMP36, timer period, I2C pull-up
        gen.accept(MOD2, r -> {
            double t = pick(r, List.of(4.0, 6.5, 8.0, 12.0, 25.0));
            double v = 0.5 + 0.01 * t;
            int code = Formulas.adcCode(v, 3.3, 12);
            return new Question.Numeric(uid("tmp", r), MOD2, "analog-sensors",
                    "A TMP36 at " + fmt(t) + " °C feeds a 12-bit ADC with 3.3 V full scale. What code does the ADC return (ideal, linear)?",
                    code, "", 0.0, "Vout = 0.5 + 0.01 × T = " + fmt(v) + " V; code = ⌊Vout / 3.3 × 4096⌋ = " + code);
        });
        gen.accept(MOD2, r -> {
            double f = pick(r, List.of(1e6, 1e5, 1e4));
            double period = pick(r, List.of(0.5, 1.0, 2.0));
            double count = f * period;
            return new Question.Numeric(uid("tim", r), MOD2, "timers-interrupts",
                    "timerBegin(" + fmt(f) + ") sets the tick frequency in Hz. Which alarm value gives an interrupt every " + fmt(period) + " s?",
                    count, "", 0.0, "count = f × T = " + fmt(f) + " × " + fmt(period) + " = " + fmt(count));
        });
        gen.accept(MOD2, r -> {
            double vdd = pick(r, List.of(3.3, 5.0));
            double rmin = (vdd - 0.4) / 3e-3;
            return new Question.Numeric(uid("i2c", r), MOD2, "i2c-bus",
                    "What is the smallest I2C pull-up resistor allowed on a " + fmt(vdd) + " V bus (V_OL = 0.4 V at 3 mA)?",
                    rmin, "Ω", 0.02, "R_min = (V_DD − 0.4) / 3 mA = " + fmt(rmin) + " Ω");
        });
        // ---------------- Module III: MAC result, post-indexed pointer advance
        gen.accept(MOD3, r -> {
            int x0 = pick(r, List.of(5, 8, 12, 15)), h0 = pick(r, List.of(2, 3, 4)), x1 = pick(r, List.of(7, 10, 11)), h1 = pick(r, List.of(1, 4, 5));
            int acc = x0 * h0 + x1 * h1;
            return new Question.Numeric(uid("mac", r), MOD3, "arm-instructions",
                    "MOV R0,#" + x0 + "; MOV R1,#" + h0 + "; MOV R2,#" + x1 + "; MOV R3,#" + h1 + "; MUL R4,R0,R1; MLA R4,R2,R3,R4. What is R4 (decimal)?",
                    acc, "", 0.0, "R4 = " + x0 + "×" + h0 + " + " + x1 + "×" + h1 + " = " + acc);
        });
        gen.accept(MOD3, r -> {
            int n = pick(r, List.of(3, 4, 8, 16));
            long base = 0x40000100L;
            long end = base + 4L * n;
            return new Question.Numeric(uid("adr", r), MOD3, "arm-addressing",
                    "R0 = 0x40000100 and a loop runs LDR R4, [R0], #4 exactly " + n + " times. What is R0 afterwards (give it in hex, e.g. 0x40000110)?",
                    end, "", 0.0, "post-indexed: R0 += 4 per load → 0x40000100 + 4 × " + n + " = 0x" + Long.toHexString(end).toUpperCase(Locale.ROOT));
        });
        // ---------------- Module IV: counter overflow, LPC2148 IOSET mask
        gen.accept(MOD4, r -> {
            int bits = pick(r, List.of(3, 4, 5));
            int pulses = pick(r, List.of(10, 20, 37, 50));
            int count = pulses % (1 << bits);
            return new Question.Numeric(uid("cnt", r), MOD4, "fpga-mcu-codesign",
                    "A " + bits + "-bit unsigned VHDL counter starts at 0 and sees " + pulses + " rising edges. What value does it hold?",
                    count, "", 0.0, "the counter wraps at 2^" + bits + " = " + (1 << bits) + ": " + pulses + " mod " + (1 << bits) + " = " + count);
        });
        gen.accept(MOD4, r -> {
            int sw = pick(r, List.of(1, 5, 9, 12, 15));
            int mask = sw << 8;
            return new Question.Numeric(uid("io", r), MOD4, "lpc2148-gpio",
                    "In Exp 11 the switch state 0x" + Integer.toHexString(sw).toUpperCase(Locale.ROOT) + " is written with IOSET0 = (sw_state << 8). "
                            + "Which value is written to IOSET0 (hex)?", mask, "", 0.0,
                    "0x" + Integer.toHexString(sw).toUpperCase(Locale.ROOT) + " << 8 = 0x" + Integer.toHexString(mask).toUpperCase(Locale.ROOT));
        });
        // ---------------- Module V: normalisation, int8 quantisation
        gen.accept(MOD5, r -> {
            double x = pick(r, List.of(-0.8, -0.25, 0.3, 0.5, 0.9));
            double scale = 0.007843;
            long q = Math.max(-128, Math.min(127, roundHalfAway(x / scale)));
            return new Question.Numeric(uid("q8", r), MOD5, "quantization",
                    "With INPUT_SCALE = 0.007843 and zero point 0, what int8 value does quantizeFloat(" + fmt(x) + ") return?",
                    q, "", 0.0, "q = round(x / scale) = round(" + fmt(x) + " / 0.007843) = " + q + " (then clamped to −128 … 127)");
        });
        gen.accept(MOD5, r -> {
            double mean = pick(r, List.of(100.0, 107.375, 110.0));
            double x = pick(r, List.of(98.0, 105.0, 115.0, 120.0));
            double norm = (x - mean) / 20.0;
            return new Question.Numeric(uid("norm", r), MOD5, "signal-preprocessing",
                    "A window has mean " + fmt(mean) + ". Using norm = (x − mean) / 20, what is the normalised value of x = " + fmt(x) + "?",
                    norm, "", 0.005, "norm = (" + fmt(x) + " − " + fmt(mean) + ") / 20 = " + fmt(norm));
        });
    }

    /** Arduino round(): halves go away from zero (round(-127.5) = -128). */
    static long roundHalfAway(double v) { return v >= 0 ? (long) (v + 0.5) : (long) (v - 0.5); }

    private static <T> T pick(Random r, List<T> l) { return l.get(r.nextInt(l.size())); }

    private static String fmt(double v) {
        return v == Math.rint(v) ? String.valueOf((long) v) : String.format(Locale.ROOT, "%.4g", v);
    }

    private static String uid(String kind, Random r) { return kind + "-" + Integer.toHexString(r.nextInt(1 << 24)); }
}
