package com.embedlab.workspace.export;

import com.embedlab.circuit.model.Schematic.PlacedComponent;
import com.embedlab.circuit.netlist.Netlist;
import com.embedlab.circuit.netlist.NetlistBuilder;
import com.embedlab.circuit.registry.ComponentRegistry;
import com.embedlab.workspace.model.Practical;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Exports an ESP32 / Arduino Uno practical as a Wokwi project: sketch.ino (the board's active program), diagram.json
 * (supported parts with Wokwi pin names and the wiring), libraries.txt and a README listing substituted and unsupported
 * parts. Wokwi (wokwi.com) is the browser simulator the 25CS211 manual recommends for Modules I, II and V.
 */
public final class WokwiExport {

    /** Files to write (name → content) and what happened to each part. */
    public record Result(Map<String, String> files, List<String> mapped, List<String> substituted, List<String> unsupported) {}

    private record Part(String id, String type, Map<String, String> attrs, Map<String, String> pins, String note) {}

    private final Practical p;
    private final ComponentRegistry reg;
    private final Map<String, Part> parts = new LinkedHashMap<>();
    private final List<String> mapped = new ArrayList<>(), substituted = new ArrayList<>(), unsupported = new ArrayList<>();
    private String mainBoardId;

    private WokwiExport(Practical p, ComponentRegistry reg) { this.p = p; this.reg = reg; }

    public static boolean supports(Practical p) {
        return p.schematic.components.stream().anyMatch(c -> c.type.equals("ESP32_DEVKIT") || c.type.equals("ARDUINO_UNO"));
    }

    public static Result export(Practical p, ComponentRegistry reg) {
        WokwiExport w = new WokwiExport(p, reg);
        return w.run();
    }

    // ================================================================== part mapping

    private static String espPin(String pin) {
        if (pin.startsWith("GPIO")) {
            int n = Integer.parseInt(pin.substring(4));
            return switch (n) { case 36 -> "VP"; case 39 -> "VN"; case 1 -> "TX0"; case 3 -> "RX0"; case 17 -> "TX2"; case 16 -> "RX2"; default -> "D" + n; };
        }
        return switch (pin) { case "GND" -> "GND.1"; case "GND2" -> "GND.2"; default -> pin; };
    }

    private static String unoPin(String pin) {
        if (pin.matches("D\\d+")) return pin.substring(1);
        return switch (pin) { case "3V3" -> "3.3V"; case "GND" -> "GND.1"; case "GND2" -> "GND.2"; default -> pin; };
    }

    private void map(PlacedComponent c) {
        String id = c.id.toLowerCase(Locale.ROOT);
        Map<String, String> a = new LinkedHashMap<>(), pins = new LinkedHashMap<>();
        switch (c.type) {
            case "ESP32_DEVKIT" -> {
                for (String pin : pinNames(c)) pins.put(pin, espPin(pin));
                add(c, "wokwi-esp32-devkit-v1", a, pins, "");
            }
            case "ARDUINO_UNO" -> {
                for (String pin : pinNames(c)) pins.put(pin, unoPin(pin));
                add(c, "wokwi-arduino-uno", a, pins, "");
            }
            case "LED" -> {
                a.put("color", c.props.getOrDefault("color", "red").toLowerCase(Locale.ROOT));
                pins.put("A", "A");
                pins.put("K", "C");
                add(c, "wokwi-led", a, pins, "");
            }
            case "RESISTOR" -> {
                a.put("value", ohms(c.props.getOrDefault("resistance", "1k")));
                pins.put("1", "1");
                pins.put("2", "2");
                add(c, "wokwi-resistor", a, pins, "");
            }
            case "PUSH_BUTTON" -> {
                a.put("color", "green");
                pins.put("1", "1.l");
                pins.put("2", "2.l");
                add(c, "wokwi-pushbutton", a, pins, "");
            }
            case "POTENTIOMETER" -> {
                pins.put("A", "GND");
                pins.put("B", "VCC");
                pins.put("W", "SIG");
                add(c, "wokwi-potentiometer", a, pins, "");
            }
            case "BUZZER" -> {
                pins.put("+", "2");
                pins.put("-", "1");
                add(c, "wokwi-buzzer", a, pins, "");
            }
            case "SWITCH_ARRAY4" -> {
                for (int i = 1; i <= 4; i++) pins.put("K" + i, i + "a");
                pins.put("COM", "1b");                                     // the other contacts are joined to COM below
                add(c, "wokwi-dip-switch-8", a, pins, "");
            }
            case "SOIL_MOISTURE", "TMP36", "LM35", "VIBRATION" -> {
                String out = c.type.equals("SOIL_MOISTURE") || c.type.equals("VIBRATION") ? "AO" : "VOUT";
                String vcc = c.type.equals("TMP36") || c.type.equals("LM35") ? "+VS" : "VCC";
                pins.put(out, "SIG");
                pins.put(vcc, "VCC");
                pins.put("GND", "GND");
                add(c, "wokwi-potentiometer", a, pins, "substituted by a potentiometer — turn it to change the "
                        + (c.type.equals("SOIL_MOISTURE") ? "moisture reading" : c.type.equals("VIBRATION") ? "sensor voltage" : "temperature voltage"));
            }
            case "GROUND", "VCC" -> { }
            default -> {
                String name = reg.find(c.type).map(d -> d.displayName()).orElse(c.type);
                unsupported.add(c.id + " (" + name + ")" + advice(c.type));
            }
        }
    }

    private static String advice(String type) {
        return switch (type) {
            case "MOSFET_N", "NPN", "DIODE", "DC_PUMP", "DC_MOTOR" -> " — Wokwi has no MOSFET/pump models: watch the PWM pin with an LED or the logic analyser instead";
            case "BMP280", "SHT31" -> " — not in Wokwi's catalogue; use a DHT22 or an MPU6050 there, or keep this part in EmbedLab";
            case "PULSE_GEN" -> " — replace it with a push-button or another board's PWM output";
            case "DC_SUPPLY", "BATTERY" -> " — Wokwi powers the board from USB; connect external parts to 3V3/5V instead";
            case "FPGA_BOARD", "LPC2148", "ARM7_CORE" -> " — Wokwi does not simulate this board (use GHDL / arm-none-eabi exports)";
            default -> "";
        };
    }

    private void add(PlacedComponent c, String type, Map<String, String> attrs, Map<String, String> pins, String note) {
        String id = c.id.toLowerCase(Locale.ROOT);
        parts.put(c.id, new Part(id, type, attrs, pins, note));
        if (note.isEmpty()) mapped.add(c.id + " → " + type);
        else substituted.add(c.id + " → " + type + " (" + note + ")");
        if (mainBoardId == null && (c.type.equals("ESP32_DEVKIT") || c.type.equals("ARDUINO_UNO"))) mainBoardId = c.id;
    }

    private List<String> pinNames(PlacedComponent c) {
        return reg.find(c.type).map(d -> d.pins(c).stream().map(x -> x.name()).toList()).orElse(List.of());
    }

    private static String ohms(String v) {
        String t = v.trim().replace("Ω", "").replace("ohm", "").trim();
        return t.isEmpty() ? "1000" : t.replace(" ", "");
    }

    // ================================================================== build

    private Result run() {
        for (PlacedComponent c : p.schematic.components) map(c);
        Netlist nl = NetlistBuilder.build(p.schematic, reg);
        List<String> conns = new ArrayList<>();
        PlacedComponent board = mainBoardId == null ? null : p.schematic.component(mainBoardId).orElse(null);
        String bid = board == null ? null : board.id.toLowerCase(Locale.ROOT);
        boolean esp = board != null && board.type.equals("ESP32_DEVKIT");
        if (bid != null) {                                            // the Serial Monitor
            conns.add(conn(bid + ":" + (esp ? "TX0" : "1"), "$serialMonitor:RX", ""));
            conns.add(conn(bid + ":" + (esp ? "RX0" : "0"), "$serialMonitor:TX", ""));
        }
        for (Netlist.Net n : nl.nets()) {
            Set<String> ends = new LinkedHashSet<>();
            boolean gnd = false, supply = false;
            for (Netlist.PinRef r : n.pins()) {
                PlacedComponent c = p.schematic.component(r.componentId()).orElse(null);
                if (c == null) continue;
                if (c.type.equals("GROUND")) { gnd = true; continue; }
                if (c.type.equals("VCC")) { supply = true; continue; }
                Part part = parts.get(c.id);
                if (part == null || !part.pins().containsKey(r.pin())) continue;
                ends.add(part.id() + ":" + part.pins().get(r.pin()));
                if (r.pin().startsWith("GND")) gnd = true;
            }
            if (gnd && bid != null) ends.add(bid + ":" + (esp ? "GND.1" : "GND.1"));
            if (supply && bid != null) ends.add(bid + ":" + (esp ? "3V3" : "5V"));
            List<String> list = new ArrayList<>(ends);
            String colour = gnd ? "black" : list.stream().anyMatch(e -> e.endsWith(":3V3") || e.endsWith(":5V") || e.endsWith(":VCC")) ? "red" : "green";
            for (int i = 1; i < list.size(); i++) conns.add(conn(list.get(i - 1), list.get(i), colour));
        }
        // DIP switch: every switch's b side goes to COM
        for (Part part : parts.values()) if (part.type().equals("wokwi-dip-switch-8"))
            for (int i = 2; i <= 4; i++) conns.add(conn(part.id() + ":1b", part.id() + ":" + i + "b", "black"));

        Map<String, String> files = new LinkedHashMap<>();
        files.put("diagram.json", diagram(conns));
        String sketch = "", libs = "";
        List<String> extra = new ArrayList<>();
        for (PlacedComponent c : p.schematic.components) {
            if (!c.type.equals("ESP32_DEVKIT") && !c.type.equals("ARDUINO_UNO")) continue;
            String key = "dynamic".equals(c.props.get("active")) ? "programDynamic" : "program";
            String file = c.props.getOrDefault(key, "");
            String text = p.source(file).map(f -> f.text).orElse("");
            if (c.id.equals(mainBoardId)) sketch = text;
            else if (!text.isBlank()) { String n = c.id.toLowerCase(Locale.ROOT) + "_" + file; files.put(n, text); extra.add(n + " (" + c.id + ")"); }
            if (text.contains("PubSubClient")) libs = "PubSubClient\n";
        }
        files.put("sketch.ino", sketch);
        if (!libs.isEmpty()) files.put("libraries.txt", libs);
        files.put("README.txt", readme(extra, sketch));
        return new Result(files, mapped, substituted, unsupported);
    }

    private static String conn(String a, String b, String colour) {
        return "[ \"" + a + "\", \"" + b + "\", \"" + colour + "\", [] ]";
    }

    private String diagram(List<String> conns) {
        StringBuilder sb = new StringBuilder("{\n  \"version\": 1,\n  \"author\": \"EmbedLab Studio export\",\n  \"editor\": \"wokwi\",\n  \"parts\": [\n");
        int i = 0;
        for (Map.Entry<String, Part> e : parts.entrySet()) {
            Part part = e.getValue();
            PlacedComponent c = p.schematic.component(e.getKey()).orElseThrow();
            StringBuilder attrs = new StringBuilder();
            for (Map.Entry<String, String> a : part.attrs().entrySet())
                attrs.append(attrs.length() == 0 ? "" : ", ").append('"').append(a.getKey()).append("\": \"").append(json(a.getValue())).append('"');
            sb.append("    { \"type\": \"").append(part.type()).append("\", \"id\": \"").append(part.id()).append("\", \"top\": ")
                    .append(Math.round(c.y * 0.8)).append(", \"left\": ").append(Math.round(c.x * 0.8)).append(", \"attrs\": { ").append(attrs).append(" } }")
                    .append(++i < parts.size() ? "," : "").append('\n');
        }
        sb.append("  ],\n  \"connections\": [\n");
        for (int k = 0; k < conns.size(); k++) sb.append("    ").append(conns.get(k)).append(k < conns.size() - 1 ? "," : "").append('\n');
        sb.append("  ],\n  \"dependencies\": {}\n}\n");
        return sb.toString();
    }

    private static String json(String s) { return s.replace("\\", "\\\\").replace("\"", "\\\""); }

    private String readme(List<String> extra, String sketch) {
        StringBuilder sb = new StringBuilder();
        sb.append("Wokwi project exported from EmbedLab Studio — ").append(p.title).append("\n\n");
        sb.append("Open https://wokwi.com, start a new ").append(parts.values().stream().anyMatch(x -> x.type().contains("esp32")) ? "ESP32" : "Arduino Uno")
                .append(" project and replace sketch.ino and diagram.json with these files").append(" (add libraries.txt if present).\n\n");
        sb.append("Mapped parts:\n");
        for (String m : mapped) sb.append("  - ").append(m).append('\n');
        if (!substituted.isEmpty()) {
            sb.append("\nSubstituted parts (Wokwi has no equivalent):\n");
            for (String s : substituted) sb.append("  - ").append(s).append('\n');
        }
        if (!unsupported.isEmpty()) {
            sb.append("\nNot exported (not available in Wokwi):\n");
            for (String s : unsupported) sb.append("  - ").append(s).append('\n');
        }
        if (!extra.isEmpty()) {
            sb.append("\nOther boards' programs (Wokwi runs one sketch per project — open them in a second project):\n");
            for (String s : extra) sb.append("  - ").append(s).append('\n');
        }
        if (sketch.contains("WiFi.begin"))
            sb.append("\nWi-Fi: in Wokwi use WiFi.begin(\"Wokwi-GUEST\", \"\", 6); the simulated network reaches real MQTT brokers such as broker.hivemq.com.\n");
        sb.append("\nEmbedLab and Wokwi are both simulators: timing, analog values and part behaviour can differ from real hardware.\n");
        return sb.toString();
    }
}
