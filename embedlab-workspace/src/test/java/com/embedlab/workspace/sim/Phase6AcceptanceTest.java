package com.embedlab.workspace.sim;

import com.embedlab.circuit.api.ComponentModel;
import com.embedlab.circuit.api.PinDef;
import com.embedlab.circuit.erc.Erc;
import com.embedlab.circuit.model.Schematic;
import com.embedlab.circuit.model.Schematic.PlacedComponent;
import com.embedlab.circuit.model.Schematic.Pt;
import com.embedlab.circuit.netlist.Geometry;
import com.embedlab.circuit.netlist.NetlistBuilder;
import com.embedlab.circuit.parts.DisplayParts;
import com.embedlab.circuit.registry.ComponentRegistry;
import com.embedlab.circuit.sim.CircuitEngine;
import com.embedlab.core.SimTime;
import com.embedlab.workspace.io.PracticalIO;
import com.embedlab.workspace.model.Practical;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Phase 6 acceptance: library classes driving real device models — LCD text, servo angle, stepper position, relay
 * switching (with the flyback-diode ERC rule), OLED pixels — and two boards talking through serial radios.
 */
@Timeout(value = 120, unit = TimeUnit.SECONDS)
class Phase6AcceptanceTest {

    private final ComponentRegistry reg = ComponentRegistry.loadDefault();
    private int ids;

    Pt pin(Schematic s, String id, String pin) {
        PlacedComponent c = s.component(id).orElseThrow();
        PinDef p = reg.get(c.type).pins(c).stream().filter(x -> x.name().equals(pin)).findFirst().orElseThrow();
        return Geometry.pinWorld(c, p);
    }

    void comp(Schematic s, String id, String type, int x, int y, String... kv) {
        PlacedComponent c = new PlacedComponent(id, type, x, y);
        for (int i = 0; i + 1 < kv.length; i += 2) c.props.put(kv[i], kv[i + 1]);
        s.components.add(c);
    }

    void net(Schematic s, String name, String... cps) {
        for (String cp : cps) { String[] x = cp.split(":"); Pt p = pin(s, x[0], x[1]); s.labels.add(new Schematic.NetLabel("L" + (++ids), name, p.x, p.y)); }
    }

    void ground(Schematic s, String... cps) { net(s, "0V", cps); }

    static String value(ComponentModel m, String label) {
        return m.readouts(0).stream().filter(r -> r.label().equals(label)).findFirst().orElseThrow().value();
    }

    static final String DEVICES = """
            #include <Arduino.h>
            #include <LiquidCrystal.h>
            #include <Servo.h>
            #include <Stepper.h>
            #include <Wire.h>
            LiquidCrystal lcd(PA0, PA1, PA2, PA3, PA8, PA9);
            Servo arm;
            Stepper motor(2048, PB2, PB4, PB3, PB5);
            SSD1306 oled;
            void setup() {
                lcd.begin(16, 2);
                lcd.print("Hello, EmbedLab");
                lcd.setCursor(0, 1);
                lcd.print("T=");
                lcd.print(25);
                arm.attach(PA6);
                arm.write(45);
                pinMode(PB6, OUTPUT);
                digitalWrite(PB6, HIGH);               // relay via ULN2003 channel 5
                Wire.begin();
                oled.begin();
                oled.clearDisplay();
                oled.setCursor(0, 0);
                oled.print("Hi");
                oled.display();
                motor.setSpeed(15);
                motor.step(256);                       // 256 / 2048 of a turn = 45°
            }
            void loop() { }
            """;

    Practical devices(boolean withDiode) {
        Practical p = new Practical();
        p.title = "LCD, servo, stepper, relay and OLED";
        p.sources.add(new Practical.SourceFile("main.c", "c", DEVICES));
        Schematic s = p.schematic;
        comp(s, "U1", "VMCU_BOARD", 0, 0, "program", "main.c");
        comp(s, "LCD1", "LCD1602", 0, 500);
        comp(s, "M1", "SERVO", 500, -300);
        comp(s, "DRV", "ULN2003", 600, 200);
        comp(s, "ST1", "STEPPER", 900, 200);
        comp(s, "K1", "RELAY", 900, 500);
        comp(s, "OLED1", "SSD1306", 500, 600);
        comp(s, "R1", "RESISTOR", 700, 700, "resistance", "4.7k");
        comp(s, "R2", "RESISTOR", 700, 800, "resistance", "4.7k");
        comp(s, "V5", "VCC", 1200, -400, "voltage", "5");
        comp(s, "V3", "VCC", 1300, -400, "voltage", "3.3");
        comp(s, "G0", "GROUND", 1400, -400);
        net(s, "0V", "G0:GND");
        net(s, "5V", "V5:V");
        net(s, "3V3", "V3:V");
        ground(s, "U1:GND", "LCD1:VSS", "LCD1:RW", "LCD1:V0", "LCD1:K", "M1:GND", "DRV:GND", "OLED1:GND");
        net(s, "5V", "LCD1:VDD", "LCD1:A", "M1:V+", "ST1:RED", "DRV:COM", "K1:COIL+");
        net(s, "3V3", "OLED1:VCC", "R1:2", "R2:2");
        net(s, "RS", "U1:PA0", "LCD1:RS");
        net(s, "EN", "U1:PA1", "LCD1:E");
        net(s, "D4", "U1:PA2", "LCD1:D4");
        net(s, "D5", "U1:PA3", "LCD1:D5");
        net(s, "D6", "U1:PA8", "LCD1:D6");
        net(s, "D7", "U1:PA9", "LCD1:D7");
        net(s, "SERVO", "U1:PA6", "M1:SIG");
        net(s, "IN1", "U1:PB2", "DRV:IN1");
        net(s, "IN2", "U1:PB3", "DRV:IN2");
        net(s, "IN3", "U1:PB4", "DRV:IN3");
        net(s, "IN4", "U1:PB5", "DRV:IN4");
        net(s, "IN5", "U1:PB6", "DRV:IN5");
        net(s, "COILA", "DRV:OUT1", "ST1:A");
        net(s, "COILB", "DRV:OUT2", "ST1:B");
        net(s, "COILC", "DRV:OUT3", "ST1:C");
        net(s, "COILD", "DRV:OUT4", "ST1:D");
        net(s, "RELAYCOIL", "DRV:OUT5", "K1:COIL-");
        net(s, "SCL", "U1:PB8", "OLED1:SCL", "R1:1");
        net(s, "SDA", "U1:PB9", "OLED1:SDA", "R2:1");
        if (withDiode) {
            comp(s, "D1", "DIODE", 900, 700);
            net(s, "5V", "D1:K");
            net(s, "RELAYCOIL", "D1:A");
        }
        return p;
    }

    @Test void librariesDriveRealDeviceModels() throws Exception {
        Practical noDiode = devices(false);
        List<Erc.Issue> erc0 = Erc.check(noDiode.schematic, reg, NetlistBuilder.build(noDiode.schematic, reg));
        assertTrue(erc0.stream().anyMatch(i -> i.message().contains("flyback diode")), erc0.toString());

        Practical p = devices(true);
        List<Erc.Issue> erc = Erc.check(p.schematic, reg, NetlistBuilder.build(p.schematic, reg));
        assertTrue(erc.stream().noneMatch(i -> i.severity() == Erc.Severity.ERROR || i.message().contains("flyback")), erc.toString());
        SimEnvironment env = new SimEnvironment(p);
        List<SimEnvironment.Report> reports = new java.util.concurrent.CopyOnWriteArrayList<>();
        env.onReport(reports::add);
        CircuitEngine e = new CircuitEngine(p.schematic, reg, env);
        try {
            e.solve();
            e.advanceTo(800 * SimTime.MS);
            assertTrue(reports.stream().noneMatch(SimEnvironment.Report::error), reports.toString());
            List<String> warnings = e.drainWarnings();
            var lcd = (DisplayParts.Lcd1602.M) e.model("LCD1");
            assertEquals("Hello, EmbedLab ", lcd.line(0), "warnings: " + warnings);
            assertEquals("T=25            ", lcd.line(1));
            assertEquals("45°", value(e.model("M1"), "Angle"), "servo");
            // the first energised pattern only pulls the rotor from rest, so allow one step (0.18°)
            assertEquals(45.0, Double.parseDouble(value(e.model("ST1"), "Shaft angle").replace("°", "")), 0.25, "stepper: " + value(e.model("ST1"), "State"));
            assertEquals("COM–NO closed", value(e.model("K1"), "Contacts"));
            var oled = (DisplayParts.Oled.OledModel) e.model("OLED1");
            assertTrue(oled.shown(), value(oled, "Display"));
            // 'H' = columns 7F 08 08 08 7F at x 0..4: the first column is lit on rows 0..6, the second only on row 3
            for (int y = 0; y < 7; y++) assertTrue(oled.pixel(0, y), "H left stroke row " + y);
            assertTrue(oled.pixel(1, 3) && !oled.pixel(1, 0), "H crossbar");
        } finally {
            e.dispose();
        }
        PracticalIO.save(p, Path.of("target", "test-practicals", "phase6-devices.embl"), null);
    }

    static final String SENDER = """
            #include <Arduino.h>
            void setup() {
                Serial1.begin(9600);
                delay(2);
                Serial1.print("PING");
            }
            void loop() { }
            """;

    static final String RECEIVER = """
            #include <Arduino.h>
            void setup() {
                Serial.begin(115200);
                Serial1.begin(9600);
            }
            void loop() {
                while (Serial1.available()) Serial.write(Serial1.read());
            }
            """;

    @Test void twoBoardsOverSerialRadios() {
        Practical p = new Practical();
        p.sources.add(new Practical.SourceFile("tx.c", "c", SENDER));
        p.sources.add(new Practical.SourceFile("rx.c", "c", RECEIVER));
        Schematic s = p.schematic;
        comp(s, "U1", "VMCU_BOARD", 0, 0, "program", "tx.c");
        comp(s, "U2", "VMCU_BOARD", 0, 600, "program", "rx.c");
        comp(s, "RF1", "RADIO", 500, 0, "channel", "7");
        comp(s, "RF2", "RADIO", 500, 600, "channel", "7");
        comp(s, "V3", "VCC", 900, 0, "voltage", "3.3");
        comp(s, "G0", "GROUND", 1000, 0);
        net(s, "0V", "G0:GND", "U1:GND", "U2:GND", "RF1:GND", "RF2:GND");
        net(s, "3V3", "V3:V", "RF1:VCC", "RF2:VCC");
        net(s, "A_TX", "U1:PB6", "RF1:RXD");
        net(s, "A_RX", "U1:PB7", "RF1:TXD");
        net(s, "B_TX", "U2:PB6", "RF2:RXD");
        net(s, "B_RX", "U2:PB7", "RF2:TXD");
        SimEnvironment env = new SimEnvironment(p);
        StringBuilder out = new StringBuilder();
        env.serial().addListener(c -> { if (c.device().equals("U2") && c.port() == 0) synchronized (out) { out.append(c.text()); } });
        CircuitEngine e = new CircuitEngine(s, reg, env);
        try {
            e.solve();
            e.advanceTo(15 * SimTime.MS);
            assertEquals("PING", out.toString(), "radios: " + e.model("RF1").readouts(0) + " / " + e.model("RF2").readouts(0));
        } finally {
            e.dispose();
        }
    }
}
