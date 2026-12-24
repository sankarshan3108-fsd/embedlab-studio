package com.embedlab.app.ui.code;

import com.embedlab.isa.arm.ArmAssembler;
import com.embedlab.isa.arm.ArmCore;
import com.embedlab.isa.arm.ArmHarness;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/** The exported .s (vector table written out) assembles and runs like the simulated program with the Auto vector table. */
class ArmExportTest {

    static final String EXP9 = """
            .text
            .global _start
            _start:
                MSR   CPSR_c, #0x10
                MOV   R0, #0x55
                SWI   #0x01
                B     .
            swi_handler:
                MRS   R1, SPSR
                ADD   R0, R0, #1
                MOVS  PC, LR
            """;

    @Test void exportedFileRunsTheSameWithoutTheAid() {
        ArmAssembler.Result sim = ArmHarness.assemble("modes.s", EXP9, true);
        String exported = ArmTools.exportSource("modes.s", EXP9, sim, true);
        assertTrue(exported.contains("B     swi_handler        @ 0x08 SWI"), exported);
        ArmAssembler.Result own = ArmHarness.assemble("modes.s", exported, false);
        assertTrue(own.ok(), own.asm.diagnostics.toString());
        assertEquals(sim.symbol("swi_handler"), own.symbol("swi_handler"), "same addresses: code starts at 0x40 in both");
        ArmHarness.Outcome o = ArmHarness.call(own, null, null, null, null, 1000);
        assertEquals(0x56, o.reg(0));
        assertEquals(0x10, o.reg(1));
        assertEquals(ArmCore.USR, o.cpsr() & 0x1F);
    }
}
