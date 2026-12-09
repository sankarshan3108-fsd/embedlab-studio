package com.embedlab.workspace.sim;

import com.embedlab.circuit.api.PinDef;
import com.embedlab.circuit.erc.Erc;
import com.embedlab.circuit.model.Schematic;
import com.embedlab.circuit.model.Schematic.PlacedComponent;
import com.embedlab.circuit.model.Schematic.Pt;
import com.embedlab.circuit.netlist.Geometry;
import com.embedlab.circuit.netlist.NetlistBuilder;
import com.embedlab.circuit.registry.ComponentRegistry;
import com.embedlab.circuit.sim.CircuitEngine;
import com.embedlab.core.SimTime;
import com.embedlab.workspace.io.PracticalIO;
import com.embedlab.workspace.model.Practical;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;

/** VMCU + real bus devices: I2C EEPROM, SPI shift register and ADC, CAN between two boards, watchdog reset. */
@Timeout(value = 90, unit = TimeUnit.SECONDS)
class BusDeviceTest {

    private final ComponentRegistry reg = ComponentRegistry.loadDefault();
    private int ids;

    Pt pin(Schematic s, String id, String pin) {
        PlacedComponent c = s.component(id).orElseThrow();
        PinDef p = reg.get(c.type).pins(c).stream().filter(x -> x.name().equals(pin)).findFirst().orElseThrow();
        return Geometry.pinWorld(c, p);
    }

    PlacedComponent comp(Schematic s, String id, String type, int x, int y, String... kv) {
        PlacedComponent c = new PlacedComponent(id, type, x, y);
        for (int i = 0; i + 1 < kv.length; i += 2) c.props.put(kv[i], kv[i + 1]);
        s.components.add(c);
        return c;
    }

    /** Connect pins to a named net with net labels. */
    void net(Schematic s, String name, String... compPin) {
        for (String cp : compPin) {
            String[] x = cp.split(":");
            Pt p = pin(s, x[0], x[1]);
            s.labels.add(new Schematic.NetLabel("L" + (++ids), name, p.x, p.y));
        }
    }

    void ground(Schematic s, String... compPin) {
        for (String cp : compPin) { String[] x = cp.split(":"); Pt p = pin(s, x[0], x[1]); comp(s, "G" + (++ids), "GROUND", p.x, p.y); }
    }

    void supply(Schematic s, double v, String... compPin) {
        for (String cp : compPin) { String[] x = cp.split(":"); Pt p = pin(s, x[0], x[1]); comp(s, "V" + (++ids), "VCC", p.x, p.y, "voltage", String.valueOf(v)); }
    }

    /** Serial text with each CR LF line ending shown as "|". */
    static String show(StringBuilder sb) {
        synchronized (sb) { return sb.toString().replace("\r\n", "|"); }
    }

    static StringBuilder serial(SimEnvironment env, String device) {
        StringBuilder sb = new StringBuilder();
        env.serial().addListener(c -> { if (c.device().equals(device)) synchronized (sb) { sb.append(c.text()); } });
        return sb;
    }

    static final String I2C_SPI = """
            #include <Arduino.h>
            #include <Wire.h>
            #include <SPI.h>
            int ok, missing, adc;
            void setup() {
                Serial.begin(115200);
                Wire.begin();
                Wire.beginTransmission(0x50);
                Wire.write(0x10);
                Wire.write('H'); Wire.write('i'); Wire.write('!');
                ok = Wire.endTransmission();
                delay(6);                          // EEPROM write cycle (5 ms)
                Wire.beginTransmission(0x50);
                Wire.write(0x10);
                Wire.endTransmission(false);
                Wire.requestFrom(0x50, 3);
                while (Wire.available()) Serial.write(Wire.read());
                Serial.println();
                Wire.beginTransmission(0x51);      // nobody there
                missing = Wire.endTransmission();
                Serial.println(missing);
                SPI.begin();
                pinMode(PB12, OUTPUT);              // 74HC595 RCLK
                pinMode(PB10, OUTPUT);              // MCP3008 CS
                digitalWrite(PB10, HIGH);
                digitalWrite(PB12, LOW);
                SPI.transfer(0xA5);
                digitalWrite(PB12, HIGH);
                digitalWrite(PB10, LOW);
                SPI.transfer(0x01);
                int hi = SPI.transfer(0x80);       // single-ended CH0
                int lo = SPI.transfer(0x00);
                digitalWrite(PB10, HIGH);
                adc = ((hi & 3) << 8) | lo;
                Serial.println(adc);
            }
            void loop() { }
            """;

    @Test void i2cEepromSpiShiftRegisterAndAdc() throws Exception {
        Practical p = new Practical();
        p.title = "I2C EEPROM, 74HC595 and MCP3008";
        p.sources.add(new Practical.SourceFile("main.c", "c", I2C_SPI));
        Schematic s = p.schematic;
        comp(s, "U1", "VMCU_BOARD", 0, 0, "program", "main.c");
        comp(s, "E1", "EEPROM_24C02", 600, -300);
        comp(s, "S1", "HC595", 600, 0);
        comp(s, "A1", "MCP3008", 600, 400);
        comp(s, "R1", "RESISTOR", 900, -300, "resistance", "4.7k");
        comp(s, "R2", "RESISTOR", 900, -200, "resistance", "4.7k");
        comp(s, "R3", "RESISTOR", 900, 300, "resistance", "10k");
        comp(s, "R4", "RESISTOR", 900, 500, "resistance", "10k");
        ground(s, "U1:GND", "E1:GND", "E1:A0", "E1:A1", "E1:A2", "E1:WP", "S1:GND", "S1:OE", "A1:AGND", "A1:DGND", "R4:2");
        supply(s, 3.3, "E1:VCC", "S1:VCC", "S1:SRCLR", "A1:VDD", "A1:VREF", "R1:2", "R2:2", "R3:1");
        net(s, "SCL", "U1:PB8", "E1:SCL", "R1:1");
        net(s, "SDA", "U1:PB9", "E1:SDA", "R2:1");
        net(s, "SCK", "U1:PB13", "S1:SRCLK", "A1:CLK");
        net(s, "MOSI", "U1:PB15", "S1:SER", "A1:DIN");
        net(s, "MISO", "U1:PB14", "A1:DOUT");
        net(s, "RCLK", "U1:PB12", "S1:RCLK");
        net(s, "CS", "U1:PB10", "A1:CS");
        net(s, "AIN", "R3:2", "R4:1", "A1:CH0");               // 3.3 V / 2 = 1.65 V
        List<Erc.Issue> erc = Erc.check(s, reg, NetlistBuilder.build(s, reg));
        assertTrue(erc.stream().noneMatch(i -> i.severity() == Erc.Severity.ERROR), erc.toString());

        SimEnvironment env = new SimEnvironment(p);
        List<SimEnvironment.Report> reports = new java.util.concurrent.CopyOnWriteArrayList<>();
        env.onReport(reports::add);
        StringBuilder out = serial(env, "U1");
        CircuitEngine e = new CircuitEngine(s, reg, env);
        try {
            e.solve();
            e.advanceTo(40 * SimTime.MS);
            assertTrue(reports.stream().noneMatch(SimEnvironment.Report::error), reports.toString());
            assertEquals("Hi!|2|512|", show(out), "warnings: " + e.drainWarnings() + " A1 " + e.model("A1").readouts(e.now()));
            // 0xA5 latched on Q7..Q0 = 1010 0101
            for (int i = 0; i < 8; i++) assertEquals(((0xA5 >> i) & 1) == 1, e.pinVoltage("S1", "Q" + i) > 2.5, "Q" + i);
        } finally {
            e.dispose();
        }
        PracticalIO.save(p, Path.of("target", "test-practicals", "phase6-buses.embl"), null);
    }

    static final String CAN_TX = """
            #include <Arduino.h>
            #include <CAN.h>
            void setup() {
                CAN.begin(500E3);
                delay(1);
                CAN.beginPacket(0x123);
                CAN.write(1); CAN.write(2); CAN.write(3);
                CAN.endPacket();
            }
            void loop() { }
            """;

    static final String CAN_RX = """
            #include <Arduino.h>
            #include <CAN.h>
            void setup() {
                Serial.begin(115200);
                CAN.begin(500E3);
            }
            void loop() {
                int n = CAN.parsePacket();
                if (n) {
                    Serial.print(CAN.packetId(), HEX);
                    Serial.print(":");
                    while (CAN.available()) { Serial.print(" "); Serial.print(CAN.read()); }
                    Serial.println();
                }
            }
            """;

    @Test void canBetweenTwoBoards() {
        Practical p = new Practical();
        p.sources.add(new Practical.SourceFile("tx.c", "c", CAN_TX));
        p.sources.add(new Practical.SourceFile("rx.c", "c", CAN_RX));
        Schematic s = p.schematic;
        comp(s, "U1", "VMCU_BOARD", 0, 0, "program", "tx.c", "io", "5 V");
        comp(s, "U2", "VMCU_BOARD", 0, 600, "program", "rx.c", "io", "5 V");
        comp(s, "X1", "CAN_XCVR", 500, 0);
        comp(s, "X2", "CAN_XCVR", 500, 600);
        comp(s, "RT1", "RESISTOR", 800, 0, "resistance", "120");
        comp(s, "RT2", "RESISTOR", 800, 600, "resistance", "120");
        ground(s, "U1:GND", "U2:GND", "X1:GND", "X2:GND");
        supply(s, 5, "X1:VCC", "X2:VCC");
        net(s, "TX1", "U1:PA12", "X1:TXD");
        net(s, "RX1", "U1:PA11", "X1:RXD");
        net(s, "TX2", "U2:PA12", "X2:TXD");
        net(s, "RX2", "U2:PA11", "X2:RXD");
        net(s, "CANH", "X1:CANH", "X2:CANH", "RT1:1", "RT2:1");
        net(s, "CANL", "X1:CANL", "X2:CANL", "RT1:2", "RT2:2");
        SimEnvironment env = new SimEnvironment(p);
        StringBuilder out = serial(env, "U2");
        CircuitEngine e = new CircuitEngine(s, reg, env);
        try {
            e.solve();
            e.advanceTo(20 * SimTime.MS);
            assertEquals("123: 1 2 3|", show(out), "U1 " + ((com.embedlab.workspace.boards.VmcuBoardModel) e.model("U1")).mcu().cycles() + " CAN0_STAT " + ((com.embedlab.workspace.boards.VmcuBoardModel) e.model("U1")).mcu().peekRegister(0x4000641CL) + " U2 cycles " + ((com.embedlab.workspace.boards.VmcuBoardModel) e.model("U2")).mcu().cycles() + " now " + e.now() + " warnings: " + e.drainWarnings() + " events: " + env.eventLog().snapshot());
            assertTrue(env.eventLog().snapshot().stream().anyMatch(ev -> ev.message().contains("CAN0 sent")));
        } finally {
            e.dispose();
        }
    }

    static final String WDT = """
            #include <Arduino.h>
            #include <avr/wdt.h>
            void setup() {
                Serial.begin(115200);
                Serial.print("cause=");
                Serial.println(resetCause());
                wdt_enable(50);
            }
            void loop() { delay(100); }        // never calls wdt_reset()
            """;

    @Test void watchdogRestartsTheProgram() {
        Practical p = new Practical();
        p.sources.add(new Practical.SourceFile("main.c", "c", WDT));
        comp(p.schematic, "U1", "VMCU_BOARD", 0, 0, "program", "main.c");
        ground(p.schematic, "U1:GND");
        SimEnvironment env = new SimEnvironment(p);
        StringBuilder out = serial(env, "U1");
        CircuitEngine e = new CircuitEngine(p.schematic, reg, env);
        try {
            e.solve();
            e.advanceTo(130 * SimTime.MS);
            assertEquals("cause=1\r\ncause=2\r\ncause=2\r\n", out.toString(), "a reset every ~50 ms");
            assertTrue(e.drainWarnings().stream().anyMatch(w -> w.contains("WATCHDOG RESET")));
        } finally {
            e.dispose();
        }
    }
}
