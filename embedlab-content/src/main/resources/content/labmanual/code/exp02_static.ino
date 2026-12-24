const int ALARM_LED = 18;
const int STATUS_LED = 19;
void setup() {
  Serial.begin(115200);
  pinMode(ALARM_LED, OUTPUT);
  pinMode(STATUS_LED, OUTPUT);
}
void loop() {
  digitalWrite(STATUS_LED, HIGH);
  Serial.println("[LOG] Normal telemetry cycle...");
  delay(1000);
  digitalWrite(STATUS_LED, LOW);
  digitalWrite(ALARM_LED, HIGH);
  Serial.println("[TEST] Simulated alarm check...");
  delay(500);
  digitalWrite(ALARM_LED, LOW);
}
