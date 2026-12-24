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
    Serial.printf("{\"node\":\"CS-01\",\"temp_c\":%.2f,\"alert\":%s}\n",
                  tempC, alert ? "true" : "false");
  }
}
