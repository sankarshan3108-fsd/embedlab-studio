<!-- topic -->
```json
{
  "id": "instruments-guide",
  "title": "Using the Virtual Instruments",
  "summary": "When to use the multimeter, oscilloscope, logic analyzer, serial monitor, plots and the sweep generator — and how to read them.",
  "tags": ["concept:oscilloscope", "concept:logic-analyzer", "component:MULTIMETER", "component:PROBE"],
  "objectives": [
    "Choose the right instrument for a measurement.",
    "Set time/div, V/div and trigger on the oscilloscope.",
    "Decode a bus with the logic analyzer.",
    "Generate a characteristic graph with the sweep generator."
  ],
  "keyPoints": [
    "Multimeter/probe: steady DC voltages and currents. Oscilloscope: analog waveforms over time. Logic analyzer: many digital lines and protocols.",
    "Set the scope's time/div so 2–5 periods fit; trigger on an edge to freeze a repetitive signal.",
    "Logic-analyzer decoders need the right channel order and settings (baud, SPI mode, CAN bit rate).",
    "The Serial Monitor must use the same baud rate as the program; the Plotter graphs numbers printed per line.",
    "The sweep generator runs one fresh simulation per point and plots a response curve automatically."
  ],
  "formulas": [
    {"name": "Time window", "expr": "window = 10 × time/div", "note": ""},
    {"name": "Frequency from period", "expr": "f = 1 / T", "note": ""}
  ],
  "workedExample": {
    "problem": "A 1 kHz PWM should be checked for duty cycle. Which instrument and settings?",
    "solution": "Oscilloscope: CH1 on the PWM pin, **0.2 ms/div or 0.5 ms/div** (2–5 periods in the 10 divisions), 1 V/div, trigger rising at half the high level. Read f and duty in the measurements panel."
  },
  "quiz": [
    {"q": "To decode I2C traffic use…", "options": ["the multimeter", "the logic analyzer with the I2C decoder", "the serial monitor", "the sweep generator"], "answer": 1, "explain": "SCL on the first decoder channel, SDA on the next."},
    {"q": "At 1 ms/div the scope shows…", "options": ["1 ms", "10 ms", "100 µs", "1 s"], "answer": 1, "explain": "10 divisions."},
    {"q": "A trigger is used to…", "options": ["amplify", "start each sweep at the same point of the waveform", "measure current", "save the graph"], "answer": 1, "explain": "Gives a stable picture."},
    {"q": "Serial Monitor shows garbage. First check…", "options": ["the LED", "the baud rate", "the scope", "the ERC"], "answer": 1, "explain": "Most common cause."},
    {"q": "To plot LDR output against light level automatically use…", "options": ["the sweep generator", "the logic analyzer", "the oscilloscope trigger", "Compare Runs"], "answer": 0, "explain": "Sweep the LDR's lux property, measure the ADC pin."}
  ],
  "viva": [
    {"q": "Oscilloscope or logic analyzer for a UART line?", "a": "The logic analyzer decodes the bytes over a long capture; the oscilloscope shows signal quality (levels, edges, noise). Use both when debugging hardware."},
    {"q": "Why do instruments in EmbedLab record only while running?", "a": "They sample the simulated circuit at every solve; when the simulation is reset, time starts again from zero and the old data no longer applies."}
  ]
}
```
## Which instrument?

| You want to know… | Use |
|---|---|
| a supply or pin voltage, a current | Probe, Voltmeter, Ammeter, Multimeter |
| what a signal looks like over time | Oscilloscope |
| several digital lines and bus bytes | Logic Analyzer + decoder |
| what the program prints / send text | Serial Monitor |
| numbers printed over time as a graph | Serial Plotter |
| one voltage against another | Plots (X–Y) |
| a characteristic curve (response vs input) | Sweep generator (Instruments tab) |
| what happened when (interrupts, resets) | Event timeline |

## Oscilloscope settings

- **Time/div**: 10 divisions across. Show 2–5 periods.
- **V/div**: the signal should fill most of the 8 vertical divisions.
- **Trigger**: Auto shows something even without edges; Normal waits for the trigger; choose rising or falling and a level halfway up the signal.
- **Measurements**: Vpp, Vavg, Vrms, frequency, period, duty over the visible window.

## Logic analyzer decoders

Pick channels with *Channels…*, then a decoder and the channel it starts on: UART (baud), SPI (SCK, MOSI, MISO, CS in order; mode), I2C (SCL then SDA), CAN (bit rate), pulse width / HC-SR04 distance. Captures can be exported to CSV or added to Graphs.

## Graphs and the record

Every instrument has **Add to Graphs**. On the Graphs tab edit titles, axis labels and units, export PNG/SVG/CSV and tick *Include in the lab record*.

<!-- topic -->
```json
{
  "id": "debugging-guide",
  "title": "A Systematic Debugging Method",
  "summary": "Finding faults methodically: reproduce, isolate, measure, change one thing, verify — with breakpoints, registers, memory and instruments.",
  "tags": ["concept:debugging", "concept:breakpoint"],
  "objectives": [
    "Apply a step-by-step debugging method.",
    "Use breakpoints, stepping, variables and the register view.",
    "Separate hardware faults from software faults.",
    "Recognise the most common embedded bugs."
  ],
  "keyPoints": [
    "Reproduce the fault reliably before changing anything.",
    "Divide and conquer: check the power, then the signal at the pin, then the program's view.",
    "Change one thing at a time and re-test.",
    "Breakpoints and stepping show what the program believes; instruments show what the hardware does.",
    "Classic bugs: floating inputs, missing ground, wrong baud, uncleared interrupt flags, missing volatile, swapped TX/RX."
  ],
  "formulas": [],
  "workedExample": {
    "problem": "An LED never lights although digitalWrite(PB0, HIGH) is executed. How do you narrow it down?",
    "solution": "1. ERC: LED orientation, resistor, ground connected? 2. Probe PB0 while running: 3.3 V? If not → pinMode missing (Registers: GPIOB_DIR bit 0 = 0). 3. If PB0 is HIGH but the LED is dark → wiring/LED direction. 4. Fix one thing and re-test."
  },
  "quiz": [
    {"q": "The first step in debugging is…", "options": ["rewrite the code", "reproduce the problem reliably", "replace the board", "add delays"], "answer": 1, "explain": "Otherwise you cannot know if a change helped."},
    {"q": "A pin never goes HIGH although the code writes it. Check first…", "options": ["the baud rate", "the direction register (pinMode)", "the stack", "the ADC"], "answer": 1, "explain": "An input pin ignores the output latch."},
    {"q": "An interrupt handler runs endlessly. Likely cause…", "options": ["volatile", "the flag is not cleared", "priority too low", "the LED"], "answer": 1, "explain": "The pending flag re-triggers."},
    {"q": "Breakpoint stepping shows…", "options": ["the real pin voltage", "what the program computes", "the PCB layout", "the supply current"], "answer": 1, "explain": "Use instruments for the electrical side."},
    {"q": "Changing three things at once is bad because…", "options": ["it is slow", "you cannot tell which change fixed or broke it", "it uses memory", "it is not allowed"], "answer": 1, "explain": "One variable at a time."}
  ],
  "viva": [
    {"q": "How do you tell a hardware fault from a software fault?", "a": "Measure at the boundary: if the pin/register shows what the program intended, the fault is in the hardware beyond it; if not, the software or configuration is wrong."},
    {"q": "What is rubber-duck debugging?", "a": "Explaining the code line by line to someone (or something) — the act of explaining often reveals the wrong assumption."}
  ]
}
```
## The method

1. **Reproduce** — make the fault happen every time; note the exact steps.
2. **Observe** — what exactly is wrong? Compare expected and actual values.
3. **Hypothesise** — list possible causes, most likely first.
4. **Test** — one measurement or one change at a time.
5. **Fix and verify** — confirm the fault is gone and nothing else broke.
6. **Record** — write the cause and fix in your lab record.

## Tools in EmbedLab

| Tool | Shows |
|---|---|
| Console / ERC | wiring mistakes, warnings, compile errors (click to jump) |
| Breakpoints, Step into/over/out | the program's path and variable values |
| Registers dock | peripheral configuration bit by bit (editable while paused) |
| Memory dock | RAM contents, globals' addresses |
| CPU / Pipeline | 8051 / RV32I registers, disassembly, statistics |
| Probe, scope, logic analyzer | what the hardware really does |
| Event timeline | interrupts, resets, stimulus actions in time order |

## The usual suspects

- floating input (no pull-up) → random readings
- no common ground between boards/supplies
- TX/RX not crossed, wrong baud
- interrupt flag not cleared, interrupt not enabled in the NVIC
- shared variable not `volatile`
- `delay()` blocking other tasks
- 5 V into a 3.3 V pin, LED without resistor (ERC catches these)

<!-- topic -->
```json
{
  "id": "lab-records",
  "title": "Writing a Good Lab Record",
  "summary": "What each section of a practical record should contain, how to present observations and graphs, and how to state a result.",
  "tags": ["concept:lab-record"],
  "objectives": [
    "Write a precise aim and list components with values.",
    "Present observations in a table with units.",
    "Include labelled graphs and calculations.",
    "State a result that answers the aim, with numbers."
  ],
  "keyPoints": [
    "Aim: one sentence, what will be done and measured.",
    "Components: name, value/part number, quantity (the BOM is generated from your circuit).",
    "Observations: tables with units in the headings; graphs with titles, axis labels and units.",
    "Calculations: formula, substitution, result with unit.",
    "Result/conclusion: compare measured with expected values and explain differences; state that results are simulated."
  ],
  "formulas": [
    {"name": "Percentage error", "expr": "error = (measured − expected) / expected × 100 %", "note": ""}
  ],
  "workedExample": {
    "problem": "Write a result statement for an LED current practical (expected 9.0 mA, measured 8.7 mA).",
    "solution": "\"The LED current was measured as 8.7 mA against a calculated 9.0 mA (error −3.3 %), because the pin's output resistance and the LED's real forward voltage differ slightly from the values used in the calculation. (Simulated in EmbedLab.)\""
  },
  "quiz": [
    {"q": "Where do units belong in an observation table?", "options": ["nowhere", "in the column headings", "in every cell", "only in the result"], "answer": 1, "explain": "e.g. 'Voltage (V)'."},
    {"q": "A good aim is…", "options": ["To do the LED experiment", "To measure the current of a red LED with a 220 Ω resistor from a 3.3 V pin", "LED", "To learn"], "answer": 1, "explain": "Specific and measurable."},
    {"q": "A graph must have…", "options": ["colours", "a title and labelled axes with units", "3D", "no grid"], "answer": 1, "explain": "So it can be read without the text."},
    {"q": "Expected 5.0 V, measured 4.8 V: error is…", "options": ["+4 %", "−4 %", "−0.2 %", "4.8 %"], "answer": 1, "explain": "(4.8 − 5)/5."},
    {"q": "The result section should…", "options": ["repeat the aim", "answer the aim with numbers and explain deviations", "list components", "contain the code"], "answer": 1, "explain": "It is the conclusion."}
  ],
  "viva": [
    {"q": "Why state that results are simulated?", "a": "Simulation uses models with assumptions; real hardware adds tolerances, noise and parasitics. Honest records separate the two."},
    {"q": "Why include the program listing?", "a": "The behaviour depends on the exact code; the examiner can check the configuration and logic that produced the observations."}
  ]
}
```
## Sections

| Section | Contents |
|---|---|
| Aim | one precise sentence |
| Components required | the BOM (auto-generated from the circuit) |
| Circuit diagram | exported from the Workbench |
| Connections | pin-to-pin list (auto-generated) |
| Principle / theory | the key idea and formulas, briefly |
| Program | the source files (auto-included) |
| Output & graphs | instrument captures, serial output |
| Observation table | measured values with units |
| Calculations | formula → substitution → result |
| Result | the answer to the aim with numbers |
| Viva notes | your answers to likely questions |

The **Record** tab builds all of this; you can reorder, disable or add sections and export a PDF with a header (name, register number, department, course) from Settings. The practical number is typed by you — EmbedLab never assigns numbers to practicals.

## Good habits

- Record observations **as you measure** (the observation table has a Capture button).
- Round sensibly: 3 significant figures is usually enough.
- Compare with theory and give a reason for differences.
- Label everything simulated as simulated.

<!-- topic -->
```json
{
  "id": "good-practice",
  "title": "Safe and Good Bench Practice",
  "summary": "Habits that protect you, your components and your results when you move from simulation to real hardware.",
  "tags": ["concept:safety", "concept:esd"],
  "objectives": [
    "Follow electrical safety rules on the bench.",
    "Protect components from ESD, reverse polarity and over-current.",
    "Power up a new circuit safely.",
    "Keep wiring tidy and documented."
  ],
  "keyPoints": [
    "Never work on mains voltages without supervision; use isolated low-voltage supplies.",
    "Set a bench supply's current limit before connecting a new circuit.",
    "Check polarity of supplies, electrolytic capacitors, diodes and LEDs before power-up.",
    "Use an ESD mat/strap; hold boards by the edges.",
    "Colour-code wires (red +, black GND), keep them short, and run the ERC (or a visual check) before powering."
  ],
  "formulas": [],
  "workedExample": {
    "problem": "A new motor circuit is powered from a bench supply. What is a safe power-up procedure?",
    "solution": "Check wiring against the schematic, set the supply to the rated voltage with a low current limit (e.g. 200 mA), power up watching the current, then raise the limit if the circuit behaves. The DC supply part in EmbedLab has a current limit too."
  },
  "quiz": [
    {"q": "Before connecting a new circuit to a bench supply, set…", "options": ["the maximum voltage", "a low current limit", "nothing", "AC mode"], "answer": 1, "explain": "Faults then cannot burn parts."},
    {"q": "Red and black wires conventionally mean…", "options": ["signal and clock", "positive supply and ground", "TX and RX", "nothing"], "answer": 1, "explain": "A simple habit that prevents mistakes."},
    {"q": "ESD can damage…", "options": ["only power supplies", "CMOS ICs even without visible sparks", "resistors only", "nothing"], "answer": 1, "explain": "Discharge yourself, use a mat."},
    {"q": "An electrolytic capacitor fitted backwards may…", "options": ["work better", "overheat, bulge or burst", "become a resistor", "nothing"], "answer": 1, "explain": "Polarity matters."},
    {"q": "The safest way to probe a powered circuit is…", "options": ["with two hands across it", "one probe at a time, with the ground clip on ground", "with wet hands", "bare wires"], "answer": 1, "explain": "Never short adjacent pins."}
  ],
  "viva": [
    {"q": "Why should grounds of different supplies usually be connected?", "a": "Voltages are differences; without a common reference the signal levels between boards are undefined and inputs can be damaged."},
    {"q": "Why does a simulation not replace bench practice?", "a": "Real parts have tolerances, noise, heat, contact problems and failure modes that models simplify; the habits of careful wiring and measurement are learned on the bench."}
  ]
}
```
## Personal safety

- Low voltages (≤ 12 V DC) for student work; **no mains** without supervision and isolation.
- Batteries (especially Li-ion) can deliver large currents — never short them.
- Hot parts: linear regulators and resistors can burn fingers.

## Protecting the circuit

- **Current limit** on the bench supply before power-up.
- **Polarity**: supplies, electrolytics, diodes, LEDs, ICs (pin 1 marking).
- **ESD**: mat or strap, touch ground before handling ICs.
- **Never** connect outputs together, or 5 V into 3.3 V-only pins.
- Disconnect power before changing wiring.

## Good habits

- Wire from the schematic, colour-code, keep short.
- Run the EmbedLab ERC on your design — it catches the same mistakes a careful visual check would.
- Measure supply voltages first, then signals.
- Document changes as you make them.
