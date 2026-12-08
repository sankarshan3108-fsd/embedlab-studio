package com.embedlab.clang.interp;

/**
 * Approximate cycle costs of the C interpreter's timing model (roughly a Cortex-M3-class 32-bit core with
 * single-cycle multiply, ~12-cycle divide and software floating point). Shown to students as "Approximate timing".
 */
public final class Costs {
    private Costs() {}

    public static final int LITERAL = 1;
    public static final int LOAD = 2;
    public static final int STORE = 2;
    public static final int ALU = 1;
    public static final int MUL = 1;
    public static final int DIV = 12;
    public static final int FLOAT_ADD = 20;
    public static final int FLOAT_MUL = 25;
    public static final int FLOAT_DIV = 60;
    /** double operations cost twice the float ones. */
    public static final int DOUBLE_FACTOR = 2;
    public static final int BRANCH = 2;
    public static final int CALL = 6;
    public static final int PER_ARG = 1;
    public static final int RETURN = 4;

    public static final String DESCRIPTION = "Approximate timing: load/store 2 cycles, ALU 1, multiply 1, divide 12, "
            + "branch 2, call 6 (+1 per argument), return 4, float add 20 / mul 25 / div 60 (double ×2), "
            + "interrupt entry 12 and exit 10 cycles.";
}
