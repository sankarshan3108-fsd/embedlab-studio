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
- **Phase 3 — VMCU + C interpreter** (this commit, see below).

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

## In progress / Next
**Phase 3 committed as `16c0d4b`.** Phase 4 in progress: 4.1 VMCU ADC/DAC/UART DONE (AnalogUartTest), 4.2 HAL Serial/printf via UART, analogRead/analogReadResolution/analogReference, analogWrite(PA4) → DAC DONE.
4.3 sensors DONE (SensorTest, SensorBoardTest; pulseIn builtin; fixed board pin-change timing bug: apply pending pin change and solve BEFORE running the CPU further).
4.4 instruments core DONE: Trace, SignalRecorder, Measurements (Vpp/avg/rms/freq/duty/rise), Decoders (UART, SPI modes 0–3, I2C, pulse widths), GraphExport (CSV, SVG), TimingDiagram (UART frame, SPI byte, I2C write, PWM), SweepRunner (workspace; one fresh simulation per point). Resume at step 4.5 (app instrument UI).

### Phase 4 plan (decided)
4.1 VMCU peripherals (`Vmcu.java`): generalise `advanceTo`/`nextPeripheralEventCycle` to a `Periph` interface
    (Timer, Adc, Uart×2). Registers:
    - ADC @0x40012000: ADC_CTRL (EN b0, START b1 self-clear, CONT b2, EOCIE b3, CH b4-6, VREF b8: 0=VDD 1=2.5 V),
      ADC_STAT (EOC b0 W1C, BUSY b1), ADC_DATA (12-bit). Channels CH0-3=PA0-PA3, CH4-7=PC0-PC3.
      Conversion = 14 ADC clocks at f/8 = 112 CPU cycles; sample pin voltage at START (store pinVolts[] in sampleInput).
    - DAC @0x40007400: DAC_CTRL (EN), DAC_DATA (10-bit) → PA4 analog drive (100 Ω).
    - UART0 @0x40011000 (TX PA9, RX PA10), UART1 @0x40004400 (TX PB6, RX PB7): BAUD (divisor, baud = f/(16(BAUD+1)),
      bit = 16(BAUD+1) cycles), CTRL (EN, TXEN, RXEN, RXIE, TXIE), STAT (TXE, TC, RXNE, ORE W1C, FE W1C), DATA,
      FIFO (RX count b0-4, TX count b8-12). 16-byte FIFOs, 8N1 bit-level TX waveform on the pin (events per bit),
      RX bit decoder on RX pin edges + injected bytes from SerialHub spaced one frame apart. IRQs UART0/UART1.
      Listener `onTx(port, byte, cycle)` → board → SerialHub (replace Interpreter.output / SerialRx).
4.2 HAL: Serial via UART registers (auto-begin 9600 with warning), printf→UART0, analogRead (A0-A7 macros,
    analogReadResolution), analogWrite on PA4 → DAC. Update InterpreterTest printf test to capture via UART listener.
4.3 Sensors (circuit parts): LDR, NTC, LM35, PIR, HC-SR04 (echo = 2d/343, 10 µs trigger), IR obstacle, Hall, reed,
    rotary encoder, analog voltage source.
4.4 `embedlab-instruments`: SignalRecorder, decoders (UART/SPI/I2C/CAN/pulse width), measurements
    (freq/duty/Vpp/Vavg/Vrms/rise), CSV+SVG graph export, sweep generator, timing-diagram model.
4.5 App: Logic analyzer, Oscilloscope, Serial Monitor (baud mismatch garbles), Serial Plotter, Plots (XY),
    Graphs tab (edit/export/add to record), Instruments tab (channel setup, sweep, event timeline, timing diagrams).
4.6 Tests (timer/PWM/ADC/UART frame bits), mvn clean verify, commit "Phase 4 complete".

### Later phases
- Phase 4: instruments & graphs (logic analyzer, scope, serial monitor/plotter, plots, sweep, timing diagrams,
  exports), ADC/DAC/PWM/UART peripherals in VMCU, sensors (LDR, NTC, LM35, HC-SR04, PIR, IR, Hall, reed, encoder,
  analog source), Graphs tab, event timeline.
- Phase 5: 8051 + RV32I assemblers/simulators/boards, ISA UI, pipeline view, Compare Runs.
- Phase 6: SPI/I2C/CAN/DMA/WDT, I2C/SPI devices, LCD/OLED, motors/servo/stepper, relays, wireless link, structs done.
- Phase 7: content completion, architecture explorer, comparison tables, calculators, case studies, RTOS visualizer.
- Phase 8: assessment, mock exam, viva, dashboard, tour, How-do-I help, scaling, jpackage, README.

## Known issues / limitations
- Analog parts are DC/backward-Euler only (labelled). Board code timing is approximate (cycle-cost model).
- Code editor assembly highlighting is basic until Phase 5.
