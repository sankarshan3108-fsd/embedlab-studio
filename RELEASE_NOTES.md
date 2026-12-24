## EmbedLab Studio 2.0.0 — 25CS211 edition

A desktop practical workspace for the **25CS211 Embedded Systems** laboratory (Modules I–V, experiments 1–15): build
the circuit, program the ESP32, Arduino Uno, ARM7TDMI / LPC2148 and FPGA boards, measure with virtual instruments and
export the practicum record in the OBCFC format. **Everything in EmbedLab is SIMULATED — not real hardware.**

Each installer contains its own Java runtime: you do **not** need Java, Maven or any other software.

This is a **major** release: EmbedLab was rebuilt around the 25CS211 lab manual, and features from 1.x that the course
does not use were removed (see *Removed* below).

### What's new

- **Lab Manual guides for all 15 experiments.** Description, the manual's corrections as Note boxes, a redrawn reference
  circuit, components, the exact Static and Dynamic programs with **Copy into my practical**, expected outcome,
  troubleshooting and viva questions with model answers. **New practical for this experiment** places only the boards —
  you build the circuit — and **Check my circuit** compares your wiring with the reference connections.
- **Real boards.** **ESP32 DevKit V1** (3.3 V, 12-bit ADC, LEDC PWM, input-only GPIO34–39, hardware timers, Wi-Fi) and
  **Arduino Uno** (5 V, 10-bit ADC, I2C slave) run the manual's sketches unmodified. Every board holds a **Static** and a
  **Dynamic** program with a toggle and a Compare view.
- **Power cycle and NVS (Exp 3).** Stop, Reset (EN) and Power cycle controls; values saved with `Preferences` survive a
  power cycle and are stored in the practical file, with an NVS inspector.
- **Wi-Fi + MQTT (Exp 6), simulated.** A built-in access point and MQTT broker, an MQTT panel with topic tree, live log,
  publish box and **Drop link** to test the reconnect loop. No real network traffic.
- **ARM7TDMI and LPC2148 (Exp 7–9, 11).** An ARMv4T core with banked registers, CPSR/SPSR and exceptions, a GNU-syntax
  assembler with listing and call harness, and the LPC2148 board running register-level C (GPIO, PINSEL, EXTINT, VIC,
  EINT0 button).
- **VHDL and the FPGA board (Exp 10, 12).** A VHDL simulator with GHDL-style errors, a testbench with waveform viewer and
  VCD export, and an FPGA board co-simulated with the microcontrollers — Exp 12's counter is read live by the ESP32.
- **TinyML tools (Exp 13–15).** A TFLite model inspector with `model_data.h` export, the Mini quantizer teaching tool
  (clearly not TensorFlow) and the manual's Colab script.
- **Practicum record (OBCFC format).** A Record tab with every section I–XIX, drafts from the guide and a live preview;
  **PDF** and **Word (.docx)** export in the reference page setup, with the Karunya watermark exactly as in the reference
  practicum manual (replaceable or removable in Settings).
- **Export for Real Tools.** A Wokwi project (`sketch.ino` + `diagram.json`), `.s` for arm-none-eabi-as / QEMU, `.vhd`
  with a GHDL testbench and VCD.
- **New interface.** A calm engineering-tool design with a light (**Paper**) and a dark (**Graphite**) theme that follows
  the system, an icon rail (Home, Lab Manual, Workspace, Course, Progress, Settings), a resizable instrument dock, IBM
  Plex fonts and colour-blind-safe wire styles. WCAG AA contrast is checked in both themes on every build.
- **Course content for Modules I–V** (18 topics), an **Architecture Explorer** with clickable block diagrams and data
  flows of the ESP32, Arduino Uno, ARM7TDMI / LPC2148 and FPGA, module tests, a mock exam and viva practice.
- **Accuracy.** Every Static and Dynamic program of the manual runs headless in CI, exactly as the guides ship it, and is
  checked against the expected behaviour (e.g. Exp 7: R4 = 76, flags N0 Z1 C1 V0; Exp 12: overflow at 15 and wrap to 0;
  Exp 15: alarm at frame 5 only).

### Removed

- The **8051** and **RV32I** simulators, the generic **VMCU** board, Compare Runs, the CPU/Pipeline pane and the RTOS
  visualizer.
- The 11-module 1.x course, its example practicals and calculators, CAN, and parts no 25CS211 practical uses (servo,
  L293D, stepper, keypad, LCD/OLED/7-segment, LDR/NTC/PIR/IR/HC-SR04 and others). The basic parts stay.

**Upgrading from 1.x:** install the new file over the old one; on Windows the 2.0.0 installer replaces 1.1.0
automatically. Your settings are kept. Practicals saved with 1.x still open, with a notice: parts that were removed
stay in the file as dashed placeholders and are not simulated, and VMCU/8051/RV32I programs no longer run — start a new
practical from the Lab Manual instead.

### Which file do I download?

| Your computer | Download |
|---|---|
| Windows 10 / 11 (64-bit) | `EmbedLab-Studio-2.0.0-Windows-x64.msi` |
| Mac with Apple Silicon (M1, M2, M3, M4) | `EmbedLab-Studio-2.0.0-macOS-AppleSilicon-arm64.dmg` |
| Mac with an Intel processor | `EmbedLab-Studio-2.0.0-macOS-Intel-x64.dmg` |
| Ubuntu / Debian Linux (64-bit) | `embedlab-studio_2.0.0-1_amd64.deb` |

**Apple Silicon or Intel?** Click the Apple menu  → **About This Mac**. If it says **Chip: Apple M1/M2/M3/M4…**, you
have Apple Silicon. If it says **Processor: … Intel …**, you have an Intel Mac. (In Terminal, `uname -m` prints `arm64`
on Apple Silicon and `x86_64` on Intel.)

### Install

**Windows**
1. Double-click `EmbedLab-Studio-2.0.0-Windows-x64.msi`.
2. Windows SmartScreen may show *"Windows protected your PC"* because the app is not code-signed. Click
   **More info → Run anyway**.
3. Follow the installer (you can choose the folder). No administrator rights are needed — it installs for your user.
4. Start **EmbedLab Studio** from the Start menu (or type "EmbedLab" in Windows Search) or from the desktop shortcut.
   Double-clicking a saved practical (`.embl`) opens it in EmbedLab Studio.

**macOS**
1. Open the `.dmg` that matches your Mac and drag **EmbedLab Studio** onto the **Applications** folder.
2. The app is not notarized by Apple, so the first launch needs one extra step:
   - **Right-click** (or Control-click) **EmbedLab Studio** in Applications → **Open** → **Open**.
   - On **macOS 15 Sequoia and later**, if you only see *"…cannot be opened"* with no Open button: click **Done**, then
     open **System Settings → Privacy & Security**, scroll down and click **Open Anyway** next to EmbedLab Studio.
   - If macOS says the app *"is damaged"*, run this once in Terminal, then open it normally:
     `xattr -dr com.apple.quarantine "/Applications/EmbedLab Studio.app"`
3. After the first launch it opens normally from **Applications**, **Spotlight** (⌘Space, type "EmbedLab") and
   **Launchpad**. Double-clicking a `.embl` practical opens it in EmbedLab Studio.

**Linux (Ubuntu / Debian)**
1. In a terminal in the download folder: `sudo apt install ./embedlab-studio_2.0.0-1_amd64.deb`
2. Start **EmbedLab Studio** from the applications menu (category *Education*), or run
   `/opt/embedlab-studio/bin/embedlab-studio`.
3. On a minimal system without a desktop menu (e.g. a server or WSL), the install can stop with
   *"xdg-desktop-menu: No writable system menu directory found"*. Run
   `sudo mkdir -p /etc/xdg/menus/applications-merged && sudo dpkg --configure embedlab-studio` to finish it.

### Uninstall

- **Windows:** Settings → Apps → Installed apps → **EmbedLab Studio** → ⋯ → **Uninstall** (or Control Panel →
  Programs and Features). The Start-menu entry, desktop shortcut and `.embl` association are removed.
- **macOS:** drag **EmbedLab Studio** from Applications to the Trash.
- **Linux:** `sudo apt remove embedlab-studio`

Your practicals (`.embl` files) and your settings and progress (the `.embedlab` folder in your home folder) are **not**
deleted by uninstalling. Delete that folder too if you want to remove everything.

**Known limitations:** the installers are not code-signed or notarized (see the first-launch steps above); the
installed size is about 200 MB because the Java runtime is included. Board timing is approximate (a cycle-cost model,
not a cycle-exact emulation of the ESP32 or ATmega328P), and the circuit model is a simplified DC model, not SPICE.
