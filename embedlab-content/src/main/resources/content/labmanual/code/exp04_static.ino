void setup() {
  Serial.begin(115200);
}
void loop() {
  float fixedTemp = 4.5;
  float fixedHumidity = 82.0;
  Serial.printf("{\"node\":\"CS-01\",\"temp_c\":%.2f,\"hum_pct\":%.2f,\"status\":\"OK\"}\n",
                fixedTemp, fixedHumidity);
  delay(1000);
}
