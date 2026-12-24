package com.embedlab.workspace.sim;

/** The manual's ARM assembly programs (same text as embedlab-isa ArmManualTest). */
final class ManualArm {
    private ManualArm() {}

    static final String EXP7_STATIC = """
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
            """;

    static final String EXP8_STATIC = """
            .syntax unified
            .global static_offset_copy
            @ R0 = Source Address, R1 = Destination Address
            static_offset_copy:
                LDR   R2, [R0, #0]     @ Immediate offset 0
                ADD   R2, R2, #10      @ Brightness bias +10
                STR   R2, [R1, #0]
                LDR   R3, [R0, #4]     @ Immediate offset +4 bytes
                ADD   R3, R3, #10
                STR   R3, [R1, #4]
                BX    LR
            """;

    static final String EXP8_DYNAMIC = """
            .syntax unified
            .global dynamic_buffer_scale
            @ R0 = src_ptr, R1 = dst_ptr, R2 = element_count, R3 = scale_factor
            dynamic_buffer_scale:
                CMP   R2, #0
                BEQ   done
            loop_copy:
                LDR   R4, [R0], #4     @ Post-indexed addressing: load *R0, then R0 += 4
                MUL   R4, R4, R3       @ Scale pixel/sample dynamically
                STR   R4, [R1], #4     @ Post-indexed store: store *R1, then R1 += 4
                SUBS  R2, R2, #1       @ Decrement loop counter and update flags
                BNE   loop_copy
            done:
                BX    LR
            """;

    static final String EXP9_STATIC = """
            .text
            .global _start
            _start:
                MSR   CPSR_c, #0x10    @ Switch to User Mode (M[4:0] = 10000)
                MOV   R0, #0x55
                SWI   #0x01            @ Triggers Supervisor Mode (10011), saves CPSR to SPSR_svc
                B     .
            swi_handler:
                MRS   R1, SPSR         @ Read saved User CPSR from SPSR_svc
                ADD   R0, R0, #1       @ Execute privileged operation
                MOVS  PC, LR           @ Restore CPSR from SPSR_svc and return to User mode
            """;

}
