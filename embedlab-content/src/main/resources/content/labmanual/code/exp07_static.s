@ ARM7 / Cortex-M Compatible Assembly Kernel (Static Test Vectors)
.syntax unified
.global mac_static_test
mac_static_test:
    MOV   R0, #12          @ Sample x[0] = 12
    MOV   R1, #3           @ Weight h[0] = 3
    MOV   R2, #10          @ Sample x[1] = 10
    MOV   R3, #4           @ Weight h[1] = 4
    MUL   R4, R0, R1       @ R4 = 12 * 3 = 36
    MLA   R4, R2, R3, R4   @ R4 = (10 * 4) + 36 = 76
    SUBS  R5, R4, #76      @ R5 = 0 -> Sets Zero (Z=1) flag in CPSR/APSR
    BX    LR
