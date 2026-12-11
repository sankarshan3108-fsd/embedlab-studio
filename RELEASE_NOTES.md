## EmbedLab Studio 1.1.0

A desktop practical workspace for an undergraduate Embedded Systems course: build circuits, program the VMCU
(Embedded C), 8051 and RV32I (assembly), measure with virtual instruments, follow 11 course modules, test yourself and
export your lab record as PDF. **Everything in EmbedLab is SIMULATED — not real hardware.**

Each installer contains its own Java runtime: you do **not** need Java, Maven or any other software.

### What's new in 1.1.0

- **Realistic DC motor.** The motor now follows the real equations (back-EMF, armature resistance, friction, rotor
  inertia). New properties: *No-load current*, *Load torque* and *Mechanical time constant*. It draws a large
  start-up current, then settles to its no-load current (tens of mA). A load torque slows it down and raises the current,
  and its speed rises in proportion to the voltage above a small starting voltage. The datasheet panel explains the model.
- **Measurable part values.** Parts now report numbers (speed in rpm, current, voltage, torque…) for instruments and
  sweeps to plot and measure, not just display text.
- **Smarter supply warning.** A bench supply that limits current only briefly at start-up (a motor starting,
  capacitors charging) now shows a gentle "normal inrush" note. The *possible short circuit* warning only appears if
  limiting lasts longer than 0.2 s.

**Upgrading from 1.0.0:** install the new file over the old one. On Windows the 1.1.0 installer replaces 1.0.0
automatically. Your saved `.embl` practicals still open; DC motors in them get default values for the new properties.

### Which file do I download?

| Your computer | Download |
|---|---|
| Windows 10 / 11 (64-bit) | `EmbedLab-Studio-1.1.0-Windows-x64.msi` |
| Mac with Apple Silicon (M1, M2, M3, M4) | `EmbedLab-Studio-1.1.0-macOS-AppleSilicon-arm64.dmg` |
| Mac with an Intel processor | `EmbedLab-Studio-1.1.0-macOS-Intel-x64.dmg` |
| Ubuntu / Debian Linux (64-bit) | `embedlab-studio_1.1.0-1_amd64.deb` |

**Apple Silicon or Intel?** Click the Apple menu  → **About This Mac**. If it says **Chip: Apple M1/M2/M3/M4…**, you
have Apple Silicon. If it says **Processor: … Intel …**, you have an Intel Mac. (In Terminal, `uname -m` prints `arm64`
on Apple Silicon and `x86_64` on Intel.)

### Install

**Windows**
1. Double-click `EmbedLab-Studio-1.1.0-Windows-x64.msi`.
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
1. In a terminal in the download folder: `sudo apt install ./embedlab-studio_1.1.0-1_amd64.deb`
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

### What's in 1.1.0

- Workbench with live circuit simulation, ERC, sensors, displays, motors, buses (UART, SPI, I2C, CAN)
- VMCU (Embedded C), 8051 (cycle-exact assembly) and RV32I (5-stage pipeline) boards with a debugger
- Logic analyzer with protocol decoders, oscilloscope, serial monitor/plotter, sweep generator, graphs
- 11 course modules (58 topics), Architecture Explorer, comparison tables, calculator toolbox, RTOS visualizer
- 7 example practicals, module tests, mock exam, viva practice, progress dashboard, lab record PDF
- Guided tour and *How do I…* help (F1)

**Known limitations:** the installers are not code-signed or notarized (see the first-launch steps above); the
installed size is about 200 MB because the Java runtime is included.
