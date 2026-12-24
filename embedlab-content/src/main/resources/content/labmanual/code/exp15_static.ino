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
    Serial.printf("Frame %d | Conf: %.2f | Streak: %d | Alarm: %s\n",
                  i, testScores[i], streak, alarm ? "TRIGGERED" : "IDLE");
  }
}
void loop() {}
