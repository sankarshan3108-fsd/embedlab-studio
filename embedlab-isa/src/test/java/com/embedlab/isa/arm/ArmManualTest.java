package com.embedlab.isa.arm;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** The 25CS211 ARM assembly programs (Exp 7, 8, 9) assemble and run exactly as the manual states. */
class ArmManualTest {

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

    private static ArmAssembler.Result asm(String src) {
        ArmAssembler.Result r = ArmHarness.assemble("test.s", src, true);
        assertTrue(r.ok(), r.asm.diagnostics.toString());
        return r;
    }

    @Test void exp7MacAndFlags() {
        ArmHarness.Outcome o = ArmHarness.call(asm(EXP7_STATIC), "mac_static_test", null, null, null, 1000);
        assertTrue(o.returned(), o.stop() + " " + o.fault());
        assertEquals(76, o.reg(4));
        assertEquals(0x4C, o.reg(4));
        assertEquals(0, o.reg(5));
        assertEquals("N0 Z1 C1 V0", ArmCore.flags(o.cpsr()).substring(0, 11), "SUBS 76 − 76: Z set, no borrow → C = 1");
        assertEquals(8, o.instructions());
    }

    @Test void exp8StaticOffsetsKeepBaseRegisters() {
        ArmHarness.Outcome o = ArmHarness.call(asm(EXP8_STATIC), "static_offset_copy", new int[]{0x40000100, 0x40000200},
                List.of(new ArmHarness.MemInit(0x40000100L, new int[]{100, 200})), List.of(new long[]{0x40000200L, 2}), 1000);
        assertTrue(o.returned());
        assertArrayEquals(new int[]{110, 210}, o.memoryAfter().get(0x40000200L));
        assertEquals(0x40000100, o.reg(0), "immediate offsets do not change R0");
        assertEquals(0x40000200, o.reg(1));
    }

    @Test void exp8DynamicAdvancesPointersByFourN() {
        int n = 5;
        ArmHarness.Outcome o = ArmHarness.call(asm(EXP8_DYNAMIC), "dynamic_buffer_scale", new int[]{0x40000100, 0x40000200, n, 3},
                List.of(new ArmHarness.MemInit(0x40000100L, new int[]{1, 2, 3, 4, 5})), List.of(new long[]{0x40000200L, 5}), 10_000);
        assertTrue(o.returned());
        assertEquals(0x40000100 + 4 * n, o.reg(0));
        assertEquals(0x40000200 + 4 * n, o.reg(1));
        assertEquals(0, o.reg(2));
        assertArrayEquals(new int[]{3, 6, 9, 12, 15}, o.memoryAfter().get(0x40000200L));
        // zero elements: the loop is skipped and nothing moves
        ArmHarness.Outcome z = ArmHarness.call(asm(EXP8_DYNAMIC), "dynamic_buffer_scale", new int[]{0x40000100, 0x40000200, 0, 3}, null, null, 100);
        assertEquals(0x40000100, z.reg(0));
        assertTrue(asm(EXP8_DYNAMIC).notes.stream().anyMatch(s -> s.contains("swapped")), "MUL R4, R4, R3 is encoded with Rd ≠ Rm");
    }

    @Test void exp9SwiModeSwitchAndReturn() {
        ArmAssembler.Result a = asm(EXP9_STATIC);
        assertTrue(a.vectorNote.contains("swi_handler"), a.vectorNote);
        // run to the SWI handler's first instruction and look at the mode
        ArmHarness.Outcome o = ArmHarness.call(a, null, null, null, null, 1000);
        assertEquals(ArmCore.Stop.IDLE, o.stop(), "back in the B . loop: " + o.fault());
        assertEquals(0x56, o.reg(0), "R0 0x55 → 0x56");
        assertEquals(0x10, o.reg(1), "SPSR_svc held the User CPSR 0x00000010");
        assertEquals(ArmCore.USR, o.cpsr() & 0x1F, "MOVS PC, LR restored User mode");
        assertEquals(0x10, o.core().spsr(ArmCore.SVC));
        // step through to the handler to check the SVC mode inside
        var mcu = new com.embedlab.mcu.lpc.Lpc2148Mcu("t", null);
        ArmCore core = ArmHarness.load(a, mcu);
        core.setPc(0);
        int seenMode = -1, seenSpsr = -1;
        for (int i = 0; i < 20; i++) {
            core.step();
            if (core.pc() == a.symbol("swi_handler")) { seenMode = core.mode(); seenSpsr = core.spsr(); break; }
        }
        assertEquals(0x13, seenMode, "SWI enters Supervisor mode 0x13");
        assertEquals(0x10, seenSpsr, "SPSR_svc = 0x00000010");
        assertEquals(0x93, core.cpsr() & 0xFF, "SVC with IRQs disabled (I = 1)");
    }

    @Test void encodingsMatchGnuAs() {
        ArmAssembler.Result r = asm("""
                start:
                    MOV R0, #12
                    MUL R4, R0, R1
                    MLA R4, R2, R3, R4
                    SUBS R5, R4, #76
                    BX LR
                    LDR R4, [R0], #4
                    STR R4, [R1], #4
                    MSR CPSR_c, #0x10
                    SWI #1
                    MRS R1, SPSR
                    MOVS PC, LR
                    SUBS PC, LR, #4
                    LDMFD SP!, {R0-R3, PC}^
                    PUSH {R4, LR}
                    LDR R0, =0x12345678
                    B .
                """);
        int[] expect = {0xE3A0000C, 0xE0040190, 0xE0244392, 0xE254504C, 0xE12FFF1E, 0xE4904004, 0xE4814004, 0xE321F010, 0xEF000001,
                0xE14F1000, 0xE1B0F00E, 0xE25EF004, 0xE8FD800F, 0xE92D4010};
        byte[] img = r.asm.image;
        for (int i = 0; i < expect.length; i++) {
            int off = (int) ArmAssembler.AUTO_CODE_BASE + 4 * i;
            int w = (img[off] & 0xFF) | (img[off + 1] & 0xFF) << 8 | (img[off + 2] & 0xFF) << 16 | (img[off + 3] & 0xFF) << 24;
            assertEquals(String.format("%08X", expect[i]), String.format("%08X", w), "instruction " + i + ": " + ArmDisassembler.disassemble(w, off));
        }
    }

    @Test void flagsOfArithmetic() {
        ArmHarness.Outcome o = ArmHarness.call(asm("""
                f:  MOV R0, #0x7FFFFFFF
                    ADDS R1, R0, #1       @ overflow: N1 Z0 C0 V1
                    MRS R2, CPSR
                    MOV R0, #0
                    SUBS R3, R0, #1       @ borrow: N1 C0
                    MRS R4, CPSR
                    MVN R0, #0
                    ADDS R5, R0, #1       @ carry out, zero: Z1 C1
                    MRS R6, CPSR
                    BX LR
                """), "f", null, null, null, 100);
        assertTrue(o.returned(), String.valueOf(o.fault()));
        assertEquals("N1 Z0 C0 V1", ArmCore.flags(o.reg(2)).substring(0, 11));
        assertEquals("N1 Z0 C0 V0", ArmCore.flags(o.reg(4)).substring(0, 11));
        assertEquals("N0 Z1 C1 V0", ArmCore.flags(o.reg(6)).substring(0, 11));
    }

    @Test void helpfulErrors() {
        ArmAssembler.Result r = ArmHarness.assemble("e.s", "MOV R0, #0x101\nLDRX R1, [R0]\nB nowhere\n.thumb\n", true);
        assertFalse(r.ok());
        String all = r.asm.diagnostics.toString();
        assertTrue(all.contains("cannot be encoded"), all);
        assertTrue(all.contains("Unknown instruction 'LDRX'"), all);
        assertTrue(all.contains("nowhere"), all);
        assertTrue(all.contains("Thumb"), all);
    }

    @Test void disassemblerRoundTrip() {
        assertEquals("MLA R4, R2, R3, R4", ArmDisassembler.disassemble(0xE0244392, 0));
        assertEquals("LDR R4, [R0], #4", ArmDisassembler.disassemble(0xE4904004, 0));
        assertEquals("SUBS R5, R4, #76", ArmDisassembler.disassemble(0xE254504C, 0));
        assertEquals("MSR CPSR_c, #0x10", ArmDisassembler.disassemble(0xE321F010, 0));
        assertEquals("MOVS PC, LR", ArmDisassembler.disassemble(0xE1B0F00E, 0));
    }
}
