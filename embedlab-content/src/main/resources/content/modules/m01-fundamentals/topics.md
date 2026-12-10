<!-- topic -->
```json
{
  "id": "resistors-capacitors",
  "title": "Resistors, Capacitors and the RC Time Constant",
  "summary": "Series and parallel combinations, the resistor colour code, how capacitors charge, and what τ = RC means for real circuits.",
  "tags": ["component:CAPACITOR", "component:POTENTIOMETER", "formula:rc"],
  "objectives": [
    "Combine resistors in series and in parallel.",
    "Read a 4-band resistor colour code and pick E12 values.",
    "Calculate the RC time constant and the capacitor voltage after a given time.",
    "Explain why capacitors are used for debouncing, filtering and decoupling."
  ],
  "keyPoints": [
    "Series: R = R1 + R2. Parallel: R = R1·R2 / (R1 + R2) — always smaller than the smallest.",
    "Colour code: digit, digit, multiplier, tolerance (brown-black-red-gold = 1 kΩ ±5 %).",
    "A capacitor charges to 63.2 % of the step in one time constant τ = RC and to about 99 % in 5τ.",
    "A capacitor blocks DC once charged but passes changes — it opposes sudden voltage changes.",
    "Electrolytic capacitors are polarised: reversing them can make them fail violently."
  ],
  "formulas": [
    {"name": "Series", "expr": "R = R1 + R2 + …", "note": "same current through each"},
    {"name": "Parallel", "expr": "1/R = 1/R1 + 1/R2 + …", "note": "same voltage across each"},
    {"name": "Time constant", "expr": "τ = R·C", "note": "seconds = ohms × farads"},
    {"name": "Charging", "expr": "v(t) = V·(1 − e^(−t/τ))", "note": "from 0 V towards V"},
    {"name": "Discharging", "expr": "v(t) = V0·e^(−t/τ)", "note": "towards 0 V"}
  ],
  "workedExample": {
    "problem": "A 10 kΩ resistor charges a 100 nF capacitor from a 3.3 V pin. How long until the capacitor reaches the VMCU's VIH of 2.31 V?",
    "solution": "τ = RC = 10 000 Ω × 100·10⁻⁹ F = **1 ms**.\n\nSolve 2.31 = 3.3·(1 − e^(−t/τ)): e^(−t/τ) = 1 − 2.31/3.3 = 0.30, so t = −τ·ln(0.30) = 1 ms × 1.20 = **1.2 ms**."
  },
  "tryIt": {
    "title": "RC charging",
    "components": [
      {"type": "DC_SUPPLY", "id": "V1", "x": 0, "y": 0, "props": {"voltage": "3.3"}},
      {"type": "RESISTOR", "id": "R1", "x": 120, "y": -60, "props": {"resistance": "10k"}},
      {"type": "CAPACITOR", "id": "C1", "x": 240, "y": 0, "rotation": 90, "props": {"capacitance": "100n"}},
      {"type": "GROUND", "id": "G1", "x": 0, "y": 120},
      {"type": "PROBE", "id": "P1", "x": 300, "y": -60}
    ],
    "hint": "Wire supply → R1 → C1 → ground, put the probe on the capacitor and watch it on the Oscilloscope (Instruments)."
  },
  "quiz": [
    {"q": "Two 1 kΩ resistors in parallel give…", "options": ["2 kΩ", "1 kΩ", "500 Ω", "250 Ω"], "answer": 2, "explain": "Equal resistors in parallel: R/2."},
    {"q": "After one time constant a charging capacitor has reached…", "options": ["50 %", "63.2 %", "86.5 %", "99 %"], "answer": 1, "explain": "1 − e⁻¹ = 0.632."},
    {"q": "τ for 4.7 kΩ and 10 µF is…", "options": ["4.7 ms", "47 ms", "470 µs", "0.47 s"], "answer": 1, "explain": "4700 × 10·10⁻⁶ = 0.047 s."},
    {"q": "The colour bands yellow-violet-red-gold mean…", "options": ["47 Ω", "470 Ω", "4.7 kΩ", "47 kΩ"], "answer": 2, "explain": "4, 7, ×100 → 4700 Ω, ±5 %."},
    {"q": "About how long until an RC circuit is fully settled?", "options": ["1τ", "2τ", "5τ", "20τ"], "answer": 2, "explain": "After 5τ the remaining error is e⁻⁵ ≈ 0.7 %."}
  ],
  "viva": [
    {"q": "Why does a capacitor across a push-button reduce bounce?", "a": "It cannot change voltage instantly; the short bounce pulses only partly charge or discharge it through the resistor, so the voltage moves smoothly through the logic threshold once."},
    {"q": "Why is the parallel resistance smaller than either resistor?", "a": "Each resistor adds another path for current, so more total current flows for the same voltage."},
    {"q": "What is the E12 series?", "a": "Twelve preferred values per decade (1.0, 1.2, 1.5, 1.8, 2.2, 2.7, 3.3, 3.9, 4.7, 5.6, 6.8, 8.2) spaced so that ±10 % parts cover every value."}
  ]
}
```
## Series and parallel

Resistors in **series** carry the same current, so their voltages add: `R = R1 + R2 + …`.
Resistors in **parallel** share the same voltage, so their currents add:

```formula
1/R = 1/R1 + 1/R2 + …        (two resistors: R = R1·R2 / (R1 + R2))
```

The parallel value is always **smaller than the smallest** resistor — every branch is an extra path.

## The colour code

| Colour | Digit | Multiplier |
|---|---|---|
| black | 0 | ×1 |
| brown | 1 | ×10 |
| red | 2 | ×100 |
| orange | 3 | ×1 k |
| yellow | 4 | ×10 k |
| green | 5 | ×100 k |
| blue | 6 | ×1 M |
| violet | 7 | |
| grey | 8 | |
| white | 9 | |

A fourth band gives the tolerance: gold ±5 %, silver ±10 %. Brown-black-orange-gold is 10 kΩ ±5 %.
Real resistors come in **preferred values** (E12, E24): you pick the nearest standard value, e.g. 330 Ω instead of a calculated 300 Ω.

## Capacitors and τ = RC

A capacitor stores charge `Q = C·V`. Charged through a resistor, its voltage rises exponentially:

```formula
v(t) = V · (1 − e^(−t/τ)),   τ = R · C
```

| t | 1τ | 2τ | 3τ | 5τ |
|---|---|---|---|---|
| v / V | 63.2 % | 86.5 % | 95.0 % | 99.3 % |

## Why it matters in embedded systems

- **Debouncing:** an RC on a switch smooths the bounce (often 10 kΩ + 100 nF → τ = 1 ms).
- **Filtering:** an RC low-pass with cutoff `f = 1 / (2πRC)` turns PWM into a steady voltage.
- **Decoupling:** a 100 nF capacitor next to every IC supply pin supplies the short current spikes when logic switches (see *Power supplies and decoupling*).
- **Reset circuits:** an RC holds a reset pin low for a few ms after power-up.

EmbedLab simulates capacitors with a time-step model, so you can watch the charging curve on the oscilloscope.

<!-- topic -->
```json
{
  "id": "diodes-leds",
  "title": "Diodes, LEDs and Zener Diodes",
  "summary": "How diodes conduct in one direction, why LEDs need a series resistor, and how a Zener diode clamps voltage.",
  "tags": ["component:DIODE", "component:LED", "component:RGB_LED"],
  "objectives": [
    "Explain forward and reverse bias and the forward voltage drop.",
    "Calculate an LED series resistor from the supply, Vf and If.",
    "Use a diode for reverse-polarity and flyback protection.",
    "Describe how a Zener diode regulates or clamps a voltage."
  ],
  "keyPoints": [
    "A silicon diode conducts when forward biased by about 0.6–0.7 V; Schottky diodes about 0.2–0.4 V.",
    "LED forward voltage depends on colour: red ≈ 1.8–2.2 V, green/blue/white ≈ 2.8–3.3 V.",
    "An LED must always have current limiting: R = (Vs − Vf) / If.",
    "A flyback diode across a relay or motor coil absorbs the turn-off voltage spike.",
    "A Zener diode in reverse breakdown holds a nearly constant voltage (e.g. 3.3 V, 5.1 V)."
  ],
  "formulas": [
    {"name": "LED resistor", "expr": "R = (Vs − Vf) / If", "note": "round up to the next standard value"},
    {"name": "LED power", "expr": "P_R = (Vs − Vf)·If", "note": "check the resistor rating"},
    {"name": "Zener series resistor", "expr": "R = (Vin − Vz) / (I_load + I_z,min)", "note": "I_z,min ≈ 1–5 mA"}
  ],
  "workedExample": {
    "problem": "A red LED (Vf = 2.0 V) should run at 10 mA from a 3.3 V VMCU pin with about 25 Ω output resistance. What series resistor?",
    "solution": "Total resistance needed: (3.3 − 2.0) / 0.010 = 130 Ω. The pin already supplies about 25 Ω, so R ≈ **105 Ω**; choose **120 Ω** (E12) → I ≈ 1.3 / 145 ≈ **9 mA**."
  },
  "tryIt": {
    "title": "LED current",
    "boards": ["VMCU"],
    "components": [
      {"type": "RESISTOR", "id": "R1", "x": -360, "y": -30, "props": {"resistance": "220"}},
      {"type": "LED", "id": "D1", "x": -480, "y": 60, "props": {"color": "red"}},
      {"type": "GROUND", "id": "G1", "x": -440, "y": 140}
    ],
    "hint": "Connect PA6 → R1 → LED anode, cathode → ground, drive PA6 HIGH and read the LED current on its readout. Try 100 Ω and 1 kΩ."
  },
  "quiz": [
    {"q": "A silicon diode starts conducting at about…", "options": ["0.1 V", "0.65 V", "2 V", "5 V"], "answer": 1, "explain": "Silicon PN junction ≈ 0.6–0.7 V."},
    {"q": "Which LED colour has the highest forward voltage?", "options": ["red", "yellow", "orange", "blue"], "answer": 3, "explain": "Shorter wavelength → bigger band gap → ≈ 3 V for blue."},
    {"q": "R for an LED with Vf = 2 V, If = 15 mA at 5 V is…", "options": ["133 Ω", "200 Ω", "333 Ω", "15 Ω"], "answer": 1, "explain": "(5 − 2) / 0.015 = 200 Ω."},
    {"q": "A flyback diode across a relay coil is connected…", "options": ["in series with the coil", "anode to +, cathode to −", "cathode to +, anode to −", "not needed with a transistor"], "answer": 2, "explain": "Reverse biased in normal operation; it conducts only the turn-off spike."},
    {"q": "A Zener diode regulates when it is…", "options": ["forward biased", "reverse biased in breakdown", "open circuit", "cooled"], "answer": 1, "explain": "The Zener voltage appears in reverse breakdown."}
  ],
  "viva": [
    {"q": "What happens if an LED is connected to 5 V without a resistor?", "a": "The current is limited only by the LED's tiny internal resistance and the supply, so it rises far above the rated value and destroys the LED (and may damage the pin)."},
    {"q": "Why do relay coils need a diode?", "a": "When the current is switched off the inductance produces V = L·di/dt, a large reverse spike. The diode gives the current a path so the spike is clamped to about 0.7 V."}
  ]
}
```
## How a diode behaves

A diode lets current flow from **anode to cathode** (forward bias) once the voltage exceeds its forward voltage **Vf**, and blocks current the other way (reverse bias) up to its breakdown voltage.

| Diode | Typical Vf | Used for |
|---|---|---|
| 1N4148 (small signal) | 0.7 V at 10 mA | logic, flyback for small relays |
| 1N4007 (rectifier) | 0.9–1.0 V at 1 A | power, reverse-polarity protection |
| Schottky (1N5819) | 0.3–0.4 V | low-loss power paths |

EmbedLab models diodes as a **piecewise-linear** device: off below Vf, then Vf in series with a small resistance.

## LEDs

An LED is a diode that emits light. Its forward voltage depends on the colour, and its brightness depends on the **current**, not the voltage. A small change in voltage causes a large change in current, so an LED must always have a **current-limiting resistor**:

```formula
R = (Vs − Vf) / If
```

Indicator LEDs need only 2–10 mA; 20 mA is the usual maximum for a 5 mm LED. A GPIO pin can typically source or sink about 20 mA.

## Protection diodes

- **Reverse polarity:** a series diode (or Schottky) stops current if the battery is connected backwards.
- **Flyback:** across inductive loads (relays, motors, solenoids), cathode to the positive side.
- **Clamping:** many MCU pins have internal diodes to the supply rails; never rely on them for more than about 1 mA.

## Zener diodes

A Zener diode is designed to operate in reverse breakdown at a defined voltage, e.g. **5.1 V** or **3.3 V**. With a series resistor it makes a simple reference or protects an input from over-voltage. It wastes current, so for real supplies use a regulator.

<!-- topic -->
```json
{
  "id": "transistor-switches",
  "title": "Transistors as Switches (BJT and MOSFET)",
  "summary": "Using an NPN transistor or an N-channel MOSFET to switch loads that need more current or voltage than a GPIO pin can provide.",
  "tags": ["concept:transistor", "concept:low-side-switch"],
  "objectives": [
    "Explain why a GPIO pin cannot drive motors, relays or long LED strips directly.",
    "Calculate the base resistor for an NPN transistor driven into saturation.",
    "Choose a logic-level MOSFET using V_GS(th) and R_DS(on).",
    "Draw a low-side switch with a flyback diode."
  ],
  "keyPoints": [
    "A low-side switch puts the transistor between the load and ground; the load connects to the supply.",
    "BJT: drive enough base current for saturation — I_B ≈ I_C / 10 (forced β of 10), V_CE(sat) ≈ 0.2 V.",
    "MOSFET: voltage-driven; use a logic-level part whose R_DS(on) is specified at V_GS ≤ your logic voltage.",
    "Add a 10 kΩ gate pull-down so the MOSFET stays off while the MCU resets.",
    "Inductive loads always need a flyback diode."
  ],
  "formulas": [
    {"name": "Base resistor", "expr": "R_B = (V_pin − V_BE) / I_B,  I_B = I_C / β_forced", "note": "V_BE ≈ 0.7 V, β_forced ≈ 10"},
    {"name": "BJT dissipation", "expr": "P = V_CE(sat) · I_C", "note": "≈ 0.2 V × I_C"},
    {"name": "MOSFET dissipation", "expr": "P = I_D² · R_DS(on)", "note": "use R_DS(on) at your V_GS"}
  ],
  "workedExample": {
    "problem": "A 5 V relay coil draws 71 mA. It is switched by a BC547 (β ≥ 110) from a 3.3 V pin. Choose R_B.",
    "solution": "Use a forced β of 10 for hard saturation: I_B = 71 mA / 10 = 7.1 mA. R_B = (3.3 − 0.7) / 0.0071 ≈ 366 Ω → **330 Ω** (I_B ≈ 7.9 mA, within the pin's 20 mA). Add a 1N4148 across the coil, cathode to +5 V."
  },
  "quiz": [
    {"q": "In a low-side switch the transistor is between…", "options": ["supply and load", "load and ground", "pin and supply", "two loads"], "answer": 1, "explain": "Low side = ground side of the load."},
    {"q": "For saturation a BJT is driven with I_B about…", "options": ["I_C / 1000", "I_C / 10", "I_C × 10", "0"], "answer": 1, "explain": "Forced β ≈ 10 guarantees saturation despite β spread."},
    {"q": "A MOSFET gate draws, in steady state,…", "options": ["mA", "almost no current", "I_D / β", "1 A"], "answer": 1, "explain": "The gate is insulated; current flows only to charge its capacitance."},
    {"q": "Why is R_DS(on) quoted at a V_GS?", "options": ["it is temperature only", "it falls as V_GS rises; you need it at your drive voltage", "it is constant", "it sets V_th"], "answer": 1, "explain": "A non-logic-level FET at 3.3 V gate drive may be only partly on."},
    {"q": "The gate pull-down resistor keeps the MOSFET…", "options": ["on during reset", "off while the pin floats", "cool", "fast"], "answer": 1, "explain": "MCU pins are high-impedance during reset; the pull-down defines the off state."}
  ],
  "viva": [
    {"q": "What is the difference between a BJT and a MOSFET as a switch?", "a": "A BJT is current-controlled (needs base current, V_CE(sat) ≈ 0.2 V); a MOSFET is voltage-controlled (almost no gate current, loss I²·R_DS(on)), better for large currents."},
    {"q": "Why not drive a motor straight from a GPIO pin?", "a": "Motors need hundreds of mA at start-up and produce inductive spikes; a pin supplies about 20 mA and would be damaged."}
  ]
}
```
## Why a switch is needed

A GPIO pin can supply roughly **10–20 mA** at its logic voltage. Relays (≈ 70 mA), motors (hundreds of mA at start-up), solenoids, buzzers and LED strips need more — and often a higher voltage. A transistor lets the small pin current control a large load current.

## The NPN low-side switch

```
 +V ── load ──┐
              C
   pin ─ R_B ─B   NPN
              E
             GND
```

When the pin is HIGH, base current flows and the transistor **saturates**: V_CE drops to about 0.2 V and the load sees almost the full supply. Design rule:

```formula
I_B = I_C / 10,   R_B = (V_pin − 0.7 V) / I_B
```

Using a forced β of 10 (instead of the datasheet's typical 100–300) guarantees saturation for every part and temperature.

## The N-channel MOSFET switch

A MOSFET is controlled by gate **voltage**. Above the threshold V_GS(th) it starts to conduct; it is fully on only at the V_GS where the datasheet specifies R_DS(on). For 3.3 V logic choose a **logic-level** MOSFET such as one with R_DS(on) specified at V_GS = 2.5 V or 4.5 V.

| Part | V_GS(th) | R_DS(on) | Note |
|---|---|---|---|
| 2N7000 | 0.8–3 V | ≈ 5 Ω at 4.5 V | small loads only |
| IRLZ44N | 1–2 V | 0.022 Ω at 5 V | logic-level power MOSFET |
| IRF540N | 2–4 V | 0.044 Ω at 10 V | **not** logic level |

Add a gate resistor (≈ 100 Ω) to limit ringing and a **10 kΩ pull-down** so the load is off while the MCU boots.

## Inductive loads

Motors, relays and solenoids store energy in their magnetic field. Switching them off without a **flyback diode** produces a voltage spike of tens of volts that can destroy the transistor. EmbedLab's ERC warns when a relay has no diode.

<!-- topic -->
```json
{
  "id": "power-supplies",
  "title": "Power Supplies, Regulators and Decoupling",
  "summary": "From battery or USB to a clean 3.3 V or 5 V rail: linear regulators, LM317, ripple, efficiency and decoupling capacitors.",
  "tags": ["component:DC_SUPPLY", "formula:lm317", "concept:decoupling"],
  "objectives": [
    "Explain how a linear regulator works and calculate its power loss.",
    "Set the output of an LM317 with two resistors.",
    "Estimate the ripple of a rectifier with a reservoir capacitor.",
    "Place decoupling capacitors correctly."
  ],
  "keyPoints": [
    "A linear regulator drops the extra voltage as heat: P = (Vin − Vout) × I.",
    "Every regulator needs headroom (dropout): 7805 ≈ 2 V, LDOs 0.1–0.5 V.",
    "LM317: Vout = 1.25 V × (1 + R2/R1); typically R1 = 240 Ω.",
    "Full-wave ripple ≈ I / (2 f C).",
    "Put a 100 nF ceramic capacitor at every IC supply pin, plus a bulk 10 µF per board."
  ],
  "formulas": [
    {"name": "Linear regulator loss", "expr": "P = (Vin − Vout) · I_load", "note": "efficiency = Vout / Vin"},
    {"name": "LM317", "expr": "Vout = 1.25 V · (1 + R2 / R1)", "note": "R1 = 240 Ω typical"},
    {"name": "Ripple (full wave)", "expr": "Vr ≈ I / (2 · f · C)", "note": "f = mains frequency"},
    {"name": "Battery life", "expr": "t ≈ capacity (mAh) / average current (mA)", "note": "derate for temperature and cut-off"}
  ],
  "workedExample": {
    "problem": "A 7805 supplies 300 mA from a 12 V adapter. How much power does it dissipate, and what is the efficiency?",
    "solution": "P = (12 − 5) × 0.3 = **2.1 W** — it needs a heatsink. Efficiency = 5 / 12 = **42 %**. A switching (buck) regulator would be about 85–90 % efficient."
  },
  "quiz": [
    {"q": "A 7805 with 9 V in and 0.5 A out dissipates…", "options": ["0.5 W", "2 W", "4.5 W", "9 W"], "answer": 1, "explain": "(9 − 5) × 0.5 = 2 W."},
    {"q": "LM317 with R1 = 240 Ω and R2 = 720 Ω gives…", "options": ["3.3 V", "5.0 V", "1.25 V", "12 V"], "answer": 1, "explain": "1.25 × (1 + 3) = 5 V."},
    {"q": "An LDO is useful when…", "options": ["Vin is much higher than Vout", "Vin is only slightly above Vout", "current is AC", "no capacitors are allowed"], "answer": 1, "explain": "Low dropout = works with little headroom, e.g. 3.7 V Li-ion → 3.3 V."},
    {"q": "Decoupling capacitors are placed…", "options": ["anywhere on the board", "as close as possible to each IC supply pin", "only at the regulator", "in series with VCC"], "answer": 1, "explain": "Short loops have low inductance, so the capacitor can supply fast current spikes."},
    {"q": "Doubling the reservoir capacitor makes ripple…", "options": ["double", "half", "unchanged", "zero"], "answer": 1, "explain": "Vr ∝ 1/C."}
  ],
  "viva": [
    {"q": "Why does a linear regulator get hot?", "a": "It works like a variable resistor in series with the load; all the excess voltage times the load current is turned into heat."},
    {"q": "What does a decoupling capacitor do?", "a": "It is a tiny local energy store; when logic switches it supplies the short current pulses so the supply voltage at the chip does not dip and noise does not spread."}
  ]
}
```
## From source to rail

Most embedded boards need a steady **3.3 V** or **5 V** from a less tidy source: a 9 V battery, a 12 V adapter, USB (5 V ± 5 %) or a Li-ion cell (4.2 → 3.0 V).

## Linear regulators

A linear regulator (7805, LM1117-3.3, AMS1117) behaves like an automatically adjusted series resistor. It is quiet and simple, but it **burns the excess voltage as heat**:

```formula
P = (Vin − Vout) · I
```

It also needs **headroom**: the classic 7805 needs about 2 V more input than output, while an LDO (low-dropout) needs only 0.1–0.5 V.

## The adjustable LM317

The LM317 keeps 1.25 V between its OUT and ADJ pins, so two resistors set the output:

```formula
Vout = 1.25 V · (1 + R2 / R1)
```

With R1 = 240 Ω, R2 = 390 Ω gives 3.28 V and R2 = 720 Ω gives 5.0 V. EmbedLab's calculator toolbox includes this formula.

## Rectifier ripple

A transformer and bridge rectifier give pulsating DC; a reservoir capacitor fills the gaps. For full-wave rectification at mains frequency f:

```formula
Vr ≈ I / (2 · f · C)
```

1 A from a 4700 µF capacitor at 50 Hz → about 2.1 V of ripple, which the regulator must tolerate.

## Decoupling

Digital chips draw current in short spikes every time they switch. The supply tracks have inductance, so without help the voltage at the chip dips. A **100 nF ceramic capacitor right at each VCC pin** (shortest possible path to ground) supplies these spikes, and a **10 µF bulk capacitor** near the regulator covers slower changes. Missing decoupling causes random resets and corrupted data — the classic “works on the bench, fails in the field” bug.
