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

## In progress / Next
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
