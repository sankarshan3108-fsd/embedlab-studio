const int FAULT_BTN = 4;
const int ALARM_LED = 18;
const int STATUS_LED = 19;
volatile bool faultTriggered = false;
volatile unsigned long triggerTimeMicros = 0;
void IRAM_ATTR handleFaultISR() {
  faultTriggered = true;
  triggerTimeMicros = micros();
}
void setup() {
  Serial.begin(115200);
  pinMode(FAULT_BTN, INPUT_PULLUP);
  pinMode(ALARM_LED, OUTPUT);
  pinMode(STATUS_LED, OUTPUT);
  attachInterrupt(digitalPinToInterrupt(FAULT_BTN), handleFaultISR, FALLING);
}
void loop() {
  if (faultTriggered) {
    unsigned long latency = micros() - triggerTimeMicros;
    digitalWrite(ALARM_LED, HIGH);
    Serial.printf("[HARD RT] Fault handled! Latency: %lu us\n", latency);
    delay(2000);
    digitalWrite(ALARM_LED, LOW);
    faultTriggered = false;
  }
  digitalWrite(STATUS_LED, !digitalRead(STATUS_LED));
  Serial.println("[SOFT RT] Background telemetry logged.");
  delay(1000);
}
