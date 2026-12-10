<!-- topic -->
```json
{
  "id": "data-types-volatile",
  "title": "Data Types, const and volatile",
  "summary": "Choosing exact-width types, why int size matters on small MCUs, and what const and volatile tell the compiler.",
  "tags": ["concept:stdint", "concept:volatile", "concept:const"],
  "objectives": [
    "Use the exact-width types from stdint.h.",
    "Predict overflow and integer-promotion results.",
    "Explain what volatile prevents and when it is needed.",
    "Use const for tables and read-only data."
  ],
  "keyPoints": [
    "int is 16 bits on many 8-bit compilers and 32 bits on 32-bit MCUs — use uint8_t, int16_t, uint32_t to be explicit.",
    "Arithmetic on small types is done in int (integer promotion); assigning back truncates.",
    "volatile = 'this value can change outside the program's view': hardware registers and variables shared with ISRs.",
    "const data can live in Flash instead of scarce RAM.",
    "Mixing signed and unsigned in comparisons gives surprising results (−1 > 0u is true)."
  ],
  "formulas": [
    {"name": "uint8_t range", "expr": "0 … 255", "note": ""},
    {"name": "int16_t range", "expr": "−32 768 … 32 767", "note": ""},
    {"name": "uint32_t range", "expr": "0 … 4 294 967 295", "note": "millis() wraps after 49.7 days"}
  ],
  "workedExample": {
    "problem": "What does this print? `uint8_t a = 200, b = 100; uint8_t c = a + b; Serial.println(c);`",
    "solution": "a + b is computed in int (300), then stored in uint8_t: 300 − 256 = **44**."
  },
  "examples": [
    {"title": "Overflow and volatile", "style": "hal", "language": "c", "code": "#include <Arduino.h>\n#include <stdint.h>\nvolatile uint32_t ticks;             // changed by the ISR\nvoid onTick() { ticks++; }\nvoid setup() {\n    Serial.begin(9600);\n    uint8_t a = 200, b = 100;\n    uint8_t c = a + b;\n    Serial.println(c);                  // 44\n    int16_t big = 32767;\n    big = big + 1;\n    Serial.println(big);                // -32768\n    pinMode(PA0, INPUT_PULLUP);\n    attachInterrupt(digitalPinToInterrupt(PA0), onTick, FALLING);\n}\nvoid loop() { }", "explain": "Run it: both overflow results match the explanation. Without volatile, a loop waiting for ticks to change could be optimised into an endless loop by a real compiler."}
  ],
  "quiz": [
    {"q": "sizeof(uint16_t) is…", "options": ["1", "2", "4", "depends on the CPU"], "answer": 1, "explain": "Exact-width types have a fixed size."},
    {"q": "A hardware status register should be accessed through a…", "options": ["const pointer", "volatile pointer", "static variable", "float"], "answer": 1, "explain": "Every read must really happen."},
    {"q": "uint8_t x = 255; x++; x is…", "options": ["256", "0", "255", "−1"], "answer": 1, "explain": "Wraps modulo 256."},
    {"q": "const tables on many MCUs are placed in…", "options": ["SRAM", "Flash", "EEPROM", "registers"], "answer": 1, "explain": "Saves RAM; the VMCU puts string literals in Flash too."},
    {"q": "(int)-1 < (unsigned)1 evaluates to…", "options": ["true", "false", "an error", "undefined"], "answer": 1, "explain": "−1 is converted to unsigned (a huge number)."}
  ],
  "viva": [
    {"q": "What can go wrong without volatile?", "a": "The compiler may keep a variable in a register or remove repeated reads, so a loop never sees a flag set by an ISR or a register changed by hardware."},
    {"q": "Is volatile enough to make shared data safe?", "a": "No. It prevents caching but not tearing: a 32-bit value read by an 8-bit CPU can change between byte reads. Disable interrupts briefly or use atomic access."}
  ]
}
```
## Use exact widths

C's `int` is whatever the compiler finds natural: 16 bits on the 8051 and AVR compilers, 32 bits on ARM and RISC-V. Embedded code therefore uses `<stdint.h>`:

| Type | Bits | Range |
|---|---|---|
| uint8_t | 8 | 0…255 |
| int8_t | 8 | −128…127 |
| uint16_t | 16 | 0…65 535 |
| int16_t | 16 | −32 768…32 767 |
| uint32_t | 32 | 0…4 294 967 295 |

## Integer promotion

Operands smaller than int are converted to int before arithmetic. `uint8_t a = 200, b = 100;` gives `a + b == 300` — the truncation happens only when you store into a `uint8_t`. Watch shifts too: `1 << 15` is negative in a 16-bit int.

## const

`const` promises not to modify the object. Lookup tables, strings and calibration constants declared `const` can stay in Flash.

## volatile

`volatile` tells the compiler that the object can change (or be read) **outside the normal program flow**, so every access in the source must really happen:

- memory-mapped **hardware registers** (`GPIOA_IN` changes when a pin changes),
- variables shared between an **ISR** and the main program,
- variables changed by **DMA**.

EmbedLab's compiler warns when an ISR and main() share a variable that is not volatile.

<!-- topic -->
```json
{
  "id": "registers-pointers",
  "title": "Registers and Pointers: Memory-Mapped I/O in C",
  "summary": "How register macros work, reading and writing peripherals through volatile pointers, and the difference between register-level and HAL code.",
  "tags": ["concept:pointer", "concept:memory-mapped", "register:GPIOA_OUT", "register:GPIOA_DIR"],
  "objectives": [
    "Explain `#define REG (*(volatile uint32_t *)0x40010004)`.",
    "Configure a peripheral by writing its registers directly.",
    "Use read-modify-write safely and know when SET/CLR registers are better.",
    "Compare register-level and HAL (Arduino-style) code."
  ],
  "keyPoints": [
    "A register macro casts an address to a pointer to volatile and dereferences it.",
    "Read-modify-write: `REG |= mask` sets bits, `REG &= ~mask` clears them — not atomic.",
    "Atomic SET/CLR registers (GPIOx_SET, GPIOx_CLR) change bits without reading first.",
    "HAL functions (digitalWrite) are portable but slower; registers are fast and exact.",
    "Pointers to registers must be volatile, or the compiler may combine or remove accesses."
  ],
  "formulas": [
    {"name": "Set bit", "expr": "REG |= (1u << n)", "note": ""},
    {"name": "Clear bit", "expr": "REG &= ~(1u << n)", "note": ""},
    {"name": "Write a field", "expr": "REG = (REG & ~(mask << pos)) | (value << pos)", "note": ""}
  ],
  "workedExample": {
    "problem": "Make PA5 an output and switch it on using VMCU registers only.",
    "solution": "`GPIOA_DIR |= (1u << 5);` then either `GPIOA_OUT |= (1u << 5);` or, atomically, `GPIOA_SET = (1u << 5);`."
  },
  "examples": [
    {"title": "Register-level blink", "style": "register", "language": "c", "code": "#include \"vmcu.h\"\nvoid wait(void) { for (volatile uint32_t i = 0; i < 20000; i++) { } }\nint main(void) {\n    GPIOA_DIR |= (1u << 5);         // PA5 = output (on-board LED)\n    while (1) {\n        GPIOA_SET = (1u << 5);        // LED on\n        wait();\n        GPIOA_CLR = (1u << 5);        // LED off\n        wait();\n    }\n}", "explain": "Open the Registers dock while it runs and watch GPIOA_OUT toggle."},
    {"title": "The same with a pointer", "style": "register", "language": "c", "code": "#include \"vmcu.h\"\nint main(void) {\n    volatile uint32_t *dir = (volatile uint32_t *) 0x40010000;\n    volatile uint32_t *out = (volatile uint32_t *) 0x40010004;\n    *dir |= 1u << 5;\n    *out |= 1u << 5;\n    while (1) { }\n}", "explain": "Exactly what the GPIOA_DIR and GPIOA_OUT macros expand to."}
  ],
  "quiz": [
    {"q": "`*(volatile uint32_t *)0x40010004 = 1;` does what?", "options": ["declares a variable", "writes 1 to the register at that address", "reads the register", "nothing"], "answer": 1, "explain": "Cast to pointer, then dereference."},
    {"q": "To clear bit 3 of REG:", "options": ["REG |= 3", "REG &= ~(1u << 3)", "REG = 0", "REG ^= 3"], "answer": 1, "explain": "AND with the inverted mask."},
    {"q": "Why can read-modify-write be unsafe with interrupts?", "options": ["it is slow", "an ISR may change the register between the read and the write", "it needs volatile", "it clears flags"], "answer": 1, "explain": "The main program's write then undoes the ISR's change."},
    {"q": "GPIOA_SET = 1u << 5 affects…", "options": ["all pins", "only PA5", "the direction", "PA0–PA5"], "answer": 1, "explain": "Bits written as 0 are ignored."},
    {"q": "An advantage of HAL functions is…", "options": ["speed", "portability and readability", "smaller code", "precise timing"], "answer": 1, "explain": "The same code runs on many boards; the cost is speed."}
  ],
  "viva": [
    {"q": "How does a C compiler know the register address?", "a": "It doesn't; the header (vmcu.h) defines each register name as a dereferenced volatile pointer to its fixed address from the datasheet."},
    {"q": "What does digitalWrite do internally on the VMCU?", "a": "It checks the pin is an output, then writes the pin's bit into GPIOx_SET or GPIOx_CLR — the Code tab's HAL explanation shows the exact register writes."}
  ]
}
```
## The register macro

`vmcu.h` contains lines such as

```c
#define GPIOA_OUT (*(volatile uint32_t *)0x40010004UL)
```

Reading right to left: take the number `0x40010004`, treat it as the address of a 32-bit `volatile` value, and dereference it. After that, `GPIOA_OUT` behaves like a variable that lives in the GPIO hardware.

## Bit operations on registers

| Goal | Code |
|---|---|
| set bit n | `REG |= (1u << n);` |
| clear bit n | `REG &= ~(1u << n);` |
| toggle bit n | `REG ^= (1u << n);` |
| test bit n | `if (REG & (1u << n))` |
| write a 2-bit field at pos | `REG = (REG & ~(3u << pos)) | (v << pos);` |

`|=` and `&=` **read** the register, modify the value and **write** it back. If an interrupt changes the same register in between, its change is lost. Atomic **SET/CLR** registers avoid this: writing 1 to a bit of GPIOA_SET sets only that output.

## Register level vs HAL

```c
digitalWrite(PA5, HIGH);         // HAL: readable, portable, slower
GPIOA_SET = (1u << 5);           // register: one store, exact
```

EmbedLab's **HAL explanation** button shows the register writes behind each HAL call, and the cycle counts show the difference in speed. Learn both: registers to understand the hardware, HAL to write maintainable programs.

<!-- topic -->
```json
{
  "id": "interrupts-in-c",
  "title": "Interrupts in C: ISRs, Shared Data and Critical Sections",
  "summary": "Writing interrupt handlers in C — attachInterrupt and ISR(vector) — and keeping data shared with them consistent.",
  "tags": ["concept:isr", "concept:critical-section", "peripheral:TIM0"],
  "objectives": [
    "Write an ISR for a timer or pin interrupt.",
    "Enable an interrupt source in its peripheral and in the NVIC.",
    "Protect multi-byte shared data with a critical section.",
    "Follow the rules for short, safe handlers."
  ],
  "keyPoints": [
    "ISR(TIM0_vect) { … } defines a handler; the peripheral, the NVIC and global interrupts must all be enabled.",
    "Clear the peripheral's flag in the ISR (write 1 to TIMn_SR.UIF), or it fires again.",
    "Shared variables: volatile, and copy multi-byte values with interrupts disabled.",
    "Never call delay() or long Serial.print() inside an ISR.",
    "Set a flag in the ISR and do the slow work in loop()."
  ],
  "formulas": [
    {"name": "Timer period", "expr": "T = (PSC + 1)(ARR + 1) / f_clk", "note": "VMCU timers"}
  ],
  "workedExample": {
    "problem": "Configure TIM0 for a 1 ms interrupt at 16 MHz.",
    "solution": "Choose PSC = 15 → 1 MHz ticks, ARR = 999 → 1000 ticks = **1 ms**. Then TIM0_CTRL = CEN | UIE and NVIC_EN |= 1 << TIM0_IRQn."
  },
  "examples": [
    {"title": "1 ms timer interrupt", "style": "register", "language": "c", "code": "#include \"vmcu.h\"\nvolatile uint32_t ms;\nISR(TIM0_vect) {\n    TIM0_SR = TIM_SR_UIF;               // clear the flag (write 1)\n    ms++;\n}\nint main(void) {\n    GPIOA_DIR |= 1u << 5;\n    TIM0_PSC = 15;                       // 16 MHz / 16 = 1 MHz\n    TIM0_ARR = 999;                      // 1000 ticks = 1 ms\n    TIM0_CTRL = TIM_CTRL_CEN | TIM_CTRL_UIE;\n    NVIC_EN |= 1u << TIM0_IRQn;\n    uint32_t last = 0;\n    while (1) {\n        SYS_PRIMASK = 1;                 // critical section: copy safely\n        uint32_t now = ms;\n        SYS_PRIMASK = 0;\n        if (now - last >= 500) { last = now; GPIOA_OUT ^= 1u << 5; }\n    }\n}", "explain": "Blinks PA5 every 500 ms. The event timeline on the Instruments tab shows each interrupt entry and exit."}
  ],
  "quiz": [
    {"q": "Which three things must be enabled for a timer interrupt?", "options": ["only the timer", "the timer's interrupt bit, the NVIC enable bit, global interrupts", "the GPIO pin", "the watchdog"], "answer": 1, "explain": "All three gates must be open."},
    {"q": "Forgetting to clear TIMn_SR.UIF causes…", "options": ["no interrupts", "the ISR to run again immediately", "a reset", "a compile error"], "answer": 1, "explain": "The flag is still pending."},
    {"q": "Good practice inside an ISR is…", "options": ["printing debug text", "setting a flag and returning quickly", "calling delay()", "waiting for a button"], "answer": 1, "explain": "Defer slow work to the main loop."},
    {"q": "A critical section is…", "options": ["a long ISR", "code run with interrupts disabled to access shared data atomically", "the reset vector", "a watchdog window"], "answer": 1, "explain": "Keep it as short as possible."},
    {"q": "`now - last >= 500` with uint32_t still works when the counter wraps because…", "options": ["it never wraps", "unsigned subtraction wraps correctly", "of volatile", "of PRIMASK"], "answer": 1, "explain": "Modulo-2³² arithmetic gives the right difference."}
  ],
  "viva": [
    {"q": "Why not do everything inside the ISR?", "a": "While it runs, other interrupts wait and the main program is frozen; long ISRs ruin response times and can miss events."},
    {"q": "Why copy a shared 32-bit counter with interrupts disabled on an 8-bit CPU?", "a": "Reading it takes several instructions; an interrupt in the middle could update it, giving half-old, half-new bytes."}
  ]
}
```
## Two ways to write a handler

**Arduino style:** `attachInterrupt(digitalPinToInterrupt(pin), function, FALLING)` configures EXTI and installs your function.

**Register style:** define `ISR(TIM0_vect) { … }` (vector names are in vmcu.h: `EXTI0_vect`, `TIM0_vect`, `UART0_vect`, `ADC_vect`, …) and enable the source yourself:

1. the peripheral's interrupt-enable bit (`TIM_CTRL_UIE`),
2. its NVIC bit (`NVIC_EN |= 1u << TIM0_IRQn`),
3. global interrupts (`SYS_PRIMASK = 0`, the default).

Inside the handler, **clear the flag** that caused it.

## Rules for handlers

- Short and fast: set a flag, increment a counter, copy a byte.
- No `delay()`, no waiting for other hardware, no long printing.
- Shared variables are `volatile`.
- Do the real work in the main loop when the flag is set.

## Critical sections

If main() reads a multi-byte variable that an ISR writes, an interrupt can arrive between the reads. Disable interrupts around the copy:

```c
SYS_PRIMASK = 1;          // noInterrupts()
uint32_t copy = shared;
SYS_PRIMASK = 0;          // interrupts()
```

Keep these sections tiny — every cycle with interrupts off adds to the worst-case latency of every interrupt.

<!-- topic -->
```json
{
  "id": "non-blocking-timing",
  "title": "Non-Blocking Timing with millis()",
  "summary": "Why delay() freezes everything, and how to run several tasks at different rates with millis() and timestamps.",
  "tags": ["concept:millis", "concept:non-blocking", "concept:cooperative"],
  "objectives": [
    "Explain why delay() makes a program unresponsive.",
    "Schedule periodic actions with millis() timestamps.",
    "Run several independent tasks in one loop.",
    "Handle millis() wrap-around correctly."
  ],
  "keyPoints": [
    "delay() busy-waits: nothing else in loop() runs meanwhile (interrupts still do).",
    "Pattern: if (millis() − last >= period) { last += period; doTask(); }",
    "Each task keeps its own timestamp, so tasks with different periods coexist.",
    "Use unsigned subtraction: it stays correct when millis() wraps after 49.7 days.",
    "This is cooperative multitasking; an RTOS adds pre-emption."
  ],
  "formulas": [
    {"name": "Due check", "expr": "now − last ≥ period", "note": "unsigned arithmetic"},
    {"name": "Drift-free schedule", "expr": "last += period", "note": "instead of last = now"}
  ],
  "workedExample": {
    "problem": "An LED should blink every 500 ms and a button must be read every 10 ms. Why does `delay(500)` fail?",
    "solution": "During the 500 ms delay the button is not read at all, so short presses are missed. With timestamps both tasks run: the button check is due every 10 ms, the LED task every 500 ms."
  },
  "examples": [
    {"title": "Two tasks without delay()", "style": "hal", "language": "c", "code": "#include <Arduino.h>\nunsigned long lastBlink, lastButton;\nint presses;\nvoid setup() {\n    pinMode(LED_BUILTIN, OUTPUT);\n    pinMode(PA0, INPUT_PULLUP);\n    Serial.begin(9600);\n}\nvoid loop() {\n    unsigned long now = millis();\n    if (now - lastBlink >= 500) {\n        lastBlink += 500;\n        digitalWrite(LED_BUILTIN, !digitalRead(LED_BUILTIN));\n    }\n    if (now - lastButton >= 10) {\n        lastButton += 10;\n        if (digitalRead(PA0) == LOW) { presses++; Serial.println(presses); }\n    }\n}", "explain": "Both tasks keep their own timestamps; neither blocks the other."}
  ],
  "quiz": [
    {"q": "While delay(1000) runs, loop()…", "options": ["keeps running", "is stuck in delay", "restarts", "runs twice as fast"], "answer": 1, "explain": "delay busy-waits; only interrupts run."},
    {"q": "The correct due check is…", "options": ["millis() == next", "millis() - last >= period", "millis() > period", "millis() % period == 0"], "answer": 1, "explain": "Exact equality can be missed; % is fragile."},
    {"q": "`last += period` instead of `last = millis()` avoids…", "options": ["overflow", "cumulative drift", "volatile", "bounce"], "answer": 1, "explain": "Late runs do not shift all later runs."},
    {"q": "millis() (uint32_t) wraps after about…", "options": ["65 s", "49.7 days", "1 year", "never"], "answer": 1, "explain": "2³² ms."},
    {"q": "This style of multitasking is called…", "options": ["pre-emptive", "cooperative", "parallel", "interrupt-driven"], "answer": 1, "explain": "Each task returns quickly so the others get a turn."}
  ],
  "viva": [
    {"q": "When is delay() acceptable?", "a": "In setup() for start-up waits, or in very simple programs that do only one thing — never when the program must stay responsive."},
    {"q": "How is this related to an RTOS?", "a": "It is a hand-written cooperative scheduler; an RTOS can pre-empt a long task to run a more urgent one."}
  ]
}
```
## delay() blocks

`delay(500)` spins for 500 ms. Nothing else in `loop()` happens: buttons are not read, serial data piles up, displays freeze. Interrupts still run, which is why the program does not lose time entirely.

## Timestamps instead

Remember **when** something last happened and compare with the current time:

```c
if (millis() - last >= period) {
    last += period;
    doTheTask();
}
```

Each task has its own `last` and `period`, so a 10 ms button task, a 500 ms blink task and a 1 s sensor task all share one loop.

## Wrap-around

`millis()` is a `uint32_t` that wraps to 0 after 2³² ms ≈ 49.7 days. Unsigned subtraction handles it: `5 − 4294967290` as uint32_t is 11, the correct elapsed time. Comparisons like `millis() > next` break at the wrap — avoid them.

## Drift

`last = millis()` shifts the schedule every time a task runs late; `last += period` keeps the average rate exact. If the loop is ever more than one period late, decide whether to catch up or skip.

This hand-made scheduler is **cooperative multitasking**. Module 9 shows how an RTOS adds priorities and pre-emption.

<!-- topic -->
```json
{
  "id": "state-machines",
  "title": "Finite State Machines in C",
  "summary": "Modelling embedded behaviour as states, events and transitions, and implementing it cleanly with enum and switch.",
  "tags": ["concept:fsm", "concept:state-machine"],
  "objectives": [
    "Draw a state diagram for a simple controller.",
    "Implement an FSM with enum and switch.",
    "Combine an FSM with non-blocking timing.",
    "Distinguish Moore and Mealy machines."
  ],
  "keyPoints": [
    "A state machine is in exactly one state; events cause transitions; actions happen on entry or on transitions.",
    "Implementation: an enum for the states, a variable for the current state, a switch in the loop.",
    "Store the time of entering a state to implement timeouts without delay().",
    "Moore: outputs depend on the state; Mealy: on the state and the input.",
    "FSMs make behaviour testable and avoid tangled flags."
  ],
  "formulas": [],
  "workedExample": {
    "problem": "List the states and transitions of a pedestrian crossing: cars green until the button; then cars amber 2 s, red 5 s (walk), then back.",
    "solution": "States: CARS_GREEN → (button) → CARS_AMBER → (2 s) → WALK → (5 s) → CARS_GREEN. Outputs: green / amber / red + walk lights per state."
  },
  "examples": [
    {"title": "Pedestrian crossing FSM", "style": "hal", "language": "c", "code": "#include <Arduino.h>\nenum State { CARS_GREEN, CARS_AMBER, WALK };\nenum State state = CARS_GREEN;\nunsigned long entered;\nvoid enter(enum State s) { state = s; entered = millis(); }\nvoid setup() {\n    pinMode(PB0, OUTPUT); pinMode(PB1, OUTPUT); pinMode(PB2, OUTPUT);\n    pinMode(PA0, INPUT_PULLUP);\n    enter(CARS_GREEN);\n}\nvoid loop() {\n    unsigned long t = millis() - entered;\n    switch (state) {\n        case CARS_GREEN:\n            digitalWrite(PB0, HIGH); digitalWrite(PB1, LOW); digitalWrite(PB2, LOW);\n            if (digitalRead(PA0) == LOW) enter(CARS_AMBER);\n            break;\n        case CARS_AMBER:\n            digitalWrite(PB0, LOW); digitalWrite(PB1, HIGH);\n            if (t >= 2000) enter(WALK);\n            break;\n        case WALK:\n            digitalWrite(PB1, LOW); digitalWrite(PB2, HIGH);\n            if (t >= 5000) enter(CARS_GREEN);\n            break;\n    }\n}", "explain": "LEDs with resistors on PB0 (green), PB1 (amber), PB2 (red); a button on PA0. The loop never blocks."}
  ],
  "quiz": [
    {"q": "An FSM is in how many states at once?", "options": ["any number", "exactly one", "two", "none"], "answer": 1, "explain": "One current state."},
    {"q": "In C a state machine is usually written with…", "options": ["goto", "enum + switch", "recursion", "malloc"], "answer": 1, "explain": "Clear and checkable."},
    {"q": "Timeouts inside states are best done with…", "options": ["delay()", "the time the state was entered and millis()", "a for loop", "the watchdog"], "answer": 1, "explain": "Non-blocking."},
    {"q": "In a Moore machine outputs depend on…", "options": ["the state only", "the input only", "state and input", "the clock"], "answer": 0, "explain": "Mealy outputs also depend on inputs."},
    {"q": "A benefit of FSMs is…", "options": ["faster CPU", "behaviour that is easy to draw, review and test", "no RAM use", "no need for timers"], "answer": 1, "explain": "Each state and transition is explicit."}
  ],
  "viva": [
    {"q": "Why are FSMs popular in embedded firmware?", "a": "Embedded systems react to events over time; an explicit state variable replaces scattered flags and makes every possible situation visible."},
    {"q": "How would you add a fault state?", "a": "Add a FAULT enum value, transitions into it from any state when an error is detected, safe outputs on entry, and an explicit reset event to leave it."}
  ]
}
```
## States, events, transitions

Many embedded programs answer the question *“what should happen now, given what happened before?”* A **finite state machine** answers it explicitly:

- **States** — washing-machine: IDLE, FILLING, WASHING, DRAINING, SPINNING.
- **Events** — button pressed, water level reached, timer expired.
- **Transitions** — FILLING → WASHING when the level switch closes.
- **Actions** — switch the valve on when entering FILLING.

## Implementation pattern

```c
enum State { IDLE, FILLING, WASHING };
enum State state = IDLE;
unsigned long entered;

void loop() {
    switch (state) {
        case IDLE:    if (startPressed()) { valveOn(); state = FILLING; entered = millis(); } break;
        case FILLING: if (levelFull())    { valveOff(); motorOn(); state = WASHING; entered = millis(); } break;
        case WASHING: if (millis() - entered >= 600000) { motorOff(); state = IDLE; } break;
    }
}
```

Each case checks only the events that matter in that state. Timeouts use the entry time — no `delay()`, so the machine stays responsive.

## Moore vs Mealy

| | Outputs depend on | Example |
|---|---|---|
| Moore | current state | traffic light colours |
| Mealy | state + current input | vending machine giving change as a coin arrives |

Hardware state machines (Module 3) and software ones are the same idea; the traffic-light and vending-machine case studies in Module 9 use this pattern.
