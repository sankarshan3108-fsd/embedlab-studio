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
