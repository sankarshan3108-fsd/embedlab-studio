package com.embedlab.workspace.sim;

import com.embedlab.mcu.net.VirtualNetwork;
import com.embedlab.workspace.boards.ArduinoBoard;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;

/** Exp 6: Wi-Fi + MQTT on the simulated access point and broker. */
@Timeout(value = 180, unit = TimeUnit.SECONDS)
class MqttTest {

    static final String EXP6_DYNAMIC = """
            #include <WiFi.h>
            #include <PubSubClient.h>
            const char* SSID = "LAB_WIFI";
            const char* PASS = "LAB_PASSWORD";
            const char* BROKER = "broker.hivemq.com";
            WiFiClient espClient;
            PubSubClient mqtt(espClient);
            const int LINK_LED = 2;
            void reconnectMQTT() {
              while (!mqtt.connected()) {
                digitalWrite(LINK_LED, LOW);
                if (mqtt.connect("ESP32_AssetTracker_01")) {
                  digitalWrite(LINK_LED, HIGH);
                  mqtt.subscribe("fleet/asset_01/cmd");
                } else {
                  delay(2000);
                }
              }
            }
            void setup() {
              Serial.begin(115200);
              pinMode(LINK_LED, OUTPUT);
              WiFi.begin(SSID, PASS);
              while (WiFi.status() != WL_CONNECTED) delay(500);
              mqtt.setServer(BROKER, 1883);
            }
            void loop() {
              if (!mqtt.connected()) reconnectMQTT();
              mqtt.loop();
              int batRaw = analogRead(34);
              char msg[64];
              snprintf(msg, sizeof(msg), "{\\"bat_adc\\":%d,\\"uptime_s\\":%lu}", batRaw, millis() /
            1000);
              mqtt.publish("fleet/asset_01/telemetry", msg);
              Serial.println(msg);
              delay(3000);
            }
            """;

    private Bench b;

    @AfterEach void stop() { if (b != null) b.stop(); }

    private Bench exp6(String src) {
        return new Bench().board("U1", ArduinoBoard.TYPE_ESP32, 0, 0, null, src, "dynamic")
                .part("R1", "RESISTOR", -300, -100, "resistance", "100k").part("R2", "RESISTOR", -300, 100, "resistance", "100k")
                .part("V1", "DC_SUPPLY", -500, 0, "voltage", "3.7")
                .part("R3", "RESISTOR", 300, 0, "resistance", "220").part("D1", "LED", 400, 100).part("G", "GROUND", 0, 400)
                .net("BAT", "V1.+", "R1.1").net("SENSE", "R1.2", "R2.1", "U1.GPIO34").net("LED", "U1.GPIO2", "R3.1").net("A", "R3.2", "D1.A")
                .net("GND", "V1.-", "R2.2", "D1.K", "U1.GND", "G.GND");
    }

    private List<VirtualNetwork.Entry> publishes(VirtualNetwork n) {
        return n.log().stream().filter(e -> e.kind() == VirtualNetwork.Kind.PUBLISH && e.topic().equals("fleet/asset_01/telemetry")).toList();
    }

    @Test void publishesEveryThreeSecondsAndRecoversFromALinkDrop() throws Exception {
        b = exp6(EXP6_DYNAMIC);
        b.p.title = "Exp 6 - Telemetry gateway (MQTT)";
        com.embedlab.workspace.io.PracticalIO.save(b.p, java.nio.file.Path.of("target", "test-practicals", "exp6-mqtt.embl"), null);
        b.start().runMs(900);
        assertTrue(b.reports.stream().noneMatch(SimEnvironment.Report::error), b.reports.toString());
        VirtualNetwork net = b.env.network();
        assertTrue(b.v("U1", "GPIO2") < 0.5, "LED off while Wi-Fi is still joining");
        b.runMs(9500);
        assertTrue(b.v("U1", "GPIO2") > 3.0, "link LED on once connected to the broker");
        List<VirtualNetwork.Entry> pubs = publishes(net);
        // Wi-Fi joins after 1.2 s, seen by the 500 ms status poll at 1.5 s; CONNACK + publish at 1.54, 4.54, 7.54 s
        assertEquals(3, pubs.size(), pubs.toString());
        assertEquals(1.54, pubs.get(0).timeNs() / 1e9, 0.01);
        for (int i = 1; i < pubs.size(); i++)
            assertEquals(3.0, (pubs.get(i).timeNs() - pubs.get(i - 1).timeNs()) / 1e9, 0.01, "every 3 s");
        assertEquals("{\"bat_adc\":2296,\"uptime_s\":1}", pubs.get(0).payload(), "1.85 V on GPIO34 → 2296 of 4095");
        assertTrue(pubs.get(1).payload().endsWith("\"uptime_s\":4}"));
        assertTrue(net.log().stream().anyMatch(e -> e.kind() == VirtualNetwork.Kind.SUBSCRIBE && e.topic().equals("fleet/asset_01/cmd")));
        assertEquals(List.of("ESP32_AssetTracker_01"), net.connectedClients());

        net.setLinkUp(false);                                                    // "Drop link"
        b.runMs(3500);
        assertTrue(b.v("U1", "GPIO2") < 0.5, "LED off while reconnecting");
        int during = publishes(net).size();
        b.runMs(4000);
        assertEquals(during, publishes(net).size(), "nothing is published while the broker is unreachable");
        net.setLinkUp(true);
        b.runMs(9000);
        assertTrue(b.v("U1", "GPIO2") > 3.0, "reconnected");
        assertTrue(publishes(net).size() >= during + 2, "publishing resumed");
        assertEquals(2, net.log().stream().filter(e -> e.kind() == VirtualNetwork.Kind.CONNECT).count());
    }

    @Test void wrongPasswordNeverConnects() {
        b = exp6(EXP6_DYNAMIC);
        b.p.network.rejectPassword = true;
        b.start().runMs(6000);
        VirtualNetwork net = b.env.network();
        assertTrue(publishes(net).isEmpty());
        assertTrue(net.log().stream().anyMatch(e -> e.kind() == VirtualNetwork.Kind.WIFI && e.payload().contains("wrong password")), net.log().toString());
        assertTrue(b.v("U1", "GPIO2") < 0.5);
    }

    @Test void callbackReceivesPanelCommands() {
        b = new Bench().board("U1", ArduinoBoard.TYPE_ESP32, 0, 0, """
                #include <WiFi.h>
                #include <PubSubClient.h>
                WiFiClient net;
                PubSubClient mqtt(net);
                void onMessage(char* topic, byte* payload, unsigned int length) {
                  Serial.print("cmd ");
                  Serial.print(topic);
                  Serial.print(" = ");
                  for (unsigned int i = 0; i < length; i++) Serial.print((char) payload[i]);
                  Serial.println();
                }
                void setup() {
                  Serial.begin(115200);
                  WiFi.begin("LAB_WIFI", "x");
                  while (WiFi.status() != WL_CONNECTED) delay(100);
                  Serial.println(WiFi.localIP());
                  mqtt.setServer("test.mosquitto.org", 1883);
                  mqtt.setCallback(onMessage);
                  Serial.println(mqtt.connect("rx") ? "connected" : "failed");
                  mqtt.subscribe("fleet/+/cmd");
                }
                void loop() { mqtt.loop(); delay(10); }
                """, null, "static").part("G", "GROUND", 0, 400).net("GND", "U1.GND", "G.GND").start().runMs(1500);
        VirtualNetwork net = b.env.network();
        assertTrue(net.publish(0, null, "fleet/asset_01/cmd", "LOCK".getBytes(StandardCharsets.UTF_8), false));
        assertTrue(net.publish(0, null, "fleet/other/status", "ignored".getBytes(StandardCharsets.UTF_8), false));
        b.runMs(100);
        List<String> out = b.lines("U1");
        assertTrue(out.get(0).startsWith("192.168.4."), out.toString());
        assertEquals("connected", out.get(1));
        assertEquals("cmd fleet/asset_01/cmd = LOCK", out.get(2), out.toString());
        assertEquals(3, out.size(), out.toString());
    }

    @Test void topicFilters() {
        assertTrue(VirtualNetwork.matches("fleet/+/cmd", "fleet/asset_01/cmd"));
        assertTrue(VirtualNetwork.matches("fleet/#", "fleet/asset_01/telemetry"));
        assertTrue(VirtualNetwork.matches("#", "a"));
        assertFalse(VirtualNetwork.matches("fleet/+", "fleet/a/b"));
        assertFalse(VirtualNetwork.matches("fleet/asset_01/cmd", "fleet/asset_02/cmd"));
    }
}
