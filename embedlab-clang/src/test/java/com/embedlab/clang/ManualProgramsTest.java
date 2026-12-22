package com.embedlab.clang;

import com.embedlab.clang.ast.Ast;
import com.embedlab.clang.ast.CType;
import com.embedlab.clang.interp.ProgramRunner;
import com.embedlab.mcu.ArduinoMcu;
import com.embedlab.mcu.BoardProfile;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * The lab-manual programs, run unmodified on the ESP32 / Uno model without a circuit (inputs are applied directly to
 * the pins). Circuit-level versions with real parts are in the workspace acceptance tests.
 */
@org.junit.jupiter.api.Timeout(value = 60, unit = java.util.concurrent.TimeUnit.SECONDS)
class ManualProgramsTest {

    private final List<ProgramRunner> runners = new ArrayList<>();

    @AfterEach void cleanup() { runners.forEach(ProgramRunner::kill); }

    /** A board running one program, with its serial output collected. */
    final class Board {
        final ArduinoMcu mcu;
        final ProgramRunner runner;
        final StringBuilder serial = new StringBuilder();

        Board(BoardProfile p, String src) throws CompileException {
            Program prog = Compiler.compile("sketch.ino", n -> n.equals("sketch.ino") ? src : null, Targets.arduino(p));
            mcu = new ArduinoMcu(p, "U1", null);
            mcu.setUartListener((v, c) -> serial.append((char) v));
            runner = new ProgramRunner(prog, mcu);
            runners.add(runner);
            // idle levels for the I2C lines (as if 4.7 kΩ pull-ups were fitted)
            mcu.sampleInput(p.sda, p.vdd, false, true);
            mcu.sampleInput(p.scl, p.vdd, false, true);
        }

        Board runMs(double ms) {
            long end = mcu.cycles() + (long) (ms * mcu.clockHz() / 1000);
            while (mcu.cycles() < end) {
                ProgramRunner.Outcome o = runner.runUntil(end);
                if (o == ProgramRunner.Outcome.FAULT) fail("program faulted: " + runner.fault());
                if (o == ProgramRunner.Outcome.STOPPED || o == ProgramRunner.Outcome.PAUSED) break;
            }
            return this;
        }

        void volts(int pin, double v) { mcu.sampleInput(pin, v, false, true); }

        long global(String name) {
            Ast.Var v = runner.program().globals().stream().filter(x -> x.name.equals(name)).findFirst().orElseThrow();
            if (v.type instanceof CType.Int it) return it.normalize(mcu.read(v.address, it.bytes));
            return mcu.read(v.address, 4);
        }

        List<String> lines() {
            List<String> out = new ArrayList<>();
            for (String l : serial.toString().split("\n")) if (!l.isBlank()) out.add(l.replace("\r", ""));
            return out;
        }
    }

    private Board esp(String src) throws CompileException { return new Board(BoardProfile.ESP32, src); }

    /** Voltage that the ESP32 ADC converts to exactly {@code code}. */
    private static double forCode(int code) { return (code + 0.5) / 4096.0 * 3.3; }

    // ================================================================== Exp 1

    static final String EXP1_STATIC = """
            const int PUMP_PIN = 25;
            void setup() {
              pinMode(PUMP_PIN, OUTPUT);
            }
            void loop() {
              // Static 75% PWM duty cycle (191/255) for 5s ON, 5s OFF
              analogWrite(PUMP_PIN, 191);
              delay(5000);
              analogWrite(PUMP_PIN, 0);
              delay(5000);
            }
            """;

    static final String EXP1_DYNAMIC = """
            const int SENSOR_PIN = 34;
            const int PUMP_PIN = 25;
            const int DRY_THRESHOLD = 2600; // 12-bit ADC threshold
            void setup() {
              Serial.begin(115200);
              pinMode(PUMP_PIN, OUTPUT);
            }
            void loop() {
              int moistureRaw = analogRead(SENSOR_PIN);
              int dutyCycle = 0;
              if (moistureRaw > DRY_THRESHOLD) {
                dutyCycle = map(moistureRaw, DRY_THRESHOLD, 4095, 120, 255);
                dutyCycle = constrain(dutyCycle, 0, 255);
              }
              analogWrite(PUMP_PIN, dutyCycle);
              Serial.printf("ADC: %d | Pump PWM: %d\\n", moistureRaw, dutyCycle);
              delay(200);
            }
            """;

    @Test void exp1StaticPwm75PercentFiveSecondsOnOff() throws Exception {
        Board b = esp(EXP1_STATIC).runMs(1000);
        assertEquals(191, b.mcu.pwmValue(25));
        assertEquals(191 / 256.0, b.mcu.pwmDuty(25), 1e-3, "LEDC 8-bit: 191/256 of each 1 ms period is high");
        assertEquals(1000, b.mcu.pwmFrequency(25));
        b.runMs(4500);                                   // t = 5.5 s: second half
        assertEquals(0.0, b.mcu.pwmDuty(25), 1e-9);
        b.runMs(5000);                                   // t = 10.5 s: on again
        assertEquals(191, b.mcu.pwmValue(25));
    }

    @Test void exp1DynamicMapMatchesHandCalculation() throws Exception {
        Board b = esp(EXP1_DYNAMIC);
        b.volts(34, forCode(3000));
        b.runMs(100);
        // map(3000, 2600, 4095, 120, 255) = (400 × 135) / 1495 + 120 = 36 + 120 = 156 (integer maths)
        assertEquals("ADC: 3000 | Pump PWM: 156", b.lines().get(0));
        assertEquals(156, b.mcu.pwmValue(25));
        b.volts(34, forCode(4095));
        b.runMs(250);
        assertTrue(b.lines().contains("ADC: 4095 | Pump PWM: 255"), b.lines().toString());
        b.volts(34, forCode(2000));                      // wet soil: pump off
        b.runMs(250);
        assertTrue(b.lines().contains("ADC: 2000 | Pump PWM: 0"), b.lines().toString());
        assertEquals(0.0, b.mcu.pwmDuty(25), 1e-9);
    }

    // ================================================================== Exp 2

    static final String EXP2_DYNAMIC = """
            const int FAULT_BTN = 4;
            const int ALARM_LED = 18;
            const int STATUS_LED = 19;
            volatile bool faultTriggered = false;
            volatile unsigned long triggerTimeMicros = 0;
            void IRAM_ATTR handleFaultISR() {
              faultTriggered = true;
              triggerTimeMicros = micros();
            }
            void setup() {
              Serial.begin(115200);
              pinMode(FAULT_BTN, INPUT_PULLUP);
              pinMode(ALARM_LED, OUTPUT);
              pinMode(STATUS_LED, OUTPUT);
              attachInterrupt(digitalPinToInterrupt(FAULT_BTN), handleFaultISR, FALLING);
            }
            void loop() {
              if (faultTriggered) {
                unsigned long latency = micros() - triggerTimeMicros;
                digitalWrite(ALARM_LED, HIGH);
                Serial.printf("[HARD RT] Fault handled! Latency: %lu us\\n", latency);
                delay(2000);
                digitalWrite(ALARM_LED, LOW);
                faultTriggered = false;
              }
              digitalWrite(STATUS_LED, !digitalRead(STATUS_LED));
              Serial.println("[SOFT RT] Background telemetry logged.");
              delay(1000);
            }
            """;

    @Test void exp2InterruptPreemptsAndLatencyIsReported() throws Exception {
        Board b = esp(EXP2_DYNAMIC);
        b.volts(4, 3.3);
        b.runMs(1500);                                   // loop is inside delay(1000)
        assertEquals(0, b.global("faultTriggered"));
        b.volts(4, 0.0);                                 // press: falling edge
        b.runMs(0.01);                                   // 10 µs later the ISR has already run
        assertEquals(1, b.global("faultTriggered"), "the ISR preempts the delay() within microseconds");
        assertEquals(1, b.mcu.interruptCount());
        long isrAt = b.global("triggerTimeMicros");
        assertEquals(1500, isrAt / 1000.0, 0.1);
        b.runMs(1000);
        String hard = b.lines().stream().filter(l -> l.startsWith("[HARD RT]")).findFirst().orElseThrow();
        long latency = Long.parseLong(hard.replaceAll("\\D+", ""));
        // loop() notices the flag only when its delay(1000) that started at t = 1.0 s ends (t ≈ 2.0 s)
        assertEquals(500_000, latency, 2_000, "latency printed = time until loop() polls the flag");
        assertTrue(b.mcu.outputLevel(18), "alarm LED on");
    }

    // ================================================================== Exp 3 (static)

    @Test void exp3StaticRamCounterRestartsAt100() throws Exception {
        Board b = esp("""
                int volatileEnergyUnits = 100; // Stored in SRAM; resets on power loss
                void setup() {
                  Serial.begin(115200);
                  Serial.printf("Booted. Initial RAM Energy Value: %d\\n", volatileEnergyUnits);
                }
                void loop() {
                  volatileEnergyUnits += 10;
                  Serial.printf("Updated RAM Energy Value: %d\\n", volatileEnergyUnits);
                  delay(2000);
                }
                """).runMs(4100);
        assertEquals(List.of("Booted. Initial RAM Energy Value: 100", "Updated RAM Energy Value: 110",
                "Updated RAM Energy Value: 120", "Updated RAM Energy Value: 130"), b.lines());
    }

    // ================================================================== Exp 4

    static final String EXP4_DYNAMIC = """
            #include <Wire.h>
            const int ANALOG_TEMP_PIN = 34;
            const int ALERT_LED = 13;
            hw_timer_t *sampleTimer = NULL;
            volatile bool sampleFlag = false;
            void IRAM_ATTR onTimer() {
              sampleFlag = true;
            }
            void setup() {
              Serial.begin(115200);
              Wire.begin();
              pinMode(ALERT_LED, OUTPUT);
              sampleTimer = timerBegin(1000000); // 1 MHz tick
              timerAttachInterrupt(sampleTimer, &onTimer);
              timerAlarm(sampleTimer, 1000000, true, 0); // 1 second period
            }
            void loop() {
              if (sampleFlag) {
                sampleFlag = false;
                int raw = analogRead(ANALOG_TEMP_PIN);
                float voltage = (raw / 4095.0) * 3.3;
                float tempC = (voltage - 0.5) * 100.0;
                bool alert = (tempC > 8.0);
                digitalWrite(ALERT_LED, alert ? HIGH : LOW);
                Serial.printf("{\\"node\\":\\"CS-01\\",\\"temp_c\\":%.2f,\\"alert\\":%s}\\n",
                              tempC, alert ? "true" : "false");
              }
            }
            """;

    @Test void exp4TimerFramesAt1HzAndAlertAbove8C() throws Exception {
        Board b = esp(EXP4_DYNAMIC);
        b.volts(34, 0.5 + 0.01 * 5.0);                   // TMP36 at 5 °C
        b.runMs(2500);
        assertEquals(2, b.lines().size(), "one frame per second: " + b.lines());
        assertTrue(b.lines().get(0).contains("\"alert\":false"));
        assertFalse(b.mcu.outputLevel(13));
        b.volts(34, 0.5 + 0.01 * 10.0);                  // 10 °C > 8 °C
        b.runMs(1000);
        String last = b.lines().get(b.lines().size() - 1);
        assertTrue(last.startsWith("{\"node\":\"CS-01\",\"temp_c\":9.9"), last);
        assertTrue(last.endsWith("\"alert\":true}"), last);
        assertTrue(b.mcu.outputLevel(13), "over-temperature LED on");
    }

    // ================================================================== Exp 5 (master side without a slave)

    static final String EXP5_DYNAMIC_MASTER = """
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

    @Test void exp5NackWithoutSlaveAndParseIntExtraZero() throws Exception {
        Board b = esp(EXP5_DYNAMIC_MASTER).runMs(50);
        b.mcu.uartReceive("2".getBytes(StandardCharsets.ISO_8859_1));          // "No line ending"
        b.runMs(1500);
        assertEquals(List.of("Enter zone bitmask (0-3):", "Sent 0x02 to Slave 0x08 -> ACK Status: 2"), b.lines(),
                "no slave on the bus: address NACK → endTransmission() returns 2");
        b.mcu.uartReceive("3\n".getBytes(StandardCharsets.ISO_8859_1));        // "Newline": the '\n' stays behind
        b.runMs(3000);
        List<String> l = b.lines();
        assertEquals("Sent 0x03 to Slave 0x08 -> ACK Status: 2", l.get(2));
        assertEquals("Sent 0x00 to Slave 0x08 -> ACK Status: 2", l.get(3), "parseInt() times out on the lone '\\n' and returns 0");
    }

    @Test void exp5StaticRangeForCompiles() throws Exception {
        Board b = esp("""
                #include <Wire.h>
                const uint8_t SLAVE_ADDR = 0x08;
                void setup() {
                  Wire.begin();
                }
                void loop() {
                  uint8_t patterns[] = {0b01, 0b10, 0b11, 0b00};
                  for (uint8_t p : patterns) {
                    Wire.beginTransmission(SLAVE_ADDR);
                    Wire.write(p);
                    Wire.endTransmission();
                    delay(1000);
                  }
                }
                """).runMs(2500);
        assertFalse(b.runner.state() == ProgramRunner.State.FAULTED);
    }

    // ================================================================== Exp 6 (static)

    @Test void exp6StaticMockPublishEveryTwoSeconds() throws Exception {
        Board b = esp("""
                void setup() {
                  Serial.begin(115200);
                }
                void loop() {
                  const char* topic = "fleet/asset_01/telemetry";
                  const char* payload = "{\\"lat\\":11.0168,\\"lon\\":76.9558,\\"bat\\":98}";
                  Serial.printf("[MOCK MQTT PUB] Topic: %s | Payload: %s\\n", topic, payload);
                  delay(2000);
                }
                """).runMs(4100);
        assertEquals(3, b.lines().size());
        assertEquals("[MOCK MQTT PUB] Topic: fleet/asset_01/telemetry | Payload: {\"lat\":11.0168,\"lon\":76.9558,\"bat\":98}", b.lines().get(0));
    }

    // ================================================================== Exp 12 (dynamic, MCU side)

    @Test void exp12ReadsParallelBus() throws Exception {
        Board b = esp("""
                const int BUS_PINS[4] = {16, 17, 18, 19};
                const int OVF_PIN = 23;
                void setup() {
                  Serial.begin(115200);
                  for (int i = 0; i < 4; i++) pinMode(BUS_PINS[i], INPUT);
                  pinMode(OVF_PIN, INPUT);
                }
                void loop() {
                  uint8_t fpgaCount = 0;
                  for (int i = 0; i < 4; i++) {
                    fpgaCount |= (digitalRead(BUS_PINS[i]) << i);
                  }
                  bool overflow = digitalRead(OVF_PIN);
                  Serial.printf("FPGA Hardware Count: %u | Overflow Flag: %d\\n", fpgaCount, overflow);
                  delay(250);
                }
                """);
        int[] pins = {16, 17, 18, 19};
        for (int i = 0; i < 4; i++) b.volts(pins[i], 3.3);   // 15
        b.volts(23, 3.3);
        b.runMs(100);
        assertEquals("FPGA Hardware Count: 15 | Overflow Flag: 1", b.lines().get(0));
        b.volts(16, 0); b.volts(18, 0); b.volts(23, 0);       // 0b1010 = 10
        b.runMs(250);
        assertEquals("FPGA Hardware Count: 10 | Overflow Flag: 0", b.lines().get(1));
    }

    // ================================================================== Exp 13

    static final String EXP13_STATIC = """
            #include <Arduino.h>
            const int WIN_SIZE = 8;
            float rawBuffer[WIN_SIZE] = {102.0, 105.0, 110.0, 98.0, 120.0, 115.0, 101.0, 108.0};
            void setup() {
              Serial.begin(115200);
              float sum = 0;
              for (int i = 0; i < WIN_SIZE; i++) sum += rawBuffer[i];
              float mean = sum / WIN_SIZE;
              Serial.print("Normalized Feature Window: [");
              for (int i = 0; i < WIN_SIZE; i++) {
                float norm = (rawBuffer[i] - mean) / 20.0;
                Serial.printf("%.3f%s", norm, (i < WIN_SIZE - 1) ? ", " : "]\\n");
              }
            }
            void loop() {}
            """;

    @Test void exp13StaticGivesTheCorrectedVector() throws Exception {
        Board b = esp(EXP13_STATIC).runMs(100);
        // mean 107.375; the manual's -0.369 / -0.219 are off by 0.1
        assertEquals("Normalized Feature Window: [-0.269, -0.119, 0.131, -0.469, 0.631, 0.381, -0.319, 0.031]", b.lines().get(0));
    }

    @Test void exp13DynamicRmsRisesWhenShaken() throws Exception {
        Board b = esp("""
                #include <Arduino.h>
                #include <math.h>
                const int VIB_PIN = 34;
                const int WIN_SIZE = 32;
                float window[WIN_SIZE];
                void setup() {
                  Serial.begin(115200);
                }
                void loop() {
                  float sum = 0.0;
                  for (int i = 0; i < WIN_SIZE; i++) {
                    window[i] = (analogRead(VIB_PIN) / 4095.0) * 2.0 - 1.0;
                    sum += window[i];
                    delay(10); // 100 Hz sampling rate
                  }
                  float mean = sum / WIN_SIZE;
                  float sqSum = 0.0;
                  for (int i = 0; i < WIN_SIZE; i++) {
                    float centered = window[i] - mean;
                    sqSum += centered * centered;
                  }
                  float rms = sqrt(sqSum / WIN_SIZE);
                  Serial.printf("Window Complete -> Mean: %.4f | Dynamic RMS Feature: %.4f\\n", mean, rms);
                }
                """);
        b.volts(34, 1.65);
        b.runMs(330);
        assertTrue(b.lines().get(0).endsWith("Dynamic RMS Feature: 0.0000"), b.lines().get(0));
        // shake: alternate between two levels every 10 ms sample
        for (int k = 0; k < 40; k++) { b.volts(34, k % 2 == 0 ? 2.8 : 0.5); b.runMs(10); }
        String last = b.lines().get(b.lines().size() - 1);
        double rms = Double.parseDouble(last.substring(last.lastIndexOf(':') + 1).trim());
        assertTrue(rms > 0.5, last);
    }

    // ================================================================== Exp 14 (dynamic)

    @Test void exp14QuantizeClampsAtBothEnds() throws Exception {
        Board b = esp("""
                #include <Arduino.h>
                const float INPUT_SCALE = 0.007843f;
                const int8_t INPUT_ZERO_POINT = 0;
                int8_t quantizeFloat(float val) {
                  int32_t q = round(val / INPUT_SCALE) + INPUT_ZERO_POINT;
                  return (int8_t)constrain(q, -128, 127);
                }
                int8_t qp, qn, qz, qh;
                void setup() {
                  qp = quantizeFloat(1.0);
                  qn = quantizeFloat(-1.0);
                  qz = quantizeFloat(0.0);
                  qh = quantizeFloat(0.5);
                }
                void loop() {}
                """).runMs(10);
        assertEquals(127, b.global("qp"), "round(127.5) = 128 → clamped to 127");
        assertEquals(-128, b.global("qn"), "round(-127.5) = -128 (halves away from zero)");
        assertEquals(0, b.global("qz"));
        assertEquals(64, b.global("qh"));
    }

    @Test void exp14DynamicPrintsQuantizedInputsAndScore() throws Exception {
        Board b = esp("""
                #include <Arduino.h>
                const float INPUT_SCALE = 0.007843f;
                const int8_t INPUT_ZERO_POINT = 0;
                int8_t quantizeFloat(float val) {
                  int32_t q = round(val / INPUT_SCALE) + INPUT_ZERO_POINT;
                  return (int8_t)constrain(q, -128, 127);
                }
                void setup() {
                  Serial.begin(115200);
                }
                void loop() {
                  float feat1 = (analogRead(34) / 4095.0) * 2.0 - 1.0;
                  float feat2 = (analogRead(35) / 4095.0) * 2.0 - 1.0;
                  unsigned long t0 = micros();
                  int8_t q_in[2] = {quantizeFloat(feat1), quantizeFloat(feat2)};
                  int8_t q_score = (abs(q_in[0]) + abs(q_in[1])) > 90 ? 110 : -100;
                  unsigned long inferTime = micros() - t0;
                  Serial.printf("Quantized Input: [%d, %d] | Output Score: %d | Latency: %lu us\\n",
                                q_in[0], q_in[1], q_score, inferTime);
                  delay(500);
                }
                """);
        b.volts(34, forCode(4095));                       // feat1 = +1.0
        b.volts(35, forCode(0));                          // feat2 = -1.0
        b.runMs(100);
        String l = b.lines().get(0);
        assertTrue(l.startsWith("Quantized Input: [127, -128] | Output Score: 110 | Latency: "), l);
        long us = Long.parseLong(l.substring(l.lastIndexOf(':') + 1).replace("us", "").trim());
        assertTrue(us < 100, "tens of microseconds at most: " + l);
    }

    // ================================================================== Exp 15 (static)

    @Test void exp15StaticAlarmOnlyAtFrame5() throws Exception {
        Board b = esp("""
                #include <Arduino.h>
                const float THRESHOLD = 0.80;
                const int REQUIRED_CONSECUTIVE = 3;
                void setup() {
                  Serial.begin(115200);
                  float testScores[] = {0.20, 0.85, 0.30, 0.82, 0.88, 0.91};
                  int streak = 0;
                  for (int i = 0; i < 6; i++) {
                    streak = (testScores[i] >= THRESHOLD) ? streak + 1 : 0;
                    bool alarm = (streak >= REQUIRED_CONSECUTIVE);
                    Serial.printf("Frame %d | Conf: %.2f | Streak: %d | Alarm: %s\\n",
                                  i, testScores[i], streak, alarm ? "TRIGGERED" : "IDLE");
                  }
                }
                void loop() {}
                """).runMs(100);
        List<String> l = b.lines();
        assertEquals(6, l.size());
        assertEquals("Frame 1 | Conf: 0.85 | Streak: 1 | Alarm: IDLE", l.get(1), "the single spike is ignored");
        for (int i = 0; i < 5; i++) assertTrue(l.get(i).endsWith("IDLE"), l.get(i));
        assertEquals("Frame 5 | Conf: 0.91 | Streak: 3 | Alarm: TRIGGERED", l.get(5));
    }

    // ================================================================== board rules

    @Test void esp32InputOnlyPinsCannotDrive() throws Exception {
        Board b = esp("void setup() { pinMode(34, OUTPUT); digitalWrite(34, HIGH); }\nvoid loop() {}\n").runMs(5);
        assertNotEquals(ArduinoMcu.OUTPUT, b.mcu.pinModeOf(34));
        assertTrue(b.mcu.drainWarnings().stream().anyMatch(w -> w.contains("input-only")));
    }

    @Test void unoHasTenBitAdcAndInterruptOnlyOnPins2And3() throws Exception {
        Board b = new Board(BoardProfile.UNO, """
                int v;
                void setup() { v = analogRead(A0); }
                void loop() {}
                """);
        b.volts(14, 2.5);
        b.runMs(5);
        assertEquals(512, b.global("v"), "2.5 V of 5 V on 10 bits");
        CompileException none = null;
        Board bad = new Board(BoardProfile.UNO, "void isr() {}\nvoid setup() { attachInterrupt(digitalPinToInterrupt(7), isr, RISING); }\nvoid loop() {}\n");
        bad.runner.runUntil(bad.mcu.cycles() + 80_000);
        assertEquals(ProgramRunner.State.FAULTED, bad.runner.state());
        assertTrue(bad.runner.fault().getMessage().contains("pins 2 and 3"), bad.runner.fault().getMessage());
        assertNull(none);
    }
}
