# Module I — Foundations of Embedded Systems

<!-- topic -->
```json
{
 "id": "m1-realtime",
 "title": "Embedded and real-time systems",
 "summary": "What makes a system embedded and real-time; hard vs soft deadlines; polling vs interrupts.",
 "objectives": [
  "Distinguish hard and soft real-time requirements",
  "Estimate the worst-case response time of a polling loop"
 ],
 "keyPoints": [
  "Correctness depends on time as well as on values",
  "A blocking delay() sets a lower bound on response time",
  "Interrupts bound the response to the hardware latency plus the ISR"
 ],
 "tags": [
  "exp:exp01",
  "exp:exp02"
 ],
 "viva": [
  {
   "q": "What is the worst-case response time of a loop that polls an input and then calls delay(1000)?",
   "a": "About one second plus the rest of the loop: an event just after the poll waits for the whole delay."
  }
 ],
 "quiz": [
  {
   "q": "A missed deadline in a hard real-time task means:",
   "options": [
    "Slightly lower quality",
    "System failure",
    "Nothing if retried",
    "Lower power use"
   ],
   "answer": 1,
   "explain": "Hard deadlines are part of correctness."
  },
  {
   "q": "Which is a soft real-time task?",
   "options": [
    "Airbag trigger",
    "Fault alarm",
    "Telemetry logging every second",
    "Motor over-current trip"
   ],
   "answer": 2,
   "explain": "Late telemetry only reduces quality."
  },
  {
   "q": "A loop polls a button then calls delay(1000). Worst-case response?",
   "options": [
    "About 1 µs",
    "About 1 ms",
    "About 1 s",
    "0"
   ],
   "answer": 2,
   "explain": "The event may arrive just after the poll."
  },
  {
   "q": "What bounds the response time when an interrupt is used?",
   "options": [
    "The loop length",
    "Interrupt latency plus the ISR",
    "The Serial baud rate",
    "The flash size"
   ],
   "answer": 1,
   "explain": ""
  },
  {
   "q": "Exp 1's dynamic program is an example of:",
   "options": [
    "Open-loop control",
    "Closed-loop control",
    "No control",
    "Batch processing"
   ],
   "answer": 1,
   "explain": "It measures moisture and adjusts the actuator."
  }
 ]
}
```
An **embedded system** is a computer built into a product to do one job — a pump controller, a meter, an alarm. It has
fixed hardware, limited memory and power, and usually no operating system or only a small RTOS.

A system is **real-time** when a correct answer delivered too late is wrong. In a **hard** real-time task a missed
deadline is a failure (a fault alarm, an airbag). In a **soft** real-time task lateness only lowers quality (a
telemetry log, a display refresh).

Two ways to react to events:

| Polling | Interrupts |
|---|---|
| The program checks inputs in its loop | Hardware stops the program and runs an ISR |
| Simple, deterministic order | Short, bounded latency |
| Response time grows with the loop length and any `delay()` | ISRs must be short; shared data must be `volatile` |

Exp 1 contrasts open-loop (fixed PWM) with closed-loop control; Exp 2 contrasts a blocking polling loop with an
interrupt that preempts it.

<!-- table:scheduling-policies -->

<!-- topic -->
```json
{
 "id": "m1-pwm",
 "title": "PWM and switching loads with a MOSFET",
 "summary": "Duty cycle, average voltage, LEDC/AVR PWM, low-side MOSFET drivers and flyback diodes.",
 "objectives": [
  "Compute duty cycle and average voltage",
  "Design a low-side MOSFET driver with a flyback diode"
 ],
 "keyPoints": [
  "D = t_on / T; V_avg = D × V_supply",
  "ESP32 analogWrite(): LEDC 1 kHz, 8-bit; Uno: 490/980 Hz",
  "Logic-level MOSFET (IRLZ44N) for 3.3 V gates",
  "Flyback diode across every inductive load"
 ],
 "formulas": [
  {
   "name": "Duty cycle",
   "expr": "D = t_on / T = value / 255 (8-bit)"
  },
  {
   "name": "Average voltage",
   "expr": "V_avg = D × V_supply"
  }
 ],
 "tags": [
  "exp:exp01",
  "component:MOSFET_N",
  "component:DC_PUMP",
  "component:DIODE"
 ],
 "quiz": [
  {
   "q": "analogWrite(pin, 191) on an 8-bit PWM gives a duty cycle of about:",
   "options": [
    "19 %",
    "50 %",
    "75 %",
    "191 %"
   ],
   "answer": 2,
   "explain": "191/255 ≈ 0.749."
  },
  {
   "q": "With D = 0.75 and a 12 V supply, the average voltage is:",
   "options": [
    "3 V",
    "6 V",
    "9 V",
    "12 V"
   ],
   "answer": 2,
   "explain": "V_avg = D × V."
  },
  {
   "q": "Why must the MOSFET be logic-level?",
   "options": [
    "It is cheaper",
    "It is fully on with a 3.3 V gate",
    "It blocks reverse current",
    "It needs no ground"
   ],
   "answer": 1,
   "explain": ""
  },
  {
   "q": "The flyback diode across the pump is connected:",
   "options": [
    "Cathode to pump −",
    "Cathode to pump +",
    "In series with the pump",
    "Between gate and source"
   ],
   "answer": 1,
   "explain": "It must be reverse-biased in normal operation."
  },
  {
   "q": "ESP32 analogWrite() runs LEDC at:",
   "options": [
    "490 Hz, 8-bit",
    "1 kHz, 8-bit",
    "20 kHz, 10-bit",
    "50 Hz, 16-bit"
   ],
   "answer": 1,
   "explain": ""
  }
 ],
 "viva": [
  {
   "q": "Why does a motor need a flyback diode but a resistor load does not?",
   "a": "A motor is inductive: when switched off its current keeps flowing and produces a high voltage spike; a resistor stores no magnetic energy."
  }
 ]
}
```
**Pulse-width modulation** switches an output fully on and off at a fixed frequency. The fraction of each period that
the output is HIGH is the **duty cycle** D. A motor or pump responds to the average, V_avg = D × V_supply: with
`analogWrite(pin, 191)`, D = 191/255 ≈ 75 %.

A GPIO can supply only a few milliamps, so the pump is switched by an **N-channel MOSFET on the low side**: drain to
the pump's − terminal, source to ground, gate driven by the GPIO through a small resistor (220 Ω limits the gate
charging current). The MOSFET must be a **logic-level** type such as the IRLZ44N, which is fully on at
V_GS = 3.3 V.

A motor is an inductor. When the MOSFET turns off, the current cannot stop instantly and the voltage across the coil
jumps until something conducts — often the MOSFET, destructively. A **flyback diode** (1N4007) across the motor,
cathode to +, gives the current a safe path.

<!-- topic -->
```json
{
 "id": "m1-interrupts",
 "title": "Interrupts and ISRs",
 "summary": "How an external interrupt preempts the main loop; latency; volatile; ISR rules.",
 "objectives": [
  "Configure an edge-triggered interrupt",
  "Write a correct, short ISR that communicates through volatile flags"
 ],
 "keyPoints": [
  "attachInterrupt(digitalPinToInterrupt(pin), isr, FALLING)",
  "Shared variables must be volatile",
  "No delay() or Serial in an ISR",
  "IRAM_ATTR keeps ESP32 ISRs in fast RAM"
 ],
 "tags": [
  "exp:exp02",
  "exp:exp09"
 ],
 "quiz": [
  {
   "q": "attachInterrupt(..., FALLING) triggers on:",
   "options": [
    "LOW level",
    "HIGH-to-LOW edge",
    "LOW-to-HIGH edge",
    "Any change"
   ],
   "answer": 1,
   "explain": ""
  },
  {
   "q": "A variable shared between an ISR and loop() must be:",
   "options": [
    "static",
    "const",
    "volatile",
    "register"
   ],
   "answer": 2,
   "explain": ""
  },
  {
   "q": "Which is acceptable inside an ISR?",
   "options": [
    "delay(100)",
    "Serial.printf()",
    "Setting a flag",
    "WiFi.begin()"
   ],
   "answer": 2,
   "explain": ""
  },
  {
   "q": "IRAM_ATTR on the ESP32 places the ISR in:",
   "options": [
    "Flash",
    "Internal RAM",
    "NVS",
    "EEPROM"
   ],
   "answer": 1,
   "explain": ""
  },
  {
   "q": "Interrupt latency is the time from the event to:",
   "options": [
    "The end of loop()",
    "The first ISR instruction",
    "The next reset",
    "The next Serial line"
   ],
   "answer": 1,
   "explain": ""
  }
 ],
 "viva": [
  {
   "q": "What happens to loop() while an ISR runs?",
   "a": "It is suspended at its current instruction and continues exactly there when the ISR returns."
  }
 ]
}
```
An **interrupt** is a hardware signal that makes the CPU finish its current instruction, save its context and jump to
an **interrupt service routine (ISR)**. When the ISR returns, the interrupted code continues as if nothing happened.

**Latency** is the time from the event to the first ISR instruction (a few microseconds on the ESP32 with the Arduino
core). Good ISRs are short: they record what happened (a flag, a timestamp) and let `loop()` do the slow work.

Variables written in an ISR and read elsewhere must be declared **volatile**, otherwise the compiler may keep a stale
copy in a register. Long operations (`delay()`, `Serial.printf`) must not run inside an ISR.

<!-- topic -->
```json
{
 "id": "m1-memory",
 "title": "Volatile and non-volatile memory",
 "summary": "SRAM vs flash/EEPROM, NVS key-value storage, write endurance and data integrity.",
 "objectives": [
  "Explain why globals reset on power loss",
  "Use Preferences to persist a value and respect flash endurance"
 ],
 "keyPoints": [
  "SRAM loses data without power",
  "Flash keeps data but wears out (≈ 10⁴–10⁵ erase cycles)",
  "ESP32 Preferences = key-value pairs in the NVS partition",
  "Write only when needed; validate data at boot"
 ],
 "tags": [
  "exp:exp03"
 ],
 "quiz": [
  {
   "q": "Global variables in SRAM after a power cycle:",
   "options": [
    "Keep their last value",
    "Restart from their initial values",
    "Become random forever",
    "Move to flash"
   ],
   "answer": 1,
   "explain": ""
  },
  {
   "q": "Where does ESP32 Preferences store data?",
   "options": [
    "SRAM",
    "NVS partition in flash",
    "RTC registers",
    "The ADC"
   ],
   "answer": 1,
   "explain": ""
  },
  {
   "q": "Typical flash erase endurance is about:",
   "options": [
    "10 cycles",
    "10⁴–10⁵ cycles",
    "10¹² cycles",
    "Unlimited"
   ],
   "answer": 1,
   "explain": ""
  },
  {
   "q": "getFloat(\"energy_kwh\", 0.0) returns 0.0 when:",
   "options": [
    "The key does not exist",
    "Power is low",
    "The ADC is off",
    "Always"
   ],
   "answer": 0,
   "explain": ""
  },
  {
   "q": "Why save only when a button is pressed in Exp 3?",
   "options": [
    "To limit flash wear",
    "Flash is read-only",
    "To save RAM",
    "The ADC requires it"
   ],
   "answer": 0,
   "explain": ""
  }
 ],
 "viva": [
  {
   "q": "What is the difference between EEPROM and flash?",
   "a": "EEPROM is erased and written byte by byte; flash is erased in larger sectors, is denser and cheaper; both have limited endurance."
  }
 ]
}
```
Microcontrollers keep variables in **SRAM** — fast, but volatile: it loses its contents when power is removed, and the
C startup code re-initialises globals at every reset.

**Non-volatile** memory keeps data without power: **flash** (program memory, and on the ESP32 an NVS data partition),
**EEPROM** (the ATmega328P has 1 KB) and FRAM. Flash is erased in sectors and survives only a limited number of
erase cycles, so programs should not save on every loop.

The ESP32 **Preferences** library stores key–value pairs grouped in namespaces: `begin("meter_cfg")`, `putFloat("energy_kwh", x)`,
`getFloat("energy_kwh", 0.0)`. NVS spreads writes across pages and skips unchanged values, which reduces wear.

<!-- table:memory-types -->
