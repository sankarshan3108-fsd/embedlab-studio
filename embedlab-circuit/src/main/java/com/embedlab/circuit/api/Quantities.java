package com.embedlab.circuit.api;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Turns readouts such as "8.67 mA", "4.57 V", "4570 rpm (clockwise)" into plottable {@link ComponentModel.Quantity}s. */
public final class Quantities {
    private Quantities() {}

    private static final Pattern NUM = Pattern.compile("^\\s*(-?\\d+(?:\\.\\d+)?(?:[eE][-+]?\\d+)?)\\s*([pnuµmkMG]?)(rpm|Hz|°C|°|V|A|W|Ω|%|s|F)(?![A-Za-z])(.*)$");

    public static List<ComponentModel.Quantity> fromReadouts(List<ComponentModel.Readout> readouts) {
        List<ComponentModel.Quantity> out = new ArrayList<>();
        for (ComponentModel.Readout r : readouts) {
            ComponentModel.Quantity q = parse(r.label(), r.value());
            if (q != null) out.add(q);
        }
        return out;
    }

    /** Null when the text does not start with a number and a known unit. */
    public static ComponentModel.Quantity parse(String label, String value) {
        if (value == null) return null;
        Matcher m = NUM.matcher(value.replace('−', '-'));
        if (!m.find()) return null;
        double v = Double.parseDouble(m.group(1));
        String unit = m.group(3);
        if (unit.equals("°C") || unit.equals("°") || unit.equals("%") || unit.equals("rpm")) {
            if (!m.group(2).isEmpty()) return null;           // "5 m°" is not a thing — treat as non-numeric
        } else {
            v *= switch (m.group(2)) {
                case "p" -> 1e-12; case "n" -> 1e-9; case "u", "µ" -> 1e-6; case "m" -> 1e-3;
                case "k" -> 1e3; case "M" -> 1e6; case "G" -> 1e9; default -> 1;
            };
        }
        String rest = m.group(4) == null ? "" : m.group(4);
        if (unit.equals("rpm") && rest.contains("anticlockwise")) v = -v;
        String name = label == null || label.isBlank() ? switch (unit) {
            case "A" -> "Current"; case "V" -> "Voltage"; case "W" -> "Power"; case "Ω" -> "Resistance";
            case "Hz" -> "Frequency"; case "rpm" -> "Speed"; case "°C" -> "Temperature"; case "°" -> "Angle"; default -> "Value";
        } : label;
        return new ComponentModel.Quantity(name, unit, v);
    }
}
