package com.embedlab.workspace.examples;

import com.embedlab.circuit.api.PinDef;
import com.embedlab.circuit.model.Schematic;
import com.embedlab.circuit.model.Schematic.PlacedComponent;
import com.embedlab.circuit.model.Schematic.Pt;
import com.embedlab.circuit.netlist.Geometry;
import com.embedlab.circuit.registry.ComponentRegistry;
import com.embedlab.workspace.model.LabRecord;
import com.embedlab.workspace.model.Practical;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

/**
 * Ready-made example practicals (case studies): complete circuits with working programs that students open from the
 * course topics or File → Open Example. Each one is an ordinary unsaved practical, so students change and save it like
 * their own work. Connections use net labels (same name = connected). Every example is run in the test suite.
 */
public final class Examples {
    private Examples() {}

    public record Example(String id, String title, String summary, List<String> topics, String tryThis, Consumer<Builder> build) {
        public Practical create(ComponentRegistry reg) {
            Practical p = new Practical();
            p.title = title;
            p.record.practicalTitle = title;
            LabRecord.Section aim = p.record.section(LabRecord.Kind.AIM);
            if (aim != null) aim.text = summary;
            build.accept(new Builder(p, reg));
            return p;
        }
    }

    /** Places parts and connects pins by net name. */
    public static final class Builder {
        public final Practical p;
        private final ComponentRegistry reg;
        private int labels;

        Builder(Practical p, ComponentRegistry reg) { this.p = p; this.reg = reg; }

        public Builder part(String id, String type, int x, int y, String... kv) {
            PlacedComponent c = new PlacedComponent(id, type, x, y);
            for (int i = 0; i + 1 < kv.length; i += 2) c.props.put(kv[i], kv[i + 1]);
            p.schematic.components.add(c);
            return this;
        }

        public Builder rotated(String id, int rotation) {
            p.schematic.component(id).orElseThrow().rotation = rotation;
            return this;
        }

        /** Connects "ID:PIN" pins to the net called {@code name}. */
        public Builder net(String name, String... pins) {
            for (String cp : pins) {
                String[] x = cp.split(":", 2);
                PlacedComponent c = p.schematic.component(x[0]).orElseThrow(() -> new IllegalArgumentException("no part " + x[0]));
                PinDef pin = reg.get(c.type).pins(c).stream().filter(d -> d.name().equals(x[1])).findFirst()
                        .orElseThrow(() -> new IllegalArgumentException(c.type + " has no pin " + x[1]));
                Pt at = Geometry.pinWorld(c, pin);
                p.schematic.labels.add(new Schematic.NetLabel("N" + (++labels), name, at.x, at.y));
            }
            return this;
        }

        public Builder code(String file, String language, String source) {
            p.sources.add(new Practical.SourceFile(file, language, source));
            return this;
        }

        /** An LED with its series resistor from {@code pin} to ground. */
        public Builder led(String n, String colour, String pin, int x, int y) {
            part("R" + n, "RESISTOR", x, y, "resistance", "220");
            part("D" + n, "LED", x + 120, y, "color", colour);
            net("LED" + n, "R" + n + ":2", "D" + n + ":A");
            net(pin.replace(':', '_'), pin, "R" + n + ":1");
            net("0V", "D" + n + ":K");
            return this;
        }
    }

    private static final List<Example> ALL = new ArrayList<>();

    public static List<Example> all() { return List.copyOf(ALL); }

    public static Example byId(String id) {
        return ALL.stream().filter(e -> e.id().equals(id)).findFirst().orElseThrow(() -> new IllegalArgumentException("No example " + id));
    }

    // ------------------------------------------------------------------ the examples

    static final String TRAFFIC = """
            #include <Arduino.h>
            // Traffic light with a pedestrian request button: a timed state machine.
            // Times are shortened for the simulation (real crossings: green >= 20 s, amber 3 s, walk 10 s).
            #define CAR_RED    PA1
            #define CAR_AMBER  PA2
            #define CAR_GREEN  PA3
            #define WALK       PA5
            #define DONT_WALK  PA7
            #define BUTTON     PB12

            enum State { GREEN, AMBER, RED_WALK, RED_CLEAR };
            enum State state = GREEN;
            unsigned long entered = 0;
            int request = 0;

            const unsigned long GREEN_MIN = 2000;
            const unsigned long AMBER_TIME = 1000;
            const unsigned long WALK_TIME = 2000;
            const unsigned long CLEAR_TIME = 500;

            // One place sets all outputs, so cars and pedestrians can never get green together.
            void lights(int red, int amber, int green, int walk) {
                digitalWrite(CAR_RED, red);
                digitalWrite(CAR_AMBER, amber);
                digitalWrite(CAR_GREEN, green);
                digitalWrite(WALK, walk);
                digitalWrite(DONT_WALK, !walk);
            }

            void enter(enum State s) {
                state = s;
                entered = millis();
                switch (s) {
                    case GREEN:     lights(0, 0, 1, 0); break;
                    case AMBER:     lights(0, 1, 0, 0); break;
                    case RED_WALK:  lights(1, 0, 0, 1); break;
                    case RED_CLEAR: lights(1, 0, 0, 0); break;
                }
                Serial.print(entered);
                Serial.print(" ms  state ");
                Serial.println(s);
            }

            void setup() {
                Serial.begin(9600);
                pinMode(CAR_RED, OUTPUT);
                pinMode(CAR_AMBER, OUTPUT);
                pinMode(CAR_GREEN, OUTPUT);
                pinMode(WALK, OUTPUT);
                pinMode(DONT_WALK, OUTPUT);
                pinMode(BUTTON, INPUT_PULLUP);       // button to GND: pressed = LOW
                enter(GREEN);
            }

            void loop() {
                if (digitalRead(BUTTON) == LOW) request = 1;   // remember the request
                unsigned long t = millis() - entered;
                switch (state) {
                    case GREEN:     if (request && t >= GREEN_MIN) enter(AMBER); break;
                    case AMBER:     if (t >= AMBER_TIME) enter(RED_WALK); break;
                    case RED_WALK:  if (t >= WALK_TIME) { request = 0; enter(RED_CLEAR); } break;
                    case RED_CLEAR: if (t >= CLEAR_TIME) enter(GREEN); break;
                }
                delay(10);
            }
            """;

    static final String THERMOMETER = """
            #include <Arduino.h>
            #include <LiquidCrystal.h>
            // Digital thermometer: LM35 (10 mV/°C) on PA1, average of 8 samples, 16x2 LCD,
            // over-temperature LED with hysteresis (on above 40 °C, off below 38 °C).
            LiquidCrystal lcd(PB0, PB1, PB2, PB3, PB4, PB5);   // RS, E, D4, D5, D6, D7
            #define ALARM PA5
            int alarm = 0;

            float readTemp() {
                long sum = 0;
                for (int i = 0; i < 8; i++) sum += analogRead(A1);
                float volts = sum / 8.0 * 5.0 / 4096;            // board I/O and ADC reference: 5 V
                return volts * 100;                              // 10 mV per °C
            }

            void setup() {
                Serial.begin(9600);
                pinMode(ALARM, OUTPUT);
                lcd.begin(16, 2);
                lcd.print("Thermometer");
            }

            void loop() {
                float t = readTemp();
                if (!alarm && t > 40) alarm = 1;
                if (alarm && t < 38) alarm = 0;
                digitalWrite(ALARM, alarm);
                lcd.setCursor(0, 1);
                lcd.print("T=");
                lcd.print(t, 1);
                lcd.print(" C ");
                lcd.print(alarm ? "HOT " : "OK  ");
                Serial.print("temp:");
                Serial.println(t, 1);
                delay(500);
            }
            """;

    static final String PARKING = """
            #include <Arduino.h>
            // Parking sensor: HC-SR04 distance -> beep rate and three LEDs.
            #define TRIG PC8
            #define ECHO PC9
            #define BUZZ PA6           // passive buzzer on a timer pin (tone)
            #define LED_FAR   PA1      // green  > 100 cm
            #define LED_NEAR  PA2      // amber  30..100 cm
            #define LED_STOP  PA3      // red    < 30 cm

            void setup() {
                pinMode(TRIG, OUTPUT);
                pinMode(ECHO, INPUT);
                pinMode(LED_FAR, OUTPUT);
                pinMode(LED_NEAR, OUTPUT);
                pinMode(LED_STOP, OUTPUT);
                Serial.begin(9600);
            }

            void loop() {
                digitalWrite(TRIG, HIGH);
                delayMicroseconds(10);
                digitalWrite(TRIG, LOW);
                unsigned long us = pulseIn(ECHO, HIGH, 30000);   // 0 = no echo within 30 ms
                int cm = us / 58;
                Serial.print("cm:");
                Serial.println(cm);
                digitalWrite(LED_FAR,  us == 0 || cm > 100);
                digitalWrite(LED_NEAR, cm >= 30 && cm <= 100);
                digitalWrite(LED_STOP, us != 0 && cm < 30);
                if (us != 0 && cm < 100) {
                    tone(BUZZ, 2000, 30);               // short beep
                    delay(cm * 4);                      // closer = faster beeps
                } else {
                    delay(60);                          // HC-SR04 needs ~60 ms between measurements
                }
            }
            """;

    static final String LOGGER = """
            #include <Arduino.h>
            #include <Wire.h>
            // Data logger: light (LDR divider on PA0) and temperature (LM35 on PA1) every 500 ms.
            // Each record is stored in a 24C02 EEPROM (I2C address 0x50) and printed for the Serial Plotter.
            // Send 'd' in the Serial Monitor to dump all stored records as CSV.
            #define EEPROM_ADDR 0x50
            int count = 0;                 // records stored (2 bytes each, 128 fit in 256 bytes)
            unsigned long last = 0;

            void eepromWrite(int addr, int value) {
                Wire.beginTransmission(EEPROM_ADDR);
                Wire.write(addr);
                Wire.write(value);
                Wire.endTransmission();
                delay(5);                  // the EEPROM needs 5 ms to program a byte
            }

            int eepromRead(int addr) {
                Wire.beginTransmission(EEPROM_ADDR);
                Wire.write(addr);
                Wire.endTransmission();
                Wire.requestFrom(EEPROM_ADDR, 1);
                return Wire.read();
            }

            void setup() {
                Serial.begin(9600);
                Wire.begin();
            }

            void loop() {
                if (millis() - last >= 500 && count < 128) {
                    last = millis();
                    int light = analogRead(A0) >> 4;                    // 0..255
                    int temp = analogRead(A1) * 330L / 4096;            // °C at 3.3 V reference
                    eepromWrite(count * 2, light);
                    eepromWrite(count * 2 + 1, temp);
                    count++;
                    Serial.print("light:");
                    Serial.print(light);
                    Serial.print(" temp:");
                    Serial.println(temp);
                }
                if (Serial.available() && Serial.read() == 'd') {
                    Serial.println("record,light,temp");
                    for (int i = 0; i < count; i++) {
                        Serial.print(i);
                        Serial.print(",");
                        Serial.print(eepromRead(i * 2));
                        Serial.print(",");
                        Serial.println(eepromRead(i * 2 + 1));
                    }
                }
                delay(10);
            }
            """;

    static final String MOTOR = """
            #include <Arduino.h>
            // DC motor speed control: potentiometer -> PWM on the L293D enable pin; a button reverses direction.
            #define POT     A0
            #define ENABLE  PA6        // TIM0 PWM
            #define IN1     PB10
            #define IN2     PB11
            #define BUTTON  PB12
            int forward = 1;
            int lastButton = HIGH;

            void setup() {
                pinMode(IN1, OUTPUT);
                pinMode(IN2, OUTPUT);
                pinMode(BUTTON, INPUT_PULLUP);
                Serial.begin(9600);
            }

            void loop() {
                int raw = analogRead(POT);            // 0..4095
                int duty = raw >> 4;                  // 0..255 for analogWrite
                analogWrite(ENABLE, duty);
                int b = digitalRead(BUTTON);
                if (b == LOW && lastButton == HIGH) forward = !forward;   // falling edge = press
                lastButton = b;
                digitalWrite(IN1, forward);
                digitalWrite(IN2, !forward);
                Serial.print("duty:");
                Serial.println(duty * 100 / 255);
                delay(50);
            }
            """;

    static final String CAN_SENSOR = """
            #include <Arduino.h>
            #include <CAN.h>
            // CAN node A: reads a potentiometer and sends it as message 0x100 every 100 ms.
            void setup() {
                Serial.begin(9600);
                CAN.begin(125E3);
            }
            void loop() {
                int raw = analogRead(A0);
                CAN.beginPacket(0x100);
                CAN.write(raw >> 8);
                CAN.write(raw & 0xFF);
                CAN.endPacket();
                Serial.print("sent ");
                Serial.println(raw);
                delay(100);
            }
            """;

    static final String CAN_DISPLAY = """
            #include <Arduino.h>
            #include <CAN.h>
            // CAN node B: receives message 0x100 and shows the value as LED brightness and on the serial port.
            void setup() {
                Serial.begin(9600);
                CAN.begin(125E3);
            }
            void loop() {
                if (CAN.parsePacket() && CAN.packetId() == 0x100) {
                    int raw = CAN.read() << 8;
                    raw |= CAN.read();
                    analogWrite(PA6, raw >> 4);
                    Serial.print("0x100 value ");
                    Serial.println(raw);
                }
            }
            """;

    static final String CHASER = """
            ; LED chaser on P1 (LEDs active-low: 5 V -> resistor -> LED -> pin).
            ; Timer 0 in mode 1 makes a 50 ms delay at 11.0592 MHz: 46080 counts -> reload 65536 - 46080 = 4C00H.
                    ORG   0000H
                    MOV   TMOD, #01H        ; timer 0, mode 1 (16-bit)
                    MOV   A, #0FEH          ; one LED on (bit = 0)
            LOOP:   MOV   P1, A
                    ACALL DELAY50
                    RL    A                 ; next LED
                    SJMP  LOOP

            DELAY50:
                    MOV   TH0, #4CH
                    MOV   TL0, #00H
                    SETB  TR0
                    JNB   TF0, $            ; wait for overflow
                    CLR   TR0
                    CLR   TF0
                    RET
                    END
            """;

    static {
        ALL.add(new Example("traffic-light", "Traffic light with pedestrian button",
                "A traffic light for cars plus walk / don't-walk lights, run by a timed state machine; the button requests a crossing.",
                List.of("state-machines", "case-studies"),
                "Run, then press SW1 (click it on the Workbench): after the minimum green time the lights go amber, red + walk, then back. Watch the states in the Serial Monitor; put PA1–PA3 on the logic analyzer.",
                b -> {
                    b.code("traffic.c", "c", TRAFFIC);
                    b.part("U1", "VMCU_BOARD", 0, 0, "program", "traffic.c");
                    b.part("G0", "GROUND", -480, 320);
                    b.net("0V", "G0:GND", "U1:GND");
                    b.led("1", "red", "U1:PA1", -430, -140);
                    b.led("2", "yellow", "U1:PA2", -430, -60);
                    b.led("3", "green", "U1:PA3", -430, 20);
                    b.led("4", "green", "U1:PA5", -430, 120);
                    b.led("5", "red", "U1:PA7", -430, 200);
                    b.part("SW1", "PUSH_BUTTON", 330, 90);
                    b.net("BTN", "U1:PB12", "SW1:1");
                    b.net("0V", "SW1:2");
                }));

        ALL.add(new Example("thermometer", "Digital thermometer (LM35 + LCD)",
                "Measures temperature with an LM35, averages 8 ADC samples, shows it on a 16×2 LCD and switches an alarm LED with hysteresis.",
                List.of("case-studies", "adc-dac-peripheral", "display-interfacing"),
                "Change T1's temperature property while running: above 40 °C the LCD shows HOT and the LED lights; it only turns off below 38 °C.",
                b -> {
                    b.code("thermometer.c", "c", THERMOMETER);
                    b.part("U1", "VMCU_BOARD", 0, 0, "program", "thermometer.c", "io", "5 V");
                    b.part("T1", "LM35", -430, -260, "temperature", "25");
                    b.part("LCD1", "LCD1602", 430, -40);
                    b.part("V5", "VCC", -480, -320, "voltage", "5");
                    b.part("G0", "GROUND", -480, 320);
                    b.net("0V", "G0:GND", "U1:GND", "T1:GND", "LCD1:VSS", "LCD1:RW", "LCD1:V0", "LCD1:K");
                    b.net("5V", "V5:V", "T1:+VS", "LCD1:VDD", "LCD1:A");
                    b.net("TEMP", "T1:VOUT", "U1:PA1");
                    b.net("RS", "U1:PB0", "LCD1:RS");
                    b.net("E", "U1:PB1", "LCD1:E");
                    b.net("D4", "U1:PB2", "LCD1:D4");
                    b.net("D5", "U1:PB3", "LCD1:D5");
                    b.net("D6", "U1:PB4", "LCD1:D6");
                    b.net("D7", "U1:PB5", "LCD1:D7");
                    b.led("1", "red", "U1:PA5", -430, 60);
                }));

        ALL.add(new Example("parking-sensor", "Parking sensor (HC-SR04 + buzzer)",
                "Measures distance with an HC-SR04; three LEDs show far / near / stop and a buzzer beeps faster as the obstacle approaches.",
                List.of("case-studies", "sensor-conditioning"),
                "Change US1's distance property while running (e.g. 150, 60, 20 cm) and watch the LEDs, the beeps on PA6 (oscilloscope) and the distance in the Serial Plotter.",
                b -> {
                    b.code("parking.c", "c", PARKING);
                    b.part("U1", "VMCU_BOARD", 0, 0, "program", "parking.c", "io", "5 V");
                    b.part("US1", "HC_SR04", 0, 340, "distance", "50");
                    b.part("BZ1", "BUZZER", -430, -240, "kind", "passive");
                    b.part("V5", "VCC", 260, 300, "voltage", "5");
                    b.part("G0", "GROUND", -480, 320);
                    b.net("0V", "G0:GND", "U1:GND", "US1:GND", "BZ1:-");
                    b.net("5V", "V5:V", "US1:VCC");
                    b.net("TRIG", "U1:PC8", "US1:TRIG");
                    b.net("ECHO", "U1:PC9", "US1:ECHO");
                    b.net("BUZZ", "U1:PA6", "BZ1:+");
                    b.led("1", "green", "U1:PA1", -430, -120);
                    b.led("2", "yellow", "U1:PA2", -430, -40);
                    b.led("3", "red", "U1:PA3", -430, 40);
                }));

        ALL.add(new Example("data-logger", "Data logger (LDR, LM35, I2C EEPROM)",
                "Samples light and temperature every 500 ms, stores each record in a 24C02 EEPROM over I2C and dumps the log as CSV on request.",
                List.of("case-studies", "i2c-bus"),
                "Open the Serial Plotter to watch light and temperature; change LDR1's lux or T1's temperature. Type d in the Serial Monitor and press Send to dump the stored records.",
                b -> {
                    b.code("logger.c", "c", LOGGER);
                    b.part("U1", "VMCU_BOARD", 0, 0, "program", "logger.c");
                    b.part("LDR1", "LDR", -430, -260, "lux", "100");
                    b.part("R1", "RESISTOR", -430, -160, "resistance", "10k");
                    b.part("T1", "LM35", -430, 0, "temperature", "25");
                    b.part("EE1", "EEPROM_24C02", 430, 60);
                    b.part("R2", "RESISTOR", 430, -200, "resistance", "4.7k");
                    b.part("R3", "RESISTOR", 430, -120, "resistance", "4.7k");
                    b.part("V3", "VCC", -480, -320, "voltage", "3.3");
                    b.part("V5", "VCC", -380, -320, "voltage", "5");
                    b.part("G0", "GROUND", -480, 320);
                    b.net("0V", "G0:GND", "U1:GND", "R1:2", "T1:GND", "EE1:GND", "EE1:A0", "EE1:A1", "EE1:A2", "EE1:WP");
                    b.net("3V3", "V3:V", "LDR1:1", "EE1:VCC", "R2:2", "R3:2");
                    b.net("5V", "V5:V", "T1:+VS");             // the LM35 needs at least 4 V; its output (10 mV/°C) suits the 3.3 V ADC
                    b.net("LIGHT", "LDR1:2", "R1:1", "U1:PA0");
                    b.net("TEMP", "T1:VOUT", "U1:PA1");
                    b.net("SCL", "U1:PB8", "EE1:SCL", "R2:1");
                    b.net("SDA", "U1:PB9", "EE1:SDA", "R3:1");
                }));

        ALL.add(new Example("motor-control", "DC motor speed and direction control",
                "A potentiometer sets the PWM duty on an L293D enable pin; a button reverses the motor through the H-bridge inputs.",
                List.of("driving-loads", "timers-pwm"),
                "Turn RV1 (position property) and watch the motor speed; press SW1 to reverse. Put PA6 on the oscilloscope to see the PWM duty change.",
                b -> {
                    b.code("motor.c", "c", MOTOR);
                    b.part("U1", "VMCU_BOARD", 0, 0, "program", "motor.c");
                    b.part("RV1", "POTENTIOMETER", -430, -220, "position", "50");
                    b.part("DRV", "L293D", 440, 0);
                    b.part("M1", "DC_MOTOR", 720, 0);
                    b.part("SW1", "PUSH_BUTTON", 330, 240);
                    b.part("V3", "VCC", -480, -320, "voltage", "3.3");
                    b.part("V5", "VCC", 360, -320, "voltage", "5");
                    b.part("V6", "VCC", 540, -320, "voltage", "6");
                    b.part("G0", "GROUND", -480, 320);
                    b.net("0V", "G0:GND", "U1:GND", "RV1:B", "DRV:GND", "DRV:GND2", "DRV:GND3", "DRV:GND4", "SW1:2");
                    b.net("3V3", "V3:V", "RV1:A");
                    b.net("5V", "V5:V", "DRV:VCC1");
                    b.net("VMOT", "V6:V", "DRV:VCC2");
                    b.net("POT", "RV1:W", "U1:PA0");
                    b.net("EN", "U1:PA6", "DRV:EN1");
                    b.net("IN1", "U1:PB10", "DRV:1A");
                    b.net("IN2", "U1:PB11", "DRV:2A");
                    b.net("MA", "DRV:1Y", "M1:+");
                    b.net("MB", "DRV:2Y", "M1:-");
                    b.net("0V", "DRV:EN2", "DRV:3A", "DRV:4A");   // unused second bridge: inputs tied low, never floating
                    b.net("BTN", "U1:PB12", "SW1:1");
                }));

        ALL.add(new Example("can-nodes", "CAN network: sensor node and display node",
                "Two VMCU boards on a CAN bus at 125 kbit/s: node A sends a potentiometer reading as message 0x100, node B shows it as LED brightness.",
                List.of("can-bus"),
                "Decode CANH/RX on the logic analyzer (CAN decoder, 125 kbit/s) and turn RV1. Two boards on a fast bus simulate slower than real time.",
                b -> {
                    b.code("node_a.c", "c", CAN_SENSOR);
                    b.code("node_b.c", "c", CAN_DISPLAY);
                    b.part("U1", "VMCU_BOARD", 0, 0, "program", "node_a.c", "io", "5 V");
                    b.part("U2", "VMCU_BOARD", 0, 640, "program", "node_b.c", "io", "5 V");
                    b.part("X1", "CAN_XCVR", 420, 0);
                    b.part("X2", "CAN_XCVR", 420, 640);
                    b.part("RT1", "RESISTOR", 650, 220, "resistance", "120");
                    b.part("RT2", "RESISTOR", 650, 480, "resistance", "120");
                    b.part("RV1", "POTENTIOMETER", -430, -220, "position", "50");
                    b.part("V5", "VCC", -480, -320, "voltage", "5");
                    b.part("G0", "GROUND", -480, 320);
                    b.net("0V", "G0:GND", "U1:GND", "U2:GND", "X1:GND", "X2:GND", "RV1:B");
                    b.net("5V", "V5:V", "X1:VCC", "X2:VCC", "RV1:A");
                    b.net("POT", "RV1:W", "U1:PA0");
                    b.net("TXA", "U1:PA12", "X1:TXD");
                    b.net("RXA", "U1:PA11", "X1:RXD");
                    b.net("TXB", "U2:PA12", "X2:TXD");
                    b.net("RXB", "U2:PA11", "X2:RXD");
                    b.net("CANH", "X1:CANH", "X2:CANH", "RT1:1", "RT2:1");
                    b.net("CANL", "X1:CANL", "X2:CANL", "RT1:2", "RT2:2");
                    b.led("1", "green", "U2:PA6", -430, 660);
                }));

        ALL.add(new Example("mcs51-chaser", "8051 LED chaser (timer delay)",
                "Eight active-low LEDs on P1 light one after another; the 50 ms delay comes from Timer 0 in mode 1.",
                List.of("mcs51-architecture", "assembly-programming"),
                "Change the reload 4CH/00H to make the chaser faster or slower; check the timing on the logic analyzer (P1.0, P1.1).",
                b -> {
                    b.code("chaser.asm", "asm8051", CHASER);
                    b.part("U1", "I8051_BOARD", 0, 0, "program", "chaser.asm");
                    b.part("V5", "VCC", -560, -320, "voltage", "5");
                    b.part("G0", "GROUND", -480, 320);
                    b.net("0V", "G0:GND", "U1:GND");
                    for (int i = 0; i < 8; i++) {
                        int y = -210 + 60 * i;
                        b.part("R" + (i + 1), "RESISTOR", -470, y, "resistance", "330");
                        b.part("D" + (i + 1), "LED", -330, y, "color", "red");
                        b.net("5V", "R" + (i + 1) + ":1");
                        b.net("L" + i, "R" + (i + 1) + ":2", "D" + (i + 1) + ":A");
                        b.net("P1_" + i, "D" + (i + 1) + ":K", "U1:P1." + i);
                    }
                    b.net("5V", "V5:V");
                }));
    }
}
