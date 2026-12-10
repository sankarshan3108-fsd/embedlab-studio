<!-- topic -->
```json
{
  "id": "rt-scheduling",
  "title": "Real-Time Scheduling: Rate-Monotonic and EDF",
  "summary": "Periodic tasks, deadlines and utilisation; fixed-priority rate-monotonic scheduling and dynamic earliest-deadline-first; how to check schedulability.",
  "tags": ["concept:rms", "concept:edf", "concept:utilisation", "formula:utilisation"],
  "objectives": [
    "Describe a periodic task by period T, execution time C and deadline D.",
    "Assign rate-monotonic priorities and apply the Liu–Layland bound.",
    "Schedule tasks with EDF and state its utilisation limit.",
    "Draw a Gantt chart for a small task set."
  ],
  "keyPoints": [
    "Utilisation U = Σ Cᵢ / Tᵢ; above 1 no scheduler can meet every deadline.",
    "Rate-monotonic (RM): shorter period → higher fixed priority; optimal among fixed-priority schemes for D = T.",
    "RM is guaranteed if U ≤ n(2^(1/n) − 1): 0.828 for 2 tasks, 0.780 for 3, → 0.693.",
    "Above the bound RM may still work — check with response-time analysis or a timeline.",
    "EDF (dynamic priority: earliest deadline first) meets all deadlines whenever U ≤ 1."
  ],
  "formulas": [
    {"name": "Utilisation", "expr": "U = Σ Cᵢ / Tᵢ", "note": ""},
    {"name": "Liu–Layland bound", "expr": "U ≤ n·(2^(1/n) − 1)", "note": "sufficient for RM"},
    {"name": "Response time", "expr": "Rᵢ = Cᵢ + Σ_{j<i} ⌈Rᵢ / Tⱼ⌉·Cⱼ", "note": "iterate until it settles; must be ≤ Dᵢ"}
  ],
  "workedExample": {
    "problem": "Tasks: τ1 (C = 1 ms, T = 4 ms), τ2 (C = 2 ms, T = 6 ms), τ3 (C = 1 ms, T = 12 ms). Schedulable under RM?",
    "solution": "U = 1/4 + 2/6 + 1/12 = 0.25 + 0.333 + 0.083 = **0.667** ≤ 0.780 (bound for n = 3) → **guaranteed schedulable** under RM, and therefore under EDF too."
  },
  "quiz": [
    {"q": "Utilisation of C = 2 ms, T = 10 ms plus C = 3 ms, T = 15 ms is…", "options": ["0.2", "0.4", "0.5", "1.0"], "answer": 1, "explain": "0.2 + 0.2."},
    {"q": "Under rate-monotonic scheduling the highest priority goes to…", "options": ["the longest task", "the shortest period", "the latest deadline", "the first task created"], "answer": 1, "explain": "Rate = 1/T."},
    {"q": "The RM bound for 2 tasks is about…", "options": ["0.69", "0.78", "0.83", "1.0"], "answer": 2, "explain": "2(√2 − 1) = 0.828."},
    {"q": "EDF can schedule every task set with…", "options": ["U ≤ 0.69", "U ≤ 0.83", "U ≤ 1", "any U"], "answer": 2, "explain": "On one processor, with D = T."},
    {"q": "A task set has U = 0.85 with 3 tasks under RM. You know…", "options": ["it fails", "it works", "the bound does not decide — analyse further", "EDF fails too"], "answer": 2, "explain": "The bound is only sufficient."}
  ],
  "viva": [
    {"q": "Why is RM popular despite EDF's higher limit?", "a": "Fixed priorities are simple to implement in any RTOS, overload behaviour is predictable (the lowest-priority tasks miss first) and analysis tools are mature."},
    {"q": "Hard vs soft real time?", "a": "Missing a hard deadline is a failure (airbag, ABS); missing a soft deadline only degrades quality (video frame)."}
  ]
}
```
## The task model

A periodic task τᵢ is released every **Tᵢ**, needs **Cᵢ** of CPU time (worst case) and must finish by its deadline **Dᵢ** (often Dᵢ = Tᵢ). The CPU's load is

```formula
U = Σ Cᵢ / Tᵢ
```

If U > 1 the work simply does not fit.

## Rate-monotonic scheduling

Give fixed priorities by period: the shorter the period, the higher the priority. A pre-emptive RTOS always runs the highest-priority ready task. Liu and Layland proved that n tasks are always schedulable if

```formula
U ≤ n · (2^(1/n) − 1)
```

| n | 1 | 2 | 3 | 4 | ∞ |
|---|---|---|---|---|---|
| bound | 1.000 | 0.828 | 0.780 | 0.757 | 0.693 |

Above the bound, do a **response-time analysis** or draw the timeline over the hyperperiod (the LCM of the periods).

## Earliest deadline first

EDF picks, at every moment, the ready task whose absolute deadline is nearest. Priorities change at run time. On one CPU it meets all deadlines whenever **U ≤ 1** — but under overload it can miss deadlines in a cascading, less predictable way.

## Try it

The **RTOS visualizer** (Tools) lets you enter tasks, choose RM or EDF and see the Gantt chart, utilisation and missed deadlines.

## Scheduling approaches compared

<!-- table:scheduling-policies -->


## Try it: RTOS Scheduler Visualizer

<p><button class="btn" onclick="app.openTool('rtos')">Open the RTOS Scheduler Visualizer</button> <span class="sim">SIMULATED</span></p>

Load the examples, switch between rate-monotonic and EDF, and edit the task table (C, T, D) to see when deadlines are missed. Also under **Tools → RTOS Scheduler Visualizer**.


<!-- topic -->
```json
{
  "id": "rt-synchronization",
  "title": "Synchronisation: Semaphores, Mutexes and Priority Inversion",
  "summary": "Sharing data and resources between tasks safely, the classic priority-inversion failure and the protocols that fix it.",
  "tags": ["concept:mutex", "concept:semaphore", "concept:priority-inversion", "concept:priority-inheritance"],
  "objectives": [
    "Explain race conditions and critical sections.",
    "Use binary and counting semaphores and mutexes correctly.",
    "Describe priority inversion with a timeline.",
    "Explain priority inheritance and priority ceiling."
  ],
  "keyPoints": [
    "A race condition happens when the result depends on the timing of two tasks touching shared data.",
    "A mutex protects a resource: only the task that locked it may unlock it.",
    "A semaphore counts events or resources; tasks wait (block) when it is zero.",
    "Priority inversion: a high-priority task waits for a mutex held by a low-priority task, which is pre-empted by a medium task.",
    "Priority inheritance raises the holder's priority to the waiter's; the Mars Pathfinder reset bug was fixed by enabling it."
  ],
  "formulas": [
    {"name": "Blocking time (inheritance)", "expr": "Bᵢ ≤ longest critical section of lower-priority tasks", "note": "add to Rᵢ"}
  ],
  "workedExample": {
    "problem": "Low (L) locks the SPI mutex; High (H) becomes ready and needs it; Medium (M), which does not use SPI, becomes ready. What happens without and with priority inheritance?",
    "solution": "Without: H blocks, M pre-empts L and runs for as long as it wants; H waits for M — **unbounded inversion**. With inheritance: L runs at H's priority, M cannot pre-empt it, L releases the mutex quickly and H continues — blocking is bounded by L's critical section."
  },
  "quiz": [
    {"q": "Which tool protects a shared resource with ownership?", "options": ["counting semaphore", "mutex", "event flag", "queue"], "answer": 1, "explain": "Only the owner can release it; supports inheritance."},
    {"q": "A counting semaphore initialised to 3 lets…", "options": ["1 task in", "up to 3 tasks take it before blocking", "3 tasks block", "no task in"], "answer": 1, "explain": "It counts available resources."},
    {"q": "Priority inversion involves at least…", "options": ["one task", "two tasks", "three priority levels (H, M, L) for the unbounded case", "an ISR"], "answer": 2, "explain": "The medium task causes the unbounded delay."},
    {"q": "Priority inheritance temporarily…", "options": ["lowers the waiting task", "raises the mutex holder to the waiter's priority", "disables interrupts", "kills the medium task"], "answer": 1, "explain": "So it finishes the critical section quickly."},
    {"q": "Deadlock can happen when…", "options": ["one task holds one mutex", "two tasks each hold one mutex and wait for the other's", "a semaphore is 0", "priorities are equal"], "answer": 1, "explain": "Always take locks in the same order."}
  ],
  "viva": [
    {"q": "Why not just disable interrupts to protect data in an RTOS?", "a": "It blocks all tasks and interrupts, hurting response times; it is fine only for a few instructions. Mutexes block only the tasks that need the resource."},
    {"q": "What happened on Mars Pathfinder (1997)?", "a": "A low-priority task held a bus mutex, a high-priority task waited for it and medium tasks pre-empted the low one; a watchdog saw the high task miss its deadline and reset the system. Turning on priority inheritance in VxWorks fixed it."}
  ]
}
```
## Race conditions

Two tasks increment a shared counter: each reads it, adds one and writes back. If a task switch happens between the read and the write, one increment is lost. The code between "read shared data" and "write it back" is a **critical section** and must not be interleaved.

## Tools

| Primitive | Use |
|---|---|
| Disable interrupts | very short sections (a few instructions) |
| Mutex | exclusive access to a resource (SPI bus, display, shared struct); has an owner |
| Binary semaphore | signalling: an ISR gives, a task takes and wakes up |
| Counting semaphore | pools of N resources, counting events |
| Queue / mailbox | pass data between tasks without sharing variables |

## Priority inversion

```
H:        ready ─ blocked on mutex ────────────────── runs
M:              ready ── runs (long) ───────
L: lock ── runs ─ pre-empted by M ───────── unlock
```

High waits for Low, but Medium — unrelated to the mutex — keeps Low from finishing. The delay has no bound.

**Fixes:**

- **Priority inheritance:** while H waits, L runs at H's priority, so M cannot pre-empt it.
- **Priority ceiling:** a mutex has the priority of its highest user; locking it raises the task to that level immediately (also prevents deadlocks).

The RTOS visualizer can show the same task set with and without inheritance.

## Try it: priority inversion

<p><button class="btn" onclick="app.openTool('rtos')">Open the RTOS Scheduler Visualizer</button> <span class="sim">SIMULATED</span></p>

Choose the example **Priority inversion (plain mutex)**: High blocks on M while Medium runs and High misses its deadline. Switch the mutex to **Priority inheritance** and watch Low inherit High's priority.


<!-- topic -->
```json
{
  "id": "case-studies",
  "title": "Case Studies: Traffic Light, Thermometer, Parking Sensor, Data Logger",
  "summary": "Four complete embedded applications analysed from requirements to code structure, each available as a starting practical.",
  "tags": ["concept:case-study", "component:HC_SR04", "component:LM35", "component:LCD1602"],
  "objectives": [
    "Turn requirements into inputs, outputs, timing and states.",
    "Choose sensors, actuators and interfaces for a product.",
    "Structure firmware as tasks or state machines.",
    "Identify failure modes and safety measures."
  ],
  "keyPoints": [
    "Start from requirements: what is measured, how often, how accurately, what reacts, how fast.",
    "Traffic light: a state machine with timed states and a pedestrian request input.",
    "Digital thermometer: periodic sampling, filtering, display and alarm thresholds with hysteresis.",
    "Parking sensor: HC-SR04 timing, distance thresholds mapped to buzzer beep rate.",
    "Data logger: RTC timestamps, EEPROM storage, serial export, watchdog for unattended operation."
  ],
  "formulas": [
    {"name": "Ultrasonic distance", "expr": "d = v · t / 2,  v ≈ 343 m/s", "note": "58.3 µs per cm"},
    {"name": "Storage time", "expr": "t = memory / (record size × sample rate)", "note": ""}
  ],
  "workedExample": {
    "problem": "A data logger stores a 4-byte record (2-byte temperature, 2-byte minutes) every 10 minutes in a 24C02 (256 bytes). How long until it is full?",
    "solution": "256 / 4 = 64 records × 10 min = **640 minutes ≈ 10.7 hours**. A 24C256 (32 KB) would last 8192 × 10 min ≈ 57 days."
  },
  "examples": [
    {"title": "Parking sensor", "style": "hal", "language": "c", "code": "#include <Arduino.h>\n#define TRIG PC8\n#define ECHO PC9\n#define BUZZ PA6\nvoid setup() {\n    pinMode(TRIG, OUTPUT); pinMode(ECHO, INPUT);\n    Serial.begin(9600);\n}\nvoid loop() {\n    digitalWrite(TRIG, HIGH); delayMicroseconds(10); digitalWrite(TRIG, LOW);\n    unsigned long us = pulseIn(ECHO, HIGH, 30000);\n    int cm = us / 58;\n    Serial.println(cm);\n    if (cm > 0 && cm < 100) {\n        tone(BUZZ, 2000, 50);                  // beep\n        delay(cm * 5);                         // closer = faster beeps\n    } else delay(200);\n}", "explain": "HC-SR04 on 5 V (use io = 5 V on the VMCU or a divider on ECHO), a passive buzzer on PA6. Change the sensor's distance while running."}
  ],
  "quiz": [
    {"q": "An echo of 1166 µs means a distance of about…", "options": ["10 cm", "20 cm", "58 cm", "2 m"], "answer": 1, "explain": "1166 / 58.3 = 20 cm."},
    {"q": "Hysteresis on a temperature alarm prevents…", "options": ["slow sampling", "the alarm toggling rapidly near the threshold", "overflow", "power loss"], "answer": 1, "explain": "e.g. on at 40 °C, off at 38 °C."},
    {"q": "The natural firmware structure for a traffic light is…", "options": ["one long delay loop", "a state machine with timed states", "recursion", "DMA"], "answer": 1, "explain": "States: green, amber, red, walk…"},
    {"q": "Unattended loggers should use a watchdog because…", "options": ["it saves memory", "it recovers from hangs without a person present", "it measures time", "it is required by I2C"], "answer": 1, "explain": "No one is there to press reset."},
    {"q": "Why does a logger need an RTC?", "options": ["to sample faster", "to timestamp records with real date/time, even after resets", "for I2C pull-ups", "to save power"], "answer": 1, "explain": "millis() restarts at every reset."}
  ],
  "viva": [
    {"q": "What are the failure modes of a parking sensor?", "a": "No echo (soft or angled surfaces) → timeout; electrical noise; sensor blocked by dirt. Treat timeouts as 'unknown', not 'far', and warn the driver."},
    {"q": "How would you make the thermometer's reading steadier?", "a": "Average or median-filter several samples, use a stable ADC reference, keep the sensor away from heat sources and add display hysteresis."}
  ]
}
```
## 1. Traffic light with pedestrian request

**Inputs:** pedestrian button. **Outputs:** car red/amber/green, walk/don't-walk. **Timing:** green ≥ 20 s, amber 3 s, walk 10 s.
**Design:** a state machine (Embedded C → State machines) with entry times and `millis()`; the button sets a request flag (interrupt or polled with debouncing). **Safety:** never green for cars and walk together — check outputs in one function; a fault state flashes amber.

## 2. Digital thermometer

**Sensor:** LM35 (10 mV/°C) on the ADC, or a TMP102 on I2C. **Output:** 16×2 LCD, serial log, buzzer alarm.
**Design:** sample every 500 ms (timer or `millis`), average 8 samples, display with one decimal, alarm on above 40 °C and off below 38 °C (hysteresis). **Accuracy budget:** sensor ±0.5 °C dominates the ADC's 0.08 °C step.

## 3. Parking sensor

**Sensor:** HC-SR04: 10 µs TRIG pulse, ECHO width = round trip (58.3 µs per cm). **Output:** buzzer beeping faster as the obstacle approaches, LEDs.
**Design:** measure every 60 ms (sensor recovery), timeout 30 ms → "no echo". Use input capture instead of `pulseIn()` in a multitasking system. **Interface:** ECHO is 5 V — a divider for 3.3 V inputs.

## 4. Data logger

**Parts:** sensor, DS1307 RTC (BCD time), 24C02/24C256 EEPROM, UART for export, watchdog.
**Design:** wake every N minutes, read sensor and RTC, append a record to EEPROM (respect 8-byte pages and the 5 ms write cycle), on a serial command dump all records as CSV. **Reliability:** watchdog, write a record counter last, check for power-fail corruption.

Each case study corresponds to a starting practical in the Workspace examples (traffic light, thermometer, parking sensor, logger).

<!-- topic -->
```json
{
  "id": "system-design",
  "title": "Embedded System Design: From Requirements to Hardware Choices",
  "summary": "A practical design process: requirements, choosing the MCU, sensors and buses, power budget, timing budget and testing.",
  "tags": ["concept:design-process", "concept:power-budget", "concept:bus-choice"],
  "objectives": [
    "Write measurable requirements.",
    "Choose an MCU and buses from I/O count, speed, memory and power.",
    "Make a power and timing budget.",
    "Plan testing and debugging from the start."
  ],
  "keyPoints": [
    "Good requirements are measurable: 'reads temperature every second to ±0.5 °C', not 'fast and accurate'.",
    "Count I/O, peripherals (ADC channels, UARTs, timers), memory and speed with 30–50 % spare.",
    "Bus choice: UART point-to-point, SPI fast and short, I2C many slow devices on 2 wires, CAN robust multi-node.",
    "Power budget: sum average currents of every part; size the battery or supply with margin.",
    "Timing budget: worst-case execution of all tasks must fit with margin (U well below 1)."
  ],
  "formulas": [
    {"name": "Battery life", "expr": "t = C_bat / I_avg", "note": "derate 20–30 %"},
    {"name": "CPU margin", "expr": "U = Σ C/T ≤ 0.7 (typical target)", "note": ""}
  ],
  "workedExample": {
    "problem": "Choose a bus: a board must read 6 slow sensors (temperature, humidity, RTC, EEPROM, OLED, I/O expander) using few pins.",
    "solution": "**I2C**: all six share SDA and SCL (2 pins), each with its own address (check for address conflicts), at 100–400 kHz which is plenty for slow sensors."
  },
  "quiz": [
    {"q": "Which requirement is measurable?", "options": ["The device should be fast", "Respond to the button within 50 ms", "Use little power", "Be reliable"], "answer": 1, "explain": "It can be tested."},
    {"q": "Many slow devices, minimum wires:", "options": ["SPI", "I2C", "parallel", "UART"], "answer": 1, "explain": "Two shared wires, addressing."},
    {"q": "Noisy factory, several controllers, long cable:", "options": ["I2C", "CAN", "SPI", "UART at TTL levels"], "answer": 1, "explain": "Differential, error-checked, multi-master."},
    {"q": "Why leave 30–50 % spare I/O and memory?", "options": ["for cost", "requirements grow and debugging needs pins", "to reduce power", "it is a law"], "answer": 1, "explain": "Changing the MCU late is expensive."},
    {"q": "An average current of 2 mA from a 2000 mAh battery lasts about…", "options": ["40 h", "400 h", "1000 h", "4000 h"], "answer": 2, "explain": "2000 / 2 = 1000 h (before derating)."}
  ],
  "viva": [
    {"q": "What would you check before choosing a sensor?", "a": "Range, accuracy, resolution, interface, supply voltage, response time, power, cost, availability and the operating environment."},
    {"q": "Why prototype in a simulator first?", "a": "To check logic, timing and interfaces cheaply and safely, find wiring and protocol mistakes early, then confirm on real hardware with measurements."}
  ]
}
```
## A design process

1. **Requirements** — functions, performance numbers, environment, power source, cost, safety.
2. **Architecture** — block diagram: sensors, actuators, MCU, interfaces, power.
3. **Component choice** — with datasheet numbers and spare capacity.
4. **Budgets** — power, timing, memory, cost.
5. **Firmware structure** — superloop with tasks, state machines, or an RTOS.
6. **Test plan** — how each requirement will be verified.

## Choosing the interface

| Need | Choose |
|---|---|
| PC link, debug text, GPS/Bluetooth modules | UART |
| Fast peripherals on one board (ADC, flash, display) | SPI |
| Many slow sensors with few pins | I2C |
| Several controllers, long cables, noise | CAN |
| Wireless point-to-point | serial radio module |

## Budgets

- **Power:** list each part's active and sleep current and duty cycle → average current → battery size.
- **Timing:** list tasks with period and worst-case time → utilisation, response times.
- **Memory:** code size and RAM (globals, stack, buffers) with margin.

## Verify in EmbedLab

Build the circuit, run the ERC, check timing with the logic analyzer and oscilloscope, measure task timing with the event timeline, compare design alternatives with Compare Runs, and record the results in the lab record.
