int volatileEnergyUnits = 100; // Stored in SRAM; resets on power loss
void setup() {
  Serial.begin(115200);
  Serial.printf("Booted. Initial RAM Energy Value: %d\n", volatileEnergyUnits);
}
void loop() {
  volatileEnergyUnits += 10;
  Serial.printf("Updated RAM Energy Value: %d\n", volatileEnergyUnits);
  delay(2000);
}
