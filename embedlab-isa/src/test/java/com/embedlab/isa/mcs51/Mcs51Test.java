package com.embedlab.isa.mcs51;

import com.embedlab.isa.Machine;
import com.embedlab.isa.asm.AsmResult;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class Mcs51Test {

    static final double XTAL = 11_059_200;

    static Mcs51 load(String src) {
        AsmResult r = Mcs51Asm.assemble("t.asm", src);
        assertTrue(r.ok(), r.diagnostics.toString());
        return new Mcs51(r.image, XTAL, 5.0);
    }

    /** Run until the program reaches the label DONE (an SJMP $ loop). */
    static Mcs51 runToDone(String src) {
        AsmResult r = Mcs51Asm.assemble("t.asm", src);
        assertTrue(r.ok(), r.diagnostics.toString());
        Mcs51 m = new Mcs51(r.image, XTAL, 5.0);
        long done = r.symbols.get("DONE");
        m.setBreakpoints(Set.of(done));
        Machine.Stop s;
        int guard = 0;
        do { s = m.run(m.clocks() + 120_000_000L); } while (s == Machine.Stop.PIN_CHANGE && guard++ < 100_000);
        assertEquals(Machine.Stop.BREAKPOINT, s, "fault: " + m.fault());
        return m;
    }

    @Test void opcodeTableIsComplete() {
        int n = 0;
        for (int i = 0; i < 256; i++) if (Mcs51Isa.BY_OPCODE[i] != null) n++;
        assertEquals(255, n);
        assertNull(Mcs51Isa.BY_OPCODE[0xA5]);
        assertEquals(4, Mcs51Isa.BY_OPCODE[0xA4].cycles());       // MUL AB
        assertEquals(2, Mcs51Isa.BY_OPCODE[0x90].cycles());       // MOV DPTR,#
        assertEquals(3, Mcs51Isa.BY_OPCODE[0x85].bytes());        // MOV dir,dir
    }

    @Test void encodingAndListing() {
        AsmResult r = Mcs51Asm.assemble("t.asm", """
                        ORG 0
                START:  MOV A,#55H       ; 74 55
                        MOV P1,A         ; F5 90
                        MOV 30H,31H      ; 85 31 30 (source first)
                        SETB P1.0        ; D2 90
                        CJNE R2,#10,START
                        AJMP START
                        LCALL SUB
                        SJMP $
                SUB:    RET
                """);
        assertTrue(r.ok(), r.diagnostics.toString());
        byte[] expect = {0x74, 0x55, (byte) 0xF5, (byte) 0x90, (byte) 0x85, 0x31, 0x30, (byte) 0xD2, (byte) 0x90,
                (byte) 0xBA, 0x0A, (byte) 0xF4, 0x01, 0x00, 0x12, 0x00, 0x13, (byte) 0x80, (byte) 0xFE, 0x22};
        assertArrayEquals(expect, r.image);
        assertEquals(20, r.codeSize);
        assertEquals(4, r.lineAt(4));                              // MOV 30H,31H is on line 4
        String[] d = Mcs51Isa.disassemble(a -> r.image[a], 4);
        assertEquals("MOV 30H, 31H", d[0]);
        assertEquals("SETB P1.0", Mcs51Isa.disassemble(a -> r.image[a], 7)[0]);
    }

    @Test void helpfulErrors() {
        AsmResult r = Mcs51Asm.assemble("t.asm", "MOVV A,#1\nMOV A,B,C\nSJMP FARAWAY\nORG 300H\nFARAWAY: NOP\nMOV R0,#300\nJMP NOWHERE");
        assertFalse(r.ok());
        List<String> msgs = r.errors().stream().map(e -> e.line() + ":" + e.message() + "|" + e.hint()).toList();
        assertTrue(msgs.get(0).startsWith("1:unknown instruction 'MOVV'") && msgs.get(0).contains("Did you mean MOV"), msgs.toString());
        assertTrue(msgs.get(1).startsWith("2:") && msgs.get(1).contains("Valid forms"), msgs.toString());
        assertTrue(msgs.stream().anyMatch(m -> m.startsWith("3:") && m.contains("too far")), msgs.toString());
        assertTrue(msgs.stream().anyMatch(m -> m.startsWith("6:") && m.contains("does not fit in 8 bits")), msgs.toString());
        assertTrue(msgs.stream().anyMatch(m -> m.startsWith("7:unknown symbol 'NOWHERE'")), msgs.toString());
    }

    @Test void arithmeticFlags() {
        Mcs51 m = runToDone("""
                MOV A,#0C8H
                ADD A,#64H        ; 200 + 100 = 300 → 2CH, CY=1
                MOV 30H,A
                MOV 31H,PSW
                MOV A,#7FH
                ADD A,#1          ; signed overflow
                MOV 32H,PSW
                CLR C
                MOV A,#10H
                SUBB A,#20H       ; borrow
                MOV 33H,A
                MOV 34H,PSW
                MOV A,#38H
                ADD A,#29H        ; BCD 38 + 29 = 67
                DA A
                MOV 35H,A
                MOV A,#25
                MOV B,#12
                MUL AB            ; 300 = 012CH
                MOV 36H,A
                MOV 37H,B
                MOV A,#200
                MOV B,#7
                DIV AB            ; 28 rem 4
                MOV 38H,A
                MOV 39H,B
                MOV A,#81H
                RLC A             ; CY was 0 after DIV → 02H, CY=1
                MOV 3AH,A
                MOV 3BH,PSW
                DONE: SJMP DONE
                """);
        assertEquals(0x2C, m.direct(0x30));
        assertEquals(0x80, m.direct(0x31) & 0x80, "CY");
        assertEquals(0x04, m.direct(0x32) & 0x04, "OV");
        assertEquals(0xF0, m.direct(0x33));
        assertEquals(0x80, m.direct(0x34) & 0x80, "borrow");
        assertEquals(0x67, m.direct(0x35));
        assertEquals(0x2C, m.direct(0x36));
        assertEquals(0x01, m.direct(0x37));
        assertEquals(28, m.direct(0x38));
        assertEquals(4, m.direct(0x39));
        assertEquals(0x02, m.direct(0x3A));
        assertEquals(0x80, m.direct(0x3B) & 0x80);
    }

    @Test void loopsTablesAndStackTiming() {
        Mcs51 m = runToDone("""
                ORG 0
                LJMP MAIN
                ORG 30H
                MAIN: MOV DPTR,#TABLE
                      MOV R0,#40H
                      MOV R7,#5
                NEXT: CLR A
                      MOVC A,@A+DPTR
                      MOV @R0,A
                      INC R0
                      INC DPTR
                      DJNZ R7,NEXT
                      PUSH 40H
                      POP 50H
                      ACALL SUB
                DONE: SJMP DONE
                SUB:  MOV 51H,SP
                      RET
                TABLE: DB 1,4,9,16,25
                """);
        assertEquals(1, m.direct(0x40));
        assertEquals(25, m.direct(0x44));
        assertEquals(1, m.direct(0x50));
        assertEquals(0x09, m.direct(0x51), "SP 07 + 2 bytes of return address");
        // LJMP 2 + MOV DPTR 2 + 2×MOV 1 + 5×(CLR1+MOVC2+MOV1+INC1+INC DPTR 2+DJNZ 2) + PUSH 2 + POP 2 + ACALL 2 + MOV 2 + RET 2
        assertEquals(2 + 2 + 2 + 5 * 9 + 2 + 2 + 2 + 2 + 2, m.stats().cpuCycles);
        assertEquals(m.stats().cpuCycles * 12, m.clocks());
        m.step();                                                  // execute the SJMP DONE once
        assertNotNull(m.endStats(), "SJMP $ marks the end of the program");
        assertEquals(2 + 2 + 2 + 5 * 9 + 2 + 2 + 2 + 2 + 2, m.endStats().cpuCycles);
    }

    @Test void timerMode1DelayIsExact() {
        // 50 ms delay with Timer 0 mode 1 at 11.0592 MHz: 46080 counts → TH0:TL0 = 4C00H
        Mcs51 m = runToDone("""
                MOV TMOD,#01H
                MOV TH0,#4CH
                MOV TL0,#00H
                SETB TR0
                WAIT: JNB TF0,WAIT
                CLR TR0
                CLR TF0
                DONE: SJMP DONE
                """);
        double t = m.clocks() / XTAL;
        assertEquals(0.05, t, 0.00002, "50 ms ± a few machine cycles");
    }

    @Test void serialMode1At9600Baud() {
        Mcs51 m = load("""
                MOV TMOD,#20H
                MOV TH1,#0FDH
                MOV SCON,#50H
                SETB TR1
                MOV A,#'O'
                ACALL SEND
                MOV A,#'K'
                ACALL SEND
                DONE: SJMP DONE
                SEND: MOV SBUF,A
                      JNB TI,$
                      CLR TI
                      RET
                """);
        List<Integer> sent = new ArrayList<>();
        List<Long> at = new ArrayList<>();
        m.setSerialListener((p, v, c) -> { sent.add(v); at.add(c); });
        int edges = 0;
        while (m.clocks() < XTAL * 0.01) if (m.run((long) (XTAL * 0.01)) == Machine.Stop.PIN_CHANGE) edges++;
        assertEquals(List.of((int) 'O', (int) 'K'), sent);
        assertEquals(9600, m.uartBaud(0), 1e-6);
        assertTrue(edges >= 6, "TXD toggles bit by bit: " + edges);
        double frame = (at.get(1) - at.get(0)) / XTAL;
        assertTrue(frame > 10 / 9600.0 * 0.99 && frame < 10 / 9600.0 * 1.2, "one frame apart: " + frame);
    }

    @Test void receiveAndInterrupts() {
        Mcs51 m = load("""
                ORG 0
                LJMP MAIN
                ORG 03H
                LJMP EXT0
                ORG 0BH
                LJMP T0ISR
                ORG 23H
                LJMP SER
                ORG 40H
                MAIN: MOV TMOD,#22H     ; T1 baud, T0 8-bit auto-reload
                      MOV TH1,#0FDH
                      MOV TH0,#0
                      MOV SCON,#50H
                      SETB TR1
                      SETB TR0
                      SETB IT0          ; INT0 on falling edge
                      MOV IE,#93H       ; EA, ES, ET0, EX0
                      SJMP $
                T0ISR: INC 30H
                       RETI
                EXT0: INC 31H
                      RETI
                SER:  JNB RI,SKIP
                      CLR RI
                      MOV 32H,SBUF
                SKIP: RETI
                """);
        m.run((long) (XTAL * 0.002));
        m.uartReceive(0, new byte[]{0x5A});
        m.run((long) (XTAL * 0.004));
        m.sampleInput(26, 0, false);       // INT0 low
        m.run((long) (XTAL * 0.005));
        m.sampleInput(26, 5, false);
        m.run((long) (XTAL * 0.010));
        assertEquals(0x5A, m.direct(0x32));
        assertEquals(1, m.direct(0x31));
        // T0 overflows every 256 machine cycles = 277.8 µs → 36 in 10 ms (counter wraps at 8 bits)
        assertEquals(36, m.direct(0x30), 1);
        assertEquals(m.direct(0x30) + 2, m.stats().interrupts, "timer + external + serial");
    }

    @Test void portsAreQuasiBidirectional() {
        Mcs51 m = load("""
                MOV P1,#0F0H
                MOV P0,#0FEH
                MOV A,P2           ; reads the pins
                MOV 30H,A
                DONE: SJMP DONE
                """);
        assertEquals(Machine.Stop.PIN_CHANGE, m.run(1_000_000));
        assertEquals(com.embedlab.core.PinDrive.Mode.DRIVE, m.pinDrive(8).mode());          // P1.0 = 0: strong low
        assertEquals(0.0, m.pinDrive(8).voltage());
        assertEquals(com.embedlab.core.PinDrive.Mode.PULL_UP, m.pinDrive(12).mode());       // P1.4 = 1: weak pull-up only
        assertEquals(Mcs51.WEAK_PULLUP_R, m.pinDrive(12).resistance());
        m.run(1_000_000);
        assertEquals(com.embedlab.core.PinDrive.Mode.OPEN_DRAIN_LOW, m.pinDrive(0).mode()); // P0.0 = 0
        assertEquals(com.embedlab.core.PinDrive.Mode.HIGH_Z, m.pinDrive(1).mode());         // P0.1 = 1: open drain, floats
        m.sampleInput(17, 0, false);                                                       // something pulls P2.1 low
        m.run(1_000_000);
        assertEquals(0xFD, m.direct(0x30));
    }

    @Test void runningOffTheEndWarns() {
        Mcs51 m = load("MOV A,#1");
        m.run(10_000);
        assertTrue(m.drainWarnings().stream().anyMatch(w -> w.contains("SJMP $")));
    }
}
