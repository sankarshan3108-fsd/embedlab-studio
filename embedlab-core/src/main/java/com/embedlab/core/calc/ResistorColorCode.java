package com.embedlab.core.calc;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** Resistor colour code (4-band and 5-band, IEC 60062). */
public final class ResistorColorCode {
    private ResistorColorCode() {}

    public enum Band {
        BLACK(0, 1, Double.NaN, "#000000"),
        BROWN(1, 10, 1.0, "#7B3F00"),
        RED(2, 100, 2.0, "#D32F2F"),
        ORANGE(3, 1e3, Double.NaN, "#F57C00"),
        YELLOW(4, 1e4, Double.NaN, "#FBC02D"),
        GREEN(5, 1e5, 0.5, "#388E3C"),
        BLUE(6, 1e6, 0.25, "#1976D2"),
        VIOLET(7, 1e7, 0.1, "#7B1FA2"),
        GREY(8, 1e8, 0.05, "#9E9E9E"),
        WHITE(9, 1e9, Double.NaN, "#FFFFFF"),
        GOLD(-1, 0.1, 5.0, "#CFB53B"),
        SILVER(-1, 0.01, 10.0, "#C0C0C0");

        public final int digit;
        public final double multiplier;
        public final double tolerancePercent;
        public final String hex;

        Band(int digit, double multiplier, double tol, String hex) {
            this.digit = digit; this.multiplier = multiplier; this.tolerancePercent = tol; this.hex = hex;
        }

        public String label() { return name().charAt(0) + name().substring(1).toLowerCase(Locale.ROOT); }
    }

    public record Decoded(double ohms, double tolerancePercent) {}

    /** Decode digit bands + multiplier + tolerance (tolerance band may be null for ±20 %). */
    public static Decoded decode(List<Band> digits, Band multiplier, Band tolerance) {
        if (digits.size() < 2 || digits.size() > 3) throw new IllegalArgumentException("Use 2 or 3 digit bands.");
        int value = 0;
        for (Band b : digits) {
            if (b.digit < 0) throw new IllegalArgumentException(b.label() + " is not a digit colour.");
            value = value * 10 + b.digit;
        }
        double tol = tolerance == null ? 20.0 : tolerance.tolerancePercent;
        if (Double.isNaN(tol)) throw new IllegalArgumentException(tolerance.label() + " is not a tolerance colour.");
        return new Decoded(value * multiplier.multiplier, tol);
    }

    /** Encode a value into digit bands + multiplier (4-band uses 2 digits, 5-band uses 3). */
    public static List<Band> encode(double ohms, int digitBands) {
        if (ohms <= 0) throw new IllegalArgumentException("Resistance must be positive.");
        int exp = (int) Math.floor(Math.log10(ohms)) - (digitBands - 1);
        long sig = Math.round(ohms / Math.pow(10, exp));
        if (sig >= Math.pow(10, digitBands)) { sig /= 10; exp++; }
        Band mult = switch (exp) {
            case -2 -> Band.SILVER;
            case -1 -> Band.GOLD;
            default -> {
                if (exp < -2 || exp > 9) throw new IllegalArgumentException("Value out of colour-code range.");
                yield Band.values()[exp];
            }
        };
        List<Band> out = new ArrayList<>();
        String s = String.format("%0" + digitBands + "d", sig);
        for (char c : s.toCharArray()) out.add(Band.values()[c - '0']);
        out.add(mult);
        return out;
    }
}
