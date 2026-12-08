package com.embedlab.core;

import java.util.Locale;

/** SI-prefix formatting and parsing ("4.7k", "4k7", "100n", "2M2"). */
public final class Units {
    private Units() {}

    private static final String[] PREFIX = {"p", "n", "µ", "m", "", "k", "M", "G"};

    /** Format a value with an engineering prefix, e.g. format(4700, "Ω") = "4.7 kΩ". */
    public static String format(double v, String unit) {
        if (Double.isNaN(v)) return "—";
        if (Double.isInfinite(v)) return (v > 0 ? "∞ " : "-∞ ") + unit;
        if (v == 0) return "0 " + unit;
        double a = Math.abs(v);
        int idx = 4;
        while (a >= 999.5 && idx < PREFIX.length - 1) { a /= 1000; idx++; }
        while (a < 1 && idx > 0) { a *= 1000; idx--; }
        String num = a >= 100 ? String.format(Locale.ROOT, "%.0f", a)
                : a >= 10 ? String.format(Locale.ROOT, "%.1f", a)
                : String.format(Locale.ROOT, "%.2f", a);
        num = stripZeros(num);
        return (v < 0 ? "-" : "") + num + " " + PREFIX[idx] + unit;
    }

    private static String stripZeros(String s) {
        if (!s.contains(".")) return s;
        s = s.replaceAll("0+$", "");
        return s.endsWith(".") ? s.substring(0, s.length() - 1) : s;
    }

    /**
     * Parse an engineering value. Accepts "4.7k", "4k7", "100n", "10u", "2.2M", "1e-6", "470",
     * optionally followed by a unit ("4.7kΩ", "100nF", "5V").
     * @throws NumberFormatException with a friendly message if the text is not a value
     */
    public static double parse(String text) {
        if (text == null) throw new NumberFormatException("Empty value");
        String s = text.trim().replace(" ", "").replace("Ω", "").replace("Ω", "")
                .replace("ohm", "").replace("Ohm", "");
        if (s.isEmpty()) throw new NumberFormatException("Empty value");
        try {
            return Double.parseDouble(s);
        } catch (NumberFormatException ignored) { /* try prefixes */ }
        s = s.replaceAll("(Hz|F|H|V|A|s|W)$", "");
        if (s.isEmpty()) throw new NumberFormatException("'" + text + "' has no number");
        for (int i = 1; i < s.length(); i++) {
            double mul = multiplier(s.charAt(i));
            if (Double.isNaN(mul)) continue;
            String head = s.substring(0, i);
            String tail = s.substring(i + 1);
            try {
                if (tail.isEmpty()) return Double.parseDouble(head) * mul;
                if (!head.contains(".") && tail.matches("\\d+")) return Double.parseDouble(head + "." + tail) * mul;
            } catch (NumberFormatException e) {
                break;
            }
            break;
        }
        try {
            return Double.parseDouble(s);
        } catch (NumberFormatException e) {
            throw new NumberFormatException("'" + text + "' is not a valid value. Use numbers like 470, 4.7k, 100n or 2.2M.");
        }
    }

    private static double multiplier(char c) {
        return switch (c) {
            case 'p' -> 1e-12;
            case 'n' -> 1e-9;
            case 'u', 'µ', 'μ' -> 1e-6;
            case 'm' -> 1e-3;
            case 'k', 'K' -> 1e3;
            case 'M' -> 1e6;
            case 'G' -> 1e9;
            case 'R', 'r' -> 1.0;
            default -> Double.NaN;
        };
    }

    /** Parse, returning {@code fallback} instead of throwing. */
    public static double parseOr(String text, double fallback) {
        try {
            return parse(text);
        } catch (NumberFormatException e) {
            return fallback;
        }
    }
}
