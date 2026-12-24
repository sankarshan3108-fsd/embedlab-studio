const int PUMP_PIN = 25;
void setup() {
  pinMode(PUMP_PIN, OUTPUT);
}
void loop() {
  // Static 75% PWM duty cycle (191/255) for 5s ON, 5s OFF
  analogWrite(PUMP_PIN, 191);
  delay(5000);
  analogWrite(PUMP_PIN, 0);
  delay(5000);
}
