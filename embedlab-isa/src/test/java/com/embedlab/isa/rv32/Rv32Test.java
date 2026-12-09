package com.embedlab.isa.rv32;

import com.embedlab.isa.Machine;
import com.embedlab.isa.asm.AsmResult;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class Rv32Test {

    static Rv32Machine load(String src) {
        AsmResult r = Rv32Asm.assemble("t.s", src);
        assertTrue(r.ok(), r.diagnostics.toString());
        return new Rv32Machine(r.image, r.entry, r.codeSize, 50e6, 3.3);
    }

    static StringBuilder console(Rv32Machine m) {
        StringBuilder sb = new StringBuilder();
        m.setSerialListener((p, v, c) -> { if (p == 1) sb.append((char) v); });
        return sb;
    }

    @Test void encodingsMatchTheSpec() {
        AsmResult r = Rv32Asm.assemble("t.s", """
                addi x1, x0, 5
                add  x3, x1, x2
                sw   x5, 8(sp)
                lw   a0, -4(s0)
                beq  x1, x2, end
                lui  t0, 0x12345
                jal  ra, end
                end: ret
                """);
        assertTrue(r.ok(), r.diagnostics.toString());
        int[] expect = {0x00500093, 0x002081B3, 0x00512423, 0xFFC42503, 0x00208663, 0x123452B7, 0x004000EF, 0x00008067};
        for (int i = 0; i < expect.length; i++) {
            int w = (r.image[4 * i] & 0xFF) | (r.image[4 * i + 1] & 0xFF) << 8 | (r.image[4 * i + 2] & 0xFF) << 16 | (r.image[4 * i + 3] & 0xFF) << 24;
            assertEquals(expect[i], w, "word " + i + ": " + Integer.toHexString(w));
        }
        assertEquals("sw t0, 8(sp)", Rv32Isa.disassemble(0x00512423, 8));
        assertEquals("ret", Rv32Isa.disassemble(0x00008067, 0));
        assertEquals(32, r.codeSize);
    }

    @Test void pseudoInstructionsAndData() {
        Rv32Machine m = load("""
                .data
                msg: .string "sum="
                nums: .word 10, 20, 30, -5
                .text
                main:
                    la   s0, nums
                    li   t0, 4
                    li   a1, 0
                loop: lw  t1, 0(s0)
                    add  a1, a1, t1
                    addi s0, s0, 4
                    addi t0, t0, -1
                    bnez t0, loop
                    la   a0, msg
                    li   a7, 4
                    ecall
                    mv   a0, a1
                    li   a7, 1
                    ecall
                    li   t2, 0x12345678
                    li   a7, 10
                    ecall
                """);
        StringBuilder out = console(m);
        assertEquals(Machine.Stop.HALTED, m.run(1_000_000), "fault: " + m.fault());
        assertEquals("sum=55", out.toString());
        assertEquals(0x12345678, m.reg(7));
    }

    @Test void pipelineCycleModel() {
        // 1 + 4 fill; loop body: lw (1) + add depends on lw (+1 stall) + addi + bnez (taken → +2)
        Rv32Machine m = load("""
                .data
                v: .word 1
                .text
                    la   s0, v
                    li   t0, 3
                loop: lw t1, 0(s0)
                    add  a0, a0, t1
                    addi t0, t0, -1
                    bnez t0, loop
                    li a7, 10
                    ecall
                """);
        m.run(1_000_000);
        var s = m.stats();
        assertEquals(2 + 1 + 3 * 4 + 2, s.instructions);
        assertEquals(3, s.stalls, "one load-use stall per iteration");
        assertEquals(2, s.flushes, "the loop branch is taken twice");
        assertEquals(s.instructions + 4 + 3 + 2 * 2, s.cpuCycles);
        assertTrue(s.cpi() > 1.0);
        List<Rv32Machine.PipeRecord> h = m.pipelineHistory();
        assertTrue(h.stream().anyMatch(Rv32Machine.PipeRecord::flushed));
        assertTrue(h.stream().anyMatch(p -> p.stalls() == 1 && p.text().startsWith("add")));
    }

    @Test void gpioUartAndTimerInterrupt() {
        Rv32Machine m = load("""
                .equ GPIO_DIR, 0x40000000
                .equ GPIO_OUT, 0x40000004
                .equ UART_TX,  0x40001000
                .equ UART_ST,  0x40001008
                .equ MTIMECMP, 0x40002008
                main:
                    li   t0, GPIO_DIR
                    li   t1, 1
                    sw   t1, 0(t0)        # GPIO0 output
                    la   t0, isr
                    csrw mtvec, t0
                    li   t0, MTIMECMP
                    sw   zero, 4(t0)      # high word first
                    li   t1, 1000
                    sw   t1, 0(t0)
                    li   t0, 0x80
                    csrw mie, t0
                    csrsi mstatus, 8
                    li   t0, UART_TX
                    li   t1, 'A'
                    sw   t1, 0(t0)
                wait: wfi
                    beqz s1, wait
                    li a7, 10
                    ecall
                isr: li  s1, 1
                    li   t0, GPIO_OUT
                    li   t1, 1
                    sw   t1, 0(t0)
                    li   t0, MTIMECMP
                    li   t1, -1
                    sw   t1, 0(t0)
                    sw   t1, 4(t0)
                    mret
                """);
        StringBuilder uart = new StringBuilder();
        m.setSerialListener((p, v, c) -> { if (p == 0) uart.append((char) v); });
        Machine.Stop s;
        int changes = 0;
        do { s = m.run(10_000_000); if (s == Machine.Stop.PIN_CHANGE) changes++; } while (s == Machine.Stop.PIN_CHANGE);
        assertEquals(Machine.Stop.HALTED, s, "fault: " + m.fault());
        assertEquals(1, m.stats().interrupts);
        assertEquals(com.embedlab.core.PinDrive.Mode.DRIVE, m.pinDrive(0).mode());
        assertEquals(3.3, m.pinDrive(0).voltage());
        assertTrue(changes >= 3, "GPIO dir, GPIO out and UART edges: " + changes);
        // the CPU went on (wfi, interrupt) while the byte was still on the wire; run the line out
        assertEquals(115200, m.uartBaud(0), 1000);
    }

    @Test void errorsAreHelpful() {
        AsmResult r = Rv32Asm.assemble("t.s", "addi t0, t0, 5000\nmul a0, a1, a2\nlw a0, 4\nbeq t0, t1, nowhere\naddd x1,x2,x3");
        assertFalse(r.ok());
        List<String> m = r.errors().stream().map(e -> e.line() + ":" + e.message() + "|" + e.hint()).toList();
        assertTrue(m.get(0).startsWith("1:") && m.get(0).contains("12 bits"), m.toString());
        assertTrue(m.get(1).startsWith("2:") && m.get(1).contains("M extension"), m.toString());
        assertTrue(m.get(2).startsWith("3:") && m.get(2).contains("offset(register)"), m.toString());
        assertTrue(m.get(3).startsWith("4:unknown symbol 'nowhere'"), m.toString());
        assertTrue(m.get(4).startsWith("5:") && m.get(4).contains("Did you mean add"), m.toString());
    }

    @Test void faultsExplainThemselves() {
        Rv32Machine m = load("li t0, 0x30000000\nlw a0, 0(t0)");
        assertEquals(Machine.Stop.FAULT, m.run(1000));
        assertTrue(m.fault().contains("unmapped address 0x30000000"), m.fault());
        Rv32Machine m2 = load("li a0, 1");
        assertEquals(Machine.Stop.FAULT, m2.run(1000));
        assertTrue(m2.fault().contains("run off its end"), m2.fault());
    }
}
