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

## In progress / Next
**Phase 4 complete** (commit "Phase 4 complete"; 110 tests, `mvn clean verify` green). **Next: Phase 5, step 5.1.**

### Phase 5 plan (decided)
5.1 `embedlab-isa` common API: `Cpu` (reset, step → cycles, pc, register view, memory, stats: instructions,
    cycles, per-class counts, memory reads/writes), `AsmResult` (bytes, line↔address map, listing, diagnostics with
    line + hint).
5.2 8051: two-pass assembler (all mnemonics, ORG/DB/DW/EQU/BIT/DS/END, labels, `$`, #imm, @Ri, @DPTR, @A+DPTR,
    bit addresses like P1.0 / ACC.7, LOW()/HIGH()); simulator (all 255 opcodes, 12 clocks per machine cycle,
    PSW flags CY/AC/OV/P, register banks, SFRs, Timers 0/1 modes 0–3, UART mode 1 (baud from T1 mode 2, SMOD),
    interrupts EX0/ET0/EX1/ET1/ES with IP priority, ports P0–P3 quasi-bidirectional with weak pull-ups).
5.3 RV32I: assembler (base ISA + pseudo li/la/mv/not/neg/j/jr/call/ret/nop/beqz/bnez/bgt/ble/seqz/snez;
    .text/.data/.word/.half/.byte/.string/.equ/.align), simulator (RV32I, ecall exit/print, MMIO GPIO + UART + timer,
    minimal machine CSRs + timer/external interrupt), 5-stage pipeline model (IF ID EX MEM WB; forwarding,
    load-use stall, branch flush) giving per-cycle stage occupancy and CPI.
5.4 Boards: `I8051_BOARD` (P0–P3, crystal 11.0592 MHz default, UART on P3.0/P3.1) and `RV32I_BOARD` (GPIO 32 pins,
    UART, clock property), both programmable + serial, sources in languages `asm8051` / `rv32i`.
5.5 App: assembly highlighting + listing pane in Code tab, breakpoints/step per instruction, register/memory panes
    for 8051 and RV32I, pipeline view (RV32I), statistics pane.
5.6 Compare tab: "Pin this run" (board, ISA, clock, cycles, instructions, sim time, code size, CPI, memory accesses,
    serial text), comparison table, bar charts (GraphData BAR), synchronised stepping of two boards.
5.7 Acceptance test: an 8051 board and an RV32I board in one practical, two pinned runs compared in a bar chart.
    `mvn clean verify`, commit "Phase 5 complete".

### Later phases
- Phase 5: 8051 + RV32I assemblers/simulators/boards, ISA UI, pipeline view, Compare Runs.
- Phase 6: SPI/I2C/CAN (+ CAN decoder)/DMA/WDT, I2C/SPI devices, LCD/OLED, motors/servo/stepper, relays, wireless link, structs done.
- Phase 7: content completion, architecture explorer, comparison tables, calculators, case studies, RTOS visualizer.
- Phase 8: assessment, mock exam, viva, dashboard, tour, How-do-I help, scaling, jpackage, README.

## Known issues / limitations
- Analog parts are DC/backward-Euler only (labelled). Board code timing is approximate (cycle-cost model).
- Code editor assembly highlighting is basic until Phase 5.
