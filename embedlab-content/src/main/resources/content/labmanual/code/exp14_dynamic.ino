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
  Serial.printf("Quantized Input: [%d, %d] | Output Score: %d | Latency: %lu us\n",
                q_in[0], q_in[1], q_score, inferTime);
  delay(500);
}
