const int BUS_PINS[4] = {16, 17, 18, 19};
const int OVF_PIN = 23;
void setup() {
  Serial.begin(115200);
  for (int i = 0; i < 4; i++) pinMode(BUS_PINS[i], INPUT);
  pinMode(OVF_PIN, INPUT);
}
void loop() {
  uint8_t fpgaCount = 0;
  for (int i = 0; i < 4; i++) {
    fpgaCount |= (digitalRead(BUS_PINS[i]) << i);
  }
  bool overflow = digitalRead(OVF_PIN);
  Serial.printf("FPGA Hardware Count: %u | Overflow Flag: %d\n", fpgaCount, overflow);
  delay(250);
}
