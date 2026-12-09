# EmbedLab Studio — build progress

Resume rule: read this file and `git log` first; continue from "In progress / Next". Never redo finished work.
Build: `mvn clean verify` (portable JDK 21 + Maven in `%USERPROFILE%\.embedlab-tools`, see README later).
UI check: `mvn -q -Pui-check -pl embedlab-app -am package -DskipTests -Dui.script="...;shot:name.png;exit"` → `target/screenshots/`.

## Done
- **Phase 1 — Skeleton** (commit `636e36c`): Maven modules, JavaFX shell (sidebar/top bar/dock), themes, settings,
  content loader + topic pages (WebView), `.embl` format with New/Open/Save/Save As/Recent/Duplicate, autosave + recovery.
- **Phase 2 — Circuit core** (commit `1060687`): Workbench canvas, registry (ServiceLoader), wiring, netlist, ERC,
  MNA DC solver (PWL diodes/LEDs, BE capacitors), basic parts, probe/meters, PNG/SVG export.
- **Phase 2 fixes** (commit `ab3ee1c`): push-button default "Normally open" + full-width property editors;
  context-aware dock placeholders (Serial Monitor says when no UART board exists).
- **Phase 3 — VMCU + C interpreter** (commit `16c0d4b`, see below).
- **Phase 4 — Instruments, sensors, analog/serial peripherals** (commit "Phase 4 complete"):
  VMCU ADC (12-bit, 8 channels), DAC (PA4), UART0/UART1 with real 8N1 waveforms on the TX pins; HAL Serial/printf,
  analogRead/Write, pulseIn; sensors LDR, NTC, LM35, PIR, HC-SR04, IR obstacle, Hall, reed, encoder, analog source;
  `embedlab-instruments` (Trace/SignalRecorder, measurements, UART/SPI/I2C/pulse decoders, baud-mismatch SerialLine,
  CSV/SVG export, timing diagrams); SweepRunner; app Logic Analyzer, Oscilloscope, Serial Monitor + Serial Plotter,
  Plots (X–Y), Graphs tab (edit, data table, PNG/SVG/CSV, record inclusion), Instruments tab (channels, sweep
  generator, event timeline, timing diagrams). Sample: `embedlab-workspace/target/test-practicals/phase4-instruments.embl`.
- **Phase 5 — 8051 + RV32I, Compare Runs** (commit "Phase 5 complete"): `embedlab-isa` (Machine API, IsaStats,
  AsmResult, Expr, UartLine); 8051 table-driven assembler/disassembler (all 255 opcodes, SFR/bit names, P1.0-style
  bits, helpful errors) and cycle-exact simulator (timers 0/1 modes 0–3, UART mode 1, 5 interrupts × 2 priorities,
  quasi-bidirectional ports, IDLE); RV32I assembler (base ISA, Zicsr, pseudo-instructions, sections, data) and
  simulator (MMIO GPIO/UART/timer, machine interrupts, ecall console, 5-stage pipeline model with history);
  `I8051_BOARD` / `RV32I_BOARD` parts + IsaBoardModel; app: assembling Build, breakpoints/step per instruction,
  register view in the debugger, CPU / Pipeline dock pane, ISA memory spaces, Compare tab (pin runs, table,
  assumptions, bar charts → Graphs, lock-step stepping). Sample: `embedlab-workspace/target/test-practicals/phase5-compare.embl`.

## Phase 3 contents
- `embedlab-vmcu`: VMCU (GPIO×3 with SET/CLR, EXTI, NVIC priorities, 4 timers with PWM + input capture, SYS regs),
  documented register map → generated `vmcu.h`.
- `embedlab-clang`: lexer, preprocessor (#define fn-like, #if), parser, sema (types, promotions, ISR volatile warning,
  "did you mean"), tree-walking interpreter (variables in VMCU SRAM), cycle cost model, HAL/Arduino layer on registers,
  printf/Serial text output, breakpoints/step into/over/out, coroutine runner (CPU thread hands off to sim thread).
- `embedlab-workspace`: VMCU board part (48 GPIO, on-board LED PA5), SimEnvironment, StimulusPlayer (table + script),
  RecordPdf (PDFBox, bundled fonts, BOM/connections/program/charts/tables, page X of Y).
- App: Code tab (RichTextFX, breakpoints, problems, debugger, HAL explanation), Stimulus tab, Record tab
  (sections, observation table with Capture, PDF export), Registers + Memory dock panes.

## Decisions (made without asking)
- Interpreter runs on its own thread as a coroutine of the simulation thread (needed so delay()/breakpoints can
  suspend mid-expression); still a tree-walker as specified.
- Boards run ahead only up to the engine "horizon" (next event of any other part), min quantum 1 µs.
- Fonts moved to `embedlab-core` resources (`/com/embedlab/fonts/`) so the PDF exporter can embed them.
- Floating-input warning is raised only when the program reads a wired floating pin.
- `printf`/`Serial.print` implemented already in Phase 3 (text goes to the serial hub; Serial Monitor UI in Phase 4).
- Character literals are `int` (C) but print as characters in `Serial.print(' ')` (Arduino behaviour).
- An enabled UART receiver puts an internal pull-up on its RX pin (otherwise an open RX pin decodes noise as garbage bytes).
- HC-SR04 ECHO delay after TRIG = 460 µs; out of range (>4 m) gives a 38 ms pulse; TRIG must be ≥ 10 µs.
- Board model: a pending pin change is applied and the circuit solved BEFORE the CPU runs further (fixes missed
  short pulses such as the 10 µs HC-SR04 trigger).
- Logic-analyzer threshold = half the highest voltage seen in the window (min 0.4 V), so 3.3 V and 5 V logic both
  work. Decoders run on a chosen channel ("on CHn"; SPI/I2C use the following channels too).
- Serial Monitor: monitor and board baud within 3 % read correctly; otherwise bytes are re-sampled at the wrong rate
  (the same garbage a real terminal shows), in both directions. Changing the baud does not re-decode old text.
- Sweep generator: one fresh simulation per point (reproducible), measured at the end; averages over the 2nd half.
- CAN decoder postponed to Phase 6 together with the CAN peripheral (nothing produces CAN frames before that).
- Graphs "include in record" uses the OUTPUT section id list: empty = all graphs, sentinel "(none)" = no graphs.
- Opening an instrument from the Instruments tab enlarges the bottom dock to ~40 % of the window height.
- 8051 model: 256 B IRAM (8052-style indirect upper half), weak pull-up 50 kΩ on P1–P3 (an LED to GND does not light:
  drive LEDs active-low), P0 open-drain; only serial mode 1 simulated (others warn); undefined opcode A5H faults.
- RV32I memory map: RAM 0x00000000–0x0001FFFF (.data at 0x10000, sp = 0x20000), GPIO 0x40000000, UART 0x40001000
  (default 115200 baud), timer 0x40002000 (mtimecmp compared unsigned, reset = all ones). `.word`/`.half` auto-align
  (RARS behaviour). ecall services follow RARS numbers. UART port 0 = TX/RX pins, port 1 = ecall console.
- RV32I pipeline: 4 fill cycles once, 1/instruction, +1 load-use stall, +2 flush per taken branch/jump/trap.
- Compare Runs measures ISA boards up to the first end loop (SJMP $, LJMP to itself, j ., exit ecall) outside an
  interrupt handler; otherwise up to the moment of pinning (stated in the run's assumptions). Clocks shown with
  full precision (11.0592 MHz). 8051 "memory accesses" include R0–R7/SFRs (they are on-chip RAM) — stated.
- ISA register display lives in a new dock tab "CPU / Pipeline" (the Registers tab stays the VMCU register map).
- Bus timing (Phase 6): boards may lead each other by at most 500 ns (was 1 µs) so 500 kbit/s CAN samples correctly;
  a board never runs while another part has an event due "now" (ComponentModel.freeRunning marks CPUs); the C
  interpreter applies statement costs event by event and waits instead of creeping past the runner limit; receivers
  resynchronise on the real edge time (Vmcu.setInputTime). CAN transceiver TXD has an internal pull-up (open = recessive).
- Watchdog/software reset: the board creates a fresh VMCU (SYS_RSTCAUSE set) that continues at the same cycle count and
  restarts the program from the beginning.

## In progress / Next
**Phase 5 complete** (130 tests). Phase 6: 6.1 VMCU SPI0/I2C0/CAN0/DMA/WDT + board reset + HAL (SPI, Wire, CAN, wdt_*, resetCause, systemReset) DONE; 6.2 bus devices 24C02, TMP102, DS1307, PCF8574, 74HC595, MCP3008, CAN transceiver DONE (BusDeviceTest). **Next: 6.2b library classes (instance methods in the C compiler) + LCD HD44780 / SSD1306 OLED / Servo, then 6.3 actuators.**

### Phase 6 plan (decided)
6.1 VMCU peripherals: SPI0 (master, modes 0–3, SCK/MOSI/MISO/CS pins, 8-bit, prescaler), I2C0 (master, 100/400 kHz,
    START/STOP/ACK, open-drain SDA/SCL needing pull-ups), CAN0 (frames on a 2-wire bus part, bit-level waveform), DMA
    (memory↔peripheral, 2 channels), WDT (timeout → reset, refresh key); IRQs; vmcu.h updated; HAL Wire/SPI/CAN APIs.
6.2 Bus devices: I2C — 24C02 EEPROM, DS1307 RTC, BMP280-like temperature/pressure (simplified, documented), MCP23017
    expander, SSD1306 OLED 128×64 (rendered); SPI — MCP3008 ADC, 74HC595 shift register, MAX7219 8×8 matrix;
    HD44780 16×2 LCD (4/8-bit parallel) rendered on the canvas.
6.3 Actuators/outputs: DC motor + L293D driver (speed ∝ PWM avg, direction), servo (pulse width → angle), stepper +
    ULN2003 (steps/direction), relay with flyback check, buzzer (frequency readout), RGB LED, 7-segment (CA/CC),
    4-digit multiplexed display, keypad 4×4.
6.4 Wireless link: a "serial radio" pair (HC-05/nRF-like, documented as an abstraction) passing bytes between boards
    with delay and optional loss.
6.5 Instruments: CAN decoder; I2C/SPI decoders verified against the new peripherals; Logic analyzer presets.
6.6 Tests + acceptance (I2C EEPROM write/read, SPI 74HC595, LCD text, servo angle, CAN frame decode, WDT reset),
    `mvn clean verify`, commit "Phase 6 complete".

### Later phases
- Phase 7: content completion, architecture explorer, comparison tables, calculators, case studies, RTOS visualizer.
- Phase 8: assessment, mock exam, viva, dashboard, tour, How-do-I help, scaling, jpackage, README.

## Known issues / limitations
- Two or more programmable boards in one circuit run in fine lock-step: roughly 50–250× slower than real time when
  they talk over fast buses (CAN 500 kbit/s). One board alone is unaffected.
- Analog parts are DC/backward-Euler only (labelled). VMCU C timing is approximate (cycle-cost model); 8051 is
  cycle-exact; RV32I uses a documented pipeline model.
- Right after Run, a board may lead the top-bar time by up to one runner time slice (the display catches up).
- 8051 serial modes 0/2/3 and power-down are not simulated (a warning says so).
