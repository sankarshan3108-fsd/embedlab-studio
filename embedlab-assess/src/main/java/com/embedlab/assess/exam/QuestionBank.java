package com.embedlab.assess.exam;

import com.embedlab.content.ContentRepository;
import com.embedlab.content.CourseModule;
import com.embedlab.content.Topic;
import com.embedlab.core.calc.Formulas;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;
import java.util.function.Function;

/**
 * All assessment questions: every quick-check MCQ of the course topics, plus numerical questions generated from the
 * course formulas with random but realistic values (a seed makes a test reproducible). Numerical answers are computed
 * with {@link Formulas}, the same tested code the calculators use.
 */
public final class QuestionBank {

    private final ContentRepository content;
    private final Map<String, List<Question>> mcqByModule = new LinkedHashMap<>();
    private final Map<String, List<Function<Random, Question>>> generators = new LinkedHashMap<>();

    public QuestionBank(ContentRepository content) {
        this.content = content;
        for (CourseModule m : content.modules()) {
            List<Question> l = new ArrayList<>();
            for (Topic t : m.topics)
                for (int i = 0; i < t.quiz.size(); i++) {
                    Topic.Mcq q = t.quiz.get(i);
                    l.add(new Question.Mcq(t.id + "#" + i, m.id, t.id, q.q, List.copyOf(q.options), q.answer,
                            q.explain == null || q.explain.isBlank() ? "" : q.explain));
                }
            mcqByModule.put(m.id, l);
        }
        registerGenerators();
    }

    public List<CourseModule> modules() { return content.modules(); }

    public List<Question> mcqs(String moduleId) { return mcqByModule.getOrDefault(moduleId, List.of()); }

    public int generatorCount(String moduleId) { return generators.getOrDefault(moduleId, List.of()).size(); }

    /** {@code count} numerical questions for a module (cycling through its generators), or none if it has none. */
    public List<Question> numericals(String moduleId, int count, Random rnd) {
        List<Function<Random, Question>> g = generators.getOrDefault(moduleId, List.of());
        List<Question> out = new ArrayList<>();
        if (g.isEmpty()) return out;
        List<Function<Random, Question>> order = new ArrayList<>(g);
        java.util.Collections.shuffle(order, rnd);
        for (int i = 0; i < count; i++) out.add(order.get(i % order.size()).apply(rnd));
        return out;
    }

    // ------------------------------------------------------------------ generators

    private void gen(String module, Function<Random, Question> f) {
        generators.computeIfAbsent(module, k -> new ArrayList<>()).add(f);
    }

    private static <T> T pick(Random r, List<T> l) { return l.get(r.nextInt(l.size())); }
    private static String fmt(double v) {
        return v == Math.rint(v) ? String.valueOf((long) v) : String.format(Locale.ROOT, "%.3g", v);
    }
    private static String uid(String kind, Random r) { return kind + "-" + Integer.toHexString(r.nextInt(1 << 24)); }

    private void registerGenerators() {
        // ---------------- m01 fundamentals
        gen("m01-fundamentals", r -> {
            double vs = pick(r, List.of(3.3, 5.0, 9.0, 12.0));
            double vf = pick(r, List.of(1.8, 2.0, 2.1, 3.0));
            double ma = pick(r, List.of(5.0, 10.0, 15.0, 20.0));
            double R = Formulas.ledResistor(vs, vf, ma / 1000);
            return new Question.Numeric(uid("led", r), "m01-fundamentals", "diodes-leds",
                    "An LED (Vf = " + fmt(vf) + " V) is driven from " + fmt(vs) + " V at " + fmt(ma) + " mA. Calculate the series resistor.",
                    R, "Ω", 0.02, "R = (Vs − Vf) / If = (" + fmt(vs) + " − " + fmt(vf) + ") / " + fmt(ma / 1000) + " A = " + fmt(R) + " Ω");
        });
        gen("m01-fundamentals", r -> {
            double vin = pick(r, List.of(5.0, 9.0, 12.0));
            double r1 = pick(r, List.of(1e3, 2.2e3, 4.7e3, 10e3)), r2 = pick(r, List.of(1e3, 3.3e3, 4.7e3, 10e3));
            double v = Formulas.dividerVout(vin, r1, r2);
            return new Question.Numeric(uid("div", r), "m01-fundamentals", "ohm-kirchhoff",
                    "A voltage divider has R1 = " + fmt(r1 / 1000) + " kΩ (top) and R2 = " + fmt(r2 / 1000) + " kΩ (bottom) on " + fmt(vin)
                            + " V. What is the unloaded output voltage?", v, "V", 0.02,
                    "Vout = Vin × R2 / (R1 + R2) = " + fmt(vin) + " × " + fmt(r2) + " / " + fmt(r1 + r2) + " = " + fmt(v) + " V");
        });
        gen("m01-fundamentals", r -> {
            double R = pick(r, List.of(1e3, 4.7e3, 10e3, 47e3)), C = pick(r, List.of(10e-6, 22e-6, 47e-6, 100e-6));
            double tau = Formulas.rcTau(R, C) * 1000;
            return new Question.Numeric(uid("rc", r), "m01-fundamentals", "resistors-capacitors",
                    "Find the time constant of R = " + fmt(R / 1000) + " kΩ and C = " + fmt(C * 1e6) + " µF, in milliseconds.",
                    tau, "ms", 0.02, "τ = R × C = " + fmt(R) + " Ω × " + fmt(C) + " F = " + fmt(tau) + " ms");
        });
        // ---------------- m02 analog & digital
        gen("m02-analog-digital", r -> {
            int bits = pick(r, List.of(8, 10, 12));
            double vref = pick(r, List.of(3.3, 5.0));
            double vin = Math.round(r.nextDouble() * vref * 100) / 100.0;
            int code = Formulas.adcCode(vin, vref, bits);
            return new Question.Numeric(uid("adc", r), "m02-analog-digital", "adc-dac-principles",
                    "An ideal " + bits + "-bit ADC with Vref = " + fmt(vref) + " V measures " + fmt(vin) + " V. Which code does it output? (code = ⌊Vin/Vref × 2ⁿ⌋)",
                    code, "", 0, "code = ⌊" + fmt(vin) + " / " + fmt(vref) + " × " + (1 << bits) + "⌋ = " + code);
        });
        gen("m02-analog-digital", r -> {
            int bits = pick(r, List.of(8, 10, 12, 16));
            double vref = pick(r, List.of(3.3, 5.0));
            double lsb = Formulas.adcLsb(vref, bits) * 1000;
            return new Question.Numeric(uid("lsb", r), "m02-analog-digital", "sampling-quantization",
                    "What is the resolution (1 LSB) of a " + bits + "-bit ADC with Vref = " + fmt(vref) + " V, in millivolts?",
                    lsb, "mV", 0.02, "LSB = Vref / 2ⁿ = " + fmt(vref) + " / " + (1 << bits) + " = " + fmt(lsb) + " mV");
        });
        // ---------------- m04 MCU architecture (8051)
        gen("m04-mcu-architecture", r -> {
            double f = pick(r, List.of(11.0592e6, 12e6));
            int ms = pick(r, List.of(1, 5, 10, 20, 50));
            int reload = Formulas.mcs51TimerReload(1, ms / 1000.0, f);
            return new Question.Numeric(uid("t51", r), "m04-mcu-architecture", "mcs51-architecture",
                    "8051 at " + fmt(f / 1e6) + " MHz, Timer 0 in mode 1: what 16-bit reload value (decimal or hex, e.g. FC18H) gives a "
                            + ms + " ms delay?", reload, "", 0,
                    "N = " + ms + " ms × " + fmt(f / 1e6) + " MHz / 12 = " + Math.round(ms / 1000.0 * f / 12) + "; reload = 65536 − N = "
                            + reload + " = " + String.format("%04XH", reload));
        });
        gen("m04-mcu-architecture", r -> {
            double f = pick(r, List.of(6e6, 11.0592e6, 12e6, 24e6));
            double us = Formulas.mcs51MachineCycle(f) * 1e6;
            return new Question.Numeric(uid("mc", r), "m04-mcu-architecture", "mcs51-architecture",
                    "How long is one 8051 machine cycle at " + fmt(f / 1e6) + " MHz, in microseconds?", us, "µs", 0.01,
                    "Machine cycle = 12 / f = 12 / " + fmt(f) + " Hz = " + fmt(us) + " µs");
        });
        // ---------------- m06 embedded C
        gen("m06-embedded-c", r -> {
            int bit = r.nextInt(8), value = r.nextInt(256);
            int result = value | (1 << bit);
            return new Question.Numeric(uid("bit", r), "m06-embedded-c", "bit-manipulation",
                    "x = " + value + ". What is x | (1 << " + bit + ") in decimal?", result, "", 0,
                    value + " | " + (1 << bit) + " = " + result + " (sets bit " + bit + ")");
        });
        gen("m06-embedded-c", r -> {
            int bit = r.nextInt(8), value = r.nextInt(256);
            int result = value & ~(1 << bit) & 0xFF;
            return new Question.Numeric(uid("clr", r), "m06-embedded-c", "bit-manipulation",
                    "uint8_t x = " + value + ". What is x & ~(1 << " + bit + ") in decimal?", result, "", 0,
                    value + " & ~" + (1 << bit) + " = " + result + " (clears bit " + bit + ")");
        });
        // ---------------- m07 peripherals
        gen("m07-peripherals", r -> {
            double f = pick(r, List.of(8e6, 16e6, 48e6));
            int psc = pick(r, List.of(0, 7, 15, 47, 99)), arr = pick(r, List.of(999, 1999, 4999, 9999));
            double ms = Formulas.timerPeriod(f, psc, arr) * 1000;
            return new Question.Numeric(uid("tim", r), "m07-peripherals", "timers-pwm",
                    "A VMCU timer runs from " + fmt(f / 1e6) + " MHz with PSC = " + psc + " and ARR = " + arr + ". What is the overflow period in ms?",
                    ms, "ms", 0.01, "T = (PSC+1)(ARR+1)/f = " + (psc + 1) + " × " + (arr + 1) + " / " + fmt(f) + " = " + fmt(ms) + " ms");
        });
        gen("m07-peripherals", r -> {
            int baud = pick(r, List.of(9600, 19200, 38400, 57600));
            double f = pick(r, List.of(8e6, 16e6));
            int div = Formulas.vmcuUartDivisor(f, baud);
            return new Question.Numeric(uid("brr", r), "m07-peripherals", "uart-serial",
                    "VMCU clock " + fmt(f / 1e6) + " MHz. Which UARTn_BAUD value gives " + baud + " baud? (baud = f / (16 × (BAUD + 1)))",
                    div, "", 0, "BAUD = f / (16 × baud) − 1 = " + fmt(f / (16.0 * baud) - 1) + " → " + div);
        });
        gen("m07-peripherals", r -> {
            int arr = pick(r, List.of(99, 255, 999, 1999));
            int pct = pick(r, List.of(10, 25, 40, 50, 75));
            int ccr = (int) Math.round(pct / 100.0 * (arr + 1));
            return new Question.Numeric(uid("pwm", r), "m07-peripherals", "timers-pwm",
                    "A PWM timer has ARR = " + arr + ". Which CCR1 value gives a " + pct + " % duty cycle?", ccr, "", 0,
                    "Duty = CCR1 / (ARR + 1) → CCR1 = " + pct + " % × " + (arr + 1) + " = " + ccr);
        });
        // ---------------- m08 computer organisation
        gen("m08-computer-organization", r -> {
            double ic = pick(r, List.of(1e6, 2e6, 5e6)), cpi = pick(r, List.of(1.2, 1.5, 2.0, 2.5)), f = pick(r, List.of(50e6, 100e6, 200e6));
            double ms = ic * cpi / f * 1000;
            return new Question.Numeric(uid("cpu", r), "m08-computer-organization", "performance",
                    "A program executes " + fmt(ic / 1e6) + " million instructions with an average CPI of " + fmt(cpi) + " on a "
                            + fmt(f / 1e6) + " MHz CPU. How long does it run, in ms?", ms, "ms", 0.01,
                    "t = IC × CPI / f = " + fmt(ic) + " × " + fmt(cpi) + " / " + fmt(f) + " = " + fmt(ms) + " ms");
        });
        gen("m08-computer-organization", r -> {
            int k = 5, n = pick(r, List.of(10, 20, 100));
            double s = n * k / (double) (k + n - 1);
            return new Question.Numeric(uid("pipe", r), "m08-computer-organization", "pipelining",
                    "Ideal speed-up of a 5-stage pipeline over a non-pipelined CPU for " + n + " instructions (no stalls)?", s, "", 0.01,
                    "S = n·k / (k + n − 1) = " + n + " × 5 / " + (k + n - 1) + " = " + fmt(s));
        });
        // ---------------- m09 real time
        gen("m09-realtime-applications", r -> {
            int n = pick(r, List.of(2, 3, 4, 5));
            double b = Formulas.rmsBound(n);
            return new Question.Numeric(uid("rm", r), "m09-realtime-applications", "rt-scheduling",
                    "What is the rate-monotonic utilisation bound for " + n + " tasks (as a decimal, e.g. 0.828)?", b, "", 0.005,
                    "U ≤ n(2^(1/n) − 1) = " + n + " × (2^(1/" + n + ") − 1) = " + fmt(b));
        });
        gen("m09-realtime-applications", r -> {
            int c1 = 1 + r.nextInt(3), t1 = pick(r, List.of(5, 10, 20)), c2 = 1 + r.nextInt(4), t2 = pick(r, List.of(15, 25, 40));
            double u = Formulas.utilisation(new double[]{c1, c2}, new double[]{t1, t2});
            return new Question.Numeric(uid("util", r), "m09-realtime-applications", "rt-scheduling",
                    "Two periodic tasks: C1 = " + c1 + " ms, T1 = " + t1 + " ms; C2 = " + c2 + " ms, T2 = " + t2 + " ms. What is the CPU utilisation U (decimal)?",
                    u, "", 0.01, "U = " + c1 + "/" + t1 + " + " + c2 + "/" + t2 + " = " + fmt(u));
        });
        gen("m09-realtime-applications", r -> {
            int cm = 10 + r.nextInt(190);
            double us = Formulas.ultrasonicEchoTime(cm / 100.0) * 1e6;
            return new Question.Numeric(uid("echo", r), "m09-realtime-applications", "case-studies",
                    "An HC-SR04 sees an obstacle " + cm + " cm away. How long is the echo pulse, in µs (sound 343 m/s)?", us, "µs", 0.02,
                    "t = 2d / v = 2 × " + fmt(cm / 100.0) + " / 343 = " + fmt(us) + " µs");
        });
    }
}
