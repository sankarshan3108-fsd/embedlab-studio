# EmbedLab Studio

[![build](https://github.com/sankarshan3108-fsd/embedlab-studio/actions/workflows/build.yml/badge.svg)](https://github.com/sankarshan3108-fsd/embedlab-studio/actions/workflows/build.yml)
— built and tested on every push on **macOS Apple Silicon, macOS Intel, Windows and Linux**.

**A desktop practical workspace for the 25CS211 Embedded Systems laboratory** (Modules I–V, experiments 1–15): build
the circuit, program the **ESP32**, **Arduino Uno**, **ARM7TDMI / LPC2148** and **FPGA** boards with the lab manual's
own programs, measure with virtual instruments and export the practicum record in the **OBCFC format** — all in one
pure-Java application.

> ⚠️ **Everything in EmbedLab is SIMULATED — not real hardware.** Every simulation view says so. Timing and
> electrical behaviour follow datasheets closely, but the models are simplified (see *Accuracy and limitations*).

**Version 2.0.0** (25CS211 edition) — [download](#download--install) · [release notes](RELEASE_NOTES.md) ·
[what changed from 1.x](#removed-in-20)

| Paper (light) | Graphite (dark) |
|---|---|
| ![Home in the light theme](docs/screenshots/home-light.png) | ![Home in the dark theme](docs/screenshots/home-dark.png) |
| ![Lab Manual guide, light](docs/screenshots/guide-light.png) | ![Lab Manual guide, dark](docs/screenshots/guide-dark.png) |
| ![Exp 12 on the Workbench, light](docs/screenshots/workbench-light.png) | ![Exp 12 on the Workbench, dark](docs/screenshots/workbench-dark.png) |
| ![Code tab with the VHDL counter, light](docs/screenshots/code-light.png) | ![Code tab with the VHDL counter, dark](docs/screenshots/code-dark.png) |
| ![Practicum record with live preview, light](docs/screenshots/record-light.png) | ![Architecture Explorer, dark](docs/screenshots/architecture-dark.png) |

---

## Download & install

**Get the latest version from the [Releases page](https://github.com/sankarshan3108-fsd/embedlab-studio/releases/latest)**
(version 2.0.0: [release v2.0.0](https://github.com/sankarshan3108-fsd/embedlab-studio/releases/tag/v2.0.0)). The
installers include their own Java runtime — you do not need Java, Maven or VS Code.

| Your computer | File | How to install |
|---|---|---|
| Windows 10 / 11 (64-bit) | `EmbedLab-Studio-2.0.0-Windows-x64.msi` | Double-click it. If SmartScreen says *"Windows protected your PC"*, click **More info → Run anyway** (the app is not code-signed). Start it from the Start menu or by typing "EmbedLab" in Windows Search. |
| Mac with Apple Silicon (M1–M4) | `EmbedLab-Studio-2.0.0-macOS-AppleSilicon-arm64.dmg` | Open the .dmg and drag **EmbedLab Studio** to **Applications**. First launch: **right-click → Open** (not notarized). On macOS 15+: System Settings → Privacy & Security → **Open Anyway**. Then use Spotlight or Launchpad. |
| Mac with an Intel processor | `EmbedLab-Studio-2.0.0-macOS-Intel-x64.dmg` | Same as above. |
| Ubuntu / Debian (64-bit) | `embedlab-studio_2.0.0-1_amd64.deb` | `sudo apt install ./embedlab-studio_2.0.0-1_amd64.deb`, then start it from the applications menu (Education). |

Not sure which Mac you have? Apple menu  → **About This Mac**: *Chip: Apple M…* = Apple Silicon, *Processor: Intel* =
Intel. Double-clicking a saved practical (`.embl`) opens it in EmbedLab Studio on every system.

**Upgrading from 1.x:** install the new file over the old one (on Windows 2.0.0 replaces 1.1.0 automatically). Settings
are kept; 1.x practicals open with a notice — removed parts stay as placeholders and VMCU/8051/RV32I programs no longer
run. The previous version stays available as [release v1.1.0](https://github.com/sankarshan3108-fsd/embedlab-studio/releases/tag/v1.1.0).

**Uninstall:** Windows — Settings → Apps → Installed apps → EmbedLab Studio → Uninstall · macOS — drag the app from
Applications to the Trash · Linux — `sudo apt remove embedlab-studio`. Your practicals and the `.embedlab` folder (settings
and progress) in your home folder are kept. Full install notes are in the [release notes](RELEASE_NOTES.md).

---

## Contents

1. [What you can do](#what-you-can-do)
2. [Quick start](#quick-start)
3. [Features in detail](#features-in-detail)
4. [Course content](#course-content)
5. [Accuracy and limitations](#accuracy-and-limitations)
6. [Project structure](#project-structure)
7. [Building, testing and checking the UI](#building-testing-and-checking-the-ui)
8. [Project status and development notes](#project-status-and-development-notes)
9. [Platform notes (Windows, Linux, macOS)](#platform-notes)

---

## What you can do

| Area | Highlights |
|---|---|
| **Lab Manual** | Guides for all 15 experiments of 25CS211: description, the manual's corrections as Note boxes, a redrawn reference circuit, components, the exact **Static** and **Dynamic** programs with **Copy into my practical**, expected outcome, troubleshooting and viva questions with model answers. **New practical for this experiment** places only the boards; **Check my circuit** compares your wiring with the reference connections. |
| **Workbench** | Drag-and-drop circuit builder with the lab's parts (soil sensor, TMP36, MOSFET, pump, switch array, vibration sensor, BMP280, SHT31 …), live wire colours, readouts and an electrical rule check (missing pull-ups, 3.3 V/5 V on one net, input-only pins, missing flyback diodes). **Stop**, **Reset (EN)** and **Power cycle**. |
| **Boards** | **ESP32 DevKit V1** and **Arduino Uno** (Arduino C++, the manual's sketches unmodified), **ARM7TDMI core** (GNU assembly), **LPC2148** (register-level C), **FPGA board** (VHDL). Each holds a Static and a Dynamic program with a toggle and a Compare view. |
| **Code** | Syntax-highlighted editor, build with clear errors, breakpoints, step into/over/out, variables, call stack, ARM registers/CPSR/banked registers, memory, ARM listing and call harness, VHDL testbench and waveform viewer. |
| **Instruments** | Serial Monitor, logic analyzer (UART, SPI, I2C decoders), 2-channel oscilloscope, plots, sweep generator, **NVS** inspector, **MQTT** panel (simulated access point and broker, Drop link), graphs (PNG, SVG, CSV). |
| **Practicum record** | Every OBCFC section I–XIX with drafts from the guide and a live page preview; **PDF** and **Word (.docx)** export in the reference page setup with the Karunya watermark. |
| **Real tools** | File → Export for Real Tools: a **Wokwi** project, `.s` for arm-none-eabi-as / QEMU, `.vhd` with a GHDL testbench and VCD; `model_data.h` from the TinyML tools. |
| **TinyML** | TFLite model inspector, `model_data.h` export, the Mini quantizer teaching tool and the manual's Colab script (Exp 13–15). |
| **Course** | Modules I–V (18 topics) linked from the guides, comparison tables, calculators (LED resistor, dividers, LEDC duty, TMP36/LM35, I2C pull-up, ESP32 timer …). |
| **Architecture Explorer** | Clickable block diagrams of the ESP32, Arduino Uno, ARM7TDMI / LPC2148 and FPGA with step-by-step data flows of the manual's programs (analogWrite, the Exp 2 interrupt, NVS, MLA, SWI, EINT0 through the VIC, the Exp 12 counter). |
| **Assessments & progress** | Module tests with numerical problems, a timed mock exam, viva practice; progress per experiment (guide viewed, practical built, circuit checked, Static run, Dynamic run, record exported). |
| **Interface** | Light (**Paper**) and dark (**Graphite**) themes that follow the system, icon rail, resizable instrument dock (bottom or right), guided tour, *How do I…* help (F1), keyboard navigation (Ctrl/⌘+1…9), UI scale up to 200 %. |

### Removed in 2.0

The 8051 and RV32I simulators, the generic VMCU board, Compare Runs, the CPU/Pipeline pane, the RTOS visualizer, the
11-module 1.x course with its example practicals, CAN and the parts no 25CS211 practical uses. They remain in the git
history and in [release v1.1.0](https://github.com/sankarshan3108-fsd/embedlab-studio/releases/tag/v1.1.0).

---

## Quick start

### Requirements

* **Java 21** (JDK) and **Maven 3.9+**
* **Windows** 10/11 (x64), **macOS** 12 or newer on **Apple Silicon (M1–M4) or Intel**, or **Linux** (x64 or ARM64)
* No internet connection is needed at run time (the first build downloads the libraries)

You do **not** have to choose JavaFX downloads by hand: Maven detects your operating system and CPU and fetches
the matching JavaFX native libraries automatically (see [How the right JavaFX is chosen](#how-the-right-javafx-is-chosen)).

### Build and run — Windows

```powershell
# from the embedlab-studio folder
mvn -q install -DskipTests          # build all modules once
mvn -q -pl embedlab-app javafx:run  # start the app
```

If Java/Maven are not on your PATH, set them first in PowerShell, for example:

```powershell
$env:JAVA_HOME = "C:\path\to\jdk-21"
$env:Path = "$env:JAVA_HOME\bin;C:\path\to\apache-maven-3.9.9\bin;$env:Path"
mvn -q install -DskipTests; mvn -q -pl embedlab-app javafx:run
```

### Build and run — macOS (Apple Silicon and Intel)

The same commands work on both kinds of Mac. In **Terminal**:

```bash
# 1. Install a JDK 21 and Maven (once). With Homebrew:
brew install openjdk@21 maven
export JAVA_HOME="$(brew --prefix openjdk@21)/libexec/openjdk.jdk/Contents/Home"
export PATH="$JAVA_HOME/bin:$PATH"
#    (or install Temurin 21 from adoptium.net and use: export JAVA_HOME=$(/usr/libexec/java_home -v 21))

# 2. Check that Java matches your Mac: "aarch64" on Apple Silicon, "x86_64" on Intel
java -XshowSettings:properties -version 2>&1 | grep os.arch

# 3. Build and start EmbedLab (from the embedlab-studio folder)
mvn -q install -DskipTests
mvn -q -pl embedlab-app javafx:run
```

Mac notes:

* On Apple Silicon, use an **arm64 (aarch64) JDK**. An Intel JDK also works (through Rosetta 2) but runs slower;
  Maven then picks the Intel JavaFX libraries to match it.
* The menus appear in the macOS **menu bar** at the top of the screen, and shortcuts use **⌘** instead of Ctrl
  (⌘B build, ⌘S save, ⌘⇧C calculators …).
* To double-check which JavaFX build Maven selected:
  `mvn -q -pl embedlab-app help:evaluate -Dexpression=javafx.platform -DforceStdout` prints `mac-aarch64`
  (Apple Silicon) or `mac` (Intel).

### Build and run — Linux

```bash
sudo apt install openjdk-21-jdk maven      # or your distribution's packages
mvn -q install -DskipTests
mvn -q -pl embedlab-app javafx:run
```

### How the right JavaFX is chosen

JavaFX contains native code, so each OS and CPU needs its own jars. The parent `pom.xml` has five profiles that
Maven activates automatically from the machine it runs on and that set `javafx.platform`:

| Machine | `javafx.platform` |
|---|---|
| Windows x64 | `win` |
| macOS Intel (x86_64) | `mac` |
| macOS Apple Silicon (aarch64) | `mac-aarch64` |
| Linux x64 | `linux` |
| Linux ARM64 | `linux-aarch64` |

The app module then depends on the JavaFX jars with that classifier. To build for another platform (for example
to stage a Mac installer input on a different machine), override it: `-Djavafx.platform=mac-aarch64`.

### Building the installers yourself

Most users should download a ready-made installer (see *Download & install* above). To build one yourself: the
installers include their own Java runtime and are built with `jpackage` (part of the JDK) on the platform they are for:

| Platform | Command (from the `embedlab-studio` folder) | Result in `embedlab-app/target/installer/` | Needs |
|---|---|---|---|
| Windows | `mvn -Pwindows -pl embedlab-app -am package -DskipTests` | `EmbedLab Studio-2.0.0.msi` (per-user install, Start-menu entry, desktop shortcut) | [WiX Toolset 3.14](https://github.com/wixtoolset/wix3/releases) on the PATH (the portable `wix314-binaries.zip` is enough) |
| Linux | `mvn -Plinux -pl embedlab-app -am package -DskipTests` | `embedlab-studio_2.0.0-1_amd64.deb` (or `_arm64`) | `dpkg-deb` and `fakeroot` |
| macOS (Apple Silicon or Intel) | `mvn -Pmac -pl embedlab-app -am package -DskipTests` | `EmbedLab Studio-2.0.0.dmg` for the Mac's own CPU | Xcode command-line tools |

All installers register `.embl` files, so double-clicking a practical opens it in EmbedLab Studio. The Windows
installer uses a fixed upgrade code, so installing a newer version replaces the old one.

Every CI run builds all four installers, really installs each one, launches it (on macOS through LaunchServices, like
Spotlight and Launchpad), opens a `.embl` practical and uninstalls it again. Pushing a tag such as `v2.0.0` also
publishes a GitHub Release with the four installers and [RELEASE_NOTES.md](RELEASE_NOTES.md).

### First steps in the app

1. **Lab Manual** (left rail) → pick an experiment → **New practical for this experiment**. The practical starts with
   only the board(s); the guide shows the reference circuit.
2. **Workbench:** drag parts from the palette, drag from a pin to draw wires, select a part to edit its properties.
   Press **Check my circuit** in the guide to compare your wiring with the reference.
3. In the guide, press **Copy into my practical** under the Static or Dynamic program, then **Build** in the Code tab
   (Ctrl+B / ⌘B). The Static/Dynamic toggle chooses which program runs.
4. Press **Run ▶**. Open instruments from the bottom dock (Serial Monitor, Logic Analyzer, Oscilloscope, NVS, MQTT…).
5. **Record:** **Fill drafts from the Lab Manual**, complete the sections, capture the Serial output and **Export PDF**
   or **Export Word**. Your name and register number go in Settings → Practicum record.

New to EmbedLab? The **guided tour** starts on first launch (Help → Onboarding Tour shows it again) and **F1** opens
*How do I…* with step-by-step answers. Test yourself in **Assessments** and follow your progress on the **Progress** page.

Practicals are saved as single **`.embl`** files (a zip with the circuit, both programs of every board, NVS contents,
instrument setup, graphs and the record).

---

## Features in detail

### Programmable boards

| Board | Programmed in | Experiments | Timing model | Highlights |
|---|---|---|---|---|
| ESP32 DevKit V1 | Arduino C++ | 1–6, 12–15 | approximate (cycle-cost model) | 3.3 V, 12-bit ADC (ADC1/ADC2), LEDC PWM, input-only GPIO34–39, hardware timers (core 3.x API), interrupts with `IRAM_ATTR`, Wire, Preferences/NVS, Wi-Fi + PubSubClient (simulated AP and broker) |
| Arduino Uno | Arduino C++ | 5 (I2C slave) | approximate (cycle-cost model) | 5 V, 10-bit ADC, interrupts on D2/D3 only, Wire master/slave with the internal pull-ups to 5 V |
| ARM7TDMI core | GNU ARM assembly | 7–9 | datasheet cycle counts | ARMv4T ARM state, banked registers, CPSR/SPSR, all exceptions, Auto vector table (teaching aid), call harness, listing |
| LPC2148 | register-level C (`lpc214x.h`), inline ARM assembly | 9 (dynamic), 11 | instruction-level | GPIO, PINSEL, EXTINT (level-sensitive after reset), VIC, EINT0 button, printf → UART0 |
| FPGA board | VHDL | 10, 12 | exact delta cycles | clock 1 Hz … 50 MHz, SW0–SW3, LED0–LED7, IO0–IO15 header wired to the MCUs, automatic or explicit pin map |

The C/C++ front end covers what the manual's programs use (types, pointers, arrays, structs, range-for, `const int`
array sizes, ISRs, `volatile`, `snprintf`, C-exact `printf` formatting) plus the Arduino libraries `Serial`
(`printf`, `parseInt` with its 1 s timeout), `Wire`, `Preferences`, `WiFi`, `PubSubClient`, timers, `analogRead/Write`,
`attachInterrupt`, `millis/micros/delay`.

### Circuit simulation

* Modified nodal analysis DC solver with piecewise-linear diodes/LEDs, MOSFET and BJT models and time-stepped
  capacitors.
* Event-driven timing: boards, timers, buses and devices schedule their own events; the circuit is re-solved at every
  edge, so bit-level protocols (UART, I2C, SPI) work through real wires — an I2C line without a pull-up really NACKs.
* ERC: unconnected pins, missing ground, shorted or conflicting supplies, output conflicts, over-voltage, LEDs without
  resistors, I2C without pull-ups, an ESP32 and an Uno pin on one net, loads on input-only pins, motors and pumps
  without flyback diodes.

### Parts library

Power (ground, VCC rail, bench DC supply, battery) · resistor, potentiometer, capacitor, diode · LED, 4-LED bank, piezo
buzzer · push-button, toggle and changeover switches, 4-key switch array · soil moisture sensor, TMP36, LM35, analog
vibration sensor, **BMP280** and **SHT31** (I2C, real registers and CRC) · IRLZ44N N-MOSFET, BC547 NPN · DC motor, DC
water pump, relay · pulse generator, probe, voltmeter, ammeter, multimeter · the five boards above.

---

## Course content

The Course view holds the 25CS211 theory in five modules and 18 short topics, linked from the guides of the
experiments they support:

1. **Module I — Foundations of Embedded Systems** (CO1, Exp 1–3): real-time systems, PWM and MOSFET drivers,
   interrupts and ISRs, volatile and non-volatile memory.
2. **Module II — Design and Hardware Interfacing** (CO2, Exp 4–6): timers and ADC, sensors, I2C, IoT and MQTT.
3. **Module III — Embedded Processors** (CO3, Exp 7–9): the ARM7TDMI architecture, the ARM instruction set, addressing
   modes, exceptions and processor modes.
4. **Module IV — Programmable Logic Design** (CO4, Exp 10–12): VHDL, LPC2148 GPIO, hardware–software co-design.
5. **Module V — AI Integration** (CO5, Exp 13–15): signal pre-processing, int8 quantization, edge inference.

Every topic has objectives, an explanation, key points, quick-check questions and viva questions; comparison tables
appear inside the topics and in the Architecture Explorer.

---

## Accuracy and limitations

Every Static and Dynamic program of the manual runs headless in the test suite **exactly as the Lab Manual guide ships
it** (`ManualAccuracyTest` reads the 31 program files from the content folder) and is checked against the expected
behaviour:

| Exp | Checked |
|---|---|
| 1 | PWM 191/255 for 5 s on / 5 s off; the printed PWM equals `map(ADC, 2600, 4095, 120, 255)` for the printed ADC, and the pin duty matches |
| 2 | The ISR preempts `delay()` at once; the reported latency matches the time until `loop()` reacts |
| 3 | The RAM counter restarts at 100 after a power cycle; the NVS value survives it |
| 4 | 1 Hz timer frames; alert above 8.0 °C with a TMP36 |
| 5 | I2C ACK 0 and the right zone LEDs on the Uno slave; NACK (status 2) without a slave |
| 6 | MQTT publish every 3 s; reconnect after a dropped link |
| 7 | R4 = 76, R5 = 0, N0 Z1 C1 V0; dynamic output 125 |
| 8 | Immediate offsets keep the base registers; post-indexing advances R0/R1 by 4 × N |
| 9 | SWI: SPSR_svc = 0x00000010, R0 0x55 → 0x56, clean return to User mode; each EINT0 press increments the IRQ count |
| 10 | Decoder truth table; FSM R → G → Y → R and reset |
| 11 | Chaser order P0.8 → P0.11; each switch lights only its own LED |
| 12 | The count wraps 15 → 0 with the overflow flag only at 15; the ESP32 prints the FPGA's value |
| 13 | The corrected normalised vector; RMS rises when the sensor is shaken |
| 14 | The Mini quantizer mirrors the Colab script; `quantize(1.0) = 127`, `quantize(−1.0) = −128` |
| 15 | Alarm at frame 5 only; latch, and reset by ACK |

Golden-image tests guard the record PDF (including the watermark and border against the reference practicum manual),
and `ThemeContrastTest` checks WCAG AA contrast of both themes.

Limitations:

* Analog parts use a DC / backward-Euler model — this is not SPICE.
* ESP32 and Uno timing is approximate (a cycle-cost model, not a cycle-exact emulation); the ARM7TDMI core uses the
  datasheet cycle counts.
* Wi-Fi and MQTT are simulated inside the app (no real network traffic); the ESP32 ADC is modelled as linear.
* The Mini quantizer is a teaching tool, not TensorFlow; real models are made in Google Colab and inspected in EmbedLab.
* The FPGA board simulates VHDL directly; it does not synthesise, place and route.

---

## Project structure

```
embedlab-studio/
├─ embedlab-core          shared basics: units, logic levels, formulas, TinyML tools (TFLite reader, Mini quantizer)
├─ embedlab-content       Lab Manual guides, course content, architecture diagrams, tables (JSON + Markdown) and loader
├─ embedlab-circuit       parts, netlist, solver, ERC, rendering
├─ embedlab-mcu           microcontroller model with ESP32 and Uno profiles, LPC2148, NVS, virtual Wi-Fi + MQTT network
├─ embedlab-clang         C / Arduino C++ compiler-interpreter and the Arduino and LPC2148 libraries
├─ embedlab-isa           ARM7TDMI core, GNU-syntax assembler, disassembler
├─ embedlab-hdl           VHDL parser, elaborator and event-driven simulator, VCD and GHDL testbench export
├─ embedlab-instruments   signal recording, measurements, decoders, graph export
├─ embedlab-workspace     practicals (.embl), boards, simulation runner, sweep, record PDF/DOCX, real-tool export
├─ embedlab-assess        question bank, module tests, mock exam, viva deck, progress tracking
├─ embedlab-app           the JavaFX application
├─ docs/screenshots       README screenshots (both themes)
├─ PROGRESS.md            build log, decisions and known issues
└─ pom.xml                Maven parent
```

---

## Building, testing and checking the UI

```bash
mvn clean verify          # build everything and run all tests (195)
```

UI smoke checks run the real app from a script and save screenshots to `target/screenshots/`:

```bash
mvn -q -Pui-check -pl embedlab-app -am package -DskipTests \
    -Dui.script="size:1440x900;theme:dark;open:<file.embl>;run;wait:2000;shot:demo.png;exit"
```

Generated files (screenshots, test practicals, debug homes) live only under `target/` and are removed by `mvn clean`.

### Continuous integration (all platforms)

`.github/workflows/build.yml` runs on every push, on four GitHub-hosted machines: **macOS 15 Apple Silicon (arm64)**,
**macOS 15 Intel (x86_64)**, **Windows x64** and **Linux x64**. Each job

1. checks that Maven picked the right JavaFX platform for that machine (`mac-aarch64`, `mac`, `win`, `linux`),
2. runs `mvn clean verify` (all tests, including the accuracy suite),
3. starts the real app with a UI script and saves screenshots (downloadable as build artifacts),
4. builds the platform's **installer** (`.msi`, `.deb`, `.dmg` for each Mac type), really installs it, launches it,
   opens a `.embl` practical and uninstalls it again.

Each job takes about 3–8 minutes; every step has its own timeout, so a hang fails within minutes. A tag such as
`v2.0.0` publishes a GitHub Release with the four installers.

GitHub-hosted macOS runners are sometimes unavailable; a job that never gets a runner is abandoned after 15 minutes
("The job was not acquired by Runner of type hosted even after multiple attempts"). Tests and installer share one job
per platform, so a push needs only two macOS runners, and `.github/workflows/retry-capacity.yml` re-runs a failed run
automatically (at most twice) when every failed job is such a capacity cancellation — real failures are never retried.

---

## Project status and development notes

Version 2.0 was rebuilt around the **25CS211 Embedded Systems lab manual** in twelve phases; each one passed
`mvn clean verify` and was committed as "Phase N complete". Detailed notes, design decisions and known issues are in
[PROGRESS.md](PROGRESS.md).

| Phase | Content | Status |
|---|---|---|
| Phase | Content | Status |
|---|---|---|
| 1 | Design system (Paper/Graphite tokens in one theme file, IBM Plex Sans/Mono, Feather line icons) and the new shell: icon rail (Home, Lab Manual, Workspace, Course, Progress, Settings), status bar, toasts, resizable instrument dock (bottom or right, saved per user), 5-step tour, theme follows the OS | **done** |
| 2 | Removed: 8051 and RV32I simulators, generic VMCU board, Compare Runs, CPU/Pipeline pane, RTOS visualizer, example practicals, the 11-module course, CAN, parts no 25CS211 practical uses (basics kept). Old `.embl` files open with a clear notice; removed parts stay in the file as placeholders | **done** |
| 3 | **ESP32 DevKit V1** (30 pins, 3.3 V, 12-bit ADC, LEDC PWM, input-only GPIO34–39, hardware timers core 3.x) and **Arduino Uno** (5 V, 10-bit ADC, I2C slave with Wire pull-ups to 5 V) replace the VMCU. The manual's sketches run unmodified (range-for, `const int` array sizes, `IRAM_ATTR`, `&callback`, `Serial.printf`/`parseInt` with the real 1 s timeout, `snprintf`, `round` half-away, C-exact `%f`, busy-wait fast-forward, inline-asm syntax). Every board holds a **Static** and a **Dynamic** program with a toggle in the Code tab and a **Compare** view | **done** |
| 4 | Lab components: capacitive soil sensor, TMP36 (LM35 kept), IRLZ44N/2N7000 MOSFET, BC547/2N2222 NPN, 1N4007, DC pump with flow readout, 4-switch array, 4-LED bank, Li-ion battery, analog vibration sensor (click to shake), pulse generator, **BMP280** and **SHT31** on I2C (real registers, CRC, addresses). New ERC rules. **Stop**, **Reset (EN)** and **Power cycle** controls, and ESP32 **NVS / Preferences** with an NVS inspector | **done** |
| 5 | Simulated **Wi-Fi** access point and **MQTT broker** (`WiFi.begin/status`, `PubSubClient` `setServer/connect/connected/loop/publish/subscribe/setCallback`), **MQTT panel** with topic tree, live log, publish box and **Drop link** | **done** |
| 6 | **ARM7TDMI** core (ARMv4T ARM state, banked registers, CPSR/SPSR, all exceptions, datasheet cycle counts), GNU-syntax **assembler**, listing, call harness, `.s` export, and the **LPC2148** board running register-level C (`lpc214x.h`, GPIO, PINSEL, EXTINT, VIC, EINT0 button, inline ARM assembly, printf → UART0) | **done** |
| 7 | **VHDL** simulator (IEEE 1164 nine-value logic, numeric_std, delta cycles, clear errors with line numbers), **testbench** (clocks + stimulus table), **waveform viewer** with cursors and VCD export, GHDL testbench export, and the **FPGA board** co-simulated with the microcontrollers | **done** |
| 8 | **TinyML tools**: TFLite model inspector (FlatBuffer reader: tensors, shapes, int8 scale/zero point, ops) with `model_data.h` export, the **Mini quantizer** teaching tool (clearly not TensorFlow), the manual's Colab script with an "Open Google Colab" button; Exp 13–15 accuracy tests on the ESP32 | **done** |
| 9 | **Lab Manual guides** for all 15 experiments (description, correction notes, redrawn reference circuit, components, Static/Dynamic code with "Copy into my practical", expected outcome, troubleshooting, 8–10 viva questions with model answers), **New practical for this experiment**, **Check my circuit**, the 25CS211 **course content** (Modules I–V, 18 topics) and progress per experiment | **done** |
| 10 | **OBCFC practicum record**: Record tab with every section I–XIX, drafts from the guide, live page preview, **PDF** (PDFBox, Tinos, double border, header/footer, "Page X of N", the Karunya watermark exactly as in the reference) and **Word (.docx)** export with the same structure | **done** |
| 11 | **Export for real tools**: Wokwi project (sketch.ino + diagram.json, supported parts mapped, the rest listed), `.s` for arm-none-eabi-as / QEMU, `.vhd` + GHDL testbench + VCD, `model_data.h` | **done** |
| 12 | Accuracy tests for every Static and Dynamic program as shipped, screenshot review in both themes (Architecture Explorer diagrams for the four platforms, theme colours on course pages), release **2.0.0** | **done** |

**Phase 12 details.** `ManualAccuracyTest` runs all 31 program files of the Lab Manual guides (15 × Static/Dynamic + the
Exp 5 slave) headless in student-style circuits, read straight from the content folder so the guides cannot drift from
what is tested, and checks each against the expected behaviour (table under *Accuracy and limitations*); a coverage
check fails if a shipped program has no accuracy check. The screenshot review of every page in both themes found two
issues, both fixed: the Architecture Explorer was empty (its 1.x diagrams were removed in Phase 2) and now has block
diagrams and data flows of the ESP32, Arduino Uno, ARM7TDMI / LPC2148 and FPGA, checked by `ArchitectureContentTest`
(no overlaps, every link, flow step and topic resolves, addresses agree with the simulators); and course pages and
graphs still used 1.x colours instead of the Paper/Graphite tokens. Released as **2.0.0**.

**Phase 11 details.** File → **Export for Real Tools…** writes the practical for the tools the manual recommends:
a **Wokwi** project for ESP32/Uno practicals (`sketch.ino` = the active program, `diagram.json` with Wokwi part types,
pin names and wiring, `libraries.txt`, and a README listing parts substituted by potentiometers — soil, TMP36, vibration —
and parts Wokwi does not have, such as the MOSFET, pump and BMP280), `.s` files for **arm-none-eabi-as / QEMU** with
the vector table written out when the Auto vector table is on, and `.vhd` files with a generated **GHDL** testbench and
a **VCD** for GTKWave or EDA Playground. `model_data.h` comes from Tools → TinyML Tools; single files can also be
exported from the Code tab's ARM and VHDL menus.

**Phase 10 details.** The **Record** tab of every practical edits the practicum record in the OBCFC format of the
reference document: Practicum No. and Date, the bold underlined title, sections I–XIX with Roman numerals and the italic
hints, the key verbs of skills, ADOs, safety steps and procedure printed bold-italic-underlined, the student's own
**schematic as Fig. 1** with an automatic **pin-connection table**, **Resources Required** from the parts and boards,
the Static and Dynamic code as listings, the captured Serial output as Sample Output, the merged-header **Actual
Resources Used** table, observations, results, interpretation and conclusions (dotted lines when empty), questions with
the HOT note, references, the 18 + 12 = 30 mark assessment rubric and the student / faculty tables, ending with
`********`. A practical started from a guide gets drafts for sections I–X, XVII and XVIII (CO mapping from the manual);
everything stays editable and the preview updates as you type. **Export PDF** writes an A4 PDF in the reference's page
setup — margins top 1.83 / bottom 1.62 / left 2.25 / right 1.50 cm, header 0.96 cm, footer 1.29 cm, a double 0.5 pt black
page border 24 pt from the edge — with Tinos (metric-compatible with Times New Roman) 11 pt text, the 8 pt header
"OBCFC - Practicum Manual (2026-27)" / division and footer institution / "Page X of N", and on every page the
**Karunya watermark** of the reference manual (the original image, colours and opacity unchanged), 15.50 × 14.95 cm,
2.89 cm from the left edge, centred vertically, behind all text, tables and borders. **Export Word** writes a .docx with
the same page setup and the watermark as a behind-text image anchored in the header, like the reference document. The
watermark is the default in Settings → Practicum record and can be replaced with another image or removed; the header and
footer texts are editable there too. Files are named like `ES PR-01 <Register No>.pdf`. Golden-image tests guard the
layout, including one that lines up the watermark and border with the reference PDF to within half a point.

**Phase 9 details.** The Lab Manual (left rail) lists Modules I–V → Exp 1–15 with their CO tags. Every guide shows
the OBCFC title, description, the manual's corrections as **Note** boxes (Exp 4 TMP36 vs LM35, Exp 5 level shifter and
"No line ending", Exp 7 all four flags, Exp 9 vector table, Exp 13 corrected vector), a **reference circuit redrawn**
from the reference connections, the component list, the manual's exact **Static** and **Dynamic** code (each with
**Copy into my practical**, which puts it on the right board — e.g. Exp 12's VHDL on the FPGA board and its C++ on the
ESP32, Exp 5's slave on the Uno), expected outcomes, troubleshooting and viva questions with model answers. **New
practical for this experiment** creates a blank practical with only the right board(s) — students build the circuit
themselves — and **Check my circuit** compares their netlist with the reference connections, tolerant of layout, part
names, net labels and resistor position, and lists what is missing or wrong in plain words. The Course view now holds
the 25CS211 theory (Modules I–V, 18 short topics linked from the guides). Progress records, per experiment: guide
viewed, practical built, circuit checked, Static run, Dynamic run and (Phase 10) record exported.

**Phase 8 details.** Java cannot honestly run TensorFlow, so Exp 14 gets three tools (Tools → TinyML Tools): a
**model inspector** that reads a `.tflite` file made in Google Colab (FlatBuffer, schema v3 field layout) and lists the
file size, tensor data vs. FlatBuffer structure, tensors with shapes, types and int8 scale/zero point, and the operators,
then exports it as `model_data.h` (xxd-style, 16-byte aligned for TensorFlow Lite Micro); the **Mini quantizer**, a
clearly labelled teaching tool that trains the same 2→8 ReLU→2 softmax network on the same synthetic data in Java,
quantizes it to int8 the way the converter does and checks integer-only inference against float — it reports the raw
weight bytes (72 B) and says plainly that a real `.tflite` is larger because of the FlatBuffer; and the manual's Python
script with **Copy** and **Open Google Colab**. Exp 13 and 15 run on the ESP32 with the vibration sensor, Exp 14's
dynamic sketch runs as written (`quantize(1.0) = 127`, `quantize(−1.0) = −128`).

**Phase 7 details.** VHDL designs (`.vhd`) run on a new **FPGA board**: a clock source (1 Hz … 50 MHz), switches
SW0–SW3, LEDs LED0–LED7 (green, yellow, red for the traffic light) and a 3.3 V header IO0–IO15 that is wired to an ESP32
or LPC2148 like any other part — Exp 12's FPGA counter drives the ESP32's GPIO16–19 and 23 live. The simulator covers
the course subset (entity/port, architecture, signals with initial values, std_logic / std_logic_vector / unsigned /
signed / integer / enumeration types, concurrent, `when … else` and `with … select` assignments, processes with
sensitivity lists, if/case/for, `rising_edge`, numeric_std arithmetic and conversions) with exact delta-cycle
semantics, and reports mistakes the way GHDL would: reading an `out` port, a signal driven by two processes, width or
type mismatches, a missing `when others`, a combinational loop. **VHDL → Testbench & waveforms…** in the Code tab drives
the inputs with clock generators and a stimulus table, shows a GTKWave-style waveform view (zoom, two cursors, buses in
binary/hex/decimal), exports **VCD** and writes the design plus an equivalent **GHDL testbench**. **VHDL → Waveforms of
the running FPGA board** records the board's signals during a circuit simulation.

**Phase 6 details.** Two new boards: the **ARM7TDMI core** (for the assembly of Exp 7–9) and the **LPC2148** board
(Exp 9 dynamic, Exp 11). Either runs a `.s` file on the ARM7TDMI core model or a `.c` file as register-level C, against
the LPC2148 memory map (flash 0x00000000, SRAM 0x40000000, GPIO/PINSEL/EXTINT at 0xE00xxxxx, VIC at 0xFFFFF000 —
addresses as in NXP UM10139). The assembler takes GNU syntax (unified and divided condition/S suffixes, all addressing
modes, LDM/STM/PUSH/POP, MRS/MSR, SWI, literal pools with `LDR Rd, =value`) and produces bit-exact ARM encodings.
Step runs one instruction; the **Pins / Registers** tab shows R0–R15 with changed registers highlighted, the CPSR as bits
with the decoded mode, SPSR, the banked registers of every mode and the cycle/instruction counters. **ARM → Call
routine…** runs one label with chosen R0–R3 and input memory until `BX LR` and shows a before/after diff; **ARM →
Listing** shows addresses and machine code; **ARM → Export** writes a `.s` for `arm-none-eabi-as` / QEMU. The **Auto
vector table** (a clearly labelled teaching aid, ON by default, board property) gives the manual's Exp 9 code — which
has no vector table — a table that branches SWI to `swi_handler` and IRQ to your handler (or `LDR PC, [PC, #-0xFF0]`);
for C it installs `EINT0_IRQHandler` in the VIC. The VIC behaves like the chip: a handler that does not write
`VICVectAddr = 0` blocks further IRQs (with a warning), and EINT0 is level-sensitive after reset.

**Phase 5 details.** The ESP32 joins a built-in access point (any SSID/password, ≈ 1.2 s; or tick "Access point
rejects the password" to see `WL_CONNECT_FAILED`). Every broker host name on port 1883 reaches a built-in MQTT broker
shared by all boards of the practical — no real network traffic. The **MQTT** dock tab shows the topic tree, a time-stamped
log (connect, subscribe, publish, delivery), a publish box (default topic `fleet/asset_01/cmd`, delivered to the
program's `mqtt.setCallback()` handler on its next `mqtt.loop()`) and **Drop link**: the broker becomes unreachable,
`mqtt.connected()` turns false and `connect()` times out after 3 s until the link is restored — the manual's
reconnect loop and link LED can be tested. PubSubClient's 256-byte packet limit is enforced with a clear warning.
The Arduino Uno has no Wi-Fi: including `WiFi.h` there stops the build with an explanation.

**Phase 4 details.** The top bar now has **Stop** (end the simulation, time back to 0), **Reset** (the EN button: every
board restarts its program, RAM is cleared, `millis()` starts from 0) and **Power cycle** (the boards are off for 0.5 s —
their 3V3 pin drops and every GPIO floats — then boot again). Values a program stores with the ESP32 `Preferences`
library (`begin`, `putFloat`/`getFloat`, `putInt`, `putUInt`, `putLong`, `putBool`, `putString`/`getString`, `isKey`,
`remove`, `clear`) live in the board's **NVS**: they survive Reset, Power cycle and Stop and are saved inside the
`.embl` file. The **NVS** dock tab lists namespaces, keys, values and write counts with a flash-endurance note (an
unchanged value is not rewritten, as in the real library). New ERC warnings: an I2C line without a pull-up resistor
(the transfer is NACKed — and in the simulation it really is), an ESP32 pin and an Uno pin on one net ("use a level
shifter"), GPIO34–39 used to drive an LED or transistor (input-only pins), and a pump or motor switched by a
**Phase 1 details.** All colours are tokens in `embedlab-app/src/main/resources/com/embedlab/app/theme.css` (the
canvas code reads the same file, so the schematic, instruments and controls always match). One accent colour — signal
amber — plus semantic ok/warn/error/info colours. Wires are colour-blind safe: HIGH is a heavier solid line, LOW is
dashed, Hi-Z dotted, conflicts dash-dot. `ThemeContrastTest` checks WCAG AA contrast for both themes on every build.
Settings → Appearance: Follow the system / Paper / Graphite, compact or comfortable density, UI scale 100–200 %,
reduce motion. Focus rings appear for keyboard navigation (Ctrl/⌘+1…9 jump between views).


---

## Platform notes

* Shortcuts use **Ctrl** on Windows/Linux and **⌘ (Cmd)** on macOS.
* Fonts are bundled, so PDFs and the UI look the same on every system.
* **macOS** runs natively on Apple Silicon and Intel (see *Build and run — macOS*). The menus use the macOS menu bar;
  opening a `.embl` file from Finder is supported. The first launch of an unsigned installer build may be blocked by
  Gatekeeper — right-click the app → *Open*.
* Native installers (`.msi`, `.deb`, `.dmg` for Apple Silicon and Intel) are built with `jpackage` — see *Building the installers yourself*.
  A Mac installer must be built on a Mac of the same CPU type.
