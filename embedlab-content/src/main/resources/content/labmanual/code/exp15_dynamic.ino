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
  Serial.printf("RMS: %.3f | Peak: %.3f | Fault Conf: %.2f | Alarm: %d\n",
                rms, peak, confidence, latchedAlarm);
}
