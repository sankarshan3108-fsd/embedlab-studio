<!-- topic -->
```json
{
  "id": "number-systems",
  "title": "Number Systems: Binary, Hex, BCD and Two's Complement",
  "summary": "How embedded software represents numbers, and how to convert between decimal, binary and hexadecimal quickly.",
  "tags": ["concept:binary", "concept:hex", "concept:twos-complement", "concept:bcd"],
  "objectives": [
    "Convert between decimal, binary and hexadecimal.",
    "Represent negative numbers in two's complement and find their range.",
    "Encode and decode BCD (used by real-time clocks and 7-segment displays).",
    "Recognise overflow in fixed-width arithmetic."
  ],
  "keyPoints": [
    "One hex digit = 4 bits, so 0xA5 = 1010 0101.",
    "An n-bit unsigned number covers 0 … 2ⁿ − 1; signed two's complement covers −2ⁿ⁻¹ … 2ⁿ⁻¹ − 1.",
    "Two's complement of x: invert all bits and add 1.",
    "BCD stores one decimal digit per 4 bits: 59 → 0x59. The DS1307 RTC uses it.",
    "Adding beyond the range wraps around (uint8_t 255 + 1 = 0)."
  ],
  "formulas": [
    {"name": "Unsigned range", "expr": "0 … 2ⁿ − 1", "note": "8 bit: 0…255"},
    {"name": "Signed range", "expr": "−2ⁿ⁻¹ … 2ⁿ⁻¹ − 1", "note": "8 bit: −128…127"},
    {"name": "Negation", "expr": "−x = ~x + 1", "note": "two's complement"},
    {"name": "BCD to binary", "expr": "(v >> 4) · 10 + (v & 0x0F)", "note": "one byte, two digits"}
  ],
  "workedExample": {
    "problem": "Write −20 as an 8-bit two's complement number in binary and hex.",
    "solution": "+20 = 0001 0100. Invert: 1110 1011. Add 1: **1110 1100 = 0xEC**. Check: 0xEC = 236 = 256 − 20 ✓."
  },
  "examples": [
    {"title": "BCD from a real-time clock", "style": "hal", "language": "c", "code": "#include <Arduino.h>\nint bcdToDec(int v) { return (v >> 4) * 10 + (v & 0x0F); }\nvoid setup() {\n    Serial.begin(9600);\n    Serial.println(bcdToDec(0x59));   // 59\n    Serial.println(0xA5, BIN);        // 10100101\n    signed char x = -20;\n    Serial.println((unsigned char) x, HEX);  // EC\n}\nvoid loop() { }", "explain": "Run it and open the Serial Monitor: the three lines show the same values as the worked example."}
  ],
  "quiz": [
    {"q": "0x3F in decimal is…", "options": ["36", "63", "48", "315"], "answer": 1, "explain": "3 × 16 + 15 = 63."},
    {"q": "The range of int8_t is…", "options": ["0…255", "−127…127", "−128…127", "−256…255"], "answer": 2, "explain": "−2⁷ … 2⁷ − 1."},
    {"q": "In 8-bit two's complement, 0xFF means…", "options": ["255", "−1", "−127", "−128"], "answer": 1, "explain": "~0xFF + 1 = 1, so 0xFF = −1."},
    {"q": "The BCD byte 0x47 represents…", "options": ["71", "47", "0x47 = 71 decimal", "4.7"], "answer": 1, "explain": "Each nibble is a decimal digit: 4 and 7."},
    {"q": "uint8_t x = 250; x += 10; x is now…", "options": ["260", "4", "255", "0"], "answer": 1, "explain": "260 − 256 = 4: unsigned arithmetic wraps modulo 2⁸."}
  ],
  "viva": [
    {"q": "Why is hexadecimal popular in embedded programming?", "a": "Each hex digit maps to exactly four bits, so register values and bit masks are easy to read and write (0x80 = bit 7)."},
    {"q": "Why do computers use two's complement for negative numbers?", "a": "Addition and subtraction work with the same hardware for signed and unsigned numbers, and there is only one zero."}
  ]
}
```
## Positional systems

A digit's value depends on its position. In base 10, `347 = 3·10² + 4·10¹ + 7·10⁰`. Binary (base 2) and hexadecimal (base 16) work the same way.

| Decimal | Binary | Hex |
|---|---|---|
| 0 | 0000 | 0 |
| 5 | 0101 | 5 |
| 9 | 1001 | 9 |
| 10 | 1010 | A |
| 15 | 1111 | F |
| 16 | 0001 0000 | 10 |
| 255 | 1111 1111 | FF |

**Binary ↔ hex:** split the binary number into groups of four bits from the right and translate each group: `1101 0110 = 0xD6`.

## Signed numbers: two's complement

Microcontrollers store negative numbers in **two's complement**. To negate, invert every bit and add 1. The top bit then acts as a sign bit with weight −2ⁿ⁻¹:

```formula
1110 1100 = −128 + 64 + 32 + 8 + 4 = −20
```

The same adder circuit works for signed and unsigned numbers; only the interpretation (and overflow detection — the 8051's OV flag versus CY) differs.

## BCD

**Binary-coded decimal** keeps each decimal digit in its own nibble: 59 seconds → `0101 1001` = 0x59. It wastes some codes but makes displaying digits trivial, so real-time clocks (DS1307) and 8051 `DA A` arithmetic use it.

## Overflow

Fixed-width types wrap around. A `uint8_t` counter at 255 plus 1 becomes 0; an `int16_t` at 32 767 plus 1 becomes −32 768. Many timing bugs are overflows — for example a 16-bit timer that wraps every 65 536 ticks.

<!-- topic -->
```json
{
  "id": "sampling-quantization",
  "title": "Analog vs Digital: Sampling and Quantization",
  "summary": "What happens when a continuous signal is turned into numbers: sampling rate, the Nyquist limit, aliasing and quantization error.",
  "tags": ["concept:sampling", "concept:nyquist", "concept:aliasing", "concept:quantization"],
  "objectives": [
    "Distinguish continuous (analog) and discrete (digital) signals.",
    "State the Nyquist criterion and explain aliasing.",
    "Calculate quantization step size and maximum quantization error.",
    "Choose a sampling rate for a given signal."
  ],
  "keyPoints": [
    "Sampling takes values at discrete times; quantization rounds them to discrete levels.",
    "Nyquist: sample faster than twice the highest frequency present, fs > 2·f_max.",
    "Frequencies above fs/2 fold back as false lower frequencies (aliasing) — filter them out before the ADC.",
    "An n-bit converter has 2ⁿ levels; step (LSB) = Vref / 2ⁿ; max rounding error ±½ LSB.",
    "Each extra bit improves the signal-to-quantization-noise ratio by about 6 dB."
  ],
  "formulas": [
    {"name": "Nyquist", "expr": "fs > 2 · f_max", "note": "in practice 5–10×"},
    {"name": "Alias frequency", "expr": "f_alias = |f − k·fs|", "note": "nearest multiple k"},
    {"name": "LSB", "expr": "LSB = Vref / 2ⁿ", "note": "12 bit, 3.3 V → 0.806 mV"},
    {"name": "Ideal SQNR", "expr": "≈ 6.02·n + 1.76 dB", "note": "full-scale sine"}
  ],
  "workedExample": {
    "problem": "A 900 Hz tone is sampled at 1 kHz. What frequency appears in the samples?",
    "solution": "fs/2 = 500 Hz < 900 Hz, so it aliases: |900 − 1·1000| = **100 Hz**. The samples look exactly like a 100 Hz tone — no software can tell the difference afterwards."
  },
  "quiz": [
    {"q": "To sample audio up to 20 kHz you need at least…", "options": ["20 kHz", "40 kHz", "10 kHz", "80 kHz"], "answer": 1, "explain": "fs > 2 × 20 kHz; CDs use 44.1 kHz."},
    {"q": "A 10-bit ADC with Vref = 5 V has an LSB of…", "options": ["4.88 mV", "0.5 V", "1.22 mV", "50 mV"], "answer": 0, "explain": "5 / 1024 = 4.88 mV."},
    {"q": "Aliasing is prevented by…", "options": ["more ADC bits", "a low-pass (anti-alias) filter before the ADC", "a higher Vref", "averaging after the ADC"], "answer": 1, "explain": "Remove frequencies above fs/2 before sampling."},
    {"q": "Maximum quantization error of an ideal ADC is…", "options": ["1 LSB", "½ LSB", "2 LSB", "zero"], "answer": 1, "explain": "Rounding to the nearest level is wrong by at most half a step."},
    {"q": "Going from 8 to 12 bits improves SQNR by about…", "options": ["4 dB", "12 dB", "24 dB", "48 dB"], "answer": 2, "explain": "≈ 6 dB per bit × 4 bits."}
  ],
  "viva": [
    {"q": "What is aliasing?", "a": "A signal above half the sampling rate produces samples identical to a lower-frequency signal, so it appears as a false frequency."},
    {"q": "Why do we oversample in practice?", "a": "Real anti-alias filters are not brick walls; sampling 5–10× faster leaves room for the filter roll-off and allows averaging to reduce noise."}
  ]
}
```
## Two steps from analog to digital

A sensor produces a **continuous** voltage. A microcontroller can only store numbers, so the ADC performs two operations:

1. **Sampling** — measure the voltage at regular instants, every `Ts = 1/fs` seconds.
2. **Quantization** — round each measurement to one of `2ⁿ` levels.

## The Nyquist criterion

If a signal contains no frequency above `f_max`, it is completely described by samples taken at

```formula
fs > 2 · f_max
```

`fs/2` is the **Nyquist frequency**. Anything above it is **aliased**: it shows up in the samples as a false lower frequency `|f − k·fs|`. A wagon wheel turning backwards in a film is aliasing. The cure is an **anti-alias low-pass filter** before the ADC — once the samples are taken it is too late.

| Application | Signal bandwidth | Typical fs |
|---|---|---|
| Temperature | < 1 Hz | 1–10 Hz |
| ECG | ≈ 150 Hz | 500 Hz–1 kHz |
| Speech (telephone) | 3.4 kHz | 8 kHz |
| Audio | 20 kHz | 44.1 / 48 kHz |

## Quantization

An n-bit converter divides the range `0 … Vref` into `2ⁿ` steps of

```formula
LSB = Vref / 2ⁿ
```

Rounding to the nearest step makes an error of at most **±½ LSB**. For the VMCU's 12-bit ADC at 3.3 V that is ±0.4 mV — usually smaller than the sensor's own noise. Each additional bit halves the step and improves the signal-to-noise ratio by about 6 dB.

## In EmbedLab

Use the **sweep generator** (Instruments tab) to plot ADC code against input voltage: the staircase you see is quantization. On the oscilloscope, a PWM signal sampled too slowly shows aliasing in exactly the same way.

<!-- topic -->
```json
{
  "id": "adc-dac-principles",
  "title": "ADC and DAC Principles",
  "summary": "How successive-approximation ADCs and R-2R / PWM DACs work, and how to convert between codes and volts.",
  "tags": ["concept:adc", "concept:dac", "formula:adc", "peripheral:ADC", "peripheral:DAC"],
  "objectives": [
    "Convert an ADC code to a voltage and back.",
    "Describe the successive-approximation (SAR) conversion process.",
    "Explain how a DAC produces an analog voltage and how PWM + RC can replace one.",
    "List the main ADC error sources."
  ],
  "keyPoints": [
    "code = floor(Vin / Vref × 2ⁿ); Vin ≈ code × Vref / 2ⁿ.",
    "A SAR ADC finds one bit per clock by binary search, MSB first (n clocks for n bits).",
    "The reference voltage sets the full scale; a noisy Vref means noisy readings.",
    "A DAC output = code / 2ⁿ × Vref; an R-2R ladder needs only two resistor values.",
    "PWM through an RC low-pass is a cheap DAC: V_avg = duty × V_high."
  ],
  "formulas": [
    {"name": "ADC code", "expr": "code = ⌊Vin / Vref · 2ⁿ⌋", "note": "clamped to 0 … 2ⁿ − 1"},
    {"name": "Voltage from code", "expr": "Vin ≈ code · Vref / 2ⁿ", "note": "add ½ LSB for the midpoint"},
    {"name": "DAC", "expr": "Vout = code / 2ⁿ · Vref", "note": "VMCU DAC: 10 bit"},
    {"name": "PWM DAC", "expr": "V_avg = D · V_high", "note": "filter with f_c ≪ f_PWM"}
  ],
  "workedExample": {
    "problem": "An LM35 (10 mV/°C) on the VMCU's 12-bit ADC with Vref = 3.3 V reads 372. What is the temperature?",
    "solution": "V = 372 × 3.3 / 4096 = 0.2997 V → 0.2997 / 0.010 = **30.0 °C**. One LSB (0.806 mV) is 0.08 °C, so resolution is not the limit — the sensor's ±0.5 °C accuracy is."
  },
  "examples": [
    {"title": "Read A0 and print the voltage", "style": "hal", "language": "c", "code": "#include <Arduino.h>\nvoid setup() { Serial.begin(115200); }\nvoid loop() {\n    int code = analogRead(A0);          // 0..4095\n    float v = code * 3.3 / 4096;\n    Serial.print(code);\n    Serial.print(\" -> \");\n    Serial.println(v, 3);\n    delay(200);\n}", "explain": "Connect a potentiometer between 3V3 and GND with its wiper on PA0 (A0) and turn it while running."}
  ],
  "tryIt": {
    "title": "Potentiometer on the ADC",
    "boards": ["VMCU"],
    "components": [{"type": "POTENTIOMETER", "id": "RV1", "x": -400, "y": -150, "props": {"resistance": "10k"}}],
    "code": [{"name": "adc.c", "language": "c", "board": "U1", "source": "#include <Arduino.h>\nvoid setup() { Serial.begin(115200); }\nvoid loop() {\n    int code = analogRead(A0);\n    Serial.println(code);\n    delay(100);\n}\n"}],
    "hint": "Wire the pot ends to 3V3 and GND and the wiper W to PA0. Open the Serial Plotter and turn the wiper."
  },
  "quiz": [
    {"q": "A 12-bit ADC (Vref 3.3 V) reading 2048 corresponds to about…", "options": ["0.8 V", "1.65 V", "2.48 V", "3.3 V"], "answer": 1, "explain": "2048 / 4096 × 3.3 = 1.65 V."},
    {"q": "A 10-bit SAR ADC needs how many comparison steps?", "options": ["1", "10", "1024", "2048"], "answer": 1, "explain": "One bit per step, MSB first."},
    {"q": "An R-2R ladder uses…", "options": ["2ⁿ different resistors", "only R and 2R values", "capacitors only", "a transformer"], "answer": 1, "explain": "That is why it is easy to manufacture accurately."},
    {"q": "50 % PWM from a 3.3 V pin, low-pass filtered, gives about…", "options": ["0 V", "1.65 V", "3.3 V", "0.5 V"], "answer": 1, "explain": "V_avg = 0.5 × 3.3 V."},
    {"q": "Which does NOT reduce ADC noise?", "options": ["averaging readings", "a stable Vref", "decoupling the supply", "a faster CPU clock"], "answer": 3, "explain": "CPU speed does not change the analog noise."}
  ],
  "viva": [
    {"q": "Explain successive approximation.", "a": "A DAC inside the ADC is set to half scale and compared with the input; the MSB is kept if the input is higher. Each following bit is tried the same way, halving the interval each step."},
    {"q": "Why must the input be held during conversion?", "a": "The bits are found one after another; if the input changes during the search the result is wrong. A sample-and-hold capacitor freezes it."}
  ]
}
```
## From voltage to code

An ADC compares the input with a **reference voltage** Vref and returns an integer:

```formula
code = ⌊ Vin / Vref · 2ⁿ ⌋
```

The VMCU has a **12-bit** ADC (`2¹² = 4096` codes, 112 CPU cycles per conversion) with Vref = VDD or an internal 2.5 V reference; the 8051 classic has none; the MCP3008 is an external 10-bit SPI ADC.

## Successive approximation (SAR)

The most common MCU ADC works like a binary search:

1. Sample the input onto a hold capacitor.
2. Set the internal DAC to ½ Vref. Input higher? Keep bit n−1 = 1, else 0.
3. Try the next bit (¼ Vref added), and so on down to the LSB.

An n-bit result takes n comparison steps, so conversion time is fixed and predictable — good for real-time systems.

## From code to voltage: DACs

A DAC does the reverse: `Vout = code / 2ⁿ · Vref`. An **R-2R ladder** builds this from just two resistor values. The VMCU has a 10-bit DAC on PA4 (`analogWrite(PA4, …)` uses it).

Without a DAC, **PWM + RC filter** works: a square wave of duty cycle D averages to `D · V_high`. Choose the RC cutoff well below the PWM frequency (e.g. 1 kHz PWM, f_c = 16 Hz with 10 kΩ and 1 µF) and accept some ripple.

## Error sources

- **Reference noise and drift** — the result is relative to Vref.
- **Source impedance** — a high-impedance sensor cannot charge the sample capacitor in time; buffer it or slow the sampling.
- **Supply noise** — decouple AVDD and keep digital switching away from analog tracks.
- **Offset and gain errors** — calibrate with two known inputs.

## ADC architectures compared

<!-- table:adc-types -->


<!-- topic -->
```json
{
  "id": "sensor-conditioning",
  "title": "Sensors and Signal Conditioning",
  "summary": "Turning a physical quantity into a clean voltage the ADC can read: dividers, scaling, op-amp buffers and comparators.",
  "tags": ["component:LDR", "component:NTC", "component:LM35", "concept:voltage-divider"],
  "objectives": [
    "Classify sensors (resistive, voltage-output, digital) and choose an interface.",
    "Design a voltage divider for a resistive sensor (LDR, NTC).",
    "Scale a sensor range to the ADC range and calculate resolution.",
    "Explain buffering and threshold detection with an op-amp or comparator."
  ],
  "keyPoints": [
    "Resistive sensors (LDR, NTC, potentiometer) are read with a voltage divider.",
    "Divider output: Vout = Vin · R2 / (R1 + R2); best sensitivity when the fixed resistor ≈ sensor's mid-range value.",
    "Voltage-output sensors (LM35: 10 mV/°C) connect straight to the ADC if their range fits Vref.",
    "An op-amp voltage follower gives a high-impedance input and a low-impedance output.",
    "A comparator (or Schmitt trigger with hysteresis) turns an analog level into a clean digital signal."
  ],
  "formulas": [
    {"name": "Voltage divider", "expr": "Vout = Vin · R2 / (R1 + R2)", "note": "R2 to ground"},
    {"name": "NTC (β model)", "expr": "R = R25 · e^(β·(1/T − 1/298.15))", "note": "T in kelvin"},
    {"name": "Non-inverting gain", "expr": "G = 1 + Rf / Rg", "note": "op-amp"},
    {"name": "LM35", "expr": "Vout = 10 mV/°C · T", "note": "0 °C → 0 V"}
  ],
  "workedExample": {
    "problem": "An LDR measures 10 kΩ in normal light and 100 kΩ in the dark. It is the top resistor of a divider from 3.3 V with a 10 kΩ resistor to ground. What does the ADC see in each case?",
    "solution": "Light: 3.3 × 10 / (10 + 10) = **1.65 V**. Dark: 3.3 × 10 / (100 + 10) = **0.30 V**. A threshold at about 1 V separates the two clearly."
  },
  "tryIt": {
    "title": "LDR light meter",
    "boards": ["VMCU"],
    "components": [
      {"type": "LDR", "id": "LDR1", "x": -400, "y": -200},
      {"type": "RESISTOR", "id": "R1", "x": -400, "y": -60, "rotation": 90, "props": {"resistance": "10k"}}
    ],
    "hint": "3V3 → LDR → PA1 → 10 kΩ → GND. Read A1, then change the LDR's light level while running and sweep it on the Instruments tab."
  },
  "quiz": [
    {"q": "A divider with R1 = R2 from 5 V gives…", "options": ["0 V", "2.5 V", "5 V", "1.25 V"], "answer": 1, "explain": "Equal halves."},
    {"q": "An NTC's resistance as temperature rises…", "options": ["rises", "falls", "stays the same", "becomes negative"], "answer": 1, "explain": "Negative temperature coefficient."},
    {"q": "An LM35 at 25 °C outputs…", "options": ["25 mV", "250 mV", "2.5 V", "0.25 mV"], "answer": 1, "explain": "10 mV × 25."},
    {"q": "A voltage follower has a gain of…", "options": ["0", "1", "10", "infinite"], "answer": 1, "explain": "Output follows input; the point is the impedance change."},
    {"q": "Hysteresis in a comparator prevents…", "options": ["overvoltage", "chattering when the input is noisy near the threshold", "aliasing", "offset"], "answer": 1, "explain": "Two thresholds (Schmitt trigger) give one clean transition."}
  ],
  "viva": [
    {"q": "How do you choose the fixed resistor for an LDR divider?", "a": "Use roughly the geometric mean of the sensor's minimum and maximum resistance in the range of interest; that gives the largest voltage change."},
    {"q": "Why buffer a high-impedance sensor before the ADC?", "a": "The ADC's sample capacitor draws a burst of current; a high source resistance cannot recharge it in the sampling time, so the reading is low. A follower supplies that current."}
  ]
}
```
## Kinds of sensor output

| Output | Examples | Interface |
|---|---|---|
| Resistance | LDR, NTC thermistor, potentiometer, strain gauge | voltage divider → ADC |
| Voltage | LM35, analog Hall sensor, pressure sensor | ADC (scale if needed) |
| Pulse / time | HC-SR04, encoder, PIR | GPIO, timer capture, `pulseIn()` |
| Digital bus | TMP102 (I2C), MCP3008 (SPI) | I2C / SPI |

## The voltage divider

A resistive sensor in series with a fixed resistor converts resistance into voltage:

```formula
Vout = Vin · R2 / (R1 + R2)
```

The output is not linear in the sensed quantity — an NTC's resistance falls exponentially with temperature (β model) — so software converts the code with a formula or a lookup table. Choosing the fixed resistor near the sensor's value in the middle of the range gives the best sensitivity.

## Scaling to the ADC range

Use as much of `0 … Vref` as possible. A sensor that outputs 0–10 V needs a divider (e.g. 20 kΩ / 10 kΩ → 0–3.33 V); a tiny thermocouple signal needs **gain** from an amplifier. Resolution is then `LSB / sensitivity`: 0.806 mV per LSB with 10 mV/°C gives 0.08 °C per step.

## Op-amps and comparators

- **Voltage follower** (output tied to the inverting input): gain 1, very high input impedance — protects the sensor from the ADC's load.
- **Non-inverting amplifier**: `G = 1 + Rf / Rg`.
- **Comparator**: output HIGH when V+ > V−. With positive feedback it becomes a **Schmitt trigger** with two thresholds, which stops noisy signals from switching many times.

The IR-obstacle and PIR modules in EmbedLab contain such a comparator: they give you a digital output with a sensitivity potentiometer.
