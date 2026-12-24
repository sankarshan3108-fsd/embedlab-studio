# Module III — Embedded Processors

<!-- topic -->
```json
{
 "id": "m3-arm-arch",
 "title": "The ARM7TDMI architecture",
 "summary": "32-bit RISC, 3-stage pipeline, 16 visible registers, CPSR, processor modes and banked registers.",
 "objectives": [
  "Name the special registers R13–R15",
  "Decode the CPSR flags and mode bits"
 ],
 "keyPoints": [
  "R13 = SP, R14 = LR, R15 = PC (reads as current + 8 in ARM state)",
  "CPSR: N Z C V … I F T M[4:0]",
  "Modes: usr 0x10, fiq 0x11, irq 0x12, svc 0x13, abt 0x17, und 0x1B, sys 0x1F",
  "Banked SP/LR per privileged mode, R8–R12 also for FIQ"
 ],
 "tags": [
  "exp:exp07",
  "exp:exp09"
 ],
 "quiz": [
  {
   "q": "R14 in ARM is the:",
   "options": [
    "Stack pointer",
    "Link register",
    "Program counter",
    "Status register"
   ],
   "answer": 1,
   "explain": ""
  },
  {
   "q": "The mode bits for Supervisor mode are:",
   "options": [
    "0x10",
    "0x12",
    "0x13",
    "0x1F"
   ],
   "answer": 2,
   "explain": ""
  },
  {
   "q": "Reading PC in ARM state gives:",
   "options": [
    "The current instruction address",
    "Current + 4",
    "Current + 8",
    "The return address"
   ],
   "answer": 2,
   "explain": "Three-stage pipeline."
  },
  {
   "q": "Which mode banks R8–R12 as well as SP and LR?",
   "options": [
    "IRQ",
    "SVC",
    "FIQ",
    "User"
   ],
   "answer": 2,
   "explain": ""
  },
  {
   "q": "User and System mode share:",
   "options": [
    "The same registers",
    "A private SPSR",
    "Different PCs",
    "Different flags"
   ],
   "answer": 0,
   "explain": ""
  }
 ],
 "viva": [
  {
   "q": "Why do privileged modes have banked SP registers?",
   "a": "Each exception handler gets its own stack without having to save the interrupted code's SP first."
  }
 ]
}
```
The **ARM7TDMI** is a 32-bit load/store RISC core with a three-stage pipeline (fetch, decode, execute). In ARM state
every instruction is 32 bits; reading the PC gives the address of the current instruction + 8 because of the pipeline.

Sixteen registers are visible at a time: R0–R12 general purpose, **R13 (SP)** stack pointer, **R14 (LR)** link register
(return address of BL) and **R15 (PC)**. The **CPSR** holds the condition flags N (negative), Z (zero), C (carry) and V
(overflow), the interrupt-disable bits I and F, the Thumb bit T and the mode bits M[4:0].

Privileged modes (FIQ, IRQ, SVC, Abort, Undefined) have their own **banked** SP and LR — and FIQ also R8–R12 — plus an
**SPSR** that saves the CPSR of the interrupted code.

<!-- topic -->
```json
{
 "id": "m3-arm-isa",
 "title": "Data processing, multiply and condition flags",
 "summary": "ADD/SUB/MUL/MLA, the S suffix, flag semantics and conditional execution.",
 "objectives": [
  "Predict N, Z, C, V after an instruction",
  "Use MLA for multiply-accumulate"
 ],
 "keyPoints": [
  "Flags change only with the S suffix (or CMP/CMN/TST/TEQ)",
  "For subtraction C = NOT borrow",
  "MLA Rd, Rm, Rs, Rn: Rd = Rm × Rs + Rn",
  "Every instruction can be conditional (ADDEQ, BNE …)"
 ],
 "tags": [
  "exp:exp07"
 ],
 "quiz": [
  {
   "q": "Which instruction updates the flags?",
   "options": [
    "ADD R0, R1, R2",
    "ADDS R0, R1, R2",
    "MOV R0, R1",
    "B label"
   ],
   "answer": 1,
   "explain": ""
  },
  {
   "q": "After SUBS R5, R4, #76 with R4 = 76, C is:",
   "options": [
    "0",
    "1",
    "Unchanged",
    "Undefined"
   ],
   "answer": 1,
   "explain": "No borrow occurred."
  },
  {
   "q": "MLA R4, R2, R3, R4 computes:",
   "options": [
    "R4 = R2 + R3 + R4",
    "R4 = R2 × R3 + R4",
    "R4 = R2 × R3",
    "R4 = R2 − R3"
   ],
   "answer": 1,
   "explain": ""
  },
  {
   "q": "V is set when:",
   "options": [
    "The result is zero",
    "Unsigned carry occurs",
    "Signed overflow occurs",
    "The result is negative"
   ],
   "answer": 2,
   "explain": ""
  },
  {
   "q": "BNE branches when:",
   "options": [
    "Z = 1",
    "Z = 0",
    "C = 1",
    "N = 1"
   ],
   "answer": 1,
   "explain": ""
  }
 ],
 "viva": [
  {
   "q": "What is the multiply-accumulate operation used for?",
   "a": "Dot products and FIR filters: each step adds a product to a running sum, done in one MLA instruction."
  }
 ]
}
```
Data-processing instructions take a destination, a first operand register and a flexible second operand (an 8-bit
immediate rotated by an even amount, a register, or a shifted register). With the **S** suffix they update the flags:
N = bit 31 of the result, Z = result is zero, C = carry out (for subtraction: 1 when **no borrow**), V = signed overflow.

`MUL Rd, Rm, Rs` multiplies; `MLA Rd, Rm, Rs, Rn` multiplies and adds — the multiply-accumulate at the heart of
filters and dot products. On ARMv4, Rd must differ from Rm.

Every ARM instruction has a 4-bit condition field, so `SUBS` followed by `BNE` or `ADDEQ` implements decisions without
a separate compare.

<!-- topic -->
```json
{
 "id": "m3-addressing",
 "title": "Load/store and addressing modes",
 "summary": "Immediate offset, register offset, pre-indexed with write-back and post-indexed addressing.",
 "objectives": [
  "Trace the address and the base register for each mode",
  "Choose post-indexed addressing for array traversal"
 ],
 "keyPoints": [
  "[Rn, #off]: address Rn + off, Rn unchanged",
  "[Rn, #off]!: address Rn + off, Rn updated",
  "[Rn], #off: address Rn, then Rn += off",
  "LDR 3 cycles, STR 2 cycles on the ARM7TDMI"
 ],
 "tags": [
  "exp:exp08"
 ],
 "quiz": [
  {
   "q": "LDR R2, [R0, #4] leaves R0:",
   "options": [
    "Unchanged",
    "Increased by 4",
    "Decreased by 4",
    "Zero"
   ],
   "answer": 0,
   "explain": ""
  },
  {
   "q": "LDR R4, [R0], #4 is:",
   "options": [
    "Pre-indexed",
    "Post-indexed",
    "PC-relative",
    "Register offset"
   ],
   "answer": 1,
   "explain": ""
  },
  {
   "q": "After N iterations of a post-indexed word loop, R0 has advanced by:",
   "options": [
    "N",
    "2N",
    "4N",
    "8N"
   ],
   "answer": 2,
   "explain": ""
  },
  {
   "q": "LDR on the ARM7TDMI takes about:",
   "options": [
    "1 cycle",
    "2 cycles",
    "3 cycles",
    "10 cycles"
   ],
   "answer": 2,
   "explain": "1S + 1N + 1I."
  },
  {
   "q": "The '!' in [R0, #4]! means:",
   "options": [
    "Write the address back to R0",
    "Load a byte",
    "Ignore alignment",
    "Load into the PC"
   ],
   "answer": 0,
   "explain": ""
  }
 ],
 "viva": [
  {
   "q": "Why is ARM called a load/store architecture?",
   "a": "Only load/store instructions access memory; all arithmetic works on registers."
  }
 ]
}
```
ARM accesses memory only with loads and stores. The address is a base register plus an offset:

| Syntax | Address used | Base register afterwards |
|---|---|---|
| `LDR R2, [R0, #4]` | R0 + 4 | unchanged |
| `LDR R2, [R0, #4]!` | R0 + 4 | R0 + 4 (pre-indexed) |
| `LDR R2, [R0], #4` | R0 | R0 + 4 (post-indexed) |
| `LDR R2, [R0, R1, LSL #2]` | R0 + R1 × 4 | unchanged |

Post-indexed addressing walks through an array with one instruction per element: after N iterations the pointer has
advanced by 4 × N bytes for 32-bit words.

<!-- topic -->
```json
{
 "id": "m3-exceptions",
 "title": "Exceptions, SWI, IRQ and the vector table",
 "summary": "Exception entry and return, the vector table, SWI, IRQ through the LPC2148 VIC.",
 "objectives": [
  "Describe what the core does on exception entry",
  "Return correctly from SWI and IRQ handlers"
 ],
 "keyPoints": [
  "Vectors: 0x00 reset, 0x04 undef, 0x08 SWI, 0x0C/0x10 aborts, 0x18 IRQ, 0x1C FIQ",
  "Entry: SPSR ← CPSR, mode change, I = 1, LR ← return address, PC ← vector",
  "SWI return: MOVS PC, LR; IRQ return: SUBS PC, LR, #4",
  "LPC2148: IRQ vector LDR PC, [PC, #-0xFF0] reads VICVectAddr; write VICVectAddr = 0 at the end"
 ],
 "tags": [
  "exp:exp09"
 ],
 "quiz": [
  {
   "q": "The SWI vector is at:",
   "options": [
    "0x00",
    "0x04",
    "0x08",
    "0x18"
   ],
   "answer": 2,
   "explain": ""
  },
  {
   "q": "The correct return from an IRQ handler is:",
   "options": [
    "MOV PC, LR",
    "MOVS PC, LR",
    "SUBS PC, LR, #4",
    "BX LR"
   ],
   "answer": 2,
   "explain": ""
  },
  {
   "q": "On exception entry the CPSR is copied to:",
   "options": [
    "R0",
    "The SPSR of the new mode",
    "The stack",
    "VICVectAddr"
   ],
   "answer": 1,
   "explain": ""
  },
  {
   "q": "On the LPC2148, writing VICVectAddr at the end of an ISR:",
   "options": [
    "Disables the VIC",
    "Signals end of interrupt",
    "Resets the chip",
    "Changes the vector"
   ],
   "answer": 1,
   "explain": ""
  },
  {
   "q": "EXTINT is cleared by:",
   "options": [
    "Writing 0",
    "Writing 1 to the flag bit",
    "Reading it",
    "A reset only"
   ],
   "answer": 1,
   "explain": "Write-1-to-clear."
  }
 ],
 "viva": [
  {
   "q": "Why does the manual's Exp 9 code need a vector table?",
   "a": "Exceptions jump to fixed addresses; without branches at 0x08 and 0x18 the SWI and IRQ would execute whatever happens to be there."
  }
 ]
}
```
An **exception** (reset, undefined instruction, SWI, abort, IRQ, FIQ) makes the core save the CPSR in the new mode's
SPSR, switch mode, disable IRQs, store the return address in the banked LR and jump to a fixed **vector** address. The
vector table at 0x00–0x1C therefore needs a branch to each handler.

**SWI** (software interrupt) is how User-mode code requests a privileged service; its handler returns with
`MOVS PC, LR`, which also restores the CPSR. For an **IRQ** the LR is one instruction ahead, so the return is
`SUBS PC, LR, #4`.

On the LPC2148 the **VIC** prioritises interrupt sources and holds the address of the active handler in
**VICVectAddr**; the classic IRQ vector `LDR PC, [PC, #-0xFF0]` jumps straight to it. Each handler clears its source
(e.g. writing 1 to EXTINT) and ends with `VICVectAddr = 0`.
