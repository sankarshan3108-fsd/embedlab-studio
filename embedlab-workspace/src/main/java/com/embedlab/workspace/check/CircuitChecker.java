package com.embedlab.workspace.check;

import com.embedlab.circuit.api.ComponentDefinition;
import com.embedlab.circuit.api.PinDef;
import com.embedlab.circuit.model.Schematic;
import com.embedlab.circuit.model.Schematic.PlacedComponent;
import com.embedlab.circuit.netlist.Netlist;
import com.embedlab.circuit.netlist.NetlistBuilder;
import com.embedlab.circuit.registry.ComponentRegistry;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * "Check my circuit": compares the student's schematic with an experiment's reference connections. Tolerant of layout,
 * part names, wire routing, net labels and of where a series resistor sits; reports what is missing or wrong in plain
 * words. It never changes the circuit.
 * <p>
 * Endpoints: {@code ESP32.GPIO25}, {@code UNO.A4}, {@code LPC2148.P0.8}, {@code FPGA.IO0}, {@code ARM7.P0.10} for boards;
 * {@code TYPE.pin} for parts ({@code MOSFET_N.G}, {@code DC_PUMP.-}, {@code DIODE.K}); and the special nets {@code GND},
 * {@code 3V3}, {@code 5V} (a 5 V rail or board pin) and {@code VSUPPLY} (the + of a bench supply or battery).
 */
public final class CircuitChecker {

    public record Part(String type, int count, String name) {}
    /** {@code via} = "R": joined through a resistor in either orientation. */
    public record Connection(String from, String to, String via, String note) {}
    public record Finding(boolean ok, String text) {}

    public record Report(List<Finding> findings) {
        public boolean passed() { return findings.stream().allMatch(Finding::ok); }
        public long problems() { return findings.stream().filter(f -> !f.ok()).count(); }
    }

    private static final Map<String, String> BOARDS = Map.of("ESP32", "ESP32_DEVKIT", "UNO", "ARDUINO_UNO", "LPC2148", "LPC2148",
            "FPGA", "FPGA_BOARD", "ARM7", "ARM7_CORE");

    private final Schematic s;
    private final ComponentRegistry reg;
    private final Netlist nl;

    public CircuitChecker(Schematic s, ComponentRegistry reg) {
        this.s = s;
        this.reg = reg;
        this.nl = NetlistBuilder.build(s, reg);
    }

    public Report check(List<Part> parts, List<Connection> connections) {
        List<Finding> out = new ArrayList<>();
        for (Part p : parts) {
            long have = s.components.stream().filter(c -> c.type.equals(p.type())).count();
            if (have >= p.count()) out.add(new Finding(true, p.name() + (p.count() > 1 ? " ×" + p.count() : "") + " placed."));
            else out.add(new Finding(false, have == 0 ? "Missing: " + p.name() + " — add it from the parts palette."
                    : "Only " + have + " of " + p.count() + " × " + p.name() + " placed."));
        }
        for (Connection c : connections) {
            String what = c.note() == null || c.note().isBlank() ? describe(c.from()) + " ↔ " + describe(c.to()) : c.note();
            Result r = connected(c);
            out.add(switch (r) {
                case OK -> new Finding(true, what + " ✓");
                case NO_PART -> new Finding(false, what + " — " + missingPart(c) + " is not in the circuit yet.");
                case DIRECT_NOT_VIA -> new Finding(false, what + " — connected directly, but the reference has a resistor in between.");
                case NOT_CONNECTED -> new Finding(false, what + " — not connected. Wire " + describe(c.from()) + " to " + describe(c.to())
                        + ("R".equalsIgnoreCase(c.via()) ? " through a resistor." : "."));
            });
        }
        return new Report(out);
    }

    private enum Result { OK, NO_PART, NOT_CONNECTED, DIRECT_NOT_VIA }

    private Result connected(Connection c) {
        // a rail (GND, 3V3 …) must be reached through another part, not through the endpoint part's own pins
        Set<Integer> a = nets(c.from(), typeOf(c.to())), b = nets(c.to(), typeOf(c.from()));
        if (a == null || b == null) return Result.NO_PART;
        boolean via = "R".equalsIgnoreCase(c.via());
        if (!via) {
            for (int n : a) if (b.contains(n)) return Result.OK;
            return Result.NOT_CONNECTED;
        }
        for (PlacedComponent r : s.components) {
            if (!r.type.equals("RESISTOR") && !r.type.equals("POTENTIOMETER")) continue;
            int n1 = nl.netOf(r.id, r.type.equals("RESISTOR") ? "1" : "A"), n2 = nl.netOf(r.id, r.type.equals("RESISTOR") ? "2" : "B");
            if ((a.contains(n1) && b.contains(n2)) || (a.contains(n2) && b.contains(n1))) return Result.OK;
        }
        for (int n : a) if (b.contains(n)) return Result.DIRECT_NOT_VIA;
        return Result.NOT_CONNECTED;
    }

    /** All nets an endpoint can stand for (several parts of one type → any of them), or null if no such part exists. */
    private Set<Integer> nets(String endpoint) { return nets(endpoint, null); }

    private static String typeOf(String endpoint) {
        int dot = endpoint.indexOf('.');
        return dot < 0 ? null : BOARDS.getOrDefault(endpoint.substring(0, dot).toUpperCase(Locale.ROOT), endpoint.substring(0, dot));
    }

    private Set<Integer> nets(String endpoint, String excludeType) {
        Set<Integer> out = new HashSet<>();
        String e = endpoint.trim();
        switch (e.toUpperCase(Locale.ROOT)) {
            case "GND" -> {
                for (PlacedComponent c : s.components) if (!c.type.equals(excludeType)) for (PinDef p : pins(c))
                    if (p.kind() == PinDef.Kind.GROUND || (c.type.equals("DC_SUPPLY") && p.name().equals("-")) || (c.type.equals("BATTERY") && p.name().equals("-")))
                        add(out, c, p.name());
                return out.isEmpty() ? null : out;
            }
            case "3V3", "5V" -> {
                double v = e.equalsIgnoreCase("3V3") ? 3.3 : 5.0;
                for (PlacedComponent c : s.components) if (!c.type.equals(excludeType)) for (PinDef p : pins(c)) {
                    ComponentDefinition d = reg.get(c.type);
                    double nv = d.nominalVoltage(c, p.name());
                    if (!Double.isNaN(nv) && Math.abs(nv - v) < 0.2) add(out, c, p.name());
                    if (c.type.equals("DC_SUPPLY") && p.name().equals("+") && Math.abs(num(c.props.get("voltage"), 5) - v) < 0.2) add(out, c, p.name());
                }
                return out.isEmpty() ? null : out;
            }
            case "VSUPPLY" -> {
                for (PlacedComponent c : s.components)
                    if ((c.type.equals("DC_SUPPLY") || c.type.equals("BATTERY")) && hasPin(c, "+")) add(out, c, "+");
                    else if (c.type.equals("VCC")) add(out, c, "V");
                for (PlacedComponent c : s.components) for (PinDef p : pins(c)) if (p.name().equals("VIN") || p.name().equals("5V")) add(out, c, p.name());
                return out.isEmpty() ? null : out;
            }
            default -> { }
        }
        int dot = e.indexOf('.');
        if (dot < 0) return null;
        String type = e.substring(0, dot), pin = e.substring(dot + 1);
        type = BOARDS.getOrDefault(type.toUpperCase(Locale.ROOT), type);
        boolean any = false;
        for (PlacedComponent c : s.components) {
            if (!c.type.equals(type)) continue;
            any = true;
            add(out, c, pin);
        }
        return any ? out : null;
    }

    private List<PinDef> pins(PlacedComponent c) {
        ComponentDefinition d = reg.find(c.type).orElse(null);
        return d == null ? List.of() : d.pins(c);
    }

    private boolean hasPin(PlacedComponent c, String pin) { return pins(c).stream().anyMatch(p -> p.name().equals(pin)); }

    private void add(Set<Integer> out, PlacedComponent c, String pin) {
        int n = nl.netOf(c.id, pin);
        if (n >= 0) out.add(n);
    }

    private static double num(String s, double def) {
        try { return s == null ? def : Double.parseDouble(s.replaceAll("[^0-9.]", "")); } catch (NumberFormatException e) { return def; }
    }

    private String missingPart(Connection c) {
        for (String e : new String[]{c.from(), c.to()}) if (nets(e) == null) return describe(e).replaceAll(" \\(.*\\)", "");
        return "a part";
    }

    private static final Map<String, String> NAMES = new LinkedHashMap<>();
    static {
        NAMES.put("ESP32", "the ESP32"); NAMES.put("UNO", "the Uno"); NAMES.put("LPC2148", "the LPC2148"); NAMES.put("FPGA", "the FPGA board");
        NAMES.put("ARM7", "the ARM7 board"); NAMES.put("MOSFET_N", "the MOSFET"); NAMES.put("NPN", "the transistor"); NAMES.put("DC_PUMP", "the pump");
        NAMES.put("DIODE", "the diode"); NAMES.put("LED", "the LED"); NAMES.put("SOIL_MOISTURE", "the soil sensor"); NAMES.put("TMP36", "the TMP36");
        NAMES.put("LM35", "the LM35"); NAMES.put("BMP280", "the BMP280"); NAMES.put("SHT31", "the SHT31"); NAMES.put("PUSH_BUTTON", "the push-button");
        NAMES.put("POTENTIOMETER", "the potentiometer"); NAMES.put("VIBRATION", "the vibration sensor"); NAMES.put("BUZZER", "the buzzer");
        NAMES.put("PULSE_GEN", "the pulse generator"); NAMES.put("SWITCH_ARRAY4", "the switch array"); NAMES.put("LED_BANK4", "the LED bank");
        NAMES.put("DC_SUPPLY", "the bench supply"); NAMES.put("BATTERY", "the battery");
    }

    static String describe(String endpoint) {
        String e = endpoint.trim();
        switch (e.toUpperCase(Locale.ROOT)) {
            case "GND": return "GND";
            case "3V3": return "3.3 V";
            case "5V": return "5 V";
            case "VSUPPLY": return "the supply +";
            default:
        }
        int dot = e.indexOf('.');
        if (dot < 0) return e;
        String t = e.substring(0, dot), pin = e.substring(dot + 1);
        String name = NAMES.getOrDefault(t.toUpperCase(Locale.ROOT), t.toLowerCase(Locale.ROOT).replace('_', ' '));
        return name + " (" + pin + ")";
    }
}
