package com.embedlab.core.calc;

/**
 * Core engineering formulas used by the calculator toolbox, the content pages and the simulators.
 * All inputs/outputs are SI units (V, A, Ω, F, Hz, s) unless the method name says otherwise.
 * Every method here is covered by unit tests.
 */
public final class Formulas {
    private Formulas() {}

    // ------------------------------------------------------------------ basic circuits

    /** LED series resistor: R = (Vs − Vf) / If. */
    public static double ledResistor(double vs, double vf, double iF) {
        requirePositive(iF, "LED current");
        if (vs <= vf) throw new IllegalArgumentException("Supply voltage must be higher than the LED forward voltage.");
        return (vs - vf) / iF;
    }

    /** Unloaded voltage divider: Vout = Vin · R2 / (R1 + R2) (R2 is the bottom resistor). */
    public static double dividerVout(double vin, double r1, double r2) {
        if (r1 + r2 <= 0) throw new IllegalArgumentException("R1 + R2 must be positive.");
        return vin * r2 / (r1 + r2);
    }

    /** Bottom resistor R2 needed for a target Vout given top resistor R1. */
    public static double dividerR2(double vin, double vout, double r1) {
        if (vout <= 0 || vout >= vin) throw new IllegalArgumentException("Vout must be between 0 and Vin.");
        return r1 * vout / (vin - vout);
    }

    // ------------------------------------------------------------------ RC

    /** RC time constant τ = R·C. */
    public static double rcTau(double r, double c) { return r * c; }

    /** Time for a charging RC to reach Vth: t = −τ·ln(1 − Vth/Vs). */
    public static double rcTimeToCharge(double vs, double vth, double tau) {
        if (vth <= 0 || vth >= vs) throw new IllegalArgumentException("Threshold must be between 0 and Vs.");
        return -tau * Math.log(1 - vth / vs);
    }

    // ------------------------------------------------------------------ standard values

    private static final double[] E12 = {1.0, 1.2, 1.5, 1.8, 2.2, 2.7, 3.3, 3.9, 4.7, 5.6, 6.8, 8.2};
    private static final double[] E24 = {1.0, 1.1, 1.2, 1.3, 1.5, 1.6, 1.8, 2.0, 2.2, 2.4, 2.7, 3.0, 3.3, 3.6, 3.9, 4.3,
            4.7, 5.1, 5.6, 6.2, 6.8, 7.5, 8.2, 9.1};

    /** Nearest E12 (series = 12) or E24 (series = 24) value, by ratio. */
    public static double nearestStandard(double value, int series) {
        requirePositive(value, "Value");
        double[] e = series == 24 ? E24 : E12;
        int dec = (int) Math.floor(Math.log10(value));
        double best = Double.NaN, bestErr = Double.MAX_VALUE;
        for (int d = dec - 1; d <= dec + 1; d++)
            for (double m : e) {
                double v = m * Math.pow(10, d);
                double err = Math.abs(Math.log(v / value));
                if (err < bestErr) { bestErr = err; best = v; }
            }
        return Math.round(best * 1e6) / 1e6;
    }

    /** Next standard value at or above {@code value} (e.g. a resistor that keeps the current below a limit). */
    public static double standardAtLeast(double value, int series) {
        requirePositive(value, "Value");
        double[] e = series == 24 ? E24 : E12;
        int dec = (int) Math.floor(Math.log10(value));
        for (int d = dec; d <= dec + 1; d++)
            for (double m : e) {
                double v = Math.round(m * Math.pow(10, d) * 1e6) / 1e6;
                if (v >= value * (1 - 1e-9)) return v;
            }
        return 10 * Math.pow(10, dec + 1);
    }

    // ------------------------------------------------------------------ ADC / DAC

    /** ADC LSB size: Vref / 2^N. 10-bit at 5 V → 4.883 mV; 12-bit at 3.3 V → 0.806 mV. */
    public static double adcLsb(double vref, int bits) { return vref / (1L << bits); }

    /** Ideal ADC code: floor(Vin / Vref · 2^N), clamped to 0..2^N − 1. */
    public static int adcCode(double vin, double vref, int bits) {
        long max = (1L << bits) - 1;
        long code = (long) Math.floor(vin / vref * (1L << bits));
        return (int) Math.max(0, Math.min(max, code));
    }

    /** Voltage represented by an ADC code: code · Vref / 2^N. */
    public static double adcVoltage(int code, double vref, int bits) { return code * vref / (1L << bits); }

    // ------------------------------------------------------------------ sensors & actuators

    /** LM35 output: 10 mV/°C. */
    public static double lm35Voltage(double tempC) { return 0.010 * tempC; }

    /** Speed of sound used throughout EmbedLab (dry air, ~20 °C). */
    public static final double SPEED_OF_SOUND = 343.0;

    /** NPN switch base resistor: R_B = (V_drive − V_BE) / (I_C / β_forced). Use β_forced ≈ 10–20 for hard saturation. */
    public static double baseResistor(double vDrive, double vbe, double ic, double betaForced) {
        requirePositive(ic, "Collector current");
        return (vDrive - vbe) / (ic / betaForced);
    }

    /** Average voltage of a PWM signal: duty · V_high. */
    public static double pwmAverage(double duty, double vHigh) { return duty * vHigh; }

    // ------------------------------------------------------------------ helpers

    private static void requirePositive(double v, String what) {
        if (!(v > 0)) throw new IllegalArgumentException(what + " must be greater than zero.");
    }
}
