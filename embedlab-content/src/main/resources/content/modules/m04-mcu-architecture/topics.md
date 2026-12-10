<!-- topic -->
```json
{
  "id": "memory-architecture",
  "title": "Memory: von Neumann vs Harvard, Memory Maps and Memory Types",
  "summary": "Where code, data and peripherals live: Flash, SRAM, EEPROM, memory-mapped registers and the two classic architectures.",
  "tags": ["concept:memory-map", "concept:harvard", "concept:von-neumann", "concept:flash"],
  "objectives": [
    "Compare von Neumann and Harvard architectures.",
    "Read a memory map and say where code, variables, stack and registers are.",
    "Compare Flash, SRAM, EEPROM and ROM.",
    "Explain memory-mapped I/O."
  ],
  "keyPoints": [
    "von Neumann: one memory and one bus for code and data. Harvard: separate code and data buses, so fetch and data access can overlap.",
    "Flash holds the program (non-volatile, erased in blocks); SRAM holds variables and the stack (volatile, fast).",
    "EEPROM is non-volatile and byte-erasable — for settings and calibration.",
    "Peripheral registers appear at fixed addresses: writing to an address talks to hardware.",
    "The 8051 is Harvard (64 KB code + 256 B internal RAM + 64 KB external RAM); the VMCU and RV32I boards are von Neumann-style unified maps."
  ],
  "formulas": [
    {"name": "Address range", "expr": "n address bits → 2ⁿ bytes", "note": "16 bit → 64 KB"}
  ],
  "workedExample": {
    "problem": "On the VMCU, where are: (a) a global int, (b) a string literal, (c) GPIOA_OUT?",
    "solution": "(a) SRAM, from **0x20000000**. (b) Flash, from **0x08000000** (read-only while running). (c) The peripheral region: **0x40010004** (GPIO base 0x40010000 + 4). The Memory dock shows all three."
  },
  "quiz": [
    {"q": "Harvard architecture has…", "options": ["one bus for everything", "separate code and data memories/buses", "no RAM", "only ROM"], "answer": 1, "explain": "Instruction fetch and data access can happen at the same time."},
    {"q": "Variables of a running program are stored in…", "options": ["Flash", "SRAM", "EEPROM", "the ALU"], "answer": 1, "explain": "SRAM is fast read/write but loses its contents without power."},
    {"q": "Settings that must survive power-off but change occasionally go in…", "options": ["SRAM", "registers", "EEPROM", "the stack"], "answer": 2, "explain": "EEPROM is byte-writable non-volatile memory (limited write cycles)."},
    {"q": "16 address lines can address…", "options": ["16 bytes", "256 bytes", "64 KB", "16 MB"], "answer": 2, "explain": "2¹⁶ = 65 536."},
    {"q": "Memory-mapped I/O means…", "options": ["I/O uses special instructions only", "peripheral registers are read/written like memory addresses", "memory is on the I/O pins", "I/O is mapped to disk"], "answer": 1, "explain": "e.g. *(volatile uint32_t*)0x40010004 = 1."}
  ],
  "viva": [
    {"q": "Why is code usually executed from Flash and data kept in SRAM?", "a": "Flash is dense and non-volatile, perfect for the fixed program; it is slow to write and wears out, so changing data goes to SRAM."},
    {"q": "What is in the 8051's SFR space?", "a": "The special function registers at direct addresses 80H–FFH: ports P0–P3, timers, serial port, interrupt control, ACC, B, PSW, SP, DPTR."}
  ]
}
```
## Two architectures

| | von Neumann | Harvard |
|---|---|---|
| Memories | one, shared by code and data | separate code and data |
| Buses | one | two (can work in parallel) |
| Example | classic PCs, ARM Cortex-M's unified address map | 8051, AVR, PIC |

Most modern MCUs are *modified Harvard*: separate buses inside, one unified address map for the programmer.

## Memory types

| Type | Volatile? | Write | Typical use |
|---|---|---|---|
| Flash | no | page/sector erase, ≈ 10 000 cycles | program, constant tables |
| SRAM | yes | any byte, fast | variables, stack, buffers |
| EEPROM | no | byte, ≈ 100 000–1 000 000 cycles | settings, calibration, counters |
| ROM / OTP | no | once | boot code, mass production |

The 24C02 in EmbedLab is an external I2C EEPROM — note its 5 ms write cycle.

## Memory maps

The VMCU's map:

| Address | Region |
|---|---|
| 0x0800 0000 | Flash (256 KB): program and string literals |
| 0x2000 0000 | SRAM (64 KB): globals, then heap/stack |
| 0x4000 0000 | Peripherals: timers, GPIO, ADC, UART, SPI, I2C, CAN, DMA, WDT |
| 0xE000 E100 | NVIC (interrupt controller) |

The 8051 instead has **separate spaces**: CODE (64 KB, read with `MOVC`), internal RAM (128 + 128 bytes, with register banks at 00–1F and bit-addressable 20–2F), SFRs (80–FF, direct addressing) and external XRAM (64 KB, `MOVX`).

## Memory-mapped I/O

Peripheral registers have addresses. Writing `0x20` to the address of GPIOA_SET turns PA5 on — there are no special I/O instructions. In C you access them through `volatile` pointers; the Registers dock shows every register live.

## Memory technologies compared

<!-- table:memory-types -->


<!-- topic -->
```json
{
  "id": "mcs51-architecture",
  "title": "The 8051 Architecture",
  "summary": "The classic 8-bit CISC microcontroller: accumulator, register banks, SFRs, ports, timers, serial port and its machine cycle.",
  "tags": ["board:I8051_BOARD", "concept:8051", "concept:accumulator"],
  "objectives": [
    "Draw the 8051's internal block diagram.",
    "Describe the register banks, PSW flags and SFRs.",
    "Explain addressing modes with examples.",
    "Calculate instruction timing from the machine cycle."
  ],
  "keyPoints": [
    "8-bit CPU with accumulator A, register B, 8 registers R0–R7 in four banks (selected by PSW.RS1:RS0).",
    "One machine cycle = 12 oscillator clocks; most instructions take 1 or 2 machine cycles, MUL/DIV 4.",
    "PSW flags: CY (carry), AC (aux carry), OV (overflow), P (parity), F0, RS1/RS0.",
    "Four 8-bit ports P0–P3; P3 pins have alternate functions (RXD, TXD, INT0/1, T0/T1, WR, RD).",
    "Two 16-bit timers, a full-duplex UART and five interrupt sources with two priority levels."
  ],
  "formulas": [
    {"name": "Machine cycle", "expr": "T_mc = 12 / f_osc", "note": "1.085 µs at 11.0592 MHz"},
    {"name": "Instruction time", "expr": "t = cycles · 12 / f_osc", "note": ""},
    {"name": "Timer mode 1 delay", "expr": "t = (65536 − TH0:TL0) · 12 / f_osc", "note": ""}
  ],
  "workedExample": {
    "problem": "How long does DJNZ R7, LOOP take 200 times at 12 MHz?",
    "solution": "DJNZ = 2 machine cycles = 2 × 12 / 12 MHz = 2 µs. 200 × 2 µs = **400 µs**."
  },
  "examples": [
    {"title": "Blink P1.0 with a delay loop", "style": "asm8051", "language": "asm8051", "code": "        ORG 0\nMAIN:   CPL P1.0          ; toggle the LED (active low)\n        ACALL DELAY\n        SJMP MAIN\nDELAY:  MOV R6,#200\nD1:     MOV R7,#250\nD2:     DJNZ R7,D2        ; 250 x 2 cycles\n        DJNZ R6,D1\n        RET\n        END", "explain": "200 × 250 × 2 machine cycles ≈ 100 000 cycles ≈ 108 ms at 11.0592 MHz."}
  ],
  "tryIt": {
    "title": "8051 blink",
    "boards": ["8051"],
    "components": [
      {"type": "RESISTOR", "id": "R1", "x": -300, "y": -150, "props": {"resistance": "330"}},
      {"type": "LED", "id": "D1", "x": -420, "y": -150}
    ],
    "code": [{"name": "blink.asm", "language": "asm8051", "board": "U1", "source": "        ORG 0\nMAIN:   CPL P1.0\n        ACALL DELAY\n        SJMP MAIN\nDELAY:  MOV R6,#200\nD1:     MOV R7,#250\nD2:     DJNZ R7,D2\n        DJNZ R6,D1\n        RET\n        END\n"}],
    "hint": "8051 port pins only have weak pull-ups: wire 5V → LED → 330 Ω → P1.0 (active low). Watch the cycle counts on the CPU / Pipeline tab."
  },
  "quiz": [
    {"q": "How many oscillator clocks make one 8051 machine cycle?", "options": ["1", "4", "12", "16"], "answer": 2, "explain": "Classic 8051: 12 clocks per machine cycle."},
    {"q": "Register bank 2 is selected by…", "options": ["RS1 = 1, RS0 = 0", "RS1 = 0, RS0 = 1", "P = 1", "SP = 2"], "answer": 0, "explain": "RS1:RS0 = 10 → bank 2, R0–R7 at 10H–17H."},
    {"q": "Which instruction reads a table from code memory?", "options": ["MOVX", "MOVC", "MOV", "PUSH"], "answer": 1, "explain": "MOVC A,@A+DPTR."},
    {"q": "On reset SP is…", "options": ["00H", "07H", "FFH", "80H"], "answer": 1, "explain": "The first PUSH goes to 08H — move SP above the banks you use."},
    {"q": "P3.0 and P3.1 are also…", "options": ["INT0 and INT1", "RXD and TXD", "T0 and T1", "WR and RD"], "answer": 1, "explain": "The serial port pins."}
  ],
  "viva": [
    {"q": "Why do 8051 LEDs connect active-low?", "a": "A port pin written 1 is only a weak pull-up (tens of µA), but a 0 sinks several mA strongly; so the LED goes from VCC through a resistor to the pin."},
    {"q": "Why is 11.0592 MHz a common 8051 crystal?", "a": "Divided by 12 and 32 and by Timer 1 reload values it gives exact standard baud rates (9600 with TH1 = FDH)."}
  ]
}
```
## Block diagram

The 8051 (Intel, 1980) is still taught because everything is visible: an 8-bit **ALU** working around the **accumulator A**, the **B** register for MUL/DIV, **PSW** flags, **SP** (stack pointer, internal RAM), **DPTR** (16-bit data pointer) and **PC**.

| Resource | Size |
|---|---|
| Code memory | 4 KB on chip (up to 64 KB) |
| Internal RAM | 128 bytes (256 on the 8052) |
| SFRs | 80H–FFH |
| Ports | P0–P3, 32 I/O lines |
| Timers | T0, T1 (16 bit) |
| Serial | full-duplex UART |
| Interrupts | 5 sources, 2 priority levels |

## Internal RAM layout

| Address | Use |
|---|---|
| 00–1F | four banks of R0–R7 |
| 20–2F | bit-addressable (bit addresses 00–7F) |
| 30–7F | general purpose, stack (SP starts at 07H) |
| 80–FF | SFRs (direct addressing); upper RAM on the 8052 (indirect) |

## Addressing modes

| Mode | Example |
|---|---|
| Immediate | `MOV A,#25H` |
| Register | `MOV A,R3` |
| Direct | `MOV A,30H` / `MOV A,P1` |
| Register indirect | `MOV A,@R0` |
| Indexed | `MOVC A,@A+DPTR` |
| Bit | `SETB P1.0`, `JB TI,$` |

## Timing

The classic 8051 divides the oscillator by **12** per machine cycle. At 11.0592 MHz one machine cycle is 1.085 µs. EmbedLab's 8051 is **cycle-exact**: the CPU / Pipeline tab counts machine cycles, and Compare Runs uses them.

## Ports

P1–P3 are **quasi-bidirectional**: writing 1 leaves only a weak pull-up (so the pin can be used as an input), writing 0 sinks strongly. P0 is open-drain and needs external pull-ups. EmbedLab models both — an LED from a pin to ground will not light.

<!-- topic -->
```json
{
  "id": "rv32i-architecture",
  "title": "The RV32I Architecture",
  "summary": "RISC-V's 32-bit base integer instruction set: 32 registers, load/store design, fixed 32-bit instructions and the classic five-stage pipeline.",
  "tags": ["board:RV32I_BOARD", "concept:risc-v", "concept:load-store"],
  "objectives": [
    "List RV32I's registers and their ABI names.",
    "Name the instruction formats (R, I, S, B, U, J).",
    "Explain the load/store principle.",
    "Write and trace a short RV32I loop."
  ],
  "keyPoints": [
    "32 registers x0–x31, each 32 bits; x0 is always 0.",
    "ABI names: ra (return address), sp (stack), a0–a7 (arguments/results), t0–t6 (temporaries), s0–s11 (saved).",
    "Only loads and stores touch memory; arithmetic works on registers.",
    "Every instruction is 32 bits; six formats keep decoding simple.",
    "Pseudo-instructions (li, la, mv, j, ret) are expanded by the assembler into real instructions."
  ],
  "formulas": [
    {"name": "Immediate range", "expr": "12-bit I-type: −2048 … 2047", "note": "larger values: lui + addi"},
    {"name": "Branch range", "expr": "±4 KiB", "note": "jal: ±1 MiB"}
  ],
  "workedExample": {
    "problem": "How does `li t0, 0x12345678` fit into 32-bit instructions?",
    "solution": "The assembler emits `lui t0, 0x12345` (upper 20 bits) and `addi t0, t0, 0x678` (lower 12 bits). If bit 11 of the lower part is 1, it adds 1 to the upper part first, because addi sign-extends."
  },
  "examples": [
    {"title": "Sum an array", "style": "rv32i", "language": "rv32i", "code": ".data\nnums: .word 3, 5, 7, 9\n.text\nmain:\n    la   s0, nums\n    li   t0, 4          # count\n    li   a0, 0          # sum\nloop:\n    lw   t1, 0(s0)      # load\n    add  a0, a0, t1     # add (registers only)\n    addi s0, s0, 4\n    addi t0, t0, -1\n    bnez t0, loop\n    li   a7, 1          # print a0\n    ecall\n    li   a7, 10         # exit\n    ecall", "explain": "Note the load/store pattern: lw brings data into a register, add works on registers. The ecall console prints 24."}
  ],
  "quiz": [
    {"q": "Register x0 always contains…", "options": ["the PC", "0", "the stack pointer", "the last result"], "answer": 1, "explain": "Writes to x0 are discarded."},
    {"q": "In RV32I, which instructions access memory?", "options": ["all of them", "only loads and stores", "only add", "branches"], "answer": 1, "explain": "Load/store architecture."},
    {"q": "Every RV32I instruction is…", "options": ["8 bits", "16 bits", "32 bits", "variable length"], "answer": 2, "explain": "(The C extension adds 16-bit forms, not used here.)"},
    {"q": "`ret` is really…", "options": ["jalr x0, 0(ra)", "jal ra, 0", "beq x0, x0", "ecall"], "answer": 0, "explain": "Jump to the address in ra without saving a link."},
    {"q": "An I-type immediate holds values from…", "options": ["0 to 4095", "−2048 to 2047", "−128 to 127", "any 32-bit value"], "answer": 1, "explain": "12-bit signed."}
  ],
  "viva": [
    {"q": "Why does RISC-V fix every instruction at 32 bits?", "a": "Fixed length and few formats make fetch and decode simple and fast, which suits pipelining; register fields sit at the same bit positions in every format."},
    {"q": "What does `la` do?", "a": "Loads an address into a register, usually as auipc + addi so the code works wherever it is placed (PC-relative)."}
  ]
}
```
## A clean modern RISC

RISC-V is an open instruction-set architecture from UC Berkeley (2010). **RV32I** is its 32-bit base integer set: about 40 instructions. EmbedLab's RV32I board runs it with memory-mapped GPIO, UART and a timer.

## Registers

| Register | ABI name | Role |
|---|---|---|
| x0 | zero | always 0 |
| x1 | ra | return address |
| x2 | sp | stack pointer |
| x5–x7, x28–x31 | t0–t6 | temporaries |
| x8–x9, x18–x27 | s0–s11 | saved across calls |
| x10–x17 | a0–a7 | arguments / return values |

## Instruction formats

| Format | Used for | Example |
|---|---|---|
| R | register–register ALU | `add a0, a1, a2` |
| I | immediates, loads, jalr | `addi t0, t0, -1`, `lw t1, 8(sp)` |
| S | stores | `sw t1, 0(s0)` |
| B | conditional branches | `beq t0, t1, done` |
| U | upper immediate | `lui t0, 0x40000` |
| J | jump and link | `jal ra, func` |

## Load/store

Arithmetic instructions only use registers. To add a value from memory you **load** it first, compute, then **store** the result. Programs therefore have more instructions than on a CISC machine like the 8051, but each one is simple and finishes in one pipeline cycle — a trade-off you can measure with Compare Runs.

## Memory-mapped I/O on the RV32I board

| Address | Register |
|---|---|
| 0x4000 0000 | GPIO_DIR |
| 0x4000 0004 | GPIO_OUT |
| 0x4000 0008 | GPIO_IN |
| 0x4000 1000 | UART_TX |
| 0x4000 2000 | mtime |

## Pipeline

The board models the classic five stages IF–ID–EX–MEM–WB with forwarding. A load followed immediately by an instruction using its result costs one stall; a taken branch costs two flushed fetches. The CPU / Pipeline tab draws this cycle by cycle.

<!-- topic -->
```json
{
  "id": "interrupt-system",
  "title": "Interrupts: Vectors, Priorities and Latency",
  "summary": "How a peripheral event stops the main program, runs a handler and returns — and how to keep that fast and safe.",
  "tags": ["concept:interrupt", "concept:isr", "peripheral:NVIC", "peripheral:EXTI"],
  "objectives": [
    "Describe the interrupt sequence from request to return.",
    "Compare polling and interrupts.",
    "Explain vectors, enable bits, flags and priorities.",
    "Estimate interrupt latency."
  ],
  "keyPoints": [
    "An interrupt saves the return address (and flags), jumps to the handler, then returns with RETI/mret.",
    "Three conditions: the source's flag is set, its enable bit is set, and interrupts are globally enabled.",
    "Higher-priority interrupts can pre-empt lower ones (nesting); equal priorities wait.",
    "Most flags must be cleared in the handler, or the interrupt fires again immediately.",
    "Latency = time from event to the first handler instruction; keep handlers short."
  ],
  "formulas": [
    {"name": "Latency", "expr": "t_latency = t_finish current instr + t_entry", "note": "8051: 3–9 machine cycles"},
    {"name": "CPU load", "expr": "load = f_irq · t_handler", "note": "must stay well below 1"}
  ],
  "workedExample": {
    "problem": "A 1 kHz timer interrupt runs a 40 µs handler. What fraction of the CPU does it use?",
    "solution": "1000 × 40 µs = 0.04 s per second = **4 %**. At 20 kHz it would be 80 % — too much."
  },
  "examples": [
    {"title": "Button interrupt (VMCU)", "style": "hal", "language": "c", "code": "#include <Arduino.h>\nvolatile int presses = 0;\nvoid onPress() { presses++; }\nvoid setup() {\n    pinMode(PA0, INPUT_PULLUP);\n    pinMode(LED_BUILTIN, OUTPUT);\n    attachInterrupt(digitalPinToInterrupt(PA0), onPress, FALLING);\n}\nvoid loop() {\n    digitalWrite(LED_BUILTIN, presses & 1);\n}", "explain": "The handler only counts; the main loop uses the result. `volatile` tells the compiler the variable changes outside the normal flow."}
  ],
  "quiz": [
    {"q": "Before an interrupt is taken the CPU saves at least…", "options": ["all RAM", "the return address", "the ADC value", "nothing"], "answer": 1, "explain": "So it can continue where it stopped."},
    {"q": "An interrupt that fires again and again immediately usually means…", "options": ["the priority is too high", "the handler does not clear the flag", "the clock is too fast", "the stack is too big"], "answer": 1, "explain": "The pending flag is still set."},
    {"q": "On the 8051 the external interrupt 0 vector is at…", "options": ["0000H", "0003H", "000BH", "0023H"], "answer": 1, "explain": "0003H INT0, 000BH T0, 0013H INT1, 001BH T1, 0023H serial."},
    {"q": "Compared with polling, interrupts…", "options": ["always use more CPU", "react quickly without constantly checking", "need no hardware", "cannot be nested"], "answer": 1, "explain": "The CPU does other work until the event arrives."},
    {"q": "A variable shared between an ISR and main() should be…", "options": ["const", "volatile (and accessed atomically)", "static only", "a register"], "answer": 1, "explain": "Otherwise the compiler may keep a stale copy in a register."}
  ],
  "viva": [
    {"q": "What is a vector table?", "a": "A table of handler addresses (or jump instructions) indexed by interrupt number, so the hardware knows where to go for each source."},
    {"q": "Why keep ISRs short?", "a": "While an ISR runs, other interrupts of equal or lower priority wait; long handlers increase their latency and can make the system miss deadlines."}
  ]
}
```
## Polling vs interrupts

**Polling** checks a flag in a loop: simple, but the CPU is busy and response time depends on the loop length. An **interrupt** lets the hardware stop the program when the event happens.

## The interrupt sequence

1. A peripheral sets its **flag** (timer overflow, byte received, pin edge).
2. If the source is **enabled** and interrupts are **globally enabled**, the CPU finishes the current instruction.
3. It **saves** the return address (8051: PC pushed on the stack; RV32I: mepc; VMCU: the interpreter saves the context).
4. It jumps to the handler through the **vector**.
5. The handler does its work and **clears the flag**.
6. A return-from-interrupt instruction (`RETI`, `mret`) restores the program.

| | 8051 | VMCU | RV32I board |
|---|---|---|---|
| Global enable | IE.EA | SYS_PRIMASK = 0 | mstatus.MIE |
| Per-source enable | IE bits | NVIC_EN | mie |
| Priorities | 2 levels (IP) | 0–15 (NVIC_PRIx) | — |
| Return | RETI | end of ISR() | mret |

## Priorities and nesting

A higher-priority interrupt can interrupt a running lower-priority handler. Equal priorities never pre-empt each other — the second waits until the first returns.

## Latency

Latency = finishing the current instruction + the entry sequence. On the 8051 it is 3–9 machine cycles; RETI and writes to IE/IP delay it by one more instruction. Long interrupt-disabled sections add directly to the worst case — keep them short.

## Shared data

The handler and the main program run "at the same time". Mark shared variables `volatile`, and if a value is larger than the CPU's natural word (a 32-bit counter on an 8-bit CPU), read it with interrupts briefly disabled. EmbedLab's compiler warns when an ISR shares a non-volatile variable with main().

<!-- topic -->
```json
{
  "id": "clocks-reset-power",
  "title": "Clocks, Reset and Low-Power Modes",
  "summary": "Where the CPU's clock comes from, what happens at reset, how watchdogs recover a hung program, and how sleep modes save energy.",
  "tags": ["peripheral:WDT", "concept:watchdog", "concept:sleep", "concept:reset"],
  "objectives": [
    "Compare crystal, ceramic resonator and RC clock sources.",
    "Describe the reset sequence and reset sources.",
    "Configure a watchdog timer and explain why it must be refreshed.",
    "Estimate battery life with sleep modes."
  ],
  "keyPoints": [
    "Crystals are accurate (±20–50 ppm); internal RC oscillators are cheaper but drift (±1–2 %) — too much for reliable UART at high baud.",
    "Reset puts registers into a known state and starts execution at the reset vector.",
    "Reset sources: power-on, reset pin, brown-out, watchdog, software.",
    "A watchdog resets the MCU unless the program refreshes it in time — it recovers from hangs.",
    "Dynamic power ∝ f·V²; sleeping between events often cuts average current by 100×."
  ],
  "formulas": [
    {"name": "Dynamic power", "expr": "P ≈ C · V² · f", "note": "halve f → half the power"},
    {"name": "Average current", "expr": "I_avg = (I_on·t_on + I_sleep·t_sleep) / (t_on + t_sleep)", "note": ""},
    {"name": "VMCU watchdog", "expr": "t = (RLR + 1) · 4 · 2^PR / 32 kHz", "note": "wdt_enable(ms) picks PR, RLR"}
  ],
  "workedExample": {
    "problem": "A sensor node is awake 10 ms every second at 8 mA and sleeps at 5 µA. How long does a 1000 mAh battery last?",
    "solution": "I_avg = (8 × 0.01 + 0.005 × 0.99) / 1 = 0.08 + 0.00495 ≈ **0.085 mA**. Life ≈ 1000 / 0.085 ≈ 11 800 h ≈ **1.3 years** (before derating)."
  },
  "examples": [
    {"title": "Watchdog keeps a stuck program from hanging forever", "style": "hal", "language": "c", "code": "#include <Arduino.h>\n#include <avr/wdt.h>\nvoid setup() {\n    Serial.begin(9600);\n    Serial.print(\"reset cause \");\n    Serial.println(resetCause());   // 1 power-on, 2 watchdog\n    wdt_enable(100);                 // 100 ms\n}\nvoid loop() {\n    wdt_reset();                     // remove this line to see watchdog resets\n    delay(50);\n}", "explain": "Delete wdt_reset() and the board restarts every 100 ms, printing cause 2."}
  ],
  "quiz": [
    {"q": "Which clock source is most accurate?", "options": ["internal RC", "quartz crystal", "ring oscillator", "a 555"], "answer": 1, "explain": "Tens of ppm."},
    {"q": "A watchdog reset happens when…", "options": ["the program refreshes it", "the program fails to refresh it in time", "power is applied", "an interrupt arrives"], "answer": 1, "explain": "That is how it detects a hang."},
    {"q": "Halving the clock frequency roughly…", "options": ["doubles power", "halves dynamic power", "has no effect", "quarters power"], "answer": 1, "explain": "P ∝ f (and V² if the voltage can also drop)."},
    {"q": "Brown-out reset protects against…", "options": ["too high temperature", "supply voltage sagging below a safe level", "watchdog errors", "wrong baud"], "answer": 1, "explain": "Running below the minimum voltage corrupts execution."},
    {"q": "Should the watchdog be refreshed inside a timer interrupt?", "options": ["yes, always", "no — the ISR may keep running while main() is stuck", "only on the 8051", "it does not matter"], "answer": 1, "explain": "Refresh from the main loop where the real work is checked."}
  ],
  "viva": [
    {"q": "Why do real-time clocks use 32.768 kHz crystals?", "a": "2¹⁵ counts make exactly one second with a 15-stage divider, and the low frequency uses very little power."},
    {"q": "What state are GPIO pins in right after reset?", "a": "Usually inputs (high impedance), so external pull-ups/pull-downs must hold loads such as MOSFET gates in a safe state."}
  ]
}
```
## The clock

Everything in a synchronous system steps with the clock.

| Source | Accuracy | Notes |
|---|---|---|
| Quartz crystal | ±10–50 ppm | needs two load capacitors; USB, CAN, accurate UART |
| Ceramic resonator | ±0.5 % | cheaper, fine for many UARTs |
| Internal RC | ±1–2 % (calibrated) | no parts, drifts with temperature |
| 32.768 kHz crystal | ±20 ppm | RTCs, low-power timekeeping |

A PLL can multiply a crystal up to the CPU frequency. UART needs the clocks of both ends within about ±2 %, which is why EmbedLab warns when 115 200 baud is only reachable as 111 111.

## Reset

At reset, registers get defined values, pins become inputs, and the CPU starts at the **reset vector** (8051: address 0000H, SP = 07H; VMCU: main()). Sources:

- **Power-on reset** and the external RESET pin,
- **Brown-out** detector (supply below threshold),
- **Watchdog** timeout,
- **Software** request (VMCU: SYS_SWRESET = 0x5FA).

The VMCU records the cause in SYS_RSTCAUSE (`resetCause()`).

## Watchdog timers

A watchdog counts down independently (from its own 32 kHz oscillator on the VMCU). The program must **refresh** ("kick") it regularly; if it hangs in a loop or waits forever for a sensor, the count reaches zero and the MCU resets. Once started, a real independent watchdog cannot be stopped by software. Refresh it from the main loop after checking that the work is really progressing — not blindly from a timer interrupt.

## Low power

CMOS power is mostly dynamic: `P ≈ C·V²·f`. Strategies:

- run slower or at lower voltage,
- **sleep** between events (8051 IDLE via PCON, RV32I `wfi`) and wake on an interrupt,
- switch off unused peripherals and sensors.

Average current is a time-weighted mean, so a node that sleeps 99 % of the time can run for years on a coin cell.
