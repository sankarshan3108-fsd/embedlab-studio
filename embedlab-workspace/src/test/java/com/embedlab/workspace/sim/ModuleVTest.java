package com.embedlab.workspace.sim;

import com.embedlab.workspace.boards.ArduinoBoard;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.util.List;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;

/** Module V on the ESP32 (Exp 13, 14 dynamic, 15) with the analog vibration sensor. */
@Timeout(value = 180, unit = TimeUnit.SECONDS)
class ModuleVTest {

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

    static final String EXP13_DYNAMIC = """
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
            """;

    static final String EXP14_DYNAMIC = """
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
            """;

    static final String EXP15_STATIC = """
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
            """;

    static final String EXP15_DYNAMIC = """
            #include <Arduino.h>
            #include <math.h>
            const int SENSOR_PIN = 34;
            const int ALARM_LED = 18;
            const int BUZZER_PIN = 19;
            const int ACK_BTN = 4;
            int faultStreak = 0;
            bool latchedAlarm = false;
            float runEmbeddedInference(float rmsVib, float peakVib) {
              float logit = (4.5f * rmsVib) + (2.2f * peakVib) - 2.8f;
              return 1.0f / (1.0f + expf(-logit));
            }
            void setup() {
              Serial.begin(115200);
              pinMode(ALARM_LED, OUTPUT);
              pinMode(BUZZER_PIN, OUTPUT);
              pinMode(ACK_BTN, INPUT_PULLUP);
            }
            void loop() {
              float sumSq = 0.0, peak = 0.0;
              for (int i = 0; i < 32; i++) {
                float val = abs((analogRead(SENSOR_PIN) / 4095.0f) * 2.0f - 1.0f);
                sumSq += val * val;
                if (val > peak) peak = val;
                delay(5);
              }
              float rms = sqrtf(sumSq / 32.0f);
              float confidence = runEmbeddedInference(rms, peak);
              if (confidence >= 0.80f) {
                faultStreak++;
                if (faultStreak >= 3) latchedAlarm = true;
              } else {
                faultStreak = 0;
              }
              if (digitalRead(ACK_BTN) == LOW) {
                latchedAlarm = false;
                faultStreak = 0;
              }
              digitalWrite(ALARM_LED, latchedAlarm ? HIGH : LOW);
              digitalWrite(BUZZER_PIN, latchedAlarm ? HIGH : LOW);
              Serial.printf("RMS: %.3f | Peak: %.3f | Fault Conf: %.2f | Alarm: %d\\n",
                            rms, peak, confidence, latchedAlarm);
            }
            """;

    private Bench b;

    @AfterEach void stop() { if (b != null) b.stop(); }

    private Bench esp(String src) {
        return new Bench().board("U1", ArduinoBoard.TYPE_ESP32, 0, 0, src, null, "static").part("G", "GROUND", 0, 400).net("GND", "U1.GND", "G.GND");
    }

    @Test void exp13StaticPrintsTheCorrectedVector() {
        b = esp(EXP13_STATIC).start().runMs(20);
        assertEquals(List.of("Normalized Feature Window: [-0.269, -0.119, 0.131, -0.469, 0.631, 0.381, -0.319, 0.031]"), b.lines("U1"),
                "mean 107.375 — the manual's -0.369, -0.219 are off by 0.1");
    }

    @Test void exp13DynamicRmsRisesWhenShaken() {
        b = esp(EXP13_DYNAMIC).part("S1", "VIBRATION", -300, 0, "amplitude", "2", "noise", "0", "frequency", "25")
                .net("V33", "U1.3V3", "S1.VCC").net("VIB", "S1.AO", "U1.GPIO34").net("GND", "S1.GND").start().runMs(700);
        double calm = rms(b.lines("U1").get(0));
        b.engine.setProperty("S1", "amplitude", "80");
        b.runMs(700);
        List<String> l = b.lines("U1");
        double shaken = rms(l.get(l.size() - 1));
        assertTrue(calm < 0.03, "at rest: " + calm);
        assertTrue(shaken > 0.4, "shaking raises the RMS feature: " + shaken);
    }

    private static double rms(String line) { return Double.parseDouble(line.substring(line.lastIndexOf(':') + 1).trim()); }

    @Test void exp14QuantizesFullScaleInputs() {
        b = esp(EXP14_DYNAMIC).net("V33", "U1.3V3", "U1.GPIO34").net("GND", "U1.GPIO35").start().runMs(50);
        String line = b.lines("U1").get(0);
        assertTrue(line.startsWith("Quantized Input: [127, -128] | Output Score: 110 | Latency: "), "quantize(1.0)=127, quantize(-1.0)=-128 after clamp: " + line);
    }

    @Test void exp15StaticAlarmAtFrame5Only() {
        b = esp(EXP15_STATIC).start().runMs(60);               // six lines at 115200 baud take ≈ 26 ms
        List<String> l = b.lines("U1");
        assertEquals(6, l.size());
        for (int i = 0; i < 6; i++) assertEquals(i == 5, l.get(i).endsWith("Alarm: TRIGGERED"), l.get(i));
        assertEquals("Frame 1 | Conf: 0.85 | Streak: 1 | Alarm: IDLE", l.get(1), "the isolated spike is ignored");
        assertEquals("Frame 5 | Conf: 0.91 | Streak: 3 | Alarm: TRIGGERED", l.get(5));
    }

    @Test void exp15DynamicLatchesAndAckResets() {
        b = esp(EXP15_DYNAMIC).part("S1", "VIBRATION", -300, 0, "amplitude", "0", "noise", "0", "frequency", "25")
                .part("SW", "PUSH_BUTTON", -300, 250)
                .net("V33", "U1.3V3", "S1.VCC").net("VIB", "S1.AO", "U1.GPIO34").net("ACK", "U1.GPIO4", "SW.1").net("GND", "S1.GND", "SW.2")
                .start().runMs(600);
        assertTrue(b.v("U1", "GPIO18") < 0.5, "quiet machine: no alarm");
        b.engine.setProperty("S1", "amplitude", "100");
        b.runMs(300);
        assertTrue(b.v("U1", "GPIO18") < 0.5, "not before three consecutive windows");
        b.runMs(500);
        assertTrue(b.v("U1", "GPIO18") > 3.0 && b.v("U1", "GPIO19") > 3.0, "LED and buzzer latched after 3 windows");
        b.engine.setProperty("S1", "amplitude", "0");
        b.runMs(600);
        assertTrue(b.v("U1", "GPIO18") > 3.0, "stays latched when the vibration stops");
        b.engine.press("SW", true);
        b.runMs(250);
        b.engine.press("SW", false);
        b.runMs(200);
        assertTrue(b.v("U1", "GPIO18") < 0.5, "operator ACK resets the latch");
        assertTrue(b.lines("U1").stream().anyMatch(s -> s.endsWith("Alarm: 1")));
    }
}
