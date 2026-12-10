<!-- topic -->
```json
{
  "id": "combinational-logic",
  "title": "Combinational Logic: Decoders, Multiplexers and Adders",
  "summary": "Circuits whose outputs depend only on the present inputs — the building blocks of address decoding, data selection and arithmetic.",
  "tags": ["concept:multiplexer", "concept:decoder", "concept:adder", "concept:karnaugh"],
  "objectives": [
    "Describe a decoder, encoder, multiplexer and demultiplexer.",
    "Build a half adder and full adder and chain them into a ripple-carry adder.",
    "Simplify a function with a Karnaugh map.",
    "Explain how a 7-segment decoder works."
  ],
  "keyPoints": [
    "Combinational: output = f(current inputs), no memory.",
    "An n-to-2ⁿ decoder activates exactly one output — used for chip select and address decoding.",
    "A 2ⁿ-to-1 multiplexer selects one input with n select lines.",
    "Half adder: S = A ⊕ B, C = A·B. Full adder adds a carry-in: S = A ⊕ B ⊕ Cin, Cout = AB + Cin(A ⊕ B).",
    "Karnaugh maps group 1s in powers of two to find the minimal sum of products."
  ],
  "formulas": [
    {"name": "Half adder", "expr": "S = A ⊕ B,  C = A·B", "note": ""},
    {"name": "Full adder", "expr": "S = A ⊕ B ⊕ Cin,  Cout = AB + Cin·(A ⊕ B)", "note": ""},
    {"name": "Mux 2:1", "expr": "Y = S'·I0 + S·I1", "note": ""}
  ],
  "workedExample": {
    "problem": "Simplify F(A,B,C) = Σm(1, 3, 5, 7).",
    "solution": "The minterms 001, 011, 101, 111 all have C = 1 and cover every combination of A and B. In a K-map they form one group of four, so **F = C**."
  },
  "quiz": [
    {"q": "A 3-to-8 decoder has how many outputs active at once?", "options": ["0", "1", "3", "8"], "answer": 1, "explain": "Exactly one (one-hot)."},
    {"q": "An 8-to-1 multiplexer needs how many select lines?", "options": ["1", "2", "3", "8"], "answer": 2, "explain": "2³ = 8."},
    {"q": "The sum output of a half adder is…", "options": ["A·B", "A + B", "A ⊕ B", "(A·B)'"], "answer": 2, "explain": "1 when exactly one input is 1."},
    {"q": "In a ripple-carry adder the delay grows with…", "options": ["the clock", "the number of bits", "the supply voltage only", "nothing"], "answer": 1, "explain": "The carry must ripple through every stage."},
    {"q": "A K-map group may contain…", "options": ["any number of cells", "1, 2, 4, 8… cells", "only 3 cells", "diagonal cells"], "answer": 1, "explain": "Powers of two, adjacent (with wrap-around)."}
  ],
  "viva": [
    {"q": "Where are decoders used in a microcontroller system?", "a": "To turn address bits into chip-select signals (which memory or peripheral responds) and inside the chip to select registers."},
    {"q": "Combinational vs sequential logic?", "a": "Combinational outputs depend only on current inputs; sequential circuits also depend on stored state (flip-flops) and usually on a clock."}
  ]
}
```
## No memory, just functions

A **combinational** circuit computes its outputs from the present inputs only. Any such function can be written as a truth table and built from AND, OR and NOT (or NAND alone).

## Decoders and encoders

A **decoder** turns an n-bit code into one active line out of 2ⁿ. The 74HC138 (3-to-8) is the classic address decoder: give it address bits A15–A13 and each output selects one 8 KB block of memory. An **encoder** does the reverse; a *priority* encoder reports the highest active input (useful for interrupt controllers).

## Multiplexers

A **multiplexer** routes one of several inputs to the output under control of select lines: `Y = S'·I0 + S·I1`. Inside a microcontroller, multiplexers choose which ADC channel is converted and which peripheral drives a pin (alternate functions).

## Adders

| A | B | Cin | S | Cout |
|---|---|---|---|---|
| 0 | 0 | 0 | 0 | 0 |
| 0 | 1 | 0 | 1 | 0 |
| 1 | 1 | 0 | 0 | 1 |
| 1 | 1 | 1 | 1 | 1 |

Chaining n full adders gives an n-bit **ripple-carry adder**. Its worst-case delay is n carry delays, so fast CPUs use carry-lookahead adders. The ALU's carry-out is the **CY flag** of the 8051's PSW.

## Karnaugh maps

A K-map arranges the truth table in Gray-code order so that adjacent cells differ in one variable. Grouping neighbouring 1s in blocks of 1, 2, 4 or 8 removes the variable that changes inside the group, giving a minimal sum-of-products expression.

## 7-segment decoding

A BCD-to-7-segment decoder (74HC4511) maps a 4-bit digit to the seven segment signals. In software the same job is a 10-entry lookup table: `0x3F, 0x06, 0x5B, 0x4F, 0x66, 0x6D, 0x7D, 0x07, 0x7F, 0x6F` for a common-cathode display.

<!-- topic -->
```json
{
  "id": "sequential-logic",
  "title": "Sequential Logic: Latches, Flip-Flops, Counters and Shift Registers",
  "summary": "Circuits with memory: how flip-flops store bits, and how counters, shift registers and state machines are built from them.",
  "tags": ["concept:flip-flop", "concept:counter", "concept:shift-register", "component:HC595"],
  "objectives": [
    "Explain the difference between a latch and an edge-triggered flip-flop.",
    "Describe D, JK and T flip-flops with their characteristic tables.",
    "Design a binary counter and a frequency divider.",
    "Explain serial-in/parallel-out shift registers such as the 74HC595."
  ],
  "keyPoints": [
    "A latch is level-sensitive; a flip-flop changes only on a clock edge.",
    "D flip-flop: Q takes the value of D at the active clock edge.",
    "A T flip-flop toggles each clock: a chain of them is a ripple counter dividing by 2 per stage.",
    "Synchronous counters clock every flip-flop together and avoid ripple glitches.",
    "The 74HC595 shifts bits in on SRCLK and copies them to the outputs on RCLK."
  ],
  "formulas": [
    {"name": "Counter modulus", "expr": "n flip-flops count 0 … 2ⁿ − 1", "note": ""},
    {"name": "Frequency divider", "expr": "f_out = f_in / 2ⁿ", "note": "n toggle stages"},
    {"name": "Timer period", "expr": "T = (N_reload + 1) · T_tick", "note": "hardware timers are counters"}
  ],
  "workedExample": {
    "problem": "A 32.768 kHz watch crystal drives a chain of T flip-flops. How many stages give 1 Hz?",
    "solution": "32 768 = 2¹⁵, so **15 stages** divide by 32 768 → 1 Hz. This is why watch crystals have that odd frequency."
  },
  "examples": [
    {"title": "Shift a byte into a 74HC595", "style": "hal", "language": "c", "code": "#include <Arduino.h>\n#define SER PB0\n#define SRCLK PB1\n#define RCLK PB2\nvoid shiftByte(int v) {\n    for (int i = 7; i >= 0; i--) {\n        digitalWrite(SER, (v >> i) & 1);\n        digitalWrite(SRCLK, HIGH);      // rising edge shifts SER in\n        digitalWrite(SRCLK, LOW);\n    }\n    digitalWrite(RCLK, HIGH);           // latch to Q0..Q7\n    digitalWrite(RCLK, LOW);\n}\nvoid setup() {\n    pinMode(SER, OUTPUT); pinMode(SRCLK, OUTPUT); pinMode(RCLK, OUTPUT);\n    shiftByte(0xA5);\n}\nvoid loop() { }", "explain": "Bit-banged shiftOut: eight clock pulses, then one latch pulse. Watch SER and SRCLK on the logic analyzer."}
  ],
  "quiz": [
    {"q": "A D flip-flop's output changes…", "options": ["whenever D changes", "at the active clock edge", "only at reset", "never"], "answer": 1, "explain": "Edge-triggered."},
    {"q": "A 4-bit binary counter counts up to…", "options": ["4", "8", "15", "16"], "answer": 2, "explain": "0 … 2⁴ − 1."},
    {"q": "Three T flip-flops in series divide the frequency by…", "options": ["3", "6", "8", "9"], "answer": 2, "explain": "2³ = 8."},
    {"q": "In the 74HC595, the outputs change when…", "options": ["SRCLK rises", "RCLK rises", "SER changes", "OE rises"], "answer": 1, "explain": "The storage register is loaded on RCLK; shifting is invisible until then."},
    {"q": "An SR latch has a forbidden input combination because…", "options": ["it draws too much current", "S = R = 1 gives an undefined state when released", "it needs a clock", "it is too slow"], "answer": 1, "explain": "Both outputs are forced equal and the final state is unpredictable."}
  ],
  "viva": [
    {"q": "Why do synchronous designs use edge-triggered flip-flops?", "a": "All state changes happen at one instant; between edges the combinational logic can settle, so glitches never reach the stored state."},
    {"q": "How is a microcontroller timer related to a counter?", "a": "It is a synchronous counter clocked by the CPU clock through a prescaler; comparing the count with a register produces overflow and PWM events."}
  ]
}
```
## Memory in logic

**Sequential** circuits remember. Their outputs depend on the inputs *and* on the stored state.

- An **SR latch** (two cross-coupled NOR gates) stores one bit; S sets, R resets.
- A **D latch** is transparent while its enable is high — it follows D.
- A **D flip-flop** samples D only at the clock **edge**. All registers inside a CPU are made of them.

| Flip-flop | Behaviour at the clock edge |
|---|---|
| D | Q ← D |
| T | Q ← Q' if T = 1 |
| JK | 00 hold, 01 reset, 10 set, 11 toggle |

## Counters

Each T flip-flop halves the frequency, so a chain of n stages is a **ripple counter** that divides by 2ⁿ. Because each stage clocks the next, the outputs settle one after another and can show glitches. **Synchronous counters** clock all stages together.

Every hardware **timer** in a microcontroller is a synchronous counter: TIMn_CNT on the VMCU, TH0:TL0 on the 8051. Its overflow sets a flag, and comparing it with a register makes PWM.

## Shift registers

A shift register moves its bits one place per clock. The **74HC595** is a serial-in, parallel-out register with a separate storage (latch) register:

1. Put a bit on **SER**, pulse **SRCLK** — repeat eight times (MSB first).
2. Pulse **RCLK** — the eight bits appear together on Q0–Q7.

Three MCU pins then drive eight (or, chained through Q7S, 16, 24 …) outputs — LED bars, 7-segment displays, relays. SPI hardware does the same clocking automatically.

## State machines

A flip-flop register plus combinational next-state logic is a **finite state machine** — the hardware version of the `switch (state)` programs in *Embedded C → State machines*.

<!-- topic -->
```json
{
  "id": "logic-timing",
  "title": "Timing: Propagation Delay, Setup/Hold, Metastability and Bounce",
  "summary": "Real logic takes time to switch. Why clock speed is limited, why asynchronous inputs need synchronising, and why switches bounce.",
  "tags": ["concept:propagation-delay", "concept:setup-hold", "concept:metastability", "concept:bounce"],
  "objectives": [
    "Explain propagation delay and how it limits the clock frequency.",
    "Define setup and hold time.",
    "Explain metastability and the two flip-flop synchronizer.",
    "Describe contact bounce and remedies in hardware and software."
  ],
  "keyPoints": [
    "Every gate has a propagation delay tpd (74HC: ≈ 7–20 ns).",
    "Maximum clock: f_max = 1 / (t_clk→Q + t_logic + t_setup).",
    "Data must be stable t_setup before and t_hold after the clock edge.",
    "An asynchronous input sampled near the edge can make a flip-flop metastable; two flip-flops in series make failures extremely rare.",
    "Mechanical contacts bounce for about 1–10 ms; debounce with RC + Schmitt trigger or by waiting in software."
  ],
  "formulas": [
    {"name": "Maximum clock", "expr": "f_max = 1 / (t_cq + t_comb + t_su)", "note": ""},
    {"name": "Debounce RC", "expr": "τ = R·C ≫ bounce time", "note": "≈ 10 kΩ × 1 µF = 10 ms"}
  ],
  "workedExample": {
    "problem": "t_clk→Q = 5 ns, the combinational path is 12 ns and setup time is 3 ns. What is the maximum clock frequency?",
    "solution": "Minimum period = 5 + 12 + 3 = 20 ns → f_max = **50 MHz**."
  },
  "examples": [
    {"title": "Software debounce", "style": "hal", "language": "c", "code": "#include <Arduino.h>\nint stable = HIGH, last = HIGH, presses;\nunsigned long changed;\nvoid setup() { pinMode(PA0, INPUT_PULLUP); Serial.begin(9600); }\nvoid loop() {\n    int now = digitalRead(PA0);\n    if (now != last) { changed = millis(); last = now; }\n    if (millis() - changed > 20 && now != stable) {\n        stable = now;\n        if (stable == LOW) { presses++; Serial.println(presses); }\n    }\n}", "explain": "A change only counts after the input has been steady for 20 ms. Set the push-button's bounce time and compare with a plain digitalRead counter."}
  ],
  "quiz": [
    {"q": "Setup time is how long data must be stable…", "options": ["after the edge", "before the edge", "during reset", "between bytes"], "answer": 1, "explain": "Hold time is after the edge."},
    {"q": "Path of 25 ns in total gives f_max of…", "options": ["25 MHz", "40 MHz", "400 MHz", "4 MHz"], "answer": 1, "explain": "1 / 25 ns = 40 MHz."},
    {"q": "Metastability is reduced by…", "options": ["a faster supply", "two flip-flops in series (synchronizer)", "removing the clock", "pull-up resistors"], "answer": 1, "explain": "The second stage gives the first a full clock period to resolve."},
    {"q": "Typical push-button bounce lasts about…", "options": ["1 ns", "1 µs", "1–10 ms", "1 s"], "answer": 2, "explain": "Mechanical contacts settle in milliseconds."},
    {"q": "A Schmitt-trigger input helps debouncing because…", "options": ["it is faster", "it has two thresholds (hysteresis)", "it pulls up", "it inverts"], "answer": 1, "explain": "A slowly changing RC voltage crosses once, not many times."}
  ],
  "viva": [
    {"q": "Why can't a CPU be clocked arbitrarily fast?", "a": "Signals need time to travel through the logic between registers; if the next edge comes before the data has settled plus setup time, wrong values are captured."},
    {"q": "What does EmbedLab's push-button bounce property do?", "a": "It makes the contact open and close several times for the set duration when pressed, exactly like a real switch, so missing debouncing shows up as extra counts."}
  ]
}
```
## Logic is not instantaneous

When an input changes, a gate's output follows after its **propagation delay** tpd. Delays add along a path, so the longest path between two registers sets the fastest clock:

```formula
f_max = 1 / (t_clk→Q + t_comb + t_setup)
```

This is why CPU designers pipeline long paths (see *Computer Organization → Pipelining*).

## Setup and hold

A flip-flop needs its D input stable for **t_setup** before the clock edge and **t_hold** after it. Violating either can capture the wrong value — or worse, leave the flip-flop **metastable**, hovering between 0 and 1 for an unpredictable time.

## Asynchronous inputs

A button, a sensor or another chip's signal can change at any moment relative to your clock. Hardware therefore passes such inputs through a **synchronizer** of two flip-flops: if the first goes metastable, it almost always resolves before the second samples it. MCU GPIO input registers contain exactly such synchronizers.

## Contact bounce

When a mechanical contact closes, it bounces open and shut for **1–10 ms**. A program counting edges sees several presses.

| Remedy | How |
|---|---|
| RC + Schmitt trigger | the capacitor smooths the bounce; hysteresis gives one clean edge |
| Software delay | after the first edge, ignore changes for ≈ 20 ms |
| Software sampling | accept a new level only after it has been stable for N samples |
| SR latch with a changeover switch | the classic hardware debouncer |

EmbedLab's push-button has a **bounce** property, so you can see the problem on the logic analyzer and test your fix.
