package com.embedlab.clang.interp;

/**
 * Approximate CPU-cycle cost of each kind of C operation on one target. The interpreter is a tree-walker, so these are
 * teaching estimates (labelled "approximate timing" in the UI), not cycle-exact compiler output.
 *
 * @param busyLoopCycles cycles per iteration of an empty counting loop (for (i = 0; i &lt; n; i++);), used to fast-forward
 *                       busy-wait delays
 * @param loopOverhead   cycles the Arduino core spends between two calls of loop() (task wrapper, serialEvent, watchdog)
 */
public record CostModel(String name, int literal, int load, int store, int alu, int mul, int div, int floatAdd, int floatMul,
                        int floatDiv, int doubleFactor, int branch, int call, int perArg, int ret, int busyLoopCycles,
                        int loopOverhead, String description) {

    /** ESP32 (Xtensa LX6, 240 MHz): single-precision FPU, double in software. */
    public static final CostModel ESP32 = new CostModel("ESP32", 1, 2, 2, 1, 2, 12, 4, 4, 24, 10, 2, 6, 1, 4, 3, 240,
            "Approximate timing (ESP32 at 240 MHz): load/store 2 cycles, ALU 1, multiply 2, divide 12, float add/multiply 4 "
                    + "(hardware FPU), float divide 24, double ×10 (software), call 6, attachInterrupt dispatch ≈ 480 cycles (2 µs), loop() wrapper ≈ 1 µs, Serial.available() ≈ 0.6 µs.");

    /** ATmega328P (AVR, 16 MHz, 8-bit): 32-bit operations take several instructions, all floating point is software. */
    public static final CostModel UNO = new CostModel("Uno", 1, 4, 4, 4, 10, 600, 120, 150, 500, 1, 2, 8, 2, 8, 4, 30,
            "Approximate timing (ATmega328P at 16 MHz, 8-bit): 32-bit load/store/ALU ≈ 4 cycles, multiply 10, divide ≈ 600, "
                    + "float add 120 / multiply 150 / divide 500 (software; double = float on AVR), call 8, interrupt dispatch ≈ 70 cycles.");

    /** ARM7TDMI-S (LPC2148 at 60 MHz, ARM state, gcc -O1 style). */
    public static final CostModel ARM7 = new CostModel("ARM7TDMI-S", 1, 3, 2, 1, 3, 40, 60, 70, 200, 2, 3, 6, 1, 5, 4, 0,
            "Approximate timing (LPC2148 ARM7TDMI-S at 60 MHz, ARM state): load 3 cycles, store 2, ALU 1, multiply 3, "
                    + "divide ≈ 40 (software), float add 60 / multiply 70 / divide 200 (software), empty counting loop 4 cycles per iteration.");
}
