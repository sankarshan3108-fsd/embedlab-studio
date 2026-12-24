#include <Preferences.h>
Preferences nvm;
const int LOAD_PIN = 35;
const int SAVE_BTN = 5;
const int LED_PIN = 2;
float cumulativeEnergy = 0.0;
void setup() {
  Serial.begin(115200);
  pinMode(SAVE_BTN, INPUT_PULLUP);
  pinMode(LED_PIN, OUTPUT);
  nvm.begin("meter_cfg", false);
  cumulativeEnergy = nvm.getFloat("energy_kwh", 0.0);
  Serial.printf("Power-On Recovery -> Restored Energy: %.2f kWh\n", cumulativeEnergy);
}
void loop() {
  float instantPower = (analogRead(LOAD_PIN) / 4095.0) * 5.0;
  cumulativeEnergy += (instantPower / 3600.0);
  Serial.printf("Load: %.2f kW | Cumulative: %.4f kWh\n", instantPower, cumulativeEnergy);
  if (digitalRead(SAVE_BTN) == LOW) {
    nvm.putFloat("energy_kwh", cumulativeEnergy);
    digitalWrite(LED_PIN, HIGH);
    Serial.println("[NVM] Saved state to Flash!");
    delay(500);
    digitalWrite(LED_PIN, LOW);
  }
  delay(1000);
}
