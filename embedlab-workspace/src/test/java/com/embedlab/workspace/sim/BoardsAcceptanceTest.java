package com.embedlab.workspace.sim;

import com.embedlab.workspace.boards.ArduinoBoard;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.util.List;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;

/** Lab-manual circuits built from parts and run on the ESP32 DevKit / Arduino Uno models. */
@Timeout(value = 120, unit = TimeUnit.SECONDS)
class BoardsAcceptanceTest {

    private Bench b;

    @AfterEach void stop() { if (b != null) b.stop(); }

    static final String EXP5_MASTER_DYNAMIC = """
            // --- MASTER CODE (Reads Serial zone commands and addresses Slave 0x08) ---
            #include <Wire.h>
            const uint8_t SLAVE_ADDR = 0x08;
            void setup() {
              Serial.begin(115200);
              Wire.begin();
              Serial.println("Enter zone bitmask (0-3):");
            }
            void loop() {
              if (Serial.available()) {
                uint8_t cmd = Serial.parseInt();
                Wire.beginTransmission(SLAVE_ADDR);
                Wire.write(cmd);
                uint8_t err = Wire.endTransmission();
                Serial.printf("Sent 0x%02X to Slave 0x08 -> ACK Status: %d\\n", cmd, err);
              }
            }
            """;

    static final String EXP5_SLAVE = """
            #include <Wire.h>
            void receiveEvent(int bytes) {
              if (Wire.available()) {
                uint8_t state = Wire.read();
                digitalWrite(8, state & 0x01);
                digitalWrite(9, (state >> 1) & 0x01);
              }
            }
            void setup() {
              pinMode(8, OUTPUT); pinMode(9, OUTPUT);
              Wire.begin(0x08);
              Wire.onReceive(receiveEvent);
            }
            void loop() {}
            """;

    /** Exp 5 figure: ESP32 master, Uno slave 0x08, 4.7 kΩ pull-ups to 3.3 V, zone LEDs on D8/D9. */
    private Bench exp5(boolean withSlave) {
        Bench x = new Bench()
                .board("U1", ArduinoBoard.TYPE_ESP32, 0, 0, null, EXP5_MASTER_DYNAMIC, "dynamic")
                .part("R1", "RESISTOR", 300, -200, "resistance", "4.7k")
                .part("R2", "RESISTOR", 300, -100, "resistance", "4.7k")
                .part("R3", "RESISTOR", 900, -100, "resistance", "220")
                .part("R4", "RESISTOR", 900, 0, "resistance", "220")
                .part("D1", "LED", 1040, -100, "color", "red")
                .part("D2", "LED", 1040, 0, "color", "green")
                .part("G", "GROUND", 1200, 300);
        if (withSlave) x.board("U2", ArduinoBoard.TYPE_UNO, 600, 0, EXP5_SLAVE, EXP5_SLAVE, "static");
        x.net("SDA", withSlave ? new String[]{"U1.GPIO21", "R1.1", "U2.A4"} : new String[]{"U1.GPIO21", "R1.1"})
                .net("SCL", withSlave ? new String[]{"U1.GPIO22", "R2.1", "U2.A5"} : new String[]{"U1.GPIO22", "R2.1"})
                .net("P3V3", "U1.3V3", "R1.2", "R2.2");
        if (withSlave) x.net("Z1", "U2.D8", "R3.1").net("Z2", "U2.D9", "R4.1").net("GND", "U1.GND", "U2.GND", "G.GND", "D1.K", "D2.K");
        else x.net("GND", "U1.GND", "G.GND", "D1.K", "D2.K");
        x.net("A1", "R3.2", "D1.A").net("A2", "R4.2", "D2.A");
        return x.start();
    }

    @Test void exp5MasterAddressesUnoSlaveAndLightsZones() {
        b = exp5(true).runMs(100);
        assertTrue(b.reports.stream().noneMatch(r -> r.error()), b.reports.toString());
        assertTrue(b.env.serial().send("U1", 0, "3"), "Serial Monitor input, 'No line ending'");
        b.runMs(1600);                                   // parseInt waits 1 s for more digits
        List<String> out = b.lines("U1");
        assertTrue(out.contains("Sent 0x03 to Slave 0x08 -> ACK Status: 0"), out.toString());
        assertTrue(b.v("U2", "D8") > 4.0 && b.v("U2", "D9") > 4.0, "both zones on: D8=" + b.v("U2", "D8") + " D9=" + b.v("U2", "D9"));
        b.env.serial().send("U1", 0, "2");
        b.runMs(1600);
        assertTrue(b.lines("U1").contains("Sent 0x02 to Slave 0x08 -> ACK Status: 0"), b.lines("U1").toString());
        assertTrue(b.v("U2", "D8") < 0.5 && b.v("U2", "D9") > 4.0, "zone 2 only");
        // the Uno's Wire pull-ups (to 5 V) in parallel with the 4.7 kΩ to 3.3 V lift the idle bus above 3.3 V
        b.runMs(50);
        assertTrue(b.v("U1", "GPIO21") > 3.35, "idle SDA pulled towards 5 V: " + b.v("U1", "GPIO21"));
    }

    @Test void exp5WithoutSlaveIsNacked() {
        b = exp5(false).runMs(100);
        b.env.serial().send("U1", 0, "1");
        b.runMs(1600);
        assertTrue(b.lines("U1").contains("Sent 0x01 to Slave 0x08 -> ACK Status: 2"), b.lines("U1").toString());
    }

    @Test void exp2ButtonInterruptLightsAlarmLed() {
        b = new Bench()
                .board("U1", ArduinoBoard.TYPE_ESP32, 0, 0, null, com.embedlab.workspace.sim.ManualSources.EXP2_DYNAMIC, "dynamic")
                .part("SW1", "PUSH_BUTTON", 300, 100)
                .part("R1", "RESISTOR", 300, -100, "resistance", "220")
                .part("D1", "LED", 450, -100, "color", "red")
                .part("R2", "RESISTOR", 300, 0, "resistance", "220")
                .part("D2", "LED", 450, 0, "color", "green")
                .part("G", "GROUND", 600, 300)
                .net("BTN", "U1.GPIO4", "SW1.1").net("ALARM", "U1.GPIO18", "R1.1").net("STATUS", "U1.GPIO19", "R2.1")
                .net("A1", "R1.2", "D1.A").net("A2", "R2.2", "D2.A")
                .net("GND", "U1.GND", "SW1.2", "D1.K", "D2.K", "G.GND")
                .start().runMs(1500);
        assertTrue(b.v("U1", "GPIO4") > 3.0, "internal pull-up keeps the button input HIGH");
        b.engine.press("SW1", true);
        b.runMs(20);
        b.engine.press("SW1", false);
        b.runMs(700);
        List<String> out = b.lines("U1");
        assertTrue(out.stream().anyMatch(l -> l.startsWith("[HARD RT] Fault handled! Latency:")), out.toString());
        assertTrue(b.v("U1", "GPIO18") > 3.0, "alarm LED driven");
        assertTrue(b.board("U1").mcu().interruptCount() >= 1);
    }

    @Test void exp1StaticPwmOnLed() throws Exception {
        b = new Bench()
                .board("U1", ArduinoBoard.TYPE_ESP32, 0, 0, com.embedlab.workspace.sim.ManualSources.EXP1_STATIC, null, "static")
                .part("R1", "RESISTOR", -180, 0, "resistance", "220")
                .part("D1", "LED", -300, 0, "rot", "180")
                .part("G", "GROUND", -340, 60)
                .part("G2", "GROUND", -140, 160)
                .wire("U1.GPIO25", "R1.2").wire("R1.1", "D1.A").wire("D1.K", "G.GND").wire("U1.GND", "G2.GND");
        b.p.title = "Exp 1 — PWM pump control (sample)";
        // the CI installer test opens this file (packaging/test/sample.embl is a copy of it)
        com.embedlab.workspace.io.PracticalIO.save(b.p, java.nio.file.Path.of("target", "test-practicals", "v2-sample.embl"), null);
        b.start().runMs(100);
        // sample the PWM pin: about 75 % of the time HIGH
        int high = 0, n = 0;
        for (int i = 0; i < 200; i++) { b.runMs(0.0371); n++; if (b.v("U1", "GPIO25") > 1.65) high++; }
        assertEquals(0.746, high / (double) n, 0.08, "duty 191/256 on the pin");
        b.runMs(5000);
        high = 0;
        for (int i = 0; i < 50; i++) { b.runMs(0.0371); if (b.v("U1", "GPIO25") > 1.65) high++; }
        assertEquals(0, high, "pump off for 5 s");
    }
}
