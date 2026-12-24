const int SENSOR_PIN = 34;
const int PUMP_PIN = 25;
const int DRY_THRESHOLD = 2600; // 12-bit ADC threshold
void setup() {
  Serial.begin(115200);
  pinMode(PUMP_PIN, OUTPUT);
}
void loop() {
  int moistureRaw = analogRead(SENSOR_PIN);
  int dutyCycle = 0;
  if (moistureRaw > DRY_THRESHOLD) {
    dutyCycle = map(moistureRaw, DRY_THRESHOLD, 4095, 120, 255);
    dutyCycle = constrain(dutyCycle, 0, 255);
  }
  analogWrite(PUMP_PIN, dutyCycle);
  Serial.printf("ADC: %d | Pump PWM: %d\n", moistureRaw, dutyCycle);
  delay(200);
}
