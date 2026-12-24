# EmbedLab Studio

[![build](https://github.com/sankarshan3108-fsd/embedlab-studio/actions/workflows/build.yml/badge.svg)](https://github.com/sankarshan3108-fsd/embedlab-studio/actions/workflows/build.yml)
— built and tested on every push on **macOS Apple Silicon, macOS Intel, Windows and Linux**.

**A desktop practical workspace for an undergraduate Embedded Systems course** — build circuits, program
microcontrollers in Embedded C or assembly, measure everything with virtual instruments, compare runs and write
your lab record, all in one pure-Java application.

> ⚠️ **Everything in EmbedLab is SIMULATED — not real hardware.** Every simulation view says so. Timing and
> electrical behaviour follow datasheets closely, but the models are simplified (see *Accuracy* below).

EmbedLab is an **open workspace**: there are no numbered or fixed experiments. Students create their own
practicals; the course content offers "Try it in Workspace" starting points.

---

## Version 2.0 — in development (25CS211 edition)

EmbedLab Studio 2.0 is being rebuilt around the **25CS211 Embedded Systems lab manual** (Modules I–V, experiments 1–15):
real-board models (ESP32 DevKit, Arduino Uno, LPC2148/ARM7TDMI-S, FPGA board), Lab Manual guides, an OBCFC practicum
record export and a new engineering-tool interface with light (**Paper**) and dark (**Graphite**) themes. Work happens in
twelve phases; each one is committed as "Phase N complete" and pushed. The 1.1.0 release below stays available until
2.0.0 is released.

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
| 12 | Accuracy tests, screenshot review and release 2.0.0 | next |

**Phase 1 details.** All colours are tokens in `embedlab-app/src/main/resources/com/embedlab/app/theme.css` (the
canvas code reads the same file, so the schematic, instruments and controls always match). One accent colour — signal
amber — plus semantic ok/warn/error/info colours. Wires are colour-blind safe: HIGH is a heavier solid line, LOW is
dashed, Hi-Z dotted, conflicts dash-dot. `ThemeContrastTest` checks WCAG AA contrast for both themes on every build.
Settings → Appearance: Follow the system / Paper / Graphite, compact or comfortable density, UI scale 100–200 %,
reduce motion. Focus rings appear for keyboard navigation (Ctrl/⌘+1…9 jump between views).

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
transistor without a flyback diode.

---

## Download & install

**Get the latest version from the [Releases page](https://github.com/sankarshan3108-fsd/embedlab-studio/releases/latest)**
(version 1.1.0: [release v1.1.0](https://github.com/sankarshan3108-fsd/embedlab-studio/releases/tag/v1.1.0)). The
installers include their own Java runtime — you do not need Java, Maven or VS Code.

**New in 1.1.0:** a realistic DC motor (back-EMF, friction, inertia, load torque; start-up current settles to the
no-load current), part values (rpm, current, voltage, torque) that instruments can plot, and a supply warning that tells
start-up inrush apart from a real short circuit. See [RELEASE_NOTES.md](RELEASE_NOTES.md). Upgrading: install the new
file over 1.0.0.

| Your computer | File | How to install |
|---|---|---|
| Windows 10 / 11 (64-bit) | `EmbedLab-Studio-1.1.0-Windows-x64.msi` | Double-click it. If SmartScreen says *"Windows protected your PC"*, click **More info → Run anyway** (the app is not code-signed). Start it from the Start menu or by typing "EmbedLab" in Windows Search. |
| Mac with Apple Silicon (M1–M4) | `EmbedLab-Studio-1.1.0-macOS-AppleSilicon-arm64.dmg` | Open the .dmg and drag **EmbedLab Studio** to **Applications**. First launch: **right-click → Open** (not notarized). On macOS 15+: System Settings → Privacy & Security → **Open Anyway**. Then use Spotlight or Launchpad. |
| Mac with an Intel processor | `EmbedLab-Studio-1.1.0-macOS-Intel-x64.dmg` | Same as above. |
| Ubuntu / Debian (64-bit) | `embedlab-studio_1.1.0-1_amd64.deb` | `sudo apt install ./embedlab-studio_1.1.0-1_amd64.deb`, then start it from the applications menu (Education). |

Not sure which Mac you have? Apple menu  → **About This Mac**: *Chip: Apple M…* = Apple Silicon, *Processor: Intel* =
Intel. Double-clicking a saved practical (`.embl`) opens it in EmbedLab Studio on every system.

**Uninstall:** Windows — Settings → Apps → Installed apps → EmbedLab Studio → Uninstall · macOS — drag the app from
Applications to the Trash · Linux — `sudo apt remove embedlab-studio`. Your practicals and the `.embedlab` folder (settings
and progress) in your home folder are kept. Full install notes are in the [release notes](RELEASE_NOTES.md).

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
| **Course** | 11 modules, 58 topics with worked examples, quizzes, viva questions, formulas, embedded comparison tables and Try-it starters. |
| **Architecture Explorer** | Clickable block diagrams of the VMCU, 8051 and RV32I with step-by-step instruction data flow, an RV32I pipeline lab that runs real code (stalls, forwarding, flushes), and sortable comparison tables (boards, serial buses, logic families, memories, ADCs, scheduling). |
| **Calculators** | Tools → Calculator Toolbox (Ctrl/⌘+Shift+C): 19 calculators — LED resistor, dividers, RC, base resistor, colour code, LM317, battery life, VMCU timer/PWM and UART, 8051 timer reload and baud, 555, ADC, HC-SR04, PWM/servo, CPU time, RM bound — each with the full working. |
| **Example practicals** | File → Open Example Practical (or the buttons on topic pages): traffic light with pedestrian button, digital thermometer (LM35 + LCD), parking sensor (HC-SR04 + buzzer), data logger (LDR, LM35, I2C EEPROM), DC motor speed/direction (L293D), CAN network of two boards, 8051 LED chaser — complete circuits with working programs, each tested in the build. |
| **RTOS visualizer** | Tools → RTOS Scheduler Visualizer: edit a periodic task set, compare rate-monotonic, fixed-priority and EDF scheduling on a Gantt chart, and see priority inversion and priority inheritance happen; with utilisation bound and response-time analysis. |
| **Assessments** | Module tests (quick-check questions plus numerical problems with fresh values each time), a timed 60-minute mock exam with grade band and per-module score, and viva practice cards that bring back the questions you found hard. Every answer is reviewed with an explanation. |
| **Progress** | Dashboard of completed topics, quick-check and test scores, weak topics and recent activity; export and import your progress. |
| **Help** | A guided tour on first start, Help → How do I… (F1) with "Take me there", keyboard navigation (Ctrl/⌘+1…9) and UI zoom up to 200 %. |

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
| Windows | `mvn -Pwindows -pl embedlab-app -am package -DskipTests` | `EmbedLab Studio-1.1.0.msi` (per-user install, Start-menu entry, desktop shortcut) | [WiX Toolset 3.14](https://github.com/wixtoolset/wix3/releases) on the PATH (the portable `wix314-binaries.zip` is enough) |
| Linux | `mvn -Plinux -pl embedlab-app -am package -DskipTests` | `embedlab-studio_1.1.0-1_amd64.deb` (or `_arm64`) | `dpkg-deb` and `fakeroot` |
| macOS (Apple Silicon or Intel) | `mvn -Pmac -pl embedlab-app -am package -DskipTests` | `EmbedLab Studio-1.1.0.dmg` for the Mac's own CPU | Xcode command-line tools |

All installers register `.embl` files, so double-clicking a practical opens it in EmbedLab Studio. The Windows
installer uses a fixed upgrade code, so installing a newer version replaces the old one.

Every CI run builds all four installers, really installs each one, launches it (on macOS through LaunchServices, like
Spotlight and Launchpad), opens a `.embl` practical and uninstalls it again. Pushing a tag such as `v1.1.0` also
publishes a GitHub Release with the four installers and [RELEASE_NOTES.md](RELEASE_NOTES.md).

### First steps in the app

1. **Home → New practical**, pick a board (VMCU, 8051 or RV32I) — or open a topic in **Course** and press **Try it in Workspace**,
   or start from a complete circuit with **File → Open Example Practical…**.
2. **Workbench:** drag parts from the palette, drag from a pin to draw wires, select a part to edit its properties.
3. **Code:** write your program and press **Build** (Ctrl+B / ⌘B).
4. Press **Run ▶**. Open instruments from the bottom dock (Serial Monitor, Logic Analyzer, Oscilloscope…).
5. **Record:** fill in the sections and **Export PDF**.

New to EmbedLab? The **guided tour** starts on first launch (Help → Onboarding Tour shows it again) and **F1** opens
*How do I…* with step-by-step answers. Test yourself in **Assessments** and follow your progress on the **Progress** page.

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
| 7 | Full course content (58 topics), Architecture Explorer + RV32I pipeline lab, comparison tables, calculator toolbox, 7 example practicals, RTOS scheduler visualizer, macOS support + CI | ✅ done |
| 8 | Assessments (module tests, mock exam, viva practice), progress dashboard, onboarding tour, How do I… help, keyboard navigation and scaling, app icon and native installers (.msi, .deb, .dmg) | ✅ done |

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
8. Computer Organization (instruction sets, performance, pipelining, memory hierarchy, assembly)
9. Real-Time Applications (RTOS, RM/EDF scheduling, synchronisation, case studies, system design)
10. Practical Lab (workspace, instruments, debugging, lab records, bench practice)
11. Revision (how to revise, formula sheet, common mistakes, exam and viva technique)

Every code example in the course is compiled or assembled by EmbedLab's own tools in the test suite, and
every Try-it part is checked against the parts library. Comparison tables (boards, serial buses, logic families,
memories, ADC types, scheduling) appear inside the topics and in the Architecture Explorer; their values are
checked against the simulators in the tests.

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
├─ embedlab-assess        question bank, module tests, mock exam, viva deck, progress tracking
├─ embedlab-app           the JavaFX application
├─ PROGRESS.md            build log, decisions and known issues
└─ pom.xml                Maven parent
```

---

## Building, testing and checking the UI

```bash
mvn clean verify          # build everything and run all tests (185+)
```

UI smoke checks run the real app from a script and save screenshots to `target/screenshots/`:

```bash
mvn -q -Pui-check -pl embedlab-app -am package -DskipTests \
    -Dui.script="size:1366x768;open:<file.embl>;nav:WORKBENCH;run;wait:2000;shot:demo.png;exit"
```

Generated files (screenshots, test practicals, debug homes) live only under `target/` and are removed by `mvn clean`.

### Continuous integration (all platforms)

`.github/workflows/build.yml` runs on every push, on four GitHub-hosted machines: **macOS 15 Apple Silicon (arm64)**,
**macOS 15 Intel (x86_64)**, **Windows x64** and **Linux x64**. Each job

1. checks that Maven picked the right JavaFX platform for that machine (`mac-aarch64`, `mac`, `win`, `linux`),
2. runs `mvn clean verify` (all tests),
3. starts the real app with a UI script and saves screenshots (downloadable as build artifacts).

A second set of jobs then builds the **installers** (`.msi` on Windows, `.deb` on Linux, `.dmg` on both Mac types), and
starts the packaged app — with its bundled Java runtime — on each platform as a smoke test.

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
* **macOS** runs natively on Apple Silicon and Intel (see *Build and run — macOS*). The menus use the macOS menu bar;
  opening a `.embl` file from Finder is supported. The first launch of an unsigned installer build may be blocked by
  Gatekeeper — right-click the app → *Open*.
* Native installers (`.msi`, `.deb`, `.dmg` for Apple Silicon and Intel) are built with `jpackage` — see *Installers*.
  A Mac installer must be built on a Mac of the same CPU type.
