package com.embedlab.circuit.erc;

import com.embedlab.circuit.api.ComponentDefinition;
import com.embedlab.circuit.api.PinDef;
import com.embedlab.circuit.erc.Erc.Issue;
import com.embedlab.circuit.erc.Erc.Severity;
import com.embedlab.circuit.model.Schematic;
import com.embedlab.circuit.model.Schematic.PlacedComponent;
import com.embedlab.circuit.netlist.Netlist;
import com.embedlab.circuit.netlist.Netlist.PinRef;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** ERC rules for the 25CS211 boards and parts: I2C pull-ups, 3.3 V / 5 V bus sharing, input-only pins, flyback diodes. */
final class LabRules {
    private LabRules() {}

    static final String ESP32 = "ESP32_DEVKIT", UNO = "ARDUINO_UNO";
    private static final Set<String> I2C_SENSORS = Set.of("BMP280", "SHT31");
    private static final Set<String> INPUT_ONLY = Set.of("GPIO34", "GPIO35", "GPIO36", "GPIO39");

    static List<Issue> check(Schematic s, Map<String, PlacedComponent> comps, Map<String, ComponentDefinition> defs, Netlist nl) {
        List<Issue> out = new ArrayList<>();
        for (Netlist.Net net : nl.nets()) {
            List<PinRef> pins = net.pins();
            int boardI2c = 0, sensorI2c = 0;
            boolean esp = false, uno = false, unoI2c = false, espI2c = false;
            PinRef inputOnly = null;
            String line = null;
            for (PinRef r : pins) {
                PlacedComponent c = comps.get(r.componentId());
                if (c == null) continue;
                switch (c.type) {
                    case ESP32 -> {
                        if (r.pin().startsWith("GPIO")) esp = true;
                        if (r.pin().equals("GPIO21") || r.pin().equals("GPIO22")) { boardI2c++; espI2c = true; line = r.pin().equals("GPIO21") ? "SDA" : "SCL"; }
                        if (INPUT_ONLY.contains(r.pin())) inputOnly = r;
                    }
                    case UNO -> {
                        if (r.pin().matches("[DA]\\d+")) uno = true;
                        if (r.pin().equals("A4") || r.pin().equals("A5")) { boardI2c++; unoI2c = true; line = r.pin().equals("A4") ? "SDA" : "SCL"; }
                    }
                    default -> {
                        if (I2C_SENSORS.contains(c.type) && (r.pin().equals("SDA") || r.pin().equals("SCL"))) { sensorI2c++; line = r.pin(); }
                    }
                }
            }
            boolean i2cBus = sensorI2c > 0 || boardI2c >= 2;
            if (i2cBus && !hasPullUp(net, comps, defs, nl)) {
                PinRef first = pins.get(0);
                out.add(new Issue(Severity.WARNING, first.componentId(), first.pin(),
                        "I2C " + (line == null ? "line" : line) + " (" + describe(pins) + ") has no pull-up resistor.",
                        "I2C lines are open-drain: fit a 4.7 kΩ resistor from " + (line == null ? "the line" : line)
                                + " to 3.3 V. Without it the bus never returns HIGH and every transfer is NACKed (Wire.endTransmission() returns 2 or 4)."));
            }
            if (esp && uno) {
                PinRef first = pins.get(0);
                boolean bus = espI2c && unoI2c;
                out.add(new Issue(Severity.WARNING, first.componentId(), first.pin(),
                        (bus ? "I2C " + line + " connects the 3.3 V ESP32 and the 5 V Arduino Uno" : "A net connects a 3.3 V ESP32 pin and a 5 V Arduino Uno pin")
                                + " (" + describe(pins) + ").",
                        bus ? "The Uno's Wire library switches on internal pull-ups to 5 V, so the bus may be pulled above 3.6 V (the ESP32's limit). "
                                + "Use a bidirectional level shifter (e.g. BSS138 module) between the two buses."
                                : "A HIGH from the Uno is 5 V — above the ESP32's 3.6 V maximum. Use a level shifter or a resistor divider."));
            }
            if (inputOnly != null && drivesLoad(net, comps, defs, nl)) {
                out.add(new Issue(Severity.WARNING, inputOnly.componentId(), inputOnly.pin(),
                        inputOnly + " is used to drive a load, but GPIO34–39 of the ESP32 are input-only.",
                        "They have no output driver (and no pull-ups). Move the LED / transistor to an output-capable pin such as GPIO25, 26 or 27."));
            }
        }
        // inductive loads switched by a transistor need a flyback diode
        for (PlacedComponent c : s.components) {
            if (!c.type.equals("DC_MOTOR") && !c.type.equals("DC_PUMP")) continue;
            int plus = nl.netOf(c.id, "+"), minus = nl.netOf(c.id, "-");
            if (plus < 0 || minus < 0 || !switched(nl.net(minus), comps)) continue;
            boolean diode = false;
            for (PlacedComponent d : s.components)
                if (d.type.equals("DIODE") && nl.netOf(d.id, "K") == plus && nl.netOf(d.id, "A") == minus) diode = true;
            if (!diode) out.add(new Issue(Severity.WARNING, c.id, null,
                    (c.type.equals("DC_PUMP") ? "Pump " : "Motor ") + c.id + " is switched by a transistor but has no flyback diode.",
                    "Switching an inductive load off produces a voltage spike that can destroy the MOSFET. Fit a 1N4007 across it: "
                            + "cathode (band) to +, anode to −."));
        }
        return out;
    }

    private static boolean switched(Netlist.Net net, Map<String, PlacedComponent> comps) {
        for (PinRef r : net.pins()) {
            PlacedComponent c = comps.get(r.componentId());
            if (c == null) continue;
            if ((c.type.equals("MOSFET_N") && r.pin().equals("D")) || (c.type.equals("NPN") && r.pin().equals("C"))) return true;
        }
        return false;
    }

    /** A resistor from this net to a net that carries a supply. */
    private static boolean hasPullUp(Netlist.Net net, Map<String, PlacedComponent> comps, Map<String, ComponentDefinition> defs, Netlist nl) {
        for (PinRef r : net.pins()) {
            PlacedComponent c = comps.get(r.componentId());
            if (c == null || !c.type.equals("RESISTOR")) continue;
            int other = nl.netOf(c.id, r.pin().equals("1") ? "2" : "1");
            if (other >= 0 && isSupply(nl.net(other), comps, defs)) return true;
        }
        return false;
    }

    private static boolean isSupply(Netlist.Net net, Map<String, PlacedComponent> comps, Map<String, ComponentDefinition> defs) {
        for (PinRef r : net.pins()) {
            ComponentDefinition d = defs.get(r.componentId());
            if (d == null) continue;
            for (PinDef p : d.pins(comps.get(r.componentId())))
                if (p.name().equals(r.pin()) && p.kind() == PinDef.Kind.POWER_OUT) return true;
        }
        return false;
    }

    /** The net (directly or through one resistor) reaches an LED, a transistor control input, a buzzer or a relay coil. */
    private static boolean drivesLoad(Netlist.Net net, Map<String, PlacedComponent> comps, Map<String, ComponentDefinition> defs, Netlist nl) {
        if (hasLoadPin(net, comps)) return true;
        for (PinRef r : net.pins()) {
            PlacedComponent c = comps.get(r.componentId());
            if (c == null || !c.type.equals("RESISTOR")) continue;
            int other = nl.netOf(c.id, r.pin().equals("1") ? "2" : "1");
            if (other >= 0 && hasLoadPin(nl.net(other), comps)) return true;
        }
        return false;
    }

    private static boolean hasLoadPin(Netlist.Net net, Map<String, PlacedComponent> comps) {
        for (PinRef r : net.pins()) {
            PlacedComponent c = comps.get(r.componentId());
            if (c == null) continue;
            switch (c.type) {
                case "LED", "LED_BANK4" -> { if (r.pin().startsWith("A")) return true; }
                case "MOSFET_N" -> { if (r.pin().equals("G")) return true; }
                case "NPN" -> { if (r.pin().equals("B")) return true; }
                case "BUZZER", "RELAY" -> { return true; }
                default -> { }
            }
        }
        return false;
    }

    private static String describe(List<PinRef> pins) {
        List<String> s = new ArrayList<>();
        for (PinRef r : pins) if (s.size() < 4) s.add(r.toString());
        return String.join(", ", s) + (pins.size() > 4 ? ", …" : "");
    }
}
