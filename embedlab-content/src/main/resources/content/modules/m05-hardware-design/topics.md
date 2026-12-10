<!-- topic -->
```json
{
  "id": "switches-keypads",
  "title": "Switches, Pull-ups and Matrix Keypads",
  "summary": "Reading buttons reliably: pull-up and pull-down resistors, active-low inputs, debouncing and scanning a 4×4 keypad with eight pins.",
  "tags": ["component:PUSH_BUTTON", "component:SWITCH", "component:KEYPAD4X4", "concept:pull-up"],
  "objectives": [
    "Connect a button with a pull-up or pull-down and predict the logic levels.",
    "Use the MCU's internal pull-ups.",
    "Scan a matrix keypad and decode the key.",
    "Explain why keypad scanning needs pull-ups on the column inputs."
  ],
  "keyPoints": [
    "An input must never float: use a pull-up (button to GND → active LOW) or a pull-down (button to VCC → active HIGH).",
    "Internal pull-ups (INPUT_PULLUP, ≈ 40 kΩ on the VMCU) save a resistor.",
    "A 4×4 keypad needs 8 pins instead of 16: drive one row LOW at a time and read the columns.",
    "Debounce every mechanical contact (≈ 20 ms in software).",
    "Long cables pick up noise: use stronger pull-ups (1–4.7 kΩ) or RC filtering."
  ],
  "formulas": [
    {"name": "Pull-up current when pressed", "expr": "I = VCC / R_pull", "note": "3.3 V / 10 kΩ = 0.33 mA"},
    {"name": "Matrix pins", "expr": "rows + columns for rows × columns keys", "note": "4 + 4 for 16 keys"}
  ],
  "workedExample": {
    "problem": "Row 2 is driven LOW and column 3 reads LOW; the others read HIGH. Which key of a 1-2-3-A / 4-5-6-B / 7-8-9-C / *-0-#-D keypad is pressed?",
    "solution": "Row 2, column 3 → **6**."
  },
  "examples": [
    {"title": "Scan a 4×4 keypad", "style": "hal", "language": "c", "code": "#include <Arduino.h>\nconst char keys[16] = {'1','2','3','A','4','5','6','B','7','8','9','C','*','0','#','D'};\nint rows[4] = {PB0, PB1, PB2, PB3};\nint cols[4] = {PB4, PB5, PB6, PB7};\nvoid setup() {\n    Serial.begin(9600);\n    for (int i = 0; i < 4; i++) { pinMode(rows[i], OUTPUT); digitalWrite(rows[i], HIGH); pinMode(cols[i], INPUT_PULLUP); }\n}\nvoid loop() {\n    for (int r = 0; r < 4; r++) {\n        digitalWrite(rows[r], LOW);\n        for (int c = 0; c < 4; c++) {\n            if (digitalRead(cols[c]) == LOW) { Serial.println(keys[r * 4 + c]); delay(200); }\n        }\n        digitalWrite(rows[r], HIGH);\n    }\n}", "explain": "Wire R1–R4 to PB0–PB3 and C1–C4 to PB4–PB7, then pick a key in the keypad's Key property while running."}
  ],
  "tryIt": {
    "title": "Keypad scanning",
    "boards": ["VMCU"],
    "components": [{"type": "KEYPAD4X4", "id": "KP1", "x": 400, "y": 0}],
    "hint": "Connect R1–R4 to PB0–PB3 and C1–C4 to PB4–PB7, paste the example code, run, and choose keys in the Properties panel."
  },
  "quiz": [
    {"q": "Button between pin and GND with a pull-up. Pressed reads…", "options": ["HIGH", "LOW", "floating", "X"], "answer": 1, "explain": "Active-low."},
    {"q": "A floating input…", "options": ["reads 0", "reads 1", "reads random values", "is safe"], "answer": 2, "explain": "It picks up noise and leakage."},
    {"q": "Pins needed for a 4×3 telephone keypad:", "options": ["12", "7", "4", "3"], "answer": 1, "explain": "4 rows + 3 columns."},
    {"q": "During keypad scanning the column inputs need…", "options": ["pull-ups", "series capacitors", "nothing", "a transistor"], "answer": 0, "explain": "Otherwise unpressed columns float."},
    {"q": "Typical internal pull-up resistance is…", "options": ["10 Ω", "1 kΩ", "20–50 kΩ", "10 MΩ"], "answer": 2, "explain": "VMCU ≈ 40 kΩ."}
  ],
  "viva": [
    {"q": "Why are buttons usually wired active-low?", "a": "Pull-ups are built into most MCUs, GND is everywhere on a board, and a short to ground through a button is safe."},
    {"q": "What is ghosting in a keypad?", "a": "With three keys pressed at the corners of a rectangle, current can flow through them so a fourth key appears pressed; diodes in series with each key prevent it."}
  ]
}
```
## Never leave an input floating

A CMOS input draws almost no current, so an unconnected pin's voltage is undefined — it reads random 0s and 1s. A **pull-up** resistor ties it to VCC; the button then pulls it to GND (**active LOW**). A **pull-down** does the opposite (**active HIGH**).

| Wiring | Released | Pressed |
|---|---|---|
| pull-up, button to GND | HIGH | LOW |
| pull-down, button to VCC | LOW | HIGH |

`pinMode(pin, INPUT_PULLUP)` enables the VMCU's internal ≈ 40 kΩ pull-up — the cheapest correct wiring. EmbedLab warns when your program reads a wired but floating input.

## Debouncing

Mechanical contacts bounce for a few milliseconds (see *Digital Logic → Timing*). Accept a change only after the input has been stable for about 20 ms, or filter with RC + Schmitt trigger.

## Matrix keypads

Sixteen separate buttons would need sixteen pins. A **matrix** connects each key between one row and one column wire:

1. Configure the rows as outputs (HIGH) and the columns as inputs with pull-ups.
2. Drive **one row LOW**.
3. Read the columns: a LOW column means the key at (row, column) is pressed.
4. Restore the row, go to the next one.

Scanning all four rows takes microseconds, so the keypad feels instant. Pressing three keys at once can create **ghost** keys; real products add a diode per key.

<!-- topic -->
```json
{
  "id": "driving-loads",
  "title": "Driving Loads: Relays, Motors, Steppers and Servos",
  "summary": "Choosing the right driver for each actuator: transistor + flyback diode, ULN2003, L293D H-bridge, and the servo's pulse interface.",
  "tags": ["component:RELAY", "component:DC_MOTOR", "component:L293D", "component:STEPPER", "component:ULN2003", "component:SERVO"],
  "objectives": [
    "Drive a relay from a GPIO pin safely.",
    "Control speed and direction of a DC motor with an H-bridge.",
    "Step a unipolar stepper motor through a ULN2003 in the right coil order.",
    "Position a hobby servo with 1–2 ms pulses."
  ],
  "keyPoints": [
    "GPIO pins give ≈ 20 mA: relays, motors and steppers always need a driver.",
    "Every coil (relay, motor, solenoid, stepper) needs flyback diodes — the L293D and ULN2003 contain them.",
    "H-bridge: IN1 = 1, IN2 = 0 forward; 0/1 reverse; equal = brake; PWM on EN sets speed.",
    "28BYJ-48: full-step order A+B, B+C, C+D, D+A; 2048 steps per revolution.",
    "Servo: a pulse every 20 ms; ≈ 0.5–2.4 ms sets 0–180°; power it from 5 V, not from the MCU."
  ],
  "formulas": [
    {"name": "Motor stall current", "expr": "I_stall = V / R_winding", "note": "start-up current"},
    {"name": "Stepper speed", "expr": "rpm = 60 / (steps_per_rev · t_step)", "note": ""},
    {"name": "Servo angle", "expr": "θ ≈ (t_pulse − 0.544 ms) / 1.856 ms · 180°", "note": "Arduino defaults"}
  ],
  "workedExample": {
    "problem": "A 28BYJ-48 (2048 steps/rev) should turn at 10 rpm. What step interval is needed?",
    "solution": "t_step = 60 / (2048 × 10) = **2.93 ms**. Arduino's `Stepper.setSpeed(10)` computes exactly this."
  },
  "examples": [
    {"title": "DC motor with an L293D", "style": "hal", "language": "c", "code": "#include <Arduino.h>\n#define EN PA6     // PWM-capable pin for speed\n#define IN1 PB0\n#define IN2 PB1\nvoid setup() { pinMode(IN1, OUTPUT); pinMode(IN2, OUTPUT); }\nvoid loop() {\n    digitalWrite(IN1, HIGH); digitalWrite(IN2, LOW);   // forward\n    analogWrite(EN, 180);                               // ≈ 70 % speed\n    delay(2000);\n    digitalWrite(IN1, LOW); digitalWrite(IN2, HIGH);   // reverse\n    delay(2000);\n}", "explain": "Wire EN → EN1, PB0 → 1A, PB1 → 2A, the motor between 1Y and 2Y, VCC1 = 5 V, VCC2 = motor supply."}
  ],
  "quiz": [
    {"q": "Why can't a GPIO pin drive a relay coil directly?", "options": ["wrong polarity", "the coil needs ≈ 70 mA and makes a turn-off spike", "relays need AC", "it can"], "answer": 1, "explain": "Use a transistor or ULN2003 plus a flyback diode."},
    {"q": "On an H-bridge, IN1 = IN2 = 1 gives…", "options": ["forward", "reverse", "brake", "short circuit"], "answer": 2, "explain": "Both motor terminals at the same level."},
    {"q": "Motor speed on an L293D is controlled by…", "options": ["VCC1", "PWM on EN", "GND pins", "the diodes"], "answer": 1, "explain": "Average voltage = duty × supply."},
    {"q": "A servo pulse of 1.5 ms means about…", "options": ["0°", "90°", "180°", "continuous rotation"], "answer": 1, "explain": "Mid-range."},
    {"q": "Energising opposite stepper coils (A and C) gives…", "options": ["double torque", "no torque — the forces cancel", "half step", "reverse"], "answer": 1, "explain": "Wrong coil order: EmbedLab's stepper shows this."}
  ],
  "viva": [
    {"q": "Why do motors cause resets on badly designed boards?", "a": "The start-up current makes the supply sag and the motor produces electrical noise and spikes; the MCU's supply drops below brown-out. Separate supplies, decoupling and flyback diodes fix it."},
    {"q": "Difference between a stepper and a servo?", "a": "A stepper moves in fixed open-loop steps and holds position while powered; a servo has internal feedback and moves to the angle commanded by the pulse width."}
  ]
}
```
## Choose the driver

| Load | Current | Driver |
|---|---|---|
| LED | 2–20 mA | GPIO + resistor |
| Buzzer (active) | 20–30 mA | GPIO or NPN transistor |
| Relay coil | 70 mA @ 5 V | NPN/MOSFET or ULN2003 + flyback diode |
| Small DC motor | 0.2–1 A (stall) | L293D / MOSFET H-bridge |
| 28BYJ-48 stepper | ≈ 100 mA per coil | ULN2003 board |
| SG90 servo | up to 0.5 A | its own 5 V supply; signal from a PWM pin |

## Relays

A relay is an electromagnet that moves contacts. The coil needs more current than a pin supplies, and when switched off it generates a high-voltage spike. Always: transistor (or ULN2003) + **flyback diode** across the coil, cathode to +. EmbedLab's ERC warns if the diode is missing, and the relay switches only after its ≈ 10 ms operate time.

## DC motors and H-bridges

Speed ∝ average voltage, direction = polarity. An **H-bridge** has four switches so either terminal can go to + or −. The L293D contains two bridges and the clamp diodes:

| 1A | 2A | EN | Motor |
|---|---|---|---|
| 1 | 0 | 1 | forward |
| 0 | 1 | 1 | reverse |
| x | x | 0 | coast (outputs off) |
| 1 | 1 | 1 | brake |

PWM on EN gives speed control. Expect ≈ 2.6 V lost in the L293D's transistors.

## Stepper motors

The 28BYJ-48 has four coils from a common +5 V wire. The ULN2003's Darlingtons pull a coil end LOW to energise it. Energise in order **A+B → B+C → C+D → D+A** to step; reverse the order to reverse. Arduino's `Stepper` library uses the sequence 1010, 0110, 0101, 1001 on its four pins, which is why the pins must be given as IN1, IN3, IN2, IN4 for this motor — EmbedLab's stepper really fails to turn with the wrong order.

## Servos

A hobby servo contains a motor, gearbox, potentiometer and controller. It expects a pulse every 20 ms; the **pulse width** sets the angle. `Servo.write(90)` produces ≈ 1.47 ms pulses using a timer's PWM.

<!-- topic -->
```json
{
  "id": "display-interfacing",
  "title": "Interfacing Displays: 7-Segment, Character LCD and OLED",
  "summary": "Multiplexing LED digits, driving an HD44780 LCD in 4-bit mode, and sending pixels to an SSD1306 OLED over I2C.",
  "tags": ["component:SEVEN_SEG", "component:SEVEN_SEG4", "component:LCD1602", "component:SSD1306"],
  "objectives": [
    "Drive a 7-segment display with a lookup table and multiplex four digits.",
    "Explain the HD44780 4-bit interface and initialisation.",
    "Describe how a graphic OLED stores pixels in pages.",
    "Choose a display for a given product."
  ],
  "keyPoints": [
    "Each LED segment needs its own resistor; common cathode → COM to GND, segments HIGH.",
    "Multiplexing: light one digit at a time, cycling faster than ≈ 50 Hz per digit; persistence of vision does the rest.",
    "HD44780: RS selects command/data, E latches on its falling edge; 4-bit mode sends two nibbles.",
    "Commands need ≥ 37 µs, clear needs 1.52 ms — the LCD ignores bytes sent too early.",
    "SSD1306: 128 × 64 pixels in 8 pages of 128 bytes; one byte = 8 vertical pixels."
  ],
  "formulas": [
    {"name": "Multiplex refresh", "expr": "f_digit = f_scan / N_digits", "note": "keep ≥ 50 Hz"},
    {"name": "Segment current (multiplexed)", "expr": "I_avg = I_peak / N_digits", "note": "brightness falls with N"},
    {"name": "LCD address", "expr": "0x80 | (col + {0x00, 0x40}[row])", "note": "setCursor"}
  ],
  "workedExample": {
    "problem": "Four digits are multiplexed with 4 ms per digit. What is each digit's refresh rate, and does it flicker?",
    "solution": "One full cycle = 16 ms → **62.5 Hz** per digit: just above the flicker limit. Use 2 ms per digit (125 Hz) for a steadier display."
  },
  "examples": [
    {"title": "Hello on a 16×2 LCD", "style": "hal", "language": "c", "code": "#include <Arduino.h>\n#include <LiquidCrystal.h>\nLiquidCrystal lcd(PA0, PA1, PA2, PA3, PA8, PA9);   // rs, en, d4, d5, d6, d7\nvoid setup() {\n    lcd.begin(16, 2);\n    lcd.print(\"Hello\");\n}\nvoid loop() {\n    lcd.setCursor(0, 1);\n    lcd.print(millis() / 1000);\n    delay(500);\n}", "explain": "Wire RS, E and D4–D7 as listed, RW, VSS and K to GND, VDD and A to 5 V, V0 to a contrast pot (≈ 0.5 V)."}
  ],
  "tryIt": {
    "title": "Character LCD",
    "boards": ["VMCU"],
    "components": [{"type": "LCD1602", "id": "LCD1", "x": 0, "y": 420}],
    "hint": "Connect RS→PA0, E→PA1, D4–D7→PA2, PA3, PA8, PA9; VSS, RW, V0, K to GND; VDD and A to 5V. Then paste the LCD example."
  },
  "quiz": [
    {"q": "The 7-segment code for '1' (CC, gfedcba) is…", "options": ["0x06", "0x3F", "0x5B", "0x7F"], "answer": 0, "explain": "Segments b and c."},
    {"q": "Multiplexing works because…", "options": ["LEDs store charge", "the eye averages fast flashes", "the resistors share current", "of the decoder"], "answer": 1, "explain": "Persistence of vision."},
    {"q": "In 4-bit mode an LCD byte is sent as…", "options": ["one 4-bit transfer", "two nibbles, high first", "eight single bits", "SPI"], "answer": 1, "explain": "On D4–D7."},
    {"q": "After lcd.clear() the controller is busy for about…", "options": ["37 µs", "1.52 ms", "10 ms", "1 s"], "answer": 1, "explain": "Clear and home are the slow commands."},
    {"q": "One SSD1306 data byte sets…", "options": ["one pixel", "8 horizontal pixels", "8 vertical pixels in a page", "a whole line"], "answer": 2, "explain": "Bit 0 at the top of the page."}
  ],
  "viva": [
    {"q": "Why does an LCD show black boxes or nothing after wiring?", "a": "Either the contrast voltage V0 is wrong (boxes = too much contrast, blank = too little) or the initialisation sequence was not received correctly (wrong pins or timing)."},
    {"q": "LCD or OLED for a battery product?", "a": "A reflective character LCD without backlight uses very little power; an OLED needs no backlight and is readable in the dark but its current grows with the number of lit pixels."}
  ]
}
```
## 7-segment displays

Eight LEDs (a–g, dp) share a common pin. A **lookup table** turns digits into segment patterns. For four digits, wire the segment lines together and give each digit its own common: light digit 1 with its pattern, wait 2–5 ms, then digit 2, and so on. Each digit is on a quarter of the time, so its average current — and brightness — is a quarter. EmbedLab's 4-digit display models persistence of vision: scan too slowly and the digits visibly go dark.

## Character LCD (HD44780)

| Pin | Function |
|---|---|
| RS | 0 = command, 1 = data |
| RW | 0 = write (tie to GND) |
| E | data latched on the falling edge |
| D4–D7 | data in 4-bit mode |
| V0 | contrast (≈ 0.5 V) |

The LiquidCrystal library sends the datasheet initialisation: three times 0x3, then 0x2 (switch to 4-bit), then 0x28 (2 lines), 0x0C (display on), 0x01 (clear, 1.52 ms), 0x06 (entry mode). Bytes arriving while the controller is still busy are ignored — EmbedLab warns when that happens. Line 1 starts at DDRAM address 0x00, line 2 at 0x40. Up to eight custom 5×8 characters live in CGRAM (`createChar`).

## Graphic OLED (SSD1306)

A 128 × 64 OLED is a framebuffer of 1024 bytes in **8 pages**. After the I2C address you send a control byte — 0x00 for commands, 0x40 for pixel data. The library keeps a copy of the screen in RAM, draws text and shapes into it, and `display()` sends all 1024 bytes (about 23 ms at 400 kHz). The charge pump must be switched on (0x8D 0x14) or the panel stays dark.

<!-- topic -->
```json
{
  "id": "interfacing-protection",
  "title": "3.3 V / 5 V Interfacing and Input Protection",
  "summary": "Connecting chips with different supply voltages safely, and protecting inputs from over-voltage, reverse polarity and ESD.",
  "tags": ["concept:level-shifting", "concept:esd", "concept:protection"],
  "objectives": [
    "Decide whether two logic families can be connected directly.",
    "Design a divider or MOSFET level shifter.",
    "Protect an input with a series resistor and clamp.",
    "Explain absolute maximum ratings."
  ],
  "keyPoints": [
    "Check both directions: VOH(driver) ≥ VIH(receiver) and VOL(driver) ≤ VIL(receiver), and that the voltage does not exceed the receiver's maximum.",
    "5 V into a non-5 V-tolerant 3.3 V pin needs a divider or level shifter (e.g. HC-SR04 ECHO).",
    "3.3 V into 5 V TTL inputs (VIH 2.0 V) usually works; into 5 V CMOS (VIH 3.5 V) it does not.",
    "A series resistor (1–10 kΩ) limits current into the internal clamp diodes.",
    "Absolute maximum ratings are limits for survival, not for operation."
  ],
  "formulas": [
    {"name": "Divider level shift", "expr": "V_out = V_in · R2 / (R1 + R2)", "note": "5 V → 3.3 V: 1 kΩ / 2 kΩ"},
    {"name": "Noise margin high", "expr": "NM_H = VOH(min) − VIH(min)", "note": ""},
    {"name": "Noise margin low", "expr": "NM_L = VIL(max) − VOL(max)", "note": ""}
  ],
  "workedExample": {
    "problem": "Can a 3.3 V output (VOH = 2.9 V) drive a 74HCT input at 5 V (VIH = 2.0 V)? A 74HC input (VIH = 3.5 V)?",
    "solution": "74HCT: 2.9 ≥ 2.0 → **yes**, noise margin 0.9 V. 74HC at 5 V: 2.9 < 3.5 → **no**, the level is undefined; use an HCT part or a level shifter."
  },
  "quiz": [
    {"q": "An HC-SR04 ECHO (5 V) goes to a 3.3 V-only MCU pin. You should…", "options": ["connect directly", "use a divider such as 1 kΩ / 2 kΩ", "add a capacitor", "use a pull-up"], "answer": 1, "explain": "5 × 2/3 = 3.33 V."},
    {"q": "NM_H for VOH = 2.4 V and VIH = 2.0 V is…", "options": ["0.4 V", "2.0 V", "4.4 V", "−0.4 V"], "answer": 0, "explain": "2.4 − 2.0."},
    {"q": "Absolute maximum ratings are…", "options": ["normal operating values", "limits beyond which damage may occur", "typical values", "for ESD only"], "answer": 1, "explain": "Design to the recommended operating conditions."},
    {"q": "A series resistor on an input protects by…", "options": ["raising the voltage", "limiting the current into the clamp diodes", "filtering DC", "adding gain"], "answer": 1, "explain": "Keeps clamp current below ≈ 1 mA."},
    {"q": "I2C between 3.3 V and 5 V devices is commonly translated with…", "options": ["a single resistor", "a bidirectional MOSFET (BSS138) level shifter", "a Zener", "a capacitor"], "answer": 1, "explain": "Open-drain lines need a bidirectional shifter."}
  ],
  "viva": [
    {"q": "What does 5 V tolerant mean?", "a": "The input can withstand up to about 5.5 V even though the chip runs at 3.3 V, so a 5 V signal can be connected directly."},
    {"q": "Why can a pin be damaged without exceeding its supply?", "a": "Current injected into a pin above VCC or below GND flows through internal clamp diodes; too much current can latch up or destroy the chip."}
  ]
}
```
## Checking compatibility

For a signal from chip A to chip B:

1. **HIGH:** VOH(A, min) ≥ VIH(B, min)
2. **LOW:** VOL(A, max) ≤ VIL(B, max)
3. **Safety:** the voltage never exceeds B's maximum input voltage.

| From → to | Direct? |
|---|---|
| 3.3 V CMOS → 5 V TTL/HCT (VIH 2.0 V) | yes |
| 3.3 V CMOS → 5 V CMOS/HC (VIH 3.5 V) | no — use HCT or a shifter |
| 5 V → 5 V-tolerant 3.3 V pin | yes |
| 5 V → 3.3 V-only pin | no — divider or shifter |

EmbedLab's VMCU in 3.3 V mode is **not** 5 V tolerant: the ERC reports over-voltage, and the HD44780 LCD (TTL inputs) accepts 3.3 V logic as the real one does.

## Level shifters

- **Resistive divider:** simple, one direction (5 V → 3.3 V), adds delay with large resistors.
- **BSS138 MOSFET shifter:** bidirectional, for open-drain buses such as I2C.
- **Buffer ICs** (74LVC245, TXB0108): fast push-pull translation.

## Protecting inputs

- A **series resistor** (1–10 kΩ) limits current into the chip's clamp diodes.
- **TVS/Zener diodes** clamp spikes on cables.
- An **RC filter** removes fast noise.
- **ESD:** handle boards on a mat; connectors facing the outside world need ESD protection.
- **Reverse polarity:** a series Schottky or P-MOSFET on the power input.
