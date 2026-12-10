# EmbedLab Studio

**A desktop practical workspace for an undergraduate Embedded Systems course** — build circuits, program
microcontrollers in Embedded C or assembly, measure everything with virtual instruments, compare runs and write
your lab record, all in one pure-Java application.

> ⚠️ **Everything in EmbedLab is SIMULATED — not real hardware.** Every simulation view says so. Timing and
> electrical behaviour follow datasheets closely, but the models are simplified (see *Accuracy* below).

EmbedLab is an **open workspace**: there are no numbered or fixed experiments. Students create their own
practicals; the course content offers "Try it in Workspace" starting points.

---

## Contents

1. [What you can do](#what-you-can-do)
2. [Quick start](#quick-start)
3. [Project status](#project-status)
4. [Features in detail](#features-in-detail)
5. [Course content](#course-content)
6. [Project structure](#project-structure)
7. [Building, testing and checking the UI](#building-testing-and-checking-the-ui)
8. [Accuracy and limitations](#accuracy-and-limitations)
9. [Platform notes (Windows, Linux, macOS)](#platform-notes)

---

## What you can do

| Area | Highlights |
|---|---|
| **Workbench** | Drag-and-drop circuit builder: power, passives, LEDs, switches, sensors, displays, motors, ICs and three programmable boards. Live wire colours, readouts, electrical rule check (ERC). |
| **Boards** | **VMCU** (a documented 32-bit teaching MCU, programmed in Embedded C), **8051** (cycle-exact, assembly), **RV32I** (RISC-V with a 5-stage pipeline model, assembly). |
| **Code** | Syntax-highlighted editor, build, breakpoints, step into/over/out, variables, call stack, registers, memory, "What does this HAL call do?" explanations. |
| **Instruments** | Logic analyzer (UART, SPI, I2C, CAN, pulse decoders), 2-channel oscilloscope with trigger and measurements, Serial Monitor + Serial Plotter (realistic baud mismatch), X–Y plots, sweep generator, event timeline, timing diagrams. |
| **Graphs** | Capture, edit and export graphs (PNG, SVG, CSV); include them in the lab record. |
| **Compare Runs** | Pin the measurements of a run (instructions, cycles, time, code size, CPI…), compare runs in tables and bar charts, step several boards in lock-step. |
| **Lab record** | Build a structured record (aim, components, circuit, program, output, observations, result, viva) and export a PDF. |
| **Course** | 11 modules of topics with worked examples, quizzes, viva questions, formulas, flashcards and Try-it starters. |

---

## Quick start

### Requirements

* **Java 21** (JDK) and **Maven 3.9+**
* Windows 10/11, Linux (x64) or macOS (Apple Silicon or Intel)
* No internet connection is needed at run time

### Build and run

```bash
# from the embedlab-studio folder
mvn -q install -DskipTests          # build all modules once
mvn -q -pl embedlab-app javafx:run  # start the app
```

On **Windows PowerShell**, if Java/Maven are not on your PATH, set them first, for example:

```powershell
$env:JAVA_HOME = "C:\path\to\jdk-21"
$env:Path = "$env:JAVA_HOME\bin;C:\path\to\apache-maven-3.9.9\bin;$env:Path"
mvn -q install -DskipTests; mvn -q -pl embedlab-app javafx:run
```

### First steps in the app

1. **Home → New practical**, pick a board (VMCU, 8051 or RV32I) — or open a topic in **Course** and press **Try it in Workspace**.
2. **Workbench:** drag parts from the palette, drag from a pin to draw wires, select a part to edit its properties.
3. **Code:** write your program and press **Build** (Ctrl+B / ⌘B).
4. Press **Run ▶**. Open instruments from the bottom dock (Serial Monitor, Logic Analyzer, Oscilloscope…).
5. **Record:** fill in the sections and **Export PDF**.

Practicals are saved as single **`.embl`** files (a zip with the circuit, code, instrument setup, graphs, pinned runs and record).

---

## Project status

The app is built in eight phases. Each finished phase passes `mvn clean verify` and is committed as "Phase N complete".

| Phase | Content | Status |
|---|---|---|
| 1 | Skeleton: modules, JavaFX shell, themes, settings, course viewer, `.embl` files, autosave/recovery | ✅ done |
| 2 | Circuit core: workbench, netlist, ERC, DC solver, basic parts, probes and meters | ✅ done |
| 3 | VMCU + Embedded C interpreter, debugger, stimulus, lab record + PDF | ✅ done |
| 4 | Instruments, sensors, ADC/DAC/UART, graphs, sweep generator, timing diagrams | ✅ done |
| 5 | 8051 and RV32I assemblers + simulators, CPU/pipeline view, Compare Runs | ✅ done |
| 6 | SPI, I2C, CAN, DMA, watchdog; bus devices, displays, motors, relay, keypad, radio | ✅ done |
| 7 | Full course content, architecture explorer, comparison tables, calculators, case studies, RTOS visualizer | 🚧 in progress (content for modules 1–7 written) |
| 8 | Assessments, mock exam, viva practice, dashboard, onboarding tour, help, installers | ⏳ planned |

Detailed progress notes, design decisions and known issues are in [PROGRESS.md](PROGRESS.md).

---

## Features in detail

### Circuit simulation

* Modified nodal analysis DC solver with piecewise-linear diodes/LEDs and time-stepped capacitors.
* Event-driven timing: boards, timers, buses and devices schedule their own events; the circuit is re-solved at
  every edge, so bit-level protocols (UART, SPI, I2C, CAN) work through real wires.
* ERC: unconnected pins, missing ground, shorted or conflicting supplies, output conflicts, over-voltage,
  LEDs without resistors, relay coils without flyback diodes.

### Programmable boards

| Board | Programmed in | Timing model | Peripherals |
|---|---|---|---|
| VMCU | Embedded C (register level or Arduino style) | approximate (cycle-cost model) | 48 GPIO, EXTI, NVIC, 4 timers (PWM, capture), 12-bit ADC, DAC, 2 UARTs, SPI, I2C, CAN, DMA, watchdog |
| 8051 | 8051 assembly | cycle-exact (12 clocks / machine cycle) | P0–P3, timers 0/1 (modes 0–3), UART mode 1, 5 interrupts |
| RV32I | RISC-V assembly | 5-stage pipeline (stalls, flushes) | 16 GPIO, UART, machine timer, interrupts, ecall console |

The C interpreter supports a practical subset of C (types, pointers, arrays, structs, enums, switch, ISRs,
`volatile`) plus Arduino-style libraries: `Serial`, `Wire`, `SPI`, `CAN`, `LiquidCrystal`, `Servo`, `Stepper`,
`SSD1306`, `tone`, `millis`, `attachInterrupt`, `analogRead/Write`, `pulseIn`, watchdog functions.

### Parts library

Power (ground, rails, bench supply) · resistors, potentiometer, capacitor, diodes · LED, RGB LED, 7-segment
(1 and 4 digits), 16×2 LCD (HD44780), 128×64 OLED (SSD1306), buzzer · push-button (with bounce), switches,
4×4 keypad · LDR, NTC, LM35, PIR, HC-SR04, IR obstacle, Hall, reed, rotary encoder, analog source ·
24C02 EEPROM, TMP102, DS1307 RTC, PCF8574, 74HC595, MCP3008, CAN transceiver · servo, DC motor, L293D,
28BYJ-48 stepper, ULN2003, relay · serial radio pair · probe, voltmeter, ammeter, multimeter.

---

## Course content

Eleven modules, each with topics following the same template (objectives, explanation, worked example,
Try-it starter, key points, examples, 5 quick-check questions, viva questions, formulas) and flashcards:

1. Electrical & Electronic Fundamentals
2. Analog & Digital Signals
3. Digital Logic
4. Microcontroller Architecture (memory, 8051, RV32I, interrupts, clocks/reset/power)
5. Hardware Design (LEDs, switches/keypads, driving loads, displays, level shifting/protection)
6. Embedded C (types/volatile, bits, registers, interrupts, non-blocking timing, state machines)
7. Peripherals & Communication (GPIO, timers/PWM, ADC/DAC, UART, SPI, I2C, CAN, DMA/watchdog)
8. Computer Organization
9. Real-Time Applications
10. Practical Lab
11. Revision

Every code example in the course is compiled or assembled by EmbedLab's own tools in the test suite, and
every Try-it part is checked against the parts library.

---

## Project structure

```
embedlab-studio/
├─ embedlab-core          shared basics: units, logic levels, pin drive, formulas, CAN frame codec
├─ embedlab-content       course content (JSON + Markdown) and its loader
├─ embedlab-circuit       parts, netlist, solver, ERC, rendering
├─ embedlab-vmcu          the VMCU microcontroller and its peripherals
├─ embedlab-clang         Embedded C compiler/interpreter and the Arduino-style HAL
├─ embedlab-isa           8051 and RV32I assemblers and simulators
├─ embedlab-instruments   signal recording, measurements, decoders, graph export, timing diagrams
├─ embedlab-workspace     practicals (.embl), boards, simulation runner, sweep, run capture, PDF record
├─ embedlab-assess        progress tracking (assessments follow in Phase 8)
├─ embedlab-app           the JavaFX application
├─ PROGRESS.md            build log, decisions and known issues
└─ pom.xml                Maven parent
```

---

## Building, testing and checking the UI

```bash
mvn clean verify          # build everything and run all tests (144+)
```

UI smoke checks run the real app from a script and save screenshots to `target/screenshots/`:

```bash
mvn -q -Pui-check -pl embedlab-app -am package -DskipTests \
    -Dui.script="size:1366x768;open:<file.embl>;nav:WORKBENCH;run;wait:2000;shot:demo.png;exit"
```

Generated files (screenshots, test practicals, debug homes) live only under `target/` and are removed by `mvn clean`.

---

## Accuracy and limitations

* Analog parts use a DC / backward-Euler model — this is not SPICE.
* VMCU C timing is approximate (cycle-cost model); the 8051 is cycle-exact; the RV32I uses a documented
  pipeline model.
* Two programmable boards in one circuit run in fine lock-step and can be much slower than real time when they
  talk over fast buses (e.g. CAN at 500 kbit/s). One board alone runs in real time.
* The serial radio is a documented abstraction (no RF physics). Not simulated: 8051 serial modes 0/2/3 and
  power-down.

---

## Platform notes

* Shortcuts use **Ctrl** on Windows/Linux and **⌘ (Cmd)** on macOS.
* Fonts are bundled, so PDFs and the UI look the same on every system.
* **macOS:** the first launch of an unsigned build may be blocked by Gatekeeper — right-click the app → *Open*.
  Native installers (`.msi`, `.deb`, `.dmg` for Apple Silicon and Intel) are produced with `jpackage` in Phase 8.
