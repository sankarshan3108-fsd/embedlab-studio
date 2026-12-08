package com.embedlab.core;

/**
 * Worst-case input/output thresholds for common logic families (datasheet guaranteed values, volts).
 * These values are pinned by {@code LogicFamilyThresholdsTest}; course content quotes the same numbers.
 */
public enum LogicFamily {
    /**
     * Typical 3.3 V MCU CMOS input: VIL = 0.3·VDD, VIH = 0.7·VDD; VOL = 0.4 V and VOH = VDD − 0.4 V at a few mA.
     * (JEDEC LVTTL/LVCMOS 3.3 V inputs instead use VIH = 2.0 V, VIL = 0.8 V — check the part's datasheet.)
     */
    CMOS_3V3("3.3 V CMOS (typical MCU)", 3.3, 0.99, 2.31, 0.4, 2.9),
    /** 74HC at VCC = 5 V: VIL = 1.5 V, VIH = 3.5 V; VOL = 0.1 V, VOH = 4.4 V (at 20 µA, VCC = 4.5 V). */
    CMOS_5V("5 V CMOS (74HC)", 5.0, 1.5, 3.5, 0.1, 4.4),
    /** Standard 74-series TTL: VIL = 0.8 V, VIH = 2.0 V, VOL = 0.4 V (IOL = 16 mA), VOH = 2.4 V (IOH = −0.4 mA). */
    TTL_74("5 V TTL (standard 74)", 5.0, 0.8, 2.0, 0.4, 2.4),
    /** 74LS TTL: VIL = 0.8 V, VIH = 2.0 V, VOL = 0.5 V (IOL = 8 mA), VOH = 2.7 V (IOH = −0.4 mA). */
    TTL_74LS("5 V TTL (74LS)", 5.0, 0.8, 2.0, 0.5, 2.7);

    private final String label;
    private final double vcc, vil, vih, vol, voh;

    LogicFamily(String label, double vcc, double vil, double vih, double vol, double voh) {
        this.label = label; this.vcc = vcc; this.vil = vil; this.vih = vih; this.vol = vol; this.voh = voh;
    }

    public String label() { return label; }
    public double vcc() { return vcc; }
    /** VIL(max): highest input voltage guaranteed to be read as LOW. */
    public double vil() { return vil; }
    /** VIH(min): lowest input voltage guaranteed to be read as HIGH. */
    public double vih() { return vih; }
    /** VOL(max): worst-case LOW output voltage. */
    public double vol() { return vol; }
    /** VOH(min): worst-case HIGH output voltage. */
    public double voh() { return voh; }

    /** Noise margin high: VOH(min) − VIH(min). */
    public double noiseMarginHigh() { return voh - vih; }
    /** Noise margin low: VIL(max) − VOL(max). */
    public double noiseMarginLow() { return vil - vol; }

    /** Interpret an input voltage: ≤ VIL is LOW, ≥ VIH is HIGH, in between is X (undefined). */
    public LogicLevel classify(double v) {
        if (Double.isNaN(v)) return LogicLevel.Z;
        if (v <= vil) return LogicLevel.LOW;
        if (v >= vih) return LogicLevel.HIGH;
        return LogicLevel.X;
    }

    public static LogicFamily forSupply(double vdd) {
        return vdd < 4.0 ? CMOS_3V3 : CMOS_5V;
    }

    @Override public String toString() { return label; }
}
