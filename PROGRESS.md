# EmbedLab Studio — build progress

Resume rule: read this file and `git log` first; continue from "v2.0 — In progress / Next". Never redo finished work.
Build: `mvn clean verify` (portable JDK 21 + Maven in `~/.embedlab-tools`, `source ~/.embedlab-tools/env.sh`).
UI check: `mvn -q -Pui-check -pl embedlab-app -am package -DskipTests -Dui.script="...;shot:name.png;exit"` → `target/screenshots/`.
Task spec for v2.0: `EmbedLab_v2_Claude_Code_Prompt.md` (repo root). References: `docs/reference/25CS211_Embedded_Systems_Lab_Manual.pdf`
(source of truth, 30 pages, 15 experiments) and `docs/reference/Practicum_Manual_Reference.pdf` (OBCFC record layout, 6 pages).

# v2.0 — refocus on 25CS211, OBCFC record export, new UI/UX

## Phase plan (order fixed by the spec)
| # | Phase | Status |
|---|---|---|
| 1 | Design system (Paper/Graphite theme tokens, IBM Plex, Feather icons) + new shell (icon rail, status bar, toasts, command palette) | done |
| 2 | Removals (8051, RV32I, VMCU board, Compare Runs, CPU/Pipeline, old course/explorer/banks/parts/calculators/RTOS/examples) + `.embl` migration | done |
| 3 | ESP32 DevKit + Arduino Uno boards, C/C++ subset extensions, Static/Dynamic programs + Compare view | done |
| 4 | Components (soil sensor, IRLZ44N, 1N4007, pump, TMP36/LM35, BMP280/SHT31, vibration, pulse gen…) + Reset/Power cycle + NVS | done |
| 5 | Simulated Wi-Fi AP + MQTT broker + MQTT panel | done |
| 6 | ARM7TDMI core + GNU assembler + exceptions + LPC2148 (register-level C, VIC, EINT0) + ARM UI | done |
| 7 | VHDL subset simulator + testbench + waveform viewer/VCD + FPGA board co-simulation | done |
| 8 | TinyML: TFLite inspector (flatbuffer reader), model_data.h export, Mini quantizer, Colab reference | done |
| 9 | Lab Manual guides (Modules I–V, Exp 1–15), Check my circuit, course content, progress per experiment | done |
| 10 | Practicum record PDF (OBCFC layout, PDFBox, Tinos) + DOCX, Record tab with live preview, golden images | done |
| 11 | Real-tool export (Wokwi sketch.ino + diagram.json, .s, .vhd + VCD, model_data.h) | done |
| 12 | Accuracy tests for all 30 programs, screenshot review in both themes, release 2.0.0 (tag, CI installers, local .msi) | done |

## v2.0 decisions (made without asking)
- Reference files: renamed to the names the spec expects. Only a PDF of the practicum reference exists (no .docx);
  `Practicum_Manual_Reference.pdf` is used as the exact layout source (A4, double page border, Times-like serif,
  header/footer texts, light-blue table headers, Roman-numeral sections, dotted lines for empty student sections).
- Removing code = `git rm` of tracked files only (recoverable from git history, as the spec says). Untracked files are
  never deleted. The two stray copies of the prompt in `embedlab-assess/` and `embedlab-core/` are left untouched and
  not committed.
- Theme: AtlantaFX stays as the control skin, but every AtlantaFX colour token is remapped in ONE theme file
  (`theme.css`) to the Paper (light) / Graphite (dark) palettes; `app.css` only uses `-el-*` tokens.
- Icons: Ikonli has no Tabler or Lucide pack; the **Feather** pack (Lucide is the Feather fork, same 24 px grid and
  2 px stroke) is used everywhere (`ikonli-feather-pack` 12.3.1).
- Fonts: IBM Plex Sans (Regular/Medium/SemiBold/Italic) + IBM Plex Mono (Regular/Medium/SemiBold) for the UI (OFL);
  Tinos (Regular/Bold/Italic/BoldItalic, OFL, metric-compatible with Times New Roman) for the record PDF.
- Reference PDFs and the prompt file are git-ignored (university documents are not redistributed in the public repo).
- Focus rings use `:focus-visible` (keyboard only), so mouse users do not see rings on clicked buttons.
- UI checks must `clean` the app module first: the IDE's background Java compiler writes broken classes into
  target/classes. Helper scripts for local edits live in ~/.embedlab-tools/helpers (never in the repo).
- Arduino `round()` rounds halves away from zero (round(-127.5) = -128); Exp 14 quantize(1.0) = 128 → clamp 127.
- Status bar "problems" counts ERROR console messages since the last reset (simulation time back to 0).
- Capacitor stays in the palette as a general circuit basic (decoupling/RC is part of "build any IoT circuit"),
  although the spec's keep-list does not name it.

## v2.0 — In progress / Next
- Phase 1 done: `theme.css` (all -el-* tokens, AtlantaFX remap; Theme.java parses it for canvas colours),
  `app.css` uses tokens only; `Icons` (Feather), `Toasts`, `StatusBar`, `Version`; MainWindow = menu bar + top bar
  (run/pause/step/reset/power-cycle, speed, time, Ctrl+K, SIMULATED badge) + icon rail + content/dock split + status bar;
  dock bottom/right + divider saved in `AppSettings.panelLayout`; dock hidden on non-practical pages; 150 ms ease-out
  dock animation honouring "reduce motion"; `LabManual`/`Experiment` content model + `content/labmanual/index.json`
  (15 experiments); LabManualView (tree + guide page stub); Home rewritten; 5-step tour; ProgressStore per-experiment
  steps (6 steps); engineering-paper grid; wire tokens + dash styles (SymbolPainter.dash); ThemeContrastTest (AA).
- Phase 2 done: git rm of isa/mcs51, isa/rv32 (+tests), IsaBoard(+Model), examples, RunCapture/PinnedRun/CompareTab,
  CpuPane, PipelineDiagram, PipelineLab, RtosVisualizer(+RtosSim), ExamplePicker, core CAN (CanFrame parked inside
  embedlab-vmcu until that module is replaced in Phase 3), CAN + HC-SR04 decoders, old course modules + 3 architecture
  pages + platforms table, BusParts, servo/L293D/stepper/ULN2003/keypad/radio, LCD/OLED/7-seg/RGB LED, LDR/NTC/PIR/IR/
  Hall/reed/HC-SR04/encoder/analog source; calculators trimmed to ohm, LED, dividers, RC, base resistor, ADC + new
  ledc-duty, temp-sensor (TMP36/LM35), i2c-pullup, esp32-timer. NumericalGenerators for mod1..mod5. New help (17 tasks).
  `Migration` (workspace/io): 1.x files open with a non-blocking notice; removed parts kept as dashed placeholders
  (ERC warning, engine skips them); FORMAT_VERSION = 2; pinned runs detected and reported. MigrationTest.
  New Practical dialog lists only boards present in the registry; each board gets `program` (static),
  `programDynamic` and `active` props.
- Kept on purpose until Phase 3: `embedlab-vmcu` engine, `VmcuBoardModel`, `VmcuBoard` class (not registered), VMCU
  RegistersPane/MemoryPane, SweepRunner's VmcuBoardModel branch — they are replaced by the real-board models.
- Course/Architecture/Assessments views have no content until Phase 9 (module ids fixed: mod1-foundations,
  mod2-interfacing, mod3-processors, mod4-programmable-logic, mod5-ai-integration; topic ids used by calculators and
  numericals: pwm-actuators, realtime-interrupts, memory-nvm, analog-sensors, timers-interrupts, i2c-bus, mqtt-iot,
  arm-instructions, arm-addressing, arm-modes-exceptions, lpc2148-gpio, fpga-mcu-codesign, signal-preprocessing,
  quantization, edge-inference). Content tests are relaxed until then (ArchitectureContentTest, ContentIntegrityTest).
- Next: Phase 3 (ESP32/Uno boards, language support, Static/Dynamic + Compare). packaging/test/sample.embl is a 1.x
  VMCU file — replace it with a v2 ESP32 practical in Phase 3 (CI installer smoke test opens it).

### Phase 3 — done
- `embedlab-vmcu` → `embedlab-mcu` (McuCore, MemoryMap, Irq, AbstractMcu, BoardProfile, ArduinoMcu, I2cMaster); clang
  Target/Targets/CostModel; ArduinoHal + CommonLib; parser/sema extensions; ManualProgramsTest (16, MCU level).
- Workspace: ArduinoBoard (ESP32_DEVKIT / ARDUINO_UNO; props program, programDynamic, active), ArduinoBoardModel,
  ProgrammableModel, CompareRunner; Bench test harness (net labels or wires); BoardsAcceptanceTest (Exp 5 ESP32 master
  + Uno slave over I2C with ACK 0 and zone LEDs, NACK without slave, Exp 2 button interrupt, Exp 1 PWM on a pin);
  test writes target/test-practicals/v2-sample.embl, copied to embedlab-app/packaging/test/sample.embl.
- App: CodeTab Static/Dynamic segmented toggle + Compare (CompareView window, both runs headless on a copy of the
  circuit with the stimulus), build per board target, PinsPane in the "Pins / Registers" dock tab, MemoryPane on McuCore,
  syntax highlighting for cpp / c (LPC registers) / arm-asm / vhdl / python, Boards first in the palette.
- Scheduling decisions: a CPU waiting in delay()/empty loop() reports idleUntil so the board's nextEvent is the wait end
  or next peripheral event (other boards are not held in 500 ns lock-step); an input edge that makes an interrupt
  pending wakes it (pin listener with pin -2); a woken board first advances its clock to the circuit time; ISRs run
  with idleUntil = -1. Arduino core overheads modelled: loop() wrapper ≈ 1 µs (ESP32 240 cycles, Uno 30),
  Serial.available() ≈ 0.6 µs on the ESP32 (mutex) — needed for realistic polling loops and interpreter speed.
- Decisions: ESP32 analogWrite = LEDC 1 kHz 8-bit (value/256 high); Uno analogWrite 490/980 Hz, 0 and 255 steady,
  non-PWM pins → HIGH/LOW with a warning; ESP32 internal I2C pull-ups are NOT modelled (too weak for 100 kHz: a bus
  without external pull-ups floats and NACKs); Uno Wire.begin() pull-ups ≈ 35 kΩ to 5 V are modelled; Uno uses 32-bit
  int (documented on its datasheet card); Serial without begin(): ESP32 still prints at 115200 with a warning (boot
  loader set it up), Uno prints nothing; Wire.onRequest is not simulated (not used by the manual).
- Deferred to Phase 4: ERC rules (input-only pin used as output, missing I2C pull-ups, Uno + ESP32 bus level shifter),
  Preferences/NVS, Reset/Power cycle. Phase 9: progress steps Static run / Dynamic run.

### Phase 4 — done
- circuit: `parts/LabParts` (SOIL_MOISTURE, TMP36, MOSFET_N, NPN, DC_PUMP, SWITCH_ARRAY4, LED_BANK4, BATTERY, VIBRATION,
  PULSE_GEN, BMP280, SHT31); 1N4007 = default of the existing DIODE; categories "Actuators", "Outputs" (buzzer).
  `erc/LabRules`: I2C line (sensor SDA/SCL or ≥ 2 board I2C pins) without a resistor to a supply net; ESP32 GPIO and
  Uno pin on one net (I2C variant mentions the Uno's 5 V Wire pull-ups + level shifter); GPIO34/35/36/39 net reaching
  an LED anode / MOSFET gate / NPN base / buzzer / relay (directly or via one resistor); DC_MOTOR/DC_PUMP whose − pin
  is on a MOSFET drain / NPN collector without a diode K→+, A→−.
- mcu: `Nvs` (namespaces → typed entries, write counters, version; plain fields so Gson stores it); ArduinoMcu.nvs();
  millis()/micros() count from the boot cycle (reset restarts them).
- clang: `hal/PreferencesLib` (ESP32 only), flash write ≈ 2 ms idle, unchanged values not rewritten; ESP32
  `Wire.begin(sda, scl[, freq])` (non-default pins → warning, routed to 21/22).
- workspace: `Practical.nvs` (per board id) + `Practical.experimentId` (filled in Phase 9); `sim/NvsStore` service;
  ArduinoBoardModel.softReset(now) / powerCycle(now, offNs) (unpowered: supply pins 1 MΩ, GPIOs float, status
  "Power off", wakes at power-on and restarts with RAM cleared, NVS kept).
- app: top bar Run · Pause · Step · **Stop** | **Reset** · **Power cycle** (Reset/Power cycle enabled while simulating);
  Simulation menu Stop (Ctrl+F5) / Reset Boards (EN) / Power Cycle; editing the circuit stops the simulation; NVS dock
  tab (NvsPane: board chooser, table, Erase NVS, endurance note); NVS writes mark the practical dirty.
- Tests: LabPartsTest (soil, TMP36, MOSFET, NPN, battery, pulse count, vibration, BMP280 compensation round trip,
  ERC pull-up + flyback), LabSensorsTest (ESP32 reads BMP280 id 0x58 and SHT31 30.0 °C / 65.0 % over Wire, NACK 2 for
  an absent address, no pull-ups → ERC + failed read, ESP32+Uno level-shifter warning, input-only pin warning,
  MOSFET pump with back-EMF coast-down), NvsPowerCycleTest (Exp 3 dynamic: value saved with the button survives the
  power cycle and the .embl file; RAM restarts on soft reset).

### Phase 5 — done
- mcu: `net/VirtualNetwork` (one per run, SimEnvironment service): Wi-Fi timings (join 1.2 s, wrong password fails at 3 s),
  broker sessions (same client id takes over), + / # filters, retained messages, per-client queues delivered in
  mqtt.loop(), log (WIFI, CONNECT, DISCONNECT, SUBSCRIBE, PUBLISH, DELIVER, LINK; capped 5000), Drop link
  (setLinkUp(false) closes all sessions; connect() blocks 3 s and fails with state −4). ArduinoMcu.network(),
  wifiStatus/mqttStatus readouts on the board.
- clang: `hal/NetLib` (ESP32 only): WiFi begin/status/mode/disconnect/isConnected/RSSI/localIP/SSID, WiFiClient,
  PubSubClient setServer/setCallback/connect/connected/state/publish(+retained)/subscribe/unsubscribe/loop/disconnect/
  setBufferSize/setKeepAlive; WL_* / MQTT_* constants in WiFi.h / PubSubClient.h; Uno: WiFi.h, PubSubClient.h,
  Preferences.h → #error with an explanation. Runtime.callWith (byte[] args copied to the stack, passed as pointers)
  and Runtime.scratch() (64-byte library string buffer in the guard band above the globals). Sema accepts
  setCallback(void f(char*, byte*, unsigned int)).
- workspace: Practical.network.rejectPassword; board model attaches the network after every reset.
- app: MQTT dock tab (MqttPane: status line, reject-password checkbox, Drop link toggle, topic tree, log table,
  publish box with Retain).
- Tests: MqttTest (Exp 6 dynamic: publishes at 1.54/4.54/7.54 s with bat_adc 2296 for 1.85 V, link LED, drop link →
  LED off, no publishes, reconnect after restore; wrong password; callback gets panel command through fleet/+/cmd;
  topic filter matching). Writes target/test-practicals/exp6-mqtt.embl (used for the UI check).

### Phase 6 — done
- mcu: `lpc/Lpc2148Mcu` (60 MHz; MAP flash 0/512K, SRAM 0x40000000/32K; PINSEL0/1/2, IOPIN/IOSET/IODIR/IOCLR 0 and 1,
  EXTINT (W1C, level flags re-assert while held)/EXTMODE/EXTPOLAR, EINT0 on P0.16 (PINSEL1=01) or P0.1 (PINSEL0=11),
  VIC with 16 vectored slots + default vector, in-service stack popped by writing VICVectAddr (warning if a handler
  never acknowledges), U0THR → serial; other APB writes warn; `header()` generates lpc214x.h; REGISTERS docs;
  autoVectorEint0(); handler names by function address).
- isa (now depends on mcu): `arm/ArmCore` (ARMv4T ARM state, banks, exceptions, cycle counts, B . = IDLE, return
  sentinel 0xFFFFFFF0, aborts stop with a message unless the program has its own table), `arm/ArmAssembler` (two
  passes, Options(autoVectorTable): table at 0x00–0x1C, code from 0x40; MUL/MLA Rd=Rm → Rm/Rs swapped with a note),
  `arm/ArmDisassembler`, `arm/ArmHarness` (load + call label with R0–R3/memory, before/after, trace).
- clang: `Targets.lpc2148()` (lpc214x.h, C rules, any IRQ handler name, CostModel.ARM7), `hal/Lpc2148Hal` (C library,
  printf → UART0, Arduino calls rejected with a hint), function addresses (`Program.functionAddresses()`, flash 0x1000 +
  0x40·n; `(unsigned)handler` casts), VIC dispatch by name (plain functions run with a warning), `Interpreter.mainReturned()`.
- workspace: `Lpc2148Board` (LPC2148: P0.0–P0.31 w/o P0.24, P1.16–P1.31; ARM7_CORE: P0.10 bench pin; on-board EINT0
  button with 10 kΩ pull-up on P0.16; props autoVectors, entry, args, memInit), `Lpc2148BoardModel` (.s → core, .c →
  interpreter; asm breakpoints by line, step = one instruction, pause), `ArmInlineAsm` (GCC operands → R0…, assembled
  and executed on an ARM core over board memory, cycles added).
- app: ArmPane in Pins / Registers (registers + changed highlight, CPSR bit strip, banked view, counters, LPC registers),
  Code tab ARM menu (Listing, Call routine…, Export for arm-none-eabi-as), asm Debuggable, Memory view starts at
  0x40000100 for assembly, CSS .changed-row / .psr-bit.
- Tests: ArmManualTest (Exp 7 R4=76/R5=0/N0 Z1 C1 V0, Exp 8 offsets + R0/R1 += 4N, Exp 9 CPSR 0x10→0x13 (0x93)→0x10,
  SPSR_svc 0x10, R0 0x55→0x56, gas-identical encodings, flags, errors, disassembler), ArmBoardsTest (Exp 7 dynamic
  inline MLA → "Filtered MAC Output: 125", call label on the board, Exp 8 with input memory, Exp 9 static on the
  board, Exp 9 dynamic IRQ count with the EINT0 button, Exp 11 chaser order + switch→LED map), ArmExportTest.

### Phase 7 — done (groundwork was committed with Phase 6)
- New module `embedlab-hdl`: VhdlLexer/VhdlParser/VhdlAst (subset of §8), VType/Value/Logic (IEEE 1164 9-value
  tables), VhdlSim (elaboration with teaching errors: out-port read, two drivers, width/type mismatch, unknown
  packages; delta-cycle kernel, 1000-delta loop guard), Waveform (+ VCD), VhdlTestbench (clocks + stimulus table, VHDL
  testbench generation). VhdlManualTest: Exp 10 decoder table, FSM R→G→Y→R with async reset, Exp 12 wrap 15→0 / ovf.
- workspace: FpgaBoard (FPGA_BOARD: CLK 1 Hz…50 MHz, SW0–SW3, LED0–LED7, IO0–IO15; automatic or explicit pin map),
  FpgaBoardModel. FpgaBoardsTest: Exp 10 lamps on the board, Exp 12 ESP32 reads the FPGA count (5; 15 + ovf; wrap 0),
  VHDL errors reach the Problems list.
- app: Code tab VHDL menu — VhdlTools.testbench (inputs with start values / clock generators, stimulus table, run
  until, waveform view, VCD export, ".vhd + testbench" export to a folder), VhdlTools.boardWaveforms (live, follows the
  running FPGA board); WaveformCanvas (rows, bus boxes, time axis, Ctrl+wheel zoom, cursors A/B with Δt and values).
- VhdlTestbenchTest (FSM driven by a 20 ns clock + table; generated GHDL testbench). FpgaBoardsTest writes
  target/test-practicals/exp12-fpga.embl for the UI check.

### Phase 8 — done
- core `tinyml`: TfliteModel (hand-written FlatBuffer reader following schema.fbs v3 field ids — Model, OperatorCode
  (max(deprecated, builtin) code), SubGraph, Tensor, QuantizationParameters, Operator, Buffer; "TFL3" check; damaged
  offsets → clear error; weight vs structure bytes, activation bytes, fully-int8 flag), BuiltinOps (names 0…126),
  ModelDataExport (xxd -i layout, alignas(16)/aligned(16), g_model + g_model_len), MiniQuantizer (Keras-default
  training, TFLite-style PTQ, integer-only inference, quantizeInput half-away rounding + clamp).
- Decision: Java classes are hand-written from schema.fbs instead of flatc-generated (no code generator in the build);
  only the tables the inspector needs are read.
- app: tools/TinyMlTools (Tools menu): inspector + model_data.h export, Mini quantizer (banner "TEACHING TOOL — NOT
  TensorFlow"), Colab tab (script + download lines, Copy, Open Google Colab via HostServices).
- Tests: TinyMlTest (reader on a FlatBuffer built in the test per the schema layout, op codes, rejection of non-TFLite
  files, header format, quantizer bytes 32 + 40 = 72, int8 agreement ≥ 90 %, softmax 1/256 −128, quantize ±1.0),
  ModuleVTest (Exp 13 static corrected vector, Exp 13 RMS rises with shaking, Exp 14 [127, −128], Exp 15 static alarm
  at frame 5 only, Exp 15 dynamic latch after 3 windows, stays latched, ACK resets).

### Phase 9 — done
- content: labmanual/expNN.json × 15 (description = manual text, figureCaption, components with part types,
  connections with via "R", staticCode/dynamicCode {title, language, fileName, board}, expected outcomes = manual text,
  troubleshooting, 10 viva each, notes, topics); labmanual/code/*.{ino,c,s,vhd,py} = the manual's code (PDF line wraps
  rejoined: Exp 4 "CS-01", Exp 6 "millis() / 1000"; Exp 5 slave split into exp05_slave.ino); LabManual loads code by
  fileName; Experiment.Connection.via, Code.board. Course: modules m1-foundations … m5-ai-integration (module.json +
  topics.md bundles, 18 topics). Exp 13 expectedStatic shows the corrected vector.
- workspace: check/CircuitChecker (parts by type/count; endpoints BOARD.pin, TYPE.pin, GND/3V3/5V/VSUPPLY; any
  instance of a type; via-R through any resistor/potentiometer; rails must be reached through another part; plain-words
  findings).
- app: GuidePage (full guide, progress chips, viva TitledPanes, theory links), ReferenceDiagram (canvas redraw),
  GuideActions (blankFor/newPractical with experimentId, copyIntoPractical → put() renames the file when the language
  changes and replaces untouched templates, flushes editors first, rebuilds the practical view; checkCircuit window;
  progress PRACTICAL_BUILT / CIRCUIT_CHECKED), SimulationController records STATIC_RUN / DYNAMIC_RUN, MainWindow
  refreshPractical / WorkspaceView.reload, script hooks guide/guidescroll/guidenew/guidecheck.
- Tests: LabManualContentTest (15 complete guides, pins and part types exist, course topics resolve, correction notes,
  every program builds for its board: Arduino C++, LPC2148 C, ARM asm, VHDL), CircuitCheckerTest, GuideActionsTest.
- Logs: build logs now go to target/logs/ (*.log gitignored).

### Phase 10 — done
- workspace: model/PracticumRecord (Practical.practicum; I–XIX fields, resources used, observation table, rubrics),
  record/RecordDocument (blocks: Title, Heading, Para, ListBlock, Table with spans/section rows, Image, Listing, Dotted,
  Note, SubHeading, EndMarker; build() from Practical + Meta), RecordPdfWriter (PDFBox; Tinos ×4 + Plex Mono embedded;
  A4, borders at 22/25.5 pt, header/footer 9.5 pt, body 11.5/14.6 justified, hints 7.5 pt italic, header shading
  #DCE6F2, per-column alignment, repeated table headers, glyph fallback, watermark, 2nd pass "Page X of N"),
  RecordDocxWriter (hand-written OOXML: pgBorders double, header/footer with PAGE/NUMPAGES fields, gridSpan/vMerge,
  tblHeader rows, inline PNG, Courier New listings, dot-leader lines). SerialHub transcripts (16 KB).
  AppSettings recordHeaderLeft/Right, recordFooterLeft, recordWatermark, recordFilePrefix.
- Decision: DOCX written as plain WordprocessingML instead of Apache POI (no 15 MB dependency, same structure).
- Decision: the manual lists only CO numbers; CO statements, competency per module and ADOs are drafts in
  app/record/RecordDrafts (editable; students paste the course structure wording).
- content: record drafts (significance, 3 skills with PDO/CDO, PrO, theory, safety, procedure, 2 HOT questions,
  references) for all 15 guides; rubric defaults 6/5/4/3 + 3/2/3/2/1/1.
- app: RecordTab rewritten (form for every section, live preview via PDFRenderer, Export PDF/Word, capture Serial,
  RECORD_EXPORTED progress), RecordDrafts.fill on "New practical for this experiment", Settings → Practicum record.
- Tests: RecordPdfTest (structure strings, Page 1/N of N, DOCX parts well-formed + content, golden page-1 image
  src/test/resources/golden/record-page1.png, 40 dpi grey, < 3 % mean difference; regenerate with
  -Dgolden.update=true), RecordDraftsTest (all 15 experiments draft and export; file names).

### Phase 11 — done
- workspace: export/WokwiExport (ESP32 → wokwi-esp32-devkit-v1 with D/VP/VN/TX0/RX0/GND.1 pin names, Uno →
  wokwi-arduino-uno, LED/resistor/pushbutton/potentiometer/buzzer/DIP switch mapped; SOIL_MOISTURE/TMP36/LM35/VIBRATION
  → potentiometer; others listed with advice; nets → chained connections, GROUND/VCC symbols → board GND.1/3V3/5V;
  Serial Monitor wiring; libraries.txt for PubSubClient; README with Wokwi-GUEST hint and other boards' programs).
- app: code/RealToolExport (bundle() + File menu "Export for Real Tools (Wokwi, GNU ARM, GHDL)…": wokwi/, arm/*.s via
  ArmTools.exportSource (+ .c for LPC2148 C), vhdl/<entity>.vhd + tb_<entity>.vhd + <entity>.vcd from a default
  testbench), summary dialog.
- Tests: WokwiExportTest (Exp 2 mapping and wiring, substitutions/unsupported/libraries/README),
  RealToolExportTest (ESP32, ARM .s re-assembles without the aid, FPGA .vhd/tb/VCD).

### Phase 10 follow-up — Karunya watermark and reference page setup (2026-12-24)
- workspace: record/RecordPage — page setup measured from the reference (A4; margins 1.83/1.62/2.25/1.50 cm; header
  0.96 cm; footer 1.29 cm; text box x 70.9–541.4 pt via 0.25/0.40 cm paragraph indents; double 0.5 pt black border with
  its outer edge 24 pt from the page edge; watermark box 5581611 × 5383423 EMU at 1039615 EMU from the left, centred
  vertically). Bundled resource com/embedlab/record/karunya_watermark.jpeg (= docs/reference/karunya_watermark.jpeg,
  bytes unchanged; drawn without any opacity change, first, so it is behind everything).
- RecordPdfWriter: body/title/headings 11 pt with 12.65 pt leading (the reference's sizes), header/footer 8 pt at the
  reference baselines, heading text on a 0.5 in tab, border as 0.48 pt line / gap / line as Word draws it.
- RecordDocxWriter: pgMar/pgBorders from RecordPage, watermark as wp:anchor behindDoc="1" in header1.xml
  (posOffset 1039615 from the page, wp:align center, wrapNone) with header1.xml.rels and media/watermark.jpeg, default
  paragraph indents, table cells without them. Checked in Word 365: margins, distances and the shape (left 81.85 pt,
  439.5 × 423.9 pt, centred, behind text) read back exactly.
- AppSettings.recordWatermarkOff + recordWatermarkBytes() (built-in default, custom file, or none); Settings buttons
  Choose image… / Use the Karunya watermark / Remove.
- Tests: RecordFrameTest (frame-only renders — watermark and border, no text/rules — of record page 1 and reference
  page 1 at 144 dpi: best alignment shift 0 px for all four borders and horizontally for the watermark; exact
  placement asserted from the PDF operators on every page). The reference PDF stays out of git, so its frame is
  committed as src/test/resources/golden/reference-frame-page1.png (rewritten with -Dgolden.update=true when
  docs/reference has the PDF). RecordPdfTest: DOCX page setup, border, anchor attributes, image bytes; watermark removal.
- Note: Word's own PDF of the reference pads the logo to 300 × 273 px and centres the padded image, so there the visible
  logo is 0.8 pt above true centre; the record follows the document's "centred on the page" (the test allows that 0.8 pt).

### Phase 12 — done (2026-12-24)
- workspace: sim/ManualAccuracyTest — one test per experiment runs both shipped programs, read straight from
  embedlab-content/src/main/resources/content/labmanual/code (not test copies), in student-style circuits on Bench, and
  checks spec §14: Exp 1 PWM 191/256 on 5 s / off 5 s and map() against the printed ADC at 100/60/20/0 % moisture (pin
  duty matches); Exp 2 ISR preempts delay() (IRQ count 1 within 1 ms) and latency ≈ 0.5 s when pressed mid-delay; Exp 3
  RAM restarts at 100 after power cycle, NVS value restored; Exp 4 static JSON at 1 Hz, dynamic 1 Hz timer frames, TMP36
  5 °C no alert / 8.6 °C alert / 7 °C clears; Exp 5 static zone patterns 10/01/11/00 on D8/D9, dynamic ACK 0 + LEDs,
  NACK 2 without slave; Exp 6 static every 2 s, dynamic publish every 3 s + reconnect; Exp 7 R4 76, R5 0, N0 Z1 C1 V0,
  dynamic 125; Exp 8 offsets keep R0/R1, post-index +4N for N = 4 and 7; Exp 9 SPSR_svc 0x10, R0 0x56, back in USR,
  each EINT0 press increments the count (level-sensitive: several IRQs per press, none after release); Exp 10 decoder
  truth table + FSM R→G→Y→R + reset; Exp 11 chaser + each switch lights only its LED; Exp 12 5/14/15/16 pulses (ovf only
  at 15, wrap to 0); Exp 13 corrected vector + RMS; Exp 14 Mini quantizer mirrors the .py (epochs parsed from it) +
  127/−128; Exp 15 frame 5 only + latch/ACK. everyShippedProgramIsCovered fails if a program file has no check.
  The older per-module tests (clang ManualProgramsTest, isa ArmManualTest, …) stay; their copies were verified verbatim
  except formatting.
- Screenshot review (all pages, Paper + Graphite, target/screenshots/p12-*): two issues found and fixed —
  (1) Architecture Explorer was empty (Phase 2 removed vmcu/mcs51/rv32i, nothing replaced them): new content/architecture
  esp32.json, uno.json, lpc2148.json, fpga.json (datasheet facts; addresses agree with the simulators and the manual's
  programs) with 3–5 data flows each from the manual's programs; ArchitectureContentTest re-enabled for them (no
  overlaps, links/flow blocks/topics resolve, key facts); (2) MarkdownHtml (course pages) and GraphCanvas still used 1.x
  GitHub colours — now read the Paper/Graphite tokens (Theme.c / Theme.token).
- Release 2.0.0: version in all POMs + app.version, CI installer names, RELEASE_NOTES (What's new / Removed / upgrade),
  README rewritten for 2.0 (screenshots in both themes in docs/screenshots — curated copies of UI-check shots, taken with a
  fresh debug home and the Serial Monitor open so no local paths show; the check outputs themselves stay in target/).
- verify-p12: BUILD SUCCESS, 195 tests.

### CI reliability (2026-12-24, before tagging v2.0.0)
- Runs #22–#26, #29, #30, #32 and #33 failed after exactly 15 min; #27, #28, #31 passed in ~6 min. Cause (from the
  jobs API and check-run annotations, target/tools/Ci.java): in every failed run one or more macOS jobs (test or
  installer, arm64 or Intel) never got a runner — runner_name empty, no steps — and GitHub abandoned it at 15:00 with
  "The job was not acquired by Runner of type hosted even after multiple attempts" (+ notice "Due to capacity
  constraints, jobs targeting macOS arm64 runners may experience longer queue times"). No step of ours hung: every job
  that got a runner finished in 1–4 min.
- Fix: build.yml now has one job per platform (JavaFX check, tests, UI screenshots, installer build, install/launch/
  uninstall check), so a push needs 2 macOS runners instead of 4; job timeout 30 min (was 40/45), step timeouts 2–15
  min. New retry-capacity.yml (workflow_run on build, completed + failure, run_attempt < 3): re-runs the failed jobs
  (and dependants, e.g. the Release) only if every failed job carries the "not acquired by Runner" annotation.

- Verified: build #34 (62680c9) green on all four platforms, jobs 1m44s–6m03s. Tag v2.0.0 (run #35): attempt 1 lost the
  Apple Silicon job to a capacity cancellation, retry-capacity.yml re-ran it, attempt 2 green and the Release job
  published v2.0.0. #33 (Phase 12 commit, same code) stays red — its only failure is that capacity cancellation and a
  re-run needs a token this PC does not have.

### Release 2.0.0 — done 2026-12-25
- https://github.com/sankarshan3108-fsd/embedlab-studio/releases/tag/v2.0.0 with EmbedLab-Studio-2.0.0-Windows-x64.msi,
  -macOS-AppleSilicon-arm64.dmg, -macOS-Intel-x64.dmg and embedlab-studio_2.0.0-1_amd64.deb; notes = RELEASE_NOTES.md.
- Local .msi: dist/EmbedLab-Studio-2.0.0-Windows-x64.msi (jpackage + WiX 3.14 on this PC; same size as the CI one).
  Checked without installing (this PC has 1.0.0 installed for real): ProductVersion 2.0.0, UpgradeCode
  {B2B1D20F-…-35CB6EA68029} (replaces 1.x), administrative extract into target/msi-extract OK. Two launches of the
  extracted exe were not sandboxed (the jpackage launcher ignores JDK_JAVA_OPTIONS) and wrote to the real
  ~/.embedlab: progress.json restored from a backup except one "guide viewed Exp 1" tick; settings.json rewritten in the
  2.0 format with the same values. Install/launch/uninstall is covered by CI.

## v2.0 known issues
- CI: the "macOS Apple Silicon (arm64)" test job of the Phase 2 and Phase 4 runs was cancelled after 15 min without
  ever getting a runner (GitHub capacity; no step ran). It passed for Phase 3, and the Apple Silicon installer job
  (same macos-15 image: build, install, launch, open a .embl) passed every time.

---

# v1.x history (kept for reference; superseded by v2.0)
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
- **Phase 6 — Buses, devices, actuators** (commit "Phase 6 complete"): VMCU SPI0, I2C0, CAN0 (bit level: stuffing,
  CRC, arbitration, ACK, filter), 2-channel DMA, independent watchdog + software reset (board restarts the program,
  SYS_RSTCAUSE); C library objects (instance methods); Arduino-style libraries SPI, Wire, CAN, wdt_*, LiquidCrystal,
  Servo, Stepper, SSD1306, tone/noTone; parts 24C02, TMP102, DS1307, PCF8574, 74HC595, MCP3008, CAN transceiver,
  HD44780 16×2 LCD, SSD1306 OLED, 7-segment (1 and 4 digits, persistence of vision), RGB LED, buzzer, servo, DC motor,
  L293D, 28BYJ-48 stepper, ULN2003, relay (+ ERC flyback-diode rule), 4×4 keypad, serial radio pair; CAN decoder in
  the logic analyzer. Samples: `phase6-buses.embl`, `phase6-devices.embl` in `embedlab-workspace/target/test-practicals`.
- **Phase 7 — Course, explorer, tools, examples, macOS** (commit "Phase 7 complete"): content for all 11 modules
  (58 topics; formula sheet, common mistakes, exam technique, lab records, debugging …); Architecture Explorer (VMCU,
  8051, RV32I block diagrams with clickable blocks, step-by-step data flow, RV32I pipeline lab on the real simulator);
  6 sortable comparison tables embedded in topics; Calculator Toolbox (19 calculators, `core/calc/Calculators`);
  7 example practicals (`workspace/examples/Examples`, each run in ExamplesTest, ERC-clean); RTOS Scheduler Visualizer
  (`core/rtos/RtosSim`: RM, fixed priority, EDF, plain mutex vs priority inheritance, RTA with blocking);
  macOS support (JavaFX platform profiles) and GitHub Actions CI on four platforms.
- **Phase 8 — Assessments, help, installers** (commit "Phase 8 complete"): `embedlab-assess` question bank (290 topic MCQs +
  seeded numerical generators computed with `Formulas`; unit-aware answer checking incl. 4k7, FC18H, 0.13 s), module
  tests (10 questions, 1.5 min per mark), 60-minute mock exam over all modules with grade band and per-module score,
  viva deck with self-rating; app Assessments view (timer, navigator, review with explanations), Progress dashboard
  (cards, per-module bars, weak topics, recent activity, export/import), onboarding tour (first start, popup card),
  Help → How do I… (19 searchable tasks with "Take me there", content/help/howto.json), View → Go To with
  Ctrl/⌘+digit, accessible names on the sidebar, sidebar width in em so it scales; app icon (generated in Java) and
  packaging/ (icon.ico, icon.icns, icon.png, .embl association); CI installer jobs (.msi on windows-2022, .deb,
  .dmg on macos-15 and macos-15-intel) that also start the packaged app image as a smoke test.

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

- Phase 6 substitutions: PCF8574 instead of MCP23017 (simpler, and it is the chip on LCD I2C backpacks); TMP102
  instead of a BMP280 (real register map, no undocumented calibration maths); no MAX7219 (74HC595 + 7-segment cover
  the same lesson). HD44780 and ULN2003 inputs are TTL-compatible (3.3 V logic drives them), other ICs use CMOS
  thresholds. Stepper model works on the electrical angle, so a wrong coil order really fails to turn. The serial
  radio is a documented abstraction (no RF physics). The OLED font is the classic 5×7 font.
- Phase 7: ADC formulas everywhere use Vref / 2ⁿ and ⌊Vin/LSB⌋ (as the VMCU does); the VMCU UART divisor is
  BAUD = f_clk / (16·baud) − 1. Architecture diagrams and comparison tables are JSON content (`content/architecture`,
  `content/tables`), embedded in topics with `<!-- table:id -->`; facts are taken from the simulators and checked by
  ArchitectureContentTest. The RV32I pipeline lab runs the real Rv32Machine; PipeRecord fetch cycles no longer include the
  4 fill cycles (first instruction fetched at c0, then one per cycle). Calculators live in `core/calc/Calculators`
  (no UI code, unit-tested); the toolbox is a non-modal window. The Architecture Explorer hides the bottom dock (Ctrl+J).
- Examples are built in code (net labels, not wires) so they stay correct when parts change; ExamplesTest runs each one
  (traffic light states, LCD temperature, HC-SR04 distance, EEPROM dump, motor reversing, CAN message, 8051 chaser).
  The L293D model now uses the datasheet TTL input levels (V_IH 2.3 V, V_IL 1.5 V) so 3.3 V logic drives it.
- RTOS visualizer: one critical section per task on a named mutex; ticks are abstract units; the RTA blocking term
  includes push-through blocking under inheritance and is "unbounded" without it. The RM utilisation bound is reported
  as inconclusive when tasks share mutexes.
- Phase 8: numericals use 2 marks, MCQs 1; grade bands 85/60/40 %. Module tests get 2 numericals when the module has
  generators (m01, m02, m04, m06, m07, m08, m09). The tour is skipped automatically while a UI-check script runs
  (scripts start it with tool:tour). The mock-exam PDF was left out (results are shown and stored in progress).
  Installers bundle the full JDK runtime (~200 MB installed) for robustness; trimming with jlink is a possible later step.
- macOS: JavaFX natives are chosen by OS/CPU profiles in the parent POM (`javafx.platform` = win, mac, mac-aarch64,
  linux, linux-aarch64; overridable with -D) and the app depends on the classified jars explicitly. Verified locally by
  simulating os.name/os.arch (Mac jars resolve; libglass.dylib is x86_64 resp. arm64) and on real Macs in GitHub
  Actions (`.github/workflows/build.yml`: macOS 15 arm64, macOS 15 Intel, Windows, Linux — detection check, verify, app
  start + screenshots). Debug screenshots capture a tool window when one is open.

## In progress / Next
**All eight phases complete.** Phase 8 finished with `mvn clean verify` green and CI green (build + installers) on macOS arm64,
macOS Intel, Windows and Linux. Possible next steps (not planned yet): PDF of mock-exam results, a smaller jlink
runtime for the installers, code signing / notarisation for macOS and Windows.

### Release 1.1.0 — done 2026-12-11 (CI green on all 4 platforms; release has .msi, .deb, 2× .dmg)
- DC motor rewritten on `parts/DcMotorPhysics` (V = Ra·i + Ke·ω, J·dω/dt = Kt·i − B·ω − (Tc + T_load)·sign ω; Kt = Ke;
  constants from rated V, no-load rpm, no-load current, Ra, τm; half of the no-load friction Coulomb, half viscous;
  semi-implicit integration). New props noload, load, tau. DcMotorTest checks start-up and settled current/speed.
- `ComponentModel.quantities()` + `api/Quantities` (numbers parsed from readouts; motor overrides with signed values + torque).
- DC supply: constant-current mode under 0.2 s = start-up inrush (informational note); ≥ 0.2 s = possible short warning.
  onTime returns true when it raises that warning, because component warnings are only collected during a solve.
- Version 1.1.0 in all POMs (app.version), CI installer names, README, RELEASE_NOTES ("What's new"). Same MSI upgrade
  UUID, so 1.1.0 replaces 1.0.0 on Windows.

### Release 1.0.0 (standalone installers) — done 2026-12-11
- Windows .msi built on this PC with jpackage + portable WiX 3.14.1 (`~/.embedlab-tools/wix314`, added to env.sh):
  name "EmbedLab Studio", vendor "Sankar S", 1.0.0, icon, Start-menu group, desktop shortcut, folder chooser,
  per-user install (no admin), fixed upgrade UUID b2b1d20f-3957-4de7-8c2c-35cb6ea68029 (never change), .embl
  association, bundled runtime. Local test: installed silently, Start/Search app list shows it with the icon,
  double-clicking (ShellExecute) a .embl started the installed app and opened the practical, closed, uninstalled
  cleanly (no files, shortcuts, association or uninstall entry left). Test data went to target/msi-test.
- macOS: open-document Apple events are now caught in Launcher.main (before JavaFX) and queued (OpenFileQueue) until
  the window is ready, so double-clicking a .embl when the app is closed works.
- CI: installers renamed per platform/CPU; each is installed, checked (Start menu / .desktop entry / Info.plist,
  arm64 vs x86_64 launcher, runtime and JavaFX natives, drag-to-Applications .dmg layout), launched (macOS via
  LaunchServices = how Spotlight/Launchpad/Finder start apps) with a .embl and uninstalled. Tag v* → release job
  (gh release create with GITHUB_TOKEN) attaches the four installers and RELEASE_NOTES.md.
- CI fixes on the way: uninstall the MSI by path (the runner registers it outside HKCU); jpackage .dmg window layout
  needs Finder, so CI rebuilds the .dmg with hdiutil (app + /Applications symlink + volume icon); the Linux postinst
  needs a system menu directory (/etc/xdg/menus), present on desktops but not on the bare runner (troubleshooting note
  added to the release notes); installer jobs no longer wait for the test jobs (macOS runner capacity cancellations).
- Local .msi copy: dist/EmbedLab-Studio-1.0.0-Windows-x64.msi (dist/ is git-ignored and survives mvn clean).

### Phase 8 plan (decided)
8.1 Assessments: question banks per module (from the topic quizzes + extra numericals), module tests with timer and
    review, results stored in progress; mock exam (mixed modules, marks, time limit, PDF of the result).
8.2 Viva practice: random viva questions per module, self-rating, "show model answer", weak-topic list.
8.3 Progress dashboard: module completion, quiz scores over time, weak topics, recent practicals.
8.4 Onboarding tour (first start) and Help → How do I… (searchable task help, keyboard shortcuts).
8.5 Accessibility and scaling: UI scale 100–200 %, keyboard navigation of the main views, high-contrast check.
8.6 jpackage installers: packaging/ (icons .ico/.icns/.png, file association for .embl), Windows .msi, Linux .deb,
    macOS .dmg (built in CI on macos-15 and macos-15-intel), README install section.
8.7 Tests, `mvn clean verify`, README, commit "Phase 8 complete", push, CI green.

### Phase 7 plan (decided)
7.1 Content: every module gets 4–8 real topics (markdown 400–900 words with worked examples, key points, formulas,
    quiz 5–8 questions with explanations, viva Q&A, flashcards, "Try it" starter practicals that open in the
    workspace). Accuracy rules: cite datasheet values, no invented numbers; RISC/CISC appears only as ordinary
    computer-organization content, never as a built-in feature. ContentRepositoryTest checks every topic.
7.2 Architecture explorer (sidebar entry): interactive block diagrams of the VMCU, 8051 and RV32I (CPU, buses,
    memories, peripherals) — click a block for its explanation, registers and the related topic; data-flow animation
    of one instruction (fetch/decode/execute; RV32I pipeline stages).
7.3 Comparison tables: 8051 vs RV32I vs VMCU, UART vs SPI vs I2C vs CAN, logic families, memory types — data in JSON,
    rendered as sortable tables inside topics.
7.4 Calculators toolbox (Tools menu + Ctrl+Shift+C): LED resistor, divider, RC, timer reload (8051 + VMCU), baud
    divisor/error, ADC LSB/code, PWM, 555 astable, LM317, power/battery life, resistor colour code — all from
    `core/calc/Formulas` with tests.
7.5 Hardware-design circuits + case studies: ready-made example practicals (traffic light, digital thermometer,
    parking sensor, data logger, motor speed control, CAN node pair) reachable from topics ("Open this example").
7.6 RTOS visualizer: tasks with priorities/periods/execution times, rate-monotonic and EDF schedulers, mutex with
    priority inversion and priority inheritance, Gantt chart, utilisation bound check; in m09 and as a tool.
7.7 Tests, `mvn clean verify`, commit "Phase 7 complete".

### Later phases
- none planned — see the possible next steps above.

## Known issues / limitations
- Two or more programmable boards in one circuit run in fine lock-step: roughly 50–250× slower than real time when
  they talk over fast buses (CAN 500 kbit/s). One board alone is unaffected.
- Analog parts are DC/backward-Euler only (labelled). VMCU C timing is approximate (cycle-cost model); 8051 is
  cycle-exact; RV32I uses a documented pipeline model.
- Right after Run, a board may lead the top-bar time by up to one runner time slice (the display catches up).
- 8051 serial modes 0/2/3 and power-down are not simulated (a warning says so).
