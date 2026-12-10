<!-- topic -->
```json
{
  "id": "formula-sheet",
  "title": "Formula Sheet",
  "summary": "The formulas of the whole course on one page, grouped by module, with units and typical values.",
  "tags": ["concept:formulas", "concept:revision"],
  "objectives": [
    "Recall the key formulas of each module.",
    "Use the correct units and prefixes.",
    "Know which formula applies to which practical."
  ],
  "keyPoints": [
    "Always write the formula, substitute with units, then give the result with a unit.",
    "Most embedded calculations are Ohm's law, timer/baud dividers, ADC conversion and power.",
    "Check results for plausibility: an LED current of 2 A or a baud error of 40 % means a mistake.",
    "The Calculators toolbox (Ctrl+Shift+C) computes all of these with explanations."
  ],
  "formulas": [
    {"name": "Ohm's law", "expr": "V = I × R", "note": ""},
    {"name": "LED series resistor", "expr": "R = (Vsupply − Vf) / If", "note": ""},
    {"name": "Power", "expr": "P = V × I = I²R = V²/R", "note": ""},
    {"name": "RC time constant", "expr": "τ = R × C", "note": "63 % after τ, ≈ 99 % after 5τ"},
    {"name": "ADC result", "expr": "N = ⌊Vin / Vref × 2ⁿ⌋", "note": "clamped to 0 … 2ⁿ − 1"},
    {"name": "Timer period", "expr": "T = (PSC + 1)(ARR + 1) / fclk", "note": "VMCU timers"},
    {"name": "8051 Timer reload (mode 2 baud)", "expr": "TH1 = 256 − fosc / (384 × baud)", "note": "SMOD = 0"},
    {"name": "UART divisor (VMCU)", "expr": "BAUD = fclk / (16 × baud) − 1", "note": "16 MHz, 9600 baud → 103"},
    {"name": "CPU time", "expr": "t = instructions × CPI / f", "note": ""},
    {"name": "RM bound", "expr": "U ≤ n(2^(1/n) − 1)", "note": ""}
  ],
  "workedExample": {
    "problem": "A 12-bit ADC with Vref = 3.3 V reads 1861. What is the input voltage?",
    "solution": "Vin ≈ N × Vref / 2ⁿ = 1861 × 3.3 V / 4096 = **1.50 V** (the true input lies within one LSB = 0.81 mV above this)."
  },
  "quiz": [
    {"q": "LED: 3.3 V supply, Vf = 2.0 V, If = 10 mA. R = ?", "options": ["130 Ω", "330 Ω", "200 Ω", "13 Ω"], "answer": 0, "explain": "(3.3 − 2.0) / 0.01 = 130 Ω."},
    {"q": "τ for 10 kΩ and 100 µF is…", "options": ["1 ms", "0.1 s", "1 s", "10 s"], "answer": 2, "explain": "10⁴ × 10⁻⁴ = 1 s."},
    {"q": "A 10-bit ADC (Vref 5 V) has a resolution of about…", "options": ["4.9 mV", "1.2 mV", "19.5 mV", "0.5 V"], "answer": 0, "explain": "5 V / 1024 = 4.88 mV."},
    {"q": "1 million instructions, CPI 1.5, 50 MHz: time = ?", "options": ["20 ms", "30 ms", "15 ms", "75 ms"], "answer": 1, "explain": "1e6 × 1.5 / 50e6."},
    {"q": "Power in a 100 Ω resistor carrying 50 mA is…", "options": ["0.25 W", "5 W", "2.5 W", "0.05 W"], "answer": 0, "explain": "I²R = 0.0025 × 100."}
  ],
  "viva": [
    {"q": "Why can an ADC never output the code 2ⁿ?", "a": "The input range 0 … Vref is split into 2ⁿ steps numbered 0 … 2ⁿ − 1; inputs at or above Vref − 1 LSB all give the top code 2ⁿ − 1. Some textbooks divide by (2ⁿ − 1) instead — the difference is below one LSB, but state the convention you use. EmbedLab uses Vref / 2ⁿ like most datasheets."},
    {"q": "What is the 8051's machine cycle at 12 MHz?", "a": "12 clock periods = 1 µs."}
  ]
}
```
## Module 1 — Electrical fundamentals

| Quantity | Formula |
|---|---|
| Ohm's law | V = I·R |
| Series / parallel | R = R₁ + R₂ ; 1/R = 1/R₁ + 1/R₂ |
| Voltage divider | Vout = Vin · R₂ / (R₁ + R₂) |
| Power | P = V·I = I²R = V²/R |
| RC charging | v(t) = V(1 − e^(−t/RC)), τ = RC |
| Transistor switch | IB ≥ IC / hFE (× 2–5 overdrive), RB = (Vdrive − 0.7) / IB |
| Linear regulator loss | P = (Vin − Vout) · I |

## Modules 2–3 — Signals and logic

| Quantity | Formula |
|---|---|
| Nyquist | fs > 2 fmax |
| ADC step and code | LSB = Vref / 2ⁿ ; code = ⌊Vin / LSB⌋ |
| Quantisation SNR | ≈ 6.02 n + 1.76 dB |
| Noise margins | NMH = VOH − VIH, NML = VIL − VOL |
| Max clock | fmax = 1 / (tpd,max + tsetup) |

## Modules 4–7 — Microcontrollers and peripherals

| Quantity | Formula |
|---|---|
| Timer period (VMCU) | T = (PSC+1)(ARR+1) / fclk |
| PWM duty | D = CCR / (ARR+1) |
| UART divisor (VMCU) | BAUD = fclk / (16 · baud) − 1 ; byte time (8N1) = 10 / baud |
| 8051 machine cycle | 12 / fosc |
| 8051 timer mode 1 delay | (65536 − TH:TL) · 12 / fosc |
| 8051 baud (T1 mode 2) | TH1 = 256 − (2^SMOD · fosc) / (384 · baud) |
| I2C pull-up max | R ≤ tr / (0.8473 · Cbus) |
| CAN bit time | 1 / bit-rate ; sample point ≈ 75–87.5 % |

## Modules 8–9 — Organisation and real time

| Quantity | Formula |
|---|---|
| CPU time | t = IC · CPI / f |
| Pipeline speed-up | S = n·k / (k + n − 1) |
| Average memory access time | AMAT = hit time + miss rate · miss penalty |
| Utilisation | U = Σ Cᵢ / Tᵢ |
| RM bound | U ≤ n(2^(1/n) − 1) → 0.828 (n=2), 0.780 (n=3), 0.693 (n→∞) |
| EDF | schedulable iff U ≤ 1 (deadlines = periods) |

## Calculators

<p><button class="btn" onclick="app.openTool('calc')">Open the Calculator Toolbox</button></p>

Every formula above has a calculator that shows the full working (Tools → Calculator Toolbox, Ctrl/⌘+Shift+C).


<!-- topic -->
```json
{
  "id": "common-mistakes",
  "title": "Common Mistakes and How to Avoid Them",
  "summary": "The mistakes students make most often in circuits, Embedded C, assembly and exams — and the habit that prevents each.",
  "tags": ["concept:revision", "concept:debugging"],
  "objectives": [
    "Recognise frequent wiring and programming mistakes.",
    "Avoid unit and calculation errors.",
    "Know the classic exam pitfalls."
  ],
  "keyPoints": [
    "Circuits: missing ground, LED without resistor, floating inputs, reversed polarity.",
    "C: missing volatile, = instead of ==, integer overflow, uncleared interrupt flags, blocking delays.",
    "Assembly: forgetting the stack (initialise SP), wrong addressing mode (#), clobbered registers in ISRs.",
    "Calculations: mixing mA and A, kΩ and Ω; forgetting the +1 in timer dividers.",
    "Exams: not reading the question, no units, no diagram labels."
  ],
  "formulas": [],
  "workedExample": {
    "problem": "Find the bug: `uint8_t i; for (i = 0; i < 300; i++) { ... }`",
    "solution": "A uint8_t can only hold 0–255, so `i < 300` is always true and the loop never ends. Use `uint16_t i`."
  },
  "quiz": [
    {"q": "`if (x = 5)` in C…", "options": ["compares x with 5", "assigns 5 to x and is always true", "is a syntax error", "is false"], "answer": 1, "explain": "Use ==."},
    {"q": "In 8051 assembly `MOV A, 30H` loads…", "options": ["the number 30H", "the byte at internal RAM address 30H", "register R0", "nothing"], "answer": 1, "explain": "Use #30H for the constant."},
    {"q": "A flag set in an ISR is never seen in main(). Likely fix…", "options": ["make it volatile", "make it static", "use int", "add a delay"], "answer": 0, "explain": "The compiler may cache it."},
    {"q": "Timer: 16 MHz, PSC = 15, ARR = 999. A student calculates 16 MHz/15/999. Error?", "options": ["none", "forgot the +1: correct period is 16·1000/16 MHz = 1 ms", "should multiply", "ARR is ignored"], "answer": 1, "explain": "(PSC+1)(ARR+1)."},
    {"q": "2.2 kΩ with 1.5 mA gives…", "options": ["3.3 kV", "3.3 V", "3.3 mV", "1.47 V"], "answer": 1, "explain": "2200 × 0.0015."}
  ],
  "viva": [
    {"q": "What happens if an ISR on the 8051 modifies A without saving it?", "a": "The interrupted code finds a changed accumulator — random, hard-to-reproduce errors. PUSH ACC / PUSH PSW at the start and POP in reverse order before RETI."},
    {"q": "Why is integer division a common pitfall?", "a": "In C, 3/4 is 0. Multiply first or use floating point: (x * 100) / 4096 instead of x / 4096 * 100."}
  ]
}
```
## Circuits

| Mistake | Prevention |
|---|---|
| no common ground | connect all GNDs; ERC warns "missing ground" |
| LED without resistor | always calculate R; ERC warns |
| floating input | pull-up/pull-down (INPUT_PULLUP) |
| 5 V into a 3.3 V pin | level shifter or divider; ERC over-voltage |
| relay/motor without flyback diode | diode across the coil |
| reversed electrolytic / diode | check the marking |

## Embedded C

| Mistake | Prevention |
|---|---|
| ISR-shared variable not `volatile` | `volatile` on every ISR-shared variable |
| `=` instead of `==` | write `if (5 == x)` or read warnings |
| overflow (`uint8_t` counter to 300) | choose the type from the range |
| integer division `x / 4096 * 100` = 0 | multiply first |
| `delay()` everywhere | `millis()`-based non-blocking timing |
| interrupt flag not cleared | clear it in the ISR |
| long ISR (printing, delays) | set a flag, do the work in the loop |

## Assembly

| Mistake | Prevention |
|---|---|
| `MOV A, 30H` meant a constant | `#` for immediates |
| stack overwrites variables (8051) | `MOV SP, #5FH` or higher at start |
| ISR changes A/PSW | PUSH/POP them |
| RV32I: branch offset out of range | use `j` with a label / restructure |
| no final loop | end with `SJMP $` / `j .` |

## Exams

- Read the question twice, underline what is asked.
- Units at every step; prefixes (m, µ, k, M) converted correctly.
- Label diagrams (pin names, component values).
- Sanity-check numbers.

<!-- topic -->
```json
{
  "id": "exam-technique",
  "title": "Exam and Viva Technique",
  "summary": "How to plan answers, structure long questions, draw diagrams, write code under time pressure and handle a viva.",
  "tags": ["concept:revision", "concept:viva"],
  "objectives": [
    "Plan time in a written exam.",
    "Structure long answers with diagrams and examples.",
    "Write short, correct code in an exam.",
    "Answer viva questions clearly and honestly."
  ],
  "keyPoints": [
    "Allocate time in proportion to marks; leave 10 minutes to check.",
    "Long answers: definition → diagram → explanation → example → advantages/limitations.",
    "Code answers: comments, pin assignments, initialisation then loop; keep it short.",
    "Viva: answer the question asked, use the correct terms, give an example from your practicals.",
    "If you do not know: say what you do know and how you would find out."
  ],
  "formulas": [],
  "workedExample": {
    "problem": "Plan an answer to: 'Explain the I2C protocol (8 marks).'",
    "solution": "1) Definition: two-wire, multi-device, synchronous, open-drain (1 mark). 2) Diagram: master, two slaves, SDA/SCL with pull-ups (2). 3) Frame: START, 7-bit address + R/W, ACK, data bytes, STOP — timing sketch (3). 4) Example: reading a TMP102 at 0x48 (1). 5) Advantages/limitations: few wires vs speed (1)."
  },
  "quiz": [
    {"q": "A 10-mark question in a 100-mark, 3-hour paper deserves about…", "options": ["5 min", "18 min", "45 min", "1 h"], "answer": 1, "explain": "180 min × 10 % ≈ 18 min."},
    {"q": "A good long answer starts with…", "options": ["the conclusion", "a definition", "code", "a joke"], "answer": 1, "explain": "Then diagram, explanation, example."},
    {"q": "In a viva you do not know the answer. Best response?", "options": ["guess confidently", "explain what you do know and how you would find out", "stay silent", "change the topic"], "answer": 1, "explain": "Honesty and reasoning earn credit."},
    {"q": "Exam code should…", "options": ["be as long as possible", "be short, commented, with initialisation and the main loop", "have no comments", "use only assembly"], "answer": 1, "explain": "Clarity earns marks."},
    {"q": "Diagrams in answers should be…", "options": ["unlabelled", "labelled with names and values", "in colour only", "avoided"], "answer": 1, "explain": "Labels carry marks."}
  ],
  "viva": [
    {"q": "Explain the practical you did best in one minute.", "a": "Aim → circuit (key parts) → program idea → measured result with numbers → one thing you learned or would improve."},
    {"q": "What is the difference between a microprocessor and a microcontroller?", "a": "A microprocessor is a CPU needing external memory and I/O; a microcontroller integrates CPU, memory and peripherals on one chip for control applications."}
  ]
}
```
## Written exam

1. **Skim** the paper (5 min), choose questions, start with one you know well.
2. **Time per mark**: total minutes ÷ total marks.
3. **Structure** long answers: definition → labelled diagram → explanation → example → advantages/limitations.
4. **Numericals**: given → formula → substitution → result with unit → box it.
5. **Code**: header comment, pin/constant definitions, `setup()`/init, loop, ISR if needed.
6. **Check** in the last 10 minutes: units, labels, unanswered parts.

## Viva

- Listen to the whole question; ask to repeat if unsure.
- Answer in 2–4 sentences, then stop — let the examiner ask for more.
- Use the correct terms (e.g. "open-drain", "pull-up", "prescaler").
- Refer to your practical: "In my traffic-light practical I used…".
- Practise with the viva questions in every topic and with **Viva practice** in the Assess section.

## Revision plan

| When | What |
|---|---|
| 4 weeks before | read topic summaries, make formula sheet, flashcards daily |
| 2 weeks before | quick checks for every module, redo weak topics |
| 1 week before | mock exam under time, viva practice aloud |
| day before | formula sheet, common mistakes, sleep |
