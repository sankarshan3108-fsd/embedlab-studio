package com.embedlab.workspace.sim;

/** Lab-manual programs used by the workspace tests (verbatim from the 25CS211 manual). */
final class ManualSources {
    private ManualSources() {}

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
}
