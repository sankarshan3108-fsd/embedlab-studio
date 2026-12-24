// --- MASTER CODE (Reads Serial zone commands and addresses Slave 0x08) ---
#include <Wire.h>
const uint8_t SLAVE_ADDR = 0x08;
void setup() {
  Serial.begin(115200);
  Wire.begin();
  Serial.println("Enter zone bitmask (0-3):");
}
void loop() {
  if (Serial.available()) {
    uint8_t cmd = Serial.parseInt();
    Wire.beginTransmission(SLAVE_ADDR);
    Wire.write(cmd);
    uint8_t err = Wire.endTransmission();
    Serial.printf("Sent 0x%02X to Slave 0x08 -> ACK Status: %d\n", cmd, err);
  }
}
