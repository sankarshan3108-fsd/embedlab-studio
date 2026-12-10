<!-- topic -->
```json
{
  "id": "instruction-sets",
  "title": "Instruction Sets: CISC and RISC Design, Addressing Modes",
  "summary": "What an instruction-set architecture defines, the CISC and RISC design styles, and how addressing modes reach operands — with the 8051 and RV32I as examples.",
  "tags": ["concept:isa", "concept:addressing-modes", "concept:cisc", "concept:risc"],
  "objectives": [
    "Define the ISA and separate it from the micro-architecture.",
    "Compare CISC and RISC design principles with concrete examples.",
    "Identify addressing modes in 8051 and RV32I instructions.",
    "Explain why instruction count, CPI and clock rate must be weighed together."
  ],
  "keyPoints": [
    "The ISA is the programmer's contract: registers, instructions, addressing modes, data types, memory model.",
    "CISC style (8051, x86): many instructions, variable length, memory operands, complex addressing.",
    "RISC style (RV32I, ARM): few simple fixed-length instructions, load/store, many registers — easy to pipeline.",
    "Neither is automatically faster: CPU time = instructions × CPI / f.",
    "Addressing modes: immediate, register, direct, register indirect, indexed/base + offset, PC-relative."
  ],
  "formulas": [
    {"name": "CPU time", "expr": "t = IC · CPI / f_clk", "note": "IC = dynamic instruction count"},
    {"name": "Code density", "expr": "bytes of code / task", "note": "CISC usually smaller"}
  ],
  "workedExample": {
    "problem": "Adding 1 to a byte in memory: 8051 vs RV32I instruction count?",
    "solution": "8051: `INC 30H` — **1 instruction**, 2 bytes (memory operand). RV32I: `lbu t0, 0(a0)`, `addi t0, t0, 1`, `sb t0, 0(a0)` — **3 instructions**, 12 bytes. Yet each RV32I instruction is simple enough to complete one per pipeline cycle."
  },
  "quiz": [
    {"q": "Which belongs to the ISA rather than the micro-architecture?", "options": ["pipeline depth", "cache size", "the instruction formats", "the clock frequency"], "answer": 2, "explain": "Software sees formats and registers, not pipelines."},
    {"q": "A load/store architecture means…", "options": ["every instruction accesses memory", "only load and store instructions access memory", "there is no memory", "stores are faster"], "answer": 1, "explain": "RV32I arithmetic works on registers."},
    {"q": "`MOV A,@R0` on the 8051 uses…", "options": ["immediate", "direct", "register indirect", "PC-relative"], "answer": 2, "explain": "R0 holds the address."},
    {"q": "`lw t1, 8(sp)` uses…", "options": ["base + offset", "immediate", "register", "direct"], "answer": 0, "explain": "Address = sp + 8."},
    {"q": "Fixed-length instructions mainly simplify…", "options": ["arithmetic", "fetch and decode (pipelining)", "memory size", "interrupts"], "answer": 1, "explain": "The next instruction's position is always known."}
  ],
  "viva": [
    {"q": "Why did RISC designs become common in embedded processors?", "a": "Simple fixed-length instructions allow short, efficient pipelines and small, low-power cores; compilers handle the extra instructions easily."},
    {"q": "Is a CISC instruction always slower?", "a": "Not necessarily; it may do more work per instruction. Only the total time — instruction count × CPI × clock period — decides."}
  ]
}
```
## The instruction-set architecture

The **ISA** is what the programmer and compiler see: registers, instruction formats, data types, addressing modes and how memory and I/O are accessed. The **micro-architecture** (pipeline, buses, cache) is how one particular chip implements it.

## Two design styles

| | CISC style | RISC style |
|---|---|---|
| Example in EmbedLab | 8051 | RV32I |
| Instructions | many, some complex (`MUL AB`, `DJNZ`, `MOVC`) | few, simple |
| Length | variable (1–3 bytes) | fixed (32 bits) |
| Operands | registers *and* memory | registers; only loads/stores touch memory |
| Registers | few, special roles (A, B, DPTR) | 32 general-purpose |
| Cycles per instruction | 1–4 machine cycles of 12 clocks | ≈ 1 pipeline cycle + stalls/flushes |
| Code density | high | lower |

Modern chips blur the line (x86 decodes CISC instructions into RISC-like micro-operations; RISC-V adds compressed 16-bit instructions). The useful lesson is the **trade-off**, which you can measure: run the same task on the 8051 and RV32I boards and compare instruction count, cycles, code size and time with **Compare Runs**.

## Addressing modes

| Mode | 8051 | RV32I |
|---|---|---|
| Immediate | `MOV A,#10` | `addi t0, t0, 10` |
| Register | `MOV A,R2` | `add a0, a1, a2` |
| Direct (absolute) | `MOV A,30H` | — (use `la` + load) |
| Register indirect | `MOV A,@R0` | `lw t0, 0(a0)` |
| Base + offset / indexed | `MOVC A,@A+DPTR` | `lw t0, 12(sp)` |
| PC-relative | `SJMP label` | `beq t0, t1, label`, `auipc` |

More modes make programs shorter but decoding harder; RV32I keeps one memory mode (base + 12-bit offset) and builds everything else from it.

## The three EmbedLab boards compared

<!-- table:platforms -->


<!-- topic -->
```json
{
  "id": "pipelining",
  "title": "Pipelining and Hazards",
  "summary": "How the five-stage pipeline overlaps instructions, what stalls and flushes cost, and how forwarding keeps CPI close to 1.",
  "tags": ["concept:pipeline", "concept:hazard", "concept:forwarding", "concept:cpi"],
  "objectives": [
    "Name the five classic pipeline stages and their jobs.",
    "Identify structural, data and control hazards.",
    "Explain forwarding and the load-use stall.",
    "Calculate CPI and speed-up for a pipeline."
  ],
  "keyPoints": [
    "IF fetch, ID decode/read registers, EX execute, MEM memory access, WB write back.",
    "Ideal pipeline: one instruction completes per cycle after the fill (CPI → 1).",
    "Data hazard: an instruction needs a result not yet written; forwarding passes it from EX/MEM directly.",
    "A load followed by an instruction using its value still stalls one cycle (load-use).",
    "Taken branches/jumps resolved in EX flush the two wrongly fetched instructions (2-cycle penalty)."
  ],
  "formulas": [
    {"name": "Pipeline cycles", "expr": "cycles = (k − 1) + n + stalls + flushes", "note": "k stages, n instructions"},
    {"name": "CPI", "expr": "CPI = cycles / instructions", "note": ""},
    {"name": "Speed-up (ideal)", "expr": "S = k · n / (k + n − 1) → k", "note": "for large n"}
  ],
  "workedExample": {
    "problem": "A loop body has lw, add (uses the loaded value), addi, bnez (taken). How many cycles per iteration on EmbedLab's RV32I?",
    "solution": "4 instructions + 1 load-use stall + 2 flush cycles for the taken branch = **7 cycles**, CPI = 1.75. Moving an independent instruction between lw and add removes the stall (6 cycles)."
  },
  "examples": [
    {"title": "Load-use stall and taken branches", "style": "rv32i", "language": "rv32i", "code": ".data\nv: .word 1\n.text\nmain:\n    la   s0, v\n    li   t0, 10\nloop:\n    lw   t1, 0(s0)\n    add  a0, a0, t1      # needs t1 now: 1 stall\n    addi t0, t0, -1\n    bnez t0, loop        # taken: 2 flushed fetches\n    li   a7, 10\n    ecall", "explain": "Run it and open CPU / Pipeline: stalls and flushed rows are marked. Then swap addi and add and compare the cycle count."}
  ],
  "quiz": [
    {"q": "Which stage reads the register file?", "options": ["IF", "ID", "MEM", "WB"], "answer": 1, "explain": "Decode also reads source registers."},
    {"q": "Forwarding solves…", "options": ["all hazards", "most data hazards without stalling", "control hazards", "structural hazards"], "answer": 1, "explain": "Except load-use, which still costs one cycle."},
    {"q": "A taken branch in EmbedLab's RV32I costs…", "options": ["0 cycles", "1 cycle", "2 extra cycles", "5 cycles"], "answer": 2, "explain": "Two wrong-path fetches are flushed."},
    {"q": "Ideal speed-up of a 5-stage pipeline for many instructions is about…", "options": ["1", "2.5", "5", "25"], "answer": 2, "explain": "k stages."},
    {"q": "Why does the 8051 not need hazard handling?", "options": ["it is too fast", "it finishes one instruction before starting the next", "it has no registers", "it uses forwarding"], "answer": 1, "explain": "No overlap → no pipeline hazards (but more cycles each)."}
  ],
  "viva": [
    {"q": "Why does pipelining not reduce the time of a single instruction?", "a": "Each instruction still passes through all stages; pipelining increases throughput by overlapping different instructions."},
    {"q": "How do compilers help the pipeline?", "a": "They schedule independent instructions between a load and its use and arrange branches to reduce taken-branch penalties."}
  ]
}
```
## Overlapping instructions

A laundry analogy: wash, dry, fold. Instead of finishing one load before starting the next, start washing load 2 while load 1 dries. A CPU pipeline does the same with five stages:

| Stage | Job |
|---|---|
| IF | fetch the instruction at PC |
| ID | decode, read source registers |
| EX | ALU operation, branch decision, address calculation |
| MEM | data memory read/write |
| WB | write the result register |

After the pipeline fills (k − 1 cycles), one instruction completes every cycle.

## Hazards

- **Structural:** two stages need the same hardware (solved by separate instruction and data memories — Harvard!).
- **Data:** `add t0, …` followed by `sub t1, t0, …` — t0 is not yet written back. **Forwarding** feeds the EX result directly to the next instruction. A **load** delivers its value only after MEM, so the very next instruction must **stall** one cycle.
- **Control:** the branch outcome is known in EX; the two instructions fetched after it are wrong if the branch is taken and must be **flushed**.

## EmbedLab's RV32I timing model

```formula
cycles = 4 (fill, once) + instructions + load-use stalls + 2 × taken branches/jumps
```

The **CPU / Pipeline** dock draws the stages of the most recent instructions cycle by cycle, marking stalls and flushed fetches; **Compare Runs** shows CPI. Reordering instructions to avoid stalls is a good exercise.

<!-- topic -->
```json
{
  "id": "memory-hierarchy",
  "title": "The Memory Hierarchy: Registers, Cache, RAM, Flash",
  "summary": "Why memories form a hierarchy, how caches exploit locality, and what flash wait states mean for microcontrollers.",
  "tags": ["concept:cache", "concept:locality", "concept:wait-states"],
  "objectives": [
    "Order memory technologies by speed, size and cost.",
    "Explain temporal and spatial locality.",
    "Calculate average memory access time.",
    "Explain flash wait states and why MCUs use prefetch buffers or caches."
  ],
  "keyPoints": [
    "Faster memory is smaller and more expensive per bit: registers < cache < SRAM < DRAM < flash/disk.",
    "Programs reuse recent data (temporal locality) and nearby data (spatial locality); caches exploit both.",
    "AMAT = hit time + miss rate × miss penalty.",
    "Flash is slower than a fast CPU clock: wait states stall fetches unless a prefetch buffer or cache hides them.",
    "Small MCUs (8051, the VMCU) have no cache, which makes timing predictable."
  ],
  "formulas": [
    {"name": "Average access time", "expr": "AMAT = t_hit + m · t_miss", "note": "m = miss rate"},
    {"name": "Wait states", "expr": "WS = ⌈t_flash · f_clk⌉ − 1", "note": "e.g. 30 ns at 100 MHz → 2"}
  ],
  "workedExample": {
    "problem": "A cache hits in 1 ns, misses 5 % of the time and a miss costs 60 ns. What is the AMAT?",
    "solution": "AMAT = 1 + 0.05 × 60 = **4 ns**. Halving the miss rate to 2.5 % gives 2.5 ns."
  },
  "quiz": [
    {"q": "The fastest storage in a CPU is…", "options": ["cache", "registers", "SRAM", "flash"], "answer": 1, "explain": "Registers are read in the same cycle."},
    {"q": "Looping over an array uses mainly…", "options": ["temporal locality", "spatial locality", "no locality", "random access"], "answer": 1, "explain": "Neighbouring addresses."},
    {"q": "AMAT with t_hit = 2 ns, m = 10 %, penalty 50 ns:", "options": ["2 ns", "7 ns", "52 ns", "5 ns"], "answer": 1, "explain": "2 + 0.1 × 50."},
    {"q": "Flash wait states are needed when…", "options": ["the clock period is shorter than the flash access time", "flash is erased", "the CPU sleeps", "DMA runs"], "answer": 0, "explain": "The CPU must wait extra cycles."},
    {"q": "Hard real-time systems sometimes avoid caches because…", "options": ["caches are slow", "hit/miss timing makes execution time harder to predict", "caches use flash", "they are unsafe"], "answer": 1, "explain": "Worst-case analysis must assume misses."}
  ],
  "viva": [
    {"q": "Why not make all memory as fast as registers?", "a": "Fast memory cells are large, power-hungry and expensive; a hierarchy gives near-register speed for most accesses at a fraction of the cost."},
    {"q": "What is a cache line?", "a": "The block (e.g. 32 bytes) copied from main memory on a miss, so neighbouring data are already present for the next accesses."}
  ]
}
```
## Why a hierarchy

| Level | Typical size | Access time |
|---|---|---|
| Registers | 32 × 32 bit | < 1 ns |
| L1 cache | 8–64 KB | ≈ 1 ns |
| On-chip SRAM | 2 KB–1 MB | 1–10 ns |
| External DRAM | GB | 50–100 ns |
| Flash | KB–MB | 20–100 ns read, ms to erase/write |

No single technology is fast, big and cheap, so systems combine them and keep the most-used data in the fastest level.

## Locality

- **Temporal:** recently used items are used again (loop variables, the loop's own code).
- **Spatial:** items near recently used ones are used soon (arrays, sequential instructions).

A cache keeps recently used **lines** (blocks) of main memory. Hits are fast; misses fetch a whole line.

```formula
AMAT = hit time + miss rate × miss penalty
```

## Microcontrollers

Small MCUs run code straight from flash. When the CPU clock is faster than flash, the controller inserts **wait states** — a 30 ns flash at 100 MHz needs 2. Higher-end MCUs add a prefetch buffer or a small cache to hide them, at the cost of less predictable timing. The 8051 and the VMCU have no cache, so their cycle counts are deterministic — one reason they are good for learning timing.

<!-- topic -->
```json
{
  "id": "assembly-programming",
  "title": "Assembly Programming on the 8051 and RV32I",
  "summary": "Writing loops, subroutines, tables and I/O in assembly, side by side on a CISC and a RISC machine, and measuring the difference.",
  "tags": ["concept:assembly", "board:I8051_BOARD", "board:RV32I_BOARD"],
  "objectives": [
    "Write loops and conditional branches in 8051 and RV32I assembly.",
    "Call subroutines and use the stack.",
    "Access memory-mapped I/O from assembly.",
    "Compare two implementations with Compare Runs."
  ],
  "keyPoints": [
    "8051 loop counter: DJNZ Rn, label — decrement and branch in one instruction.",
    "RV32I loop: addi t0, t0, -1 then bnez t0, label.",
    "8051 calls push the return address (ACALL/LCALL, RET); RV32I jal saves it in ra (call/ret) — save ra on the stack before nested calls.",
    "End the main program with an endless loop (SJMP $ / j .) or an exit ecall.",
    "Compare Runs measures up to the end loop, so both programs can be compared fairly."
  ],
  "formulas": [
    {"name": "8051 loop time", "expr": "t = n · Σ cycles · 12 / f_osc", "note": ""},
    {"name": "RV32I loop time", "expr": "t = n · (instructions + stalls + 2·taken) / f", "note": ""}
  ],
  "workedExample": {
    "problem": "Sum 1…100: count instructions and time on both boards (8051 at 11.0592 MHz, RV32I at 50 MHz).",
    "solution": "8051 (16-bit sum with ADD/ADDC): ≈ 705 instructions, 807 machine cycles → **0.88 ms**. RV32I: 305 instructions, 507 cycles → **10 µs**. The RV32I runs fewer instructions here because its 32-bit registers need no carry handling, and it runs at a higher clock with ≈ 1.7 CPI. (This is the Phase 5 acceptance practical.)"
  },
  "examples": [
    {"title": "8051: sum of 1..100", "style": "asm8051", "language": "asm8051", "code": "        ORG 0\n        MOV R2,#100\n        MOV R0,#0          ; low byte\n        MOV R1,#0          ; high byte\nLOOP:   MOV A,R0\n        ADD A,R2\n        MOV R0,A\n        MOV A,R1\n        ADDC A,#0\n        MOV R1,A\n        DJNZ R2,LOOP\n        MOV 30H,R0\n        MOV 31H,R1\nDONE:   SJMP DONE\n        END", "explain": "5050 = 13BAH ends up in 31H:30H."},
    {"title": "RV32I: sum of 1..100", "style": "rv32i", "language": "rv32i", "code": ".text\nmain:\n    li   t0, 100\n    li   a0, 0\nloop:\n    add  a0, a0, t0\n    addi t0, t0, -1\n    bnez t0, loop\n    la   t1, result\n    sw   a0, 0(t1)\ndone:\n    j    done\n.data\nresult: .word 0", "explain": "Same algorithm, load/store style."}
  ],
  "tryIt": {
    "title": "8051 vs RV32I",
    "boards": ["8051", "RV32I"],
    "code": [
      {"name": "sum.asm", "language": "asm8051", "board": "U1", "source": "        ORG 0\n        MOV R2,#100\n        MOV R0,#0\n        MOV R1,#0\nLOOP:   MOV A,R0\n        ADD A,R2\n        MOV R0,A\n        MOV A,R1\n        ADDC A,#0\n        MOV R1,A\n        DJNZ R2,LOOP\n        MOV 30H,R0\n        MOV 31H,R1\nDONE:   SJMP DONE\n        END\n"},
      {"name": "sum.s", "language": "rv32i", "board": "U2", "source": ".text\nmain:\n    li   t0, 100\n    li   a0, 0\nloop:\n    add  a0, a0, t0\n    addi t0, t0, -1\n    bnez t0, loop\n    la   t1, result\n    sw   a0, 0(t1)\ndone:\n    j    done\n.data\nresult: .word 0\n"}
    ],
    "hint": "Connect each board's GND to a ground symbol, run, then pin the run on the Compare tab. Change the 8051 crystal and pin again."
  },
  "quiz": [
    {"q": "DJNZ R7, LOOP does…", "options": ["jump if R7 = 0", "decrement R7, jump if not zero", "compare R7 with LOOP", "divide"], "answer": 1, "explain": "Decrement and Jump if Not Zero."},
    {"q": "In RV32I the return address of `call` is stored in…", "options": ["the stack", "ra (x1)", "sp", "a0"], "answer": 1, "explain": "Nested calls must save ra themselves."},
    {"q": "Why end an 8051 program with SJMP $?", "options": ["to save power", "otherwise the CPU runs into unused memory", "to reset", "for the stack"], "answer": 1, "explain": "Erased flash (FFH) executes as MOV R7,A."},
    {"q": "ADDC is needed on the 8051 for a 16-bit sum because…", "options": ["registers are 8-bit; the carry from the low byte must be added", "ADD is slow", "of interrupts", "of the stack"], "answer": 0, "explain": "Multi-byte arithmetic propagates carry."},
    {"q": "MMIO on the RV32I board is accessed with…", "options": ["IN/OUT", "lw/sw to 0x4000xxxx", "special registers", "ecall only"], "answer": 1, "explain": "Memory-mapped I/O."}
  ],
  "viva": [
    {"q": "Why might the RV32I need fewer instructions here than the 8051?", "a": "Its 32-bit registers hold the whole sum, so no carry handling is needed; on the 8051 every 16-bit add costs several 8-bit instructions."},
    {"q": "Why do assembly programmers care about cycle counts?", "a": "Delay loops, bit-banged protocols and interrupt latency depend on exact timing; knowing the cycles per instruction allows precise timing without hardware timers."}
  ]
}
```
## Same task, two machines

| Concept | 8051 | RV32I |
|---|---|---|
| Load a constant | `MOV R2,#100` | `li t0, 100` |
| Add | `ADD A,R2` (A is implicit) | `add a0, a0, t0` |
| Loop | `DJNZ R2,LOOP` | `addi t0,t0,-1` / `bnez t0,loop` |
| Call / return | `LCALL SUB` / `RET` | `call sub` / `ret` |
| Stack | `PUSH 30H` / `POP 30H` (SP grows up) | `addi sp,sp,-4` / `sw ra,0(sp)` (grows down) |
| I/O | `MOV P1,A`, `SETB P1.0` | `sw t1, 4(t0)` with t0 = 0x40000000 |
| End | `SJMP $` | `j .` or `li a7,10` + `ecall` |

## Subroutines

On the 8051, `LCALL` pushes the return address onto the internal-RAM stack and `RET` pops it — move SP above the register banks you use (`MOV SP,#5FH`). On RV32I, `jal ra, sub` puts the return address in **ra**; a subroutine that calls another must save ra on the stack first.

## Tables

```
        MOV DPTR,#TABLE
        MOVC A,@A+DPTR      ; A = TABLE[A]
TABLE:  DB 3FH,06H,5BH,4FH  ; 7-segment codes
```

On RV32I put tables in `.data` and use `la` + `lbu t1, 0(t0)`.

## Measuring

Run both programs in one practical, pin the run on the **Compare** tab, change something (algorithm, clock) and pin again. The bar chart shows time, cycles, instructions and code size side by side — use it to discuss, with numbers, how instruction-set design affects performance.
