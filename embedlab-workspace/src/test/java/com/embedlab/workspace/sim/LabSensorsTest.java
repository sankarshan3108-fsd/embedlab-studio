package com.embedlab.workspace.sim;

import com.embedlab.circuit.erc.Erc;
import com.embedlab.circuit.netlist.NetlistBuilder;
import com.embedlab.workspace.boards.ArduinoBoard;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.util.List;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;

/** I2C sensors read by an ESP32 program over Wire, a MOSFET-switched pump, and the board-level ERC rules. */
@Timeout(value = 120, unit = TimeUnit.SECONDS)
class LabSensorsTest {

    private Bench b;

    @AfterEach void stop() { if (b != null) b.stop(); }

    /** ESP32 + BMP280 (0x76) + SHT31 (0x44) on GPIO21/22 with 4.7 kΩ pull-ups. */
    private Bench i2cBench(String src, boolean pullUps) {
        Bench x = new Bench().board("U1", ArduinoBoard.TYPE_ESP32, 0, 0, src, null, "static")
                .part("S1", "BMP280", 400, -100, "temperature", "21.5", "pressure", "1000")
                .part("S2", "SHT31", 400, 150, "temperature", "30", "humidity", "65")
                .part("G", "GROUND", 600, 400)
                .net("SDA", "U1.GPIO21", "S1.SDA", "S2.SDA").net("SCL", "U1.GPIO22", "S1.SCL", "S2.SCL")
                .net("V33", "U1.3V3", "S1.VCC", "S2.VCC").net("GND", "U1.GND", "S1.GND", "S2.GND", "G.GND");
        if (pullUps) x.part("R1", "RESISTOR", 250, -300, "resistance", "4.7k").part("R2", "RESISTOR", 250, -400, "resistance", "4.7k")
                .net("SDA", "R1.1").net("SCL", "R2.1").net("V33", "R1.2", "R2.2");
        return x;
    }

    static final String READ_SENSORS = """
            #include <Wire.h>
            uint8_t rd8(uint8_t addr, uint8_t reg) {
              Wire.beginTransmission(addr); Wire.write(reg); Wire.endTransmission(false);
              Wire.requestFrom(addr, (uint8_t)1);
              return Wire.read();
            }
            void setup() {
              Serial.begin(115200);
              Wire.begin(21, 22);
              Serial.printf("BMP280 id 0x%02X\\n", rd8(0x76, 0xD0));
              Wire.beginTransmission(0x44); Wire.write(0x24); Wire.write(0x00);
              Serial.printf("SHT31 cmd %d\\n", Wire.endTransmission());
              delay(20);
              Wire.requestFrom(0x44, 6);
              uint16_t t = (Wire.read() << 8) | Wire.read(); Wire.read();
              uint16_t h = (Wire.read() << 8) | Wire.read(); Wire.read();
              Serial.printf("T=%.1f H=%.1f\\n", -45 + 175.0 * t / 65535.0, 100.0 * h / 65535.0);
              Wire.beginTransmission(0x50);
              Serial.printf("nobody %d\\n", Wire.endTransmission());
            }
            void loop() {}
            """;

    @Test void esp32ReadsBmp280IdAndSht31() {
        b = i2cBench(READ_SENSORS, true).start().runMs(80);
        assertTrue(b.reports.stream().noneMatch(SimEnvironment.Report::error), b.reports.toString());
        List<String> out = b.lines("U1");
        assertEquals(List.of("BMP280 id 0x58", "SHT31 cmd 0", "T=30.0 H=65.0", "nobody 2"), out);
    }

    @Test void withoutPullUpsTheBusFailsAndErcSaysWhy() {
        b = i2cBench(READ_SENSORS, false);
        List<Erc.Issue> issues = Erc.check(b.p.schematic, b.reg, NetlistBuilder.build(b.p.schematic, b.reg));
        assertTrue(issues.stream().anyMatch(i -> i.message().contains("I2C SDA") && i.message().contains("no pull-up")), issues.toString());
        b.start().runMs(80);
        assertNotEquals("BMP280 id 0x58", b.lines("U1").isEmpty() ? "" : b.lines("U1").get(0), b.lines("U1").toString());
    }

    @Test void ercWarnsAboutEsp32AndUnoOnOneBus() {
        b = new Bench().board("U1", ArduinoBoard.TYPE_ESP32, 0, 0, "void setup(){} void loop(){}", null, "static")
                .board("U2", ArduinoBoard.TYPE_UNO, 700, 0, "void setup(){} void loop(){}", null, "static")
                .net("SDA", "U1.GPIO21", "U2.A4").net("SCL", "U1.GPIO22", "U2.A5").net("GND", "U1.GND", "U2.GND");
        List<Erc.Issue> issues = Erc.check(b.p.schematic, b.reg, NetlistBuilder.build(b.p.schematic, b.reg));
        assertTrue(issues.stream().anyMatch(i -> i.hint().contains("level shifter") && i.message().contains("5 V Arduino Uno")), issues.toString());
    }

    @Test void ercWarnsAboutLoadOnInputOnlyPin() {
        b = new Bench().board("U1", ArduinoBoard.TYPE_ESP32, 0, 0, "void setup(){} void loop(){}", null, "static")
                .part("R1", "RESISTOR", 300, 0, "resistance", "220").part("D1", "LED", 400, 100)
                .net("OUT", "U1.GPIO34", "R1.1").net("A", "R1.2", "D1.A").net("GND", "U1.GND", "D1.K");
        List<Erc.Issue> issues = Erc.check(b.p.schematic, b.reg, NetlistBuilder.build(b.p.schematic, b.reg));
        assertTrue(issues.stream().anyMatch(i -> i.message().contains("input-only")), issues.toString());
    }

    @Test void mosfetDrivesPumpFromGpio() {
        b = new Bench().board("U1", ArduinoBoard.TYPE_ESP32, 0, 0, """
                const int PUMP = 26;
                void setup() { pinMode(PUMP, OUTPUT); digitalWrite(PUMP, HIGH); delay(50); digitalWrite(PUMP, LOW); }
                void loop() {}
                """, null, "static")
                .part("V1", "DC_SUPPLY", -300, 0, "voltage", "5").part("M1", "DC_PUMP", 300, -100).part("Q1", "MOSFET_N", 300, 100)
                .part("D1", "DIODE", 450, -100).part("G", "GROUND", 300, 300)
                .net("P5", "V1.+", "M1.+", "D1.K").net("DRAIN", "M1.-", "Q1.D", "D1.A").net("GATE", "U1.GPIO26", "Q1.G")
                .net("GND", "V1.-", "Q1.S", "U1.GND", "G.GND");
        List<Erc.Issue> issues = Erc.check(b.p.schematic, b.reg, NetlistBuilder.build(b.p.schematic, b.reg));
        assertTrue(issues.stream().noneMatch(i -> i.message().contains("flyback")), issues.toString());
        b.start().runMs(30);
        assertTrue(b.v("Q1", "D") < 0.5, "pump on: drain pulled low, " + b.v("Q1", "D"));
        b.runMs(60);
        double coasting = b.v("Q1", "D");
        assertTrue(coasting > 2 && coasting < 5, "just off: the spinning motor's back-EMF holds the drain below 5 V, " + coasting);
        b.runMs(1500);
        assertTrue(b.v("Q1", "D") > 4.5, "stopped, " + b.v("Q1", "D"));
    }
}
