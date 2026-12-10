package com.embedlab.core.calc;

/**
 * Core engineering formulas used by the calculator toolbox, the content pages and the simulators.
 * All inputs/outputs are SI units (V, A, Ω, F, Hz, s) unless the method name says otherwise.
 * Every method here is covered by unit tests.
 */
public final class Formulas {
    private Formulas() {}

    // ------------------------------------------------------------------ basic circuits

    /** Ohm's law: V = I·R. */
    public static double ohmVoltage(double i, double r) { return i * r; }

    /** LED series resistor: R = (Vs − Vf) / If. */
    public static double ledResistor(double vs, double vf, double iF) {
        requirePositive(iF, "LED current");
        if (vs <= vf) throw new IllegalArgumentException("Supply voltage must be higher than the LED forward voltage.");
        return (vs - vf) / iF;
    }

    /** Power dissipated in a resistor carrying current I: P = I²·R. */
    public static double resistorPower(double i, double r) { return i * i * r; }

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

    /** Parallel resistance. */
    public static double parallel(double... rs) {
        double g = 0;
        for (double r : rs) g += 1.0 / r;
        return 1.0 / g;
    }

    // ------------------------------------------------------------------ RC

    /** RC time constant τ = R·C. */
    public static double rcTau(double r, double c) { return r * c; }

    /** Capacitor voltage while charging from 0 towards Vs: v(t) = Vs·(1 − e^(−t/τ)). */
    public static double rcCharge(double vs, double t, double tau) { return vs * (1 - Math.exp(-t / tau)); }

    /** Capacitor voltage while discharging from V0: v(t) = V0·e^(−t/τ). */
    public static double rcDischarge(double v0, double t, double tau) { return v0 * Math.exp(-t / tau); }

    /** Time for a charging RC to reach Vth: t = −τ·ln(1 − Vth/Vs). */
    public static double rcTimeToCharge(double vs, double vth, double tau) {
        if (vth <= 0 || vth >= vs) throw new IllegalArgumentException("Threshold must be between 0 and Vs.");
        return -tau * Math.log(1 - vth / vs);
    }

    /** Time for a discharging RC to fall from V0 to Vth: t = −τ·ln(Vth/V0). */
    public static double rcTimeToDischarge(double v0, double vth, double tau) {
        if (vth <= 0 || vth >= v0) throw new IllegalArgumentException("Threshold must be between 0 and V0.");
        return -tau * Math.log(vth / v0);
    }

    // ------------------------------------------------------------------ power supplies

    /** LM317 output: Vout = 1.25·(1 + R2/R1) + I_ADJ·R2 (I_ADJ typically 50 µA). */
    public static double lm317Vout(double r1, double r2, double iAdj) {
        requirePositive(r1, "R1");
        return 1.25 * (1 + r2 / r1) + iAdj * r2;
    }

    public static double lm317Vout(double r1, double r2) { return lm317Vout(r1, r2, 50e-6); }

    /** LM317 R2 for a target Vout, neglecting I_ADJ: R2 = R1·(Vout/1.25 − 1). */
    public static double lm317R2(double r1, double vout) {
        if (vout < 1.25) throw new IllegalArgumentException("LM317 cannot regulate below 1.25 V.");
        return r1 * (vout / 1.25 - 1);
    }

    /** Peak-to-peak ripple of a full-wave rectifier with capacitor filter: Vr ≈ I_load / (2·f·C). */
    public static double rippleFullWave(double iLoad, double fMains, double c) {
        requirePositive(fMains, "Mains frequency");
        requirePositive(c, "Capacitance");
        return iLoad / (2 * fMains * c);
    }

    /** Peak-to-peak ripple of a half-wave rectifier with capacitor filter: Vr ≈ I_load / (f·C). */
    public static double rippleHalfWave(double iLoad, double fMains, double c) {
        requirePositive(fMains, "Mains frequency");
        requirePositive(c, "Capacitance");
        return iLoad / (fMains * c);
    }

    /** Bridge rectifier peak DC output: Vdc(peak) ≈ Vpeak − 2·Vf (two diodes conduct). */
    public static double bridgePeak(double vPeak, double vf) { return vPeak - 2 * vf; }

    /** Peak of a sine given its RMS value: Vpeak = √2·Vrms. */
    public static double rmsToPeak(double vrms) { return Math.sqrt(2) * vrms; }

    /** Linear regulator output: min(Vnominal, Vin − dropout), never below 0. */
    public static double linearRegulatorOut(double vin, double vNominal, double dropout) {
        return Math.max(0, Math.min(vNominal, vin - dropout));
    }

    /** Linear regulator dissipation: P = (Vin − Vout)·I_load. */
    public static double regulatorDissipation(double vin, double vout, double iLoad) { return (vin - vout) * iLoad; }

    /** Battery runtime in hours: capacity(mAh) / load(mA) × derating (use 1.0 for ideal, ~0.8 for realistic). */
    public static double batteryLifeHours(double capacityMah, double loadMa, double derating) {
        requirePositive(loadMa, "Load current");
        return capacityMah / loadMa * derating;
    }

    /** Line regulation in % : ΔVout / Vout × 100. */
    public static double lineRegulationPercent(double deltaVout, double vout) { return deltaVout / vout * 100; }

    /** Load regulation in % : (V_noLoad − V_fullLoad) / V_fullLoad × 100. */
    public static double loadRegulationPercent(double vNoLoad, double vFullLoad) {
        return (vNoLoad - vFullLoad) / vFullLoad * 100;
    }

    // ------------------------------------------------------------------ 555 timer

    /** 555 astable frequency: f = 1.44 / ((R1 + 2·R2)·C)  (exactly 1 / (ln2·(R1 + 2R2)·C)). */
    public static double astable555Frequency(double r1, double r2, double c) {
        requirePositive(c, "Capacitance");
        return 1.0 / (Math.log(2) * (r1 + 2 * r2) * c);
    }

    /** 555 astable high time: t_H = ln2·(R1 + R2)·C. */
    public static double astable555High(double r1, double r2, double c) { return Math.log(2) * (r1 + r2) * c; }

    /** 555 astable low time: t_L = ln2·R2·C. */
    public static double astable555Low(double r2, double c) { return Math.log(2) * r2 * c; }

    /** 555 astable duty cycle (0..1): (R1 + R2) / (R1 + 2·R2) — always above 50 % without a diode. */
    public static double astable555Duty(double r1, double r2) { return (r1 + r2) / (r1 + 2 * r2); }

    /** 555 monostable pulse width: t = 1.1·R·C. */
    public static double monostable555(double r, double c) { return 1.1 * r * c; }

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

    // ------------------------------------------------------------------ clocks & crystals

    /** Effective crystal load capacitance: C_L = (C1·C2)/(C1 + C2) + C_stray. */
    public static double crystalLoadCap(double c1, double c2, double cStray) {
        return (c1 * c2) / (c1 + c2) + cStray;
    }

    /** Equal load capacitors for a crystal: C1 = C2 = 2·(C_L − C_stray). */
    public static double crystalCapsFor(double cLoad, double cStray) {
        if (cLoad <= cStray) throw new IllegalArgumentException("C_L must be larger than the stray capacitance.");
        return 2 * (cLoad - cStray);
    }

    // ------------------------------------------------------------------ 8051 timers & UART

    /** 8051 machine cycle time: 12 oscillator periods. */
    public static double mcs51MachineCycle(double fOsc) { return 12.0 / fOsc; }

    /**
     * 8051 timer reload value for a delay. Mode 1 (16-bit): 65536 − N; mode 2 (8-bit auto-reload): 256 − N;
     * mode 0 (13-bit): 8192 − N; where N = delay × fOsc / 12.
     * Example: mode 1, 1 ms, 12 MHz → N = 1000 → 64536 = 0xFC18.
     */
    public static int mcs51TimerReload(int mode, double delaySeconds, double fOsc) {
        long n = Math.round(delaySeconds * fOsc / 12.0);
        long max = switch (mode) {
            case 0 -> 8192;
            case 1 -> 65536;
            case 2, 3 -> 256;
            default -> throw new IllegalArgumentException("8051 timer mode must be 0..3");
        };
        if (n < 1 || n > max) throw new IllegalArgumentException(
                "Delay needs " + n + " machine cycles, but mode " + mode + " can count at most " + max + ".");
        return (int) (max - n);
    }

    /**
     * 8051 Timer-1 mode-2 reload for a UART baud rate: TH1 = 256 − (2^SMOD · fOsc) / (384 · baud), rounded.
     * Example: 11.0592 MHz, 9600 baud, SMOD = 0 → TH1 = 253 = 0xFD.
     */
    public static int mcs51Th1ForBaud(double fOsc, double baud, boolean smod) {
        double k = smod ? 2 : 1;
        long th1 = Math.round(256 - k * fOsc / (384 * baud));
        if (th1 < 0 || th1 > 255) throw new IllegalArgumentException("That baud rate cannot be reached with Timer 1 at this crystal.");
        return (int) th1;
    }

    /** Actual 8051 baud for a TH1 value: baud = 2^SMOD · fOsc / (384 · (256 − TH1)). */
    public static double mcs51BaudFromTh1(double fOsc, int th1, boolean smod) {
        return (smod ? 2 : 1) * fOsc / (384.0 * (256 - th1));
    }

    // ------------------------------------------------------------------ VMCU UART

    /** VMCU UART divisor: BAUD = round(f_clk / (16·baud) − 1). 16 MHz, 9600 baud → 103. */
    public static int vmcuUartDivisor(double fClk, double baud) {
        requirePositive(baud, "Baud rate");
        long d = Math.round(fClk / (16 * baud) - 1);
        if (d < 0 || d > 0xFFFF) throw new IllegalArgumentException("That baud rate cannot be reached at this clock.");
        return (int) d;
    }

    /** VMCU UART baud rate for a divisor: f_clk / (16·(BAUD + 1)). */
    public static double vmcuBaud(double fClk, int divisor) { return fClk / (16.0 * (divisor + 1)); }

    // ------------------------------------------------------------------ AVR UART

    /** AVR UBRR (normal speed, U2X = 0): UBRR = round(fOsc / (16·baud) − 1). 16 MHz, 9600 → 103. */
    public static int avrUbrr(double fOsc, double baud) {
        return (int) Math.round(fOsc / (16 * baud) - 1);
    }

    /** AVR actual baud for a UBRR: fOsc / (16·(UBRR + 1)). */
    public static double avrBaudFromUbrr(double fOsc, int ubrr) { return fOsc / (16.0 * (ubrr + 1)); }

    /** Baud error in percent: (actual − desired) / desired × 100. */
    public static double baudErrorPercent(double actual, double desired) { return (actual - desired) / desired * 100; }

    /** Bits per UART frame: 1 start + data + parity + stop bits. */
    public static int uartFrameBits(int dataBits, boolean parity, int stopBits) {
        return 1 + dataBits + (parity ? 1 : 0) + stopBits;
    }

    // ------------------------------------------------------------------ VMCU timers / PWM

    /** Timer overflow (update) period: (PSC + 1)·(ARR + 1) / f_clk. */
    public static double timerPeriod(double fClk, int psc, int arr) { return (psc + 1.0) * (arr + 1.0) / fClk; }

    /** PWM frequency: f_clk / ((PSC + 1)·(ARR + 1)). */
    public static double pwmFrequency(double fClk, int psc, int arr) { return 1.0 / timerPeriod(fClk, psc, arr); }

    /** Edge-aligned PWM duty cycle (0..1): CCR / (ARR + 1), clamped. */
    public static double pwmDuty(int ccr, int arr) {
        return Math.max(0, Math.min(1, ccr / (arr + 1.0)));
    }

    /**
     * Pick PSC and ARR (both 16-bit) for a timer period; smallest prescaler first for best resolution.
     * @return {psc, arr}
     */
    public static int[] timerPscArr(double fClk, double period) {
        double ticks = fClk * period;
        for (int psc = 0; psc <= 0xFFFF; psc++) {
            double arr = ticks / (psc + 1) - 1;
            if (arr <= 0xFFFF) {
                long a = Math.round(arr);
                if (a < 0) throw new IllegalArgumentException("Period too short for this clock.");
                return new int[]{psc, (int) a};
            }
        }
        throw new IllegalArgumentException("Period too long for a 16-bit prescaler and 16-bit auto-reload.");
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

    /** Ideal DAC output: code · Vref / 2^N. */
    public static double dacVoltage(int code, double vref, int bits) { return code * vref / (1L << bits); }

    // ------------------------------------------------------------------ sensors & actuators

    /** LM35 output: 10 mV/°C. */
    public static double lm35Voltage(double tempC) { return 0.010 * tempC; }

    /** LM35 temperature from voltage. */
    public static double lm35Temp(double volts) { return volts / 0.010; }

    /** Speed of sound used throughout EmbedLab (dry air, ~20 °C). */
    public static final double SPEED_OF_SOUND = 343.0;

    /** HC-SR04 echo pulse width in seconds for a distance in metres: t = 2·d / 343 (≈ 58.3 µs per cm). */
    public static double ultrasonicEchoTime(double distanceM) { return 2 * distanceM / SPEED_OF_SOUND; }

    /** HC-SR04 distance in metres for an echo pulse width: d = t·343 / 2. */
    public static double ultrasonicDistance(double echoSeconds) { return echoSeconds * SPEED_OF_SOUND / 2; }

    /** Servo pulse width in seconds for an angle 0..180° (1 ms → 0°, 2 ms → 180°). */
    public static double servoPulse(double angleDeg) {
        double a = Math.max(0, Math.min(180, angleDeg));
        return 1e-3 + a / 180.0 * 1e-3;
    }

    /** Servo angle for a pulse width (clamped to 0..180°). */
    public static double servoAngle(double pulseSeconds) {
        double a = (pulseSeconds - 1e-3) / 1e-3 * 180.0;
        return Math.max(0, Math.min(180, a));
    }

    /** NTC thermistor β model: R(T) = R0·e^(β(1/T − 1/T0)), temperatures in °C. */
    public static double ntcResistance(double r0, double beta, double t0C, double tC) {
        double t = tC + 273.15, t0 = t0C + 273.15;
        return r0 * Math.exp(beta * (1 / t - 1 / t0));
    }

    /** NTC temperature (°C) from resistance: 1/T = 1/T0 + ln(R/R0)/β. */
    public static double ntcTemperature(double r0, double beta, double t0C, double r) {
        double t0 = t0C + 273.15;
        return 1.0 / (1.0 / t0 + Math.log(r / r0) / beta) - 273.15;
    }

    /** LDR power-law model: R = R10·(lux/10)^(−γ), R10 = resistance at 10 lux. */
    public static double ldrResistance(double r10, double gamma, double lux) {
        double l = Math.max(0.01, lux);
        return r10 * Math.pow(l / 10.0, -gamma);
    }

    /** NPN switch base resistor: R_B = (V_drive − V_BE) / (I_C / β_forced). Use β_forced ≈ 10–20 for hard saturation. */
    public static double baseResistor(double vDrive, double vbe, double ic, double betaForced) {
        requirePositive(ic, "Collector current");
        return (vDrive - vbe) / (ic / betaForced);
    }

    /** DC motor speed with the simple linear model RPM = RPM_rated · Vavg / V_rated (clamped ≥ 0). */
    public static double motorRpm(double vAvg, double vRated, double rpmRated) {
        return Math.max(0, rpmRated * vAvg / vRated);
    }

    /** Average voltage of a PWM signal: duty · V_high. */
    public static double pwmAverage(double duty, double vHigh) { return duty * vHigh; }

    // ------------------------------------------------------------------ real-time

    /** Liu &amp; Layland rate-monotonic utilisation bound: n·(2^(1/n) − 1). */
    public static double rmsBound(int n) {
        if (n <= 0) throw new IllegalArgumentException("n must be ≥ 1");
        return n * (Math.pow(2, 1.0 / n) - 1);
    }

    /** CPU utilisation Σ Ci/Ti. */
    public static double utilisation(double[] c, double[] t) {
        double u = 0;
        for (int i = 0; i < c.length; i++) u += c[i] / t[i];
        return u;
    }

    // ------------------------------------------------------------------ helpers

    private static void requirePositive(double v, String what) {
        if (!(v > 0)) throw new IllegalArgumentException(what + " must be greater than zero.");
    }
}
