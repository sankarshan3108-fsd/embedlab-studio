void setup() {
  Serial.begin(115200);
}
void loop() {
  const char* topic = "fleet/asset_01/telemetry";
  const char* payload = "{\"lat\":11.0168,\"lon\":76.9558,\"bat\":98}";
  Serial.printf("[MOCK MQTT PUB] Topic: %s | Payload: %s\n", topic, payload);
  delay(2000);
}
