package com.embedlab.workspace.sim;

import com.embedlab.workspace.boards.ArduinoBoard;
import com.embedlab.workspace.export.WokwiExport;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** Wokwi export: valid diagram.json with Wokwi part types and pin names, sketch, substitutions and unsupported parts. */
class WokwiExportTest {

    private static List<String> connections(JsonNode d) {
        List<String> out = new ArrayList<>();
        for (JsonNode c : d.get("connections")) out.add(c.get(0).asText() + " — " + c.get(1).asText());
        return out;
    }

    private static boolean linked(List<String> conns, String a, String b) {
        return conns.contains(a + " — " + b) || conns.contains(b + " — " + a);
    }

    @Test void exp2CircuitMapsToWokwiParts() throws Exception {
        Bench b = new Bench().board("U1", ArduinoBoard.TYPE_ESP32, 0, 0, "void setup(){}\nvoid loop(){}\n", ModuleVTest.EXP15_STATIC, "dynamic")
                .part("SW1", "PUSH_BUTTON", -300, 0).part("R1", "RESISTOR", 300, -50, "resistance", "220").part("D1", "LED", 400, -50, "color", "Red")
                .part("G", "GROUND", 0, 400)
                .net("BTN", "U1.GPIO4", "SW1.1").net("A1", "U1.GPIO18", "R1.1").net("LED", "R1.2", "D1.A").net("GND", "SW1.2", "D1.K", "U1.GND", "G.GND");
        WokwiExport.Result r = WokwiExport.export(b.p, b.reg);
        JsonNode d = new ObjectMapper().readTree(r.files().get("diagram.json"));
        List<String> types = new ArrayList<>();
        for (JsonNode p : d.get("parts")) types.add(p.get("type").asText());
        assertTrue(types.containsAll(List.of("wokwi-esp32-devkit-v1", "wokwi-pushbutton", "wokwi-resistor", "wokwi-led")), types.toString());
        List<String> c = connections(d);
        assertTrue(linked(c, "u1:D4", "sw1:1.l"), c.toString());
        assertTrue(linked(c, "u1:D18", "r1:1"), c.toString());
        assertTrue(linked(c, "r1:2", "d1:A"), c.toString());
        assertTrue(c.contains("u1:TX0 — $serialMonitor:RX"));
        assertTrue(c.stream().anyMatch(x -> x.contains("d1:C")) && c.stream().anyMatch(x -> x.contains("u1:GND.1")), c.toString());
        assertTrue(r.files().get("sketch.ino").contains("THRESHOLD"), "the active (Dynamic) program is the sketch");
        assertTrue(r.unsupported().isEmpty(), r.unsupported().toString());
        for (JsonNode p : d.get("parts")) if (p.get("type").asText().equals("wokwi-resistor")) assertEquals("220", p.get("attrs").get("value").asText());
    }

    @Test void unsupportedAndSubstitutedPartsAreListed() throws Exception {
        Bench b = new Bench().board("U1", ArduinoBoard.TYPE_ESP32, 0, 0, null, MqttTest.EXP6_DYNAMIC, "dynamic")
                .part("S1", "SOIL_MOISTURE", -300, 0).part("Q1", "MOSFET_N", 300, 100).part("M1", "DC_PUMP", 300, -100).part("G", "GROUND", 0, 400)
                .net("AO", "S1.AO", "U1.GPIO34").net("V", "S1.VCC", "U1.3V3").net("GND", "S1.GND", "U1.GND", "Q1.S", "G.GND").net("G1", "U1.GPIO25", "Q1.G");
        WokwiExport.Result r = WokwiExport.export(b.p, b.reg);
        assertTrue(r.substituted().stream().anyMatch(s -> s.startsWith("S1 → wokwi-potentiometer")), r.substituted().toString());
        assertTrue(r.unsupported().stream().anyMatch(s -> s.startsWith("Q1") && s.contains("no MOSFET")), r.unsupported().toString());
        assertTrue(r.unsupported().stream().anyMatch(s -> s.startsWith("M1")));
        JsonNode d = new ObjectMapper().readTree(r.files().get("diagram.json"));
        assertTrue(linked(connections(d), "s1:SIG", "u1:D34"), connections(d).toString());
        assertEquals("PubSubClient\n", r.files().get("libraries.txt"));
        assertTrue(r.files().get("README.txt").contains("Wokwi-GUEST"));
        assertTrue(r.files().get("README.txt").contains("Not exported"));
    }
}
