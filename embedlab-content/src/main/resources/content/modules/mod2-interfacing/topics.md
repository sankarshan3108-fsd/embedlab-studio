# Module II — Design and Hardware Interfacing

<!-- topic -->
```json
{
 "id": "m2-timers-adc",
 "title": "Hardware timers and the ADC",
 "summary": "Deterministic sampling with timer interrupts; ADC resolution, reference and conversion.",
 "objectives": [
  "Configure an ESP32 hardware timer (core 3.x API)",
  "Convert ADC counts to volts and engineering units"
 ],
 "keyPoints": [
  "timerBegin(1000000) → 1 µs ticks; timerAlarm(t, 1000000, true, 0) → 1 s",
  "ESP32 ADC: 12-bit, 0–4095 for 0–3.3 V; Uno: 10-bit, 0–1023 for 0–5 V",
  "Sample in the timer ISR flag, compute in loop()"
 ],
 "formulas": [
  {
   "name": "ADC to volts (ESP32)",
   "expr": "V = raw / 4095 × 3.3 V"
  },
  {
   "name": "Timer period",
   "expr": "T = alarm ticks / tick frequency"
  }
 ],
 "tags": [
  "exp:exp04"
 ],
 "quiz": [
  {
   "q": "timerBegin(1000000) sets the timer tick to:",
   "options": [
    "1 ns",
    "1 µs",
    "1 ms",
    "1 s"
   ],
   "answer": 1,
   "explain": ""
  },
  {
   "q": "timerAlarm(t, 1000000, true, 0) with 1 µs ticks fires every:",
   "options": [
    "1 ms",
    "10 ms",
    "1 s",
    "1 min"
   ],
   "answer": 2,
   "explain": ""
  },
  {
   "q": "The ESP32 ADC returns values from:",
   "options": [
    "0–255",
    "0–1023",
    "0–4095",
    "0–65535"
   ],
   "answer": 2,
   "explain": "12-bit."
  },
  {
   "q": "An ESP32 ADC reading of 2048 is about:",
   "options": [
    "0.8 V",
    "1.65 V",
    "2.5 V",
    "3.3 V"
   ],
   "answer": 1,
   "explain": "2048/4095 × 3.3 V."
  },
  {
   "q": "Why sample in a timer ISR instead of with delay()?",
   "options": [
    "Exact, drift-free intervals",
    "It uses less flash",
    "delay() is not available",
    "Higher ADC resolution"
   ],
   "answer": 0,
   "explain": ""
  }
 ],
 "viva": [
  {
   "q": "Why does a delay()-based sampling loop drift?",
   "a": "Each iteration lasts delay() plus the time of the other code, so the period is longer than intended and varies."
  }
 ]
}
```
A **hardware timer** is a counter clocked from the CPU's peripheral clock. When it reaches an alarm value it raises
an interrupt and (with auto-reload) starts again, giving events at exact intervals that do not drift when the rest of
the program takes longer. With the Arduino-ESP32 core 3.x: `timerBegin(frequency)`, `timerAttachInterrupt(timer, &isr)`,
`timerAlarm(timer, ticks, autoreload, 0)`.

An **ADC** converts a voltage to a number. Resolution n bits gives 2ⁿ steps over the reference range: the ESP32's 12-bit
ADC maps 0–3.3 V to 0–4095 (EmbedLab models it as linear; the real one is non-linear near the rails), the Uno's
10-bit ADC maps 0–5 V to 0–1023.

<!-- table:adc-types -->

<!-- topic -->
```json
{
 "id": "m2-sensors",
 "title": "Analog and digital temperature sensors",
 "summary": "TMP36 and LM35 transfer functions; BMP280 and SHT31 on I2C.",
 "objectives": [
  "Apply the right transfer function for TMP36 and LM35",
  "Identify I2C sensor addresses"
 ],
 "keyPoints": [
  "TMP36: 10 mV/°C, 500 mV at 0 °C → T = (V − 0.5) × 100",
  "LM35: 10 mV/°C from 0 V → T = V × 100",
  "BMP280: 0x76/0x77, chip id 0x58",
  "SHT31: 0x44/0x45, CRC-8 protected data"
 ],
 "tags": [
  "exp:exp04",
  "component:TMP36",
  "component:LM35",
  "component:BMP280",
  "component:SHT31"
 ],
 "quiz": [
  {
   "q": "A TMP36 outputs 0.75 V. The temperature is:",
   "options": [
    "7.5 °C",
    "25 °C",
    "75 °C",
    "50 °C"
   ],
   "answer": 1,
   "explain": "(0.75 − 0.5) × 100."
  },
  {
   "q": "An LM35 outputs 0.25 V. The temperature is:",
   "options": [
    "2.5 °C",
    "25 °C",
    "−25 °C",
    "250 °C"
   ],
   "answer": 1,
   "explain": "V × 100."
  },
  {
   "q": "Using the TMP36 formula with an LM35 reads:",
   "options": [
    "Correctly",
    "50 °C too low",
    "50 °C too high",
    "Twice the value"
   ],
   "answer": 1,
   "explain": ""
  },
  {
   "q": "The BMP280 chip id register returns:",
   "options": [
    "0x58",
    "0x76",
    "0x44",
    "0xFF"
   ],
   "answer": 0,
   "explain": ""
  },
  {
   "q": "SHT31 data words are protected by:",
   "options": [
    "Parity",
    "CRC-8",
    "A 0xFF byte",
    "Nothing"
   ],
   "answer": 1,
   "explain": ""
  }
 ],
 "viva": [
  {
   "q": "Why does the TMP36 have a 500 mV offset?",
   "a": "So that temperatures below 0 °C still produce a positive output voltage from a single supply."
  }
 ]
}
```
Analog sensors output a voltage proportional to temperature. Both the **TMP36** and the **LM35** have a slope of
10 mV/°C, but the TMP36 adds a 500 mV offset so it can show negative temperatures from a single supply:

| Sensor | Output at 25 °C | Formula |
|---|---|---|
| TMP36 | 750 mV | T = (V − 0.5) × 100 |
| LM35 | 250 mV | T = V × 100 |

Digital sensors measure and convert internally and report over a bus. The **BMP280** (pressure + temperature) answers
at 0x76 or 0x77 and identifies itself with chip id 0x58; its raw values are converted with calibration constants
stored in the chip. The **SHT31** (humidity + temperature) answers at 0x44 or 0x45 and protects each 16-bit value with a
CRC-8.

<!-- topic -->
```json
{
 "id": "m2-i2c",
 "title": "The I2C bus",
 "summary": "Open-drain lines, pull-ups, addressing, ACK/NACK, mixed 3.3 V / 5 V buses.",
 "objectives": [
  "Explain an I2C write transaction bit by bit",
  "Choose pull-ups and level shifting for a bus"
 ],
 "keyPoints": [
  "SDA + SCL, open drain, pull-ups to the bus voltage (typ. 4.7 kΩ)",
  "START, 7-bit address + R/W, ACK, data bytes, ACK, STOP",
  "endTransmission(): 0 OK, 2 address NACK, 3 data NACK",
  "3.3 V master + 5 V slave → level shifter"
 ],
 "tags": [
  "exp:exp05",
  "exp:exp04"
 ],
 "quiz": [
  {
   "q": "I2C lines are:",
   "options": [
    "Push-pull",
    "Open-drain with pull-ups",
    "Differential",
    "Current loops"
   ],
   "answer": 1,
   "explain": ""
  },
  {
   "q": "Wire.endTransmission() returns 2 when:",
   "options": [
    "Success",
    "The address was not acknowledged",
    "Data too long",
    "The bus is idle"
   ],
   "answer": 1,
   "explain": ""
  },
  {
   "q": "Who generates SCL?",
   "options": [
    "The slave",
    "The master",
    "Both always",
    "The pull-up resistor"
   ],
   "answer": 1,
   "explain": ""
  },
  {
   "q": "An ACK is signalled by:",
   "options": [
    "SDA HIGH on the 9th clock",
    "SDA LOW on the 9th clock",
    "SCL LOW",
    "A STOP condition"
   ],
   "answer": 1,
   "explain": ""
  },
  {
   "q": "A 3.3 V ESP32 and a 5 V Uno on one bus need:",
   "options": [
    "Nothing",
    "A level shifter",
    "Stronger pull-ups to 5 V",
    "A diode in SCL"
   ],
   "answer": 1,
   "explain": ""
  }
 ],
 "viva": [
  {
   "q": "Why does the Uno's Wire.begin() matter on a mixed bus?",
   "a": "It enables internal pull-ups to 5 V, which can push the lines above the ESP32's 3.6 V limit."
  }
 ]
}
```
**I2C** uses two open-drain lines: **SCL** (clock, driven by the master) and **SDA** (data). Devices only pull a line
LOW; **pull-up resistors** return it HIGH. Every transfer starts with a START condition (SDA falls while SCL is
HIGH), then the 7-bit address and a read/write bit. The addressed device **ACK**s by holding SDA LOW in the ninth clock;
silence is a **NACK**. Data bytes follow, each acknowledged, and a STOP condition ends the transfer.

`Wire.endTransmission()` reports the outcome: 0 success, 2 address NACK (no device), 3 data NACK, 4 other error.

All devices on a bus must agree on the logic level. The Arduino Uno's Wire library enables pull-ups to **5 V**; the
ESP32 is a **3.3 V** device and not 5 V tolerant, so a mixed bus needs a bidirectional **level shifter**.

<!-- table:serial-buses -->

Logic levels of common families (why 3.3 V and 5 V parts need care):

<!-- table:logic-families -->

<!-- topic -->
```json
{
 "id": "m2-iot-mqtt",
 "title": "IoT messaging with MQTT",
 "summary": "Wi-Fi station mode, TCP/IP, the MQTT publish/subscribe model, topics, QoS and reconnection.",
 "objectives": [
  "Describe the broker-based publish/subscribe model",
  "Design topic names and a reconnect strategy"
 ],
 "keyPoints": [
  "Clients publish and subscribe; the broker routes messages",
  "Topics are paths; + and # are wildcards",
  "Keep-alive and loop(); reconnect and resubscribe after a drop",
  "QoS 0/1/2 trade reliability against overhead"
 ],
 "tags": [
  "exp:exp06"
 ],
 "quiz": [
  {
   "q": "MQTT normally uses TCP port:",
   "options": [
    "80",
    "443",
    "1883",
    "8080"
   ],
   "answer": 2,
   "explain": ""
  },
  {
   "q": "In MQTT, messages are routed by:",
   "options": [
    "The publisher",
    "The broker",
    "DNS",
    "Each subscriber"
   ],
   "answer": 1,
   "explain": ""
  },
  {
   "q": "The subscription fleet/+/cmd matches:",
   "options": [
    "fleet/asset_01/cmd",
    "fleet/cmd",
    "fleet/a/b/cmd",
    "asset_01/cmd"
   ],
   "answer": 0,
   "explain": "+ matches exactly one level."
  },
  {
   "q": "QoS 1 guarantees delivery:",
   "options": [
    "At most once",
    "At least once",
    "Exactly once",
    "Never"
   ],
   "answer": 1,
   "explain": ""
  },
  {
   "q": "Why call mqtt.loop() frequently?",
   "options": [
    "To process incoming packets and keep-alive",
    "To reconnect Wi-Fi",
    "To erase flash",
    "To read the ADC"
   ],
   "answer": 0,
   "explain": ""
  }
 ],
 "viva": [
  {
   "q": "Why must a client resubscribe after reconnecting?",
   "a": "With a clean session the broker discards the client's subscriptions when it disconnects."
  }
 ]
}
```
In station mode the ESP32 joins a Wi-Fi access point and gets an IP address. **MQTT** runs on top of TCP (port 1883):
clients connect to a **broker** and either **publish** messages to a **topic** or **subscribe** to topic filters. The
broker forwards each publication to every matching subscriber, so senders and receivers never need to know each other.

Topics are hierarchical paths such as `fleet/asset_01/telemetry`. In subscriptions `+` matches one level and `#` the
rest. **QoS 0** sends once, **QoS 1** repeats until acknowledged (may duplicate), **QoS 2** delivers exactly once.

Links fail in the field. A robust client checks `connected()` regularly, reconnects with a back-off delay, and
re-subscribes, because a clean session loses its subscriptions.
