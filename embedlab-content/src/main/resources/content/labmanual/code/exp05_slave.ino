#include <Wire.h>
void receiveEvent(int bytes) {
  if (Wire.available()) {
    uint8_t state = Wire.read();
    digitalWrite(8, state & 0x01);
    digitalWrite(9, (state >> 1) & 0x01);
  }
}
void setup() {
  pinMode(8, OUTPUT); pinMode(9, OUTPUT);
  Wire.begin(0x08);
  Wire.onReceive(receiveEvent);
}
void loop() {}
