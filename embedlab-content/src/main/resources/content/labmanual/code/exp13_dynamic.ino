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
  Serial.printf("Window Complete -> Mean: %.4f | Dynamic RMS Feature: %.4f\n", mean, rms);
}
