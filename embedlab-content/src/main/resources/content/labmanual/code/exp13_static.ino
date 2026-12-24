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
    Serial.printf("%.3f%s", norm, (i < WIN_SIZE - 1) ? ", " : "]\n");
  }
}
void loop() {}
