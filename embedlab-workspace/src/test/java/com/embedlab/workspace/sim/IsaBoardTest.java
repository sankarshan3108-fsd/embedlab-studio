package com.embedlab.workspace.sim;

import com.embedlab.circuit.api.PinDef;
import com.embedlab.circuit.erc.Erc;
import com.embedlab.circuit.model.Schematic;
import com.embedlab.circuit.model.Schematic.PlacedComponent;
import com.embedlab.circuit.model.Schematic.Pt;
import com.embedlab.circuit.netlist.Geometry;
import com.embedlab.circuit.netlist.NetlistBuilder;
import com.embedlab.circuit.parts.LedState;
import com.embedlab.circuit.registry.ComponentRegistry;
import com.embedlab.circuit.sim.CircuitEngine;
import com.embedlab.core.SimTime;
import com.embedlab.workspace.boards.IsaBoardModel;
import com.embedlab.workspace.model.Practical;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.util.List;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;

/** An 8051 board and an RV32I board in one circuit: blinking LEDs, serial text, weak 8051 pull-ups. */
@Timeout(value = 60, unit = TimeUnit.SECONDS)
class IsaBoardTest {

    private final ComponentRegistry reg = ComponentRegistry.loadDefault();

    static final String ASM_8051 = """
                    ORG 0
                    MOV TMOD,#21H      ; T1 mode 2 (baud), T0 mode 1 (delay)
                    MOV TH1,#0FDH      ; 9600 baud at 11.0592 MHz
                    MOV SCON,#50H
                    SETB TR1
                    SETB P2.0          ; P2.0 HIGH: only the weak pull-up drives the LED
                    MOV DPTR,#MSG
            SEND:   CLR A
                    MOVC A,@A+DPTR
                    JZ BLINK
                    MOV SBUF,A
                    JNB TI,$
                    CLR TI
                    INC DPTR
                    SJMP SEND
            BLINK:  CPL P1.0           ; LED is active-low: 5V - LED - R - P1.0
                    ACALL DELAY10
                    SJMP BLINK
            DELAY10: MOV TH0,#0DCH     ; 65536 - 9216 = DC00H → 10 ms
                    MOV TL0,#00H
                    SETB TR0
                    JNB TF0,$
                    CLR TR0
                    CLR TF0
                    RET
            MSG:    DB "HELLO 8051",13,10,0
            """;

    static final String ASM_RV32I = """
            .equ GPIO_DIR, 0x40000000
            .equ GPIO_TGL, 0x40000014
            .equ UART_TX,  0x40001000
            .equ UART_ST,  0x40001008
            .data
            msg: .string "HELLO RV32I\\n"
            .text
            main:
                li   t0, GPIO_DIR
                li   t1, 1
                sw   t1, 0(t0)        # GPIO0 is an output
                la   a1, msg
            send:
                lbu  t1, 0(a1)
                beqz t1, blink
                li   t0, UART_ST
            wait:
                lw   t2, 0(t0)
                andi t2, t2, 1
                bnez t2, wait         # wait while the transmitter is busy
                li   t0, UART_TX
                sw   t1, 0(t0)
                addi a1, a1, 1
                j    send
            blink:
                li   t0, GPIO_TGL
                li   t1, 1
                sw   t1, 0(t0)
                li   t3, 125000       # 125000 × 4 cycles = 10 ms at 50 MHz
            delay:
                addi t3, t3, -1
                bnez t3, delay
                j    blink
            """;

    private Pt pin(Schematic s, String id, String pin) {
        PlacedComponent c = s.component(id).orElseThrow();
        PinDef p = reg.get(c.type).pins(c).stream().filter(x -> x.name().equals(pin)).findFirst().orElseThrow();
        return Geometry.pinWorld(c, p);
    }

    private void wire(Schematic s, Pt... pts) { s.wires.add(new Schematic.Wire("w" + (s.wires.size() + 1), List.of(pts))); }

    private static PlacedComponent comp(String id, String type, int x, int y, String... kv) {
        PlacedComponent c = new PlacedComponent(id, type, x, y);
        for (int i = 0; i + 1 < kv.length; i += 2) c.props.put(kv[i], kv[i + 1]);
        return c;
    }

    /** Board at (bx,0); active-low LED chain on its first left pin: supply → LED → R → pin. */
    private void activeLowLed(Schematic s, String board, String pinName, String supply, String gnd, int bx, String r, String d, String g) {
        Pt bp = pin(s, board, pinName);
        s.components.add(comp(r, "RESISTOR", bx - 340, -150, "resistance", "330"));
        s.components.add(comp(d, "LED", bx - 460, -150));
        s.components.add(comp(g, "GROUND", pin(s, board, gnd).x, -260));
        wire(s, bp, pin(s, r, "2"));
        wire(s, pin(s, d, "K"), pin(s, r, "1"));
        Pt a = pin(s, d, "A"), sup = pin(s, board, supply);
        wire(s, a, new Pt(a.x, -240), new Pt(sup.x, -240), sup);
        wire(s, pin(s, board, gnd), new Pt(pin(s, board, gnd).x, -260));
    }

    Practical build() {
        Practical p = new Practical();
        p.title = "8051 and RV32I side by side";
        p.sources.add(new Practical.SourceFile("blink.asm", "asm8051", ASM_8051));
        p.sources.add(new Practical.SourceFile("blink.s", "rv32i", ASM_RV32I));
        Schematic s = p.schematic;
        s.components.add(comp("U1", "I8051_BOARD", 0, 0, "program", "blink.asm"));
        s.components.add(comp("U2", "RV32I_BOARD", 1200, 0, "program", "blink.s"));
        activeLowLed(s, "U1", "P1.0", "5V", "GND", 0, "R1", "D1", "G1");
        activeLowLed(s, "U2", "GPIO0", "3V3", "GND", 1200, "R2", "D2", "G2");
        // P2.0 → R3 → D3 → ground: "active-high" LED on a quasi-bidirectional pin
        s.components.add(comp("R3", "RESISTOR", 300, 30, "resistance", "220"));
        s.components.add(comp("D3", "LED", 420, 30));
        s.components.add(comp("G3", "GROUND", 460, 100));
        wire(s, pin(s, "U1", "P2.0"), pin(s, "R3", "1"));
        wire(s, pin(s, "R3", "2"), pin(s, "D3", "A"));
        wire(s, pin(s, "D3", "K"), new Pt(460, 100));
        return p;
    }

    @Test void bothBoardsRunInOneCircuit() {
        Practical p = build();
        var erc = Erc.check(p.schematic, reg, NetlistBuilder.build(p.schematic, reg));
        assertTrue(erc.stream().noneMatch(i -> i.severity() == Erc.Severity.ERROR), erc.toString());
        SimEnvironment env = new SimEnvironment(p);
        List<SimEnvironment.Report> reports = new java.util.concurrent.CopyOnWriteArrayList<>();
        env.onReport(reports::add);
        StringBuilder u1 = new StringBuilder(), u2 = new StringBuilder();
        double[] baud = new double[2];
        env.serial().addListener(c -> {
            if (c.device().equals("U1")) { u1.append(c.text()); baud[0] = c.baud(); }
            if (c.device().equals("U2") && c.port() == 0) { u2.append(c.text()); baud[1] = c.baud(); }
        });
        CircuitEngine e = new CircuitEngine(p.schematic, reg, env);
        List<Long> t1 = new java.util.ArrayList<>(), t2 = new java.util.ArrayList<>();
        boolean[] last = {true, true};
        e.addSolveListener(t -> {
            boolean a = e.pinVoltage("U1", "P1.0") > 2.5, b = e.pinVoltage("U2", "GPIO0") > 1.65;
            if (a != last[0]) t1.add(t);
            if (b != last[1]) t2.add(t);
            last[0] = a;
            last[1] = b;
        });
        try {
            e.solve();
            e.advanceTo(105 * SimTime.MS);
            assertTrue(reports.stream().noneMatch(SimEnvironment.Report::error), reports.toString());
            assertEquals("HELLO 8051\r\n", u1.toString());
            assertEquals(9600, baud[0], 1e-6);
            assertEquals("HELLO RV32I\n", u2.toString());
            assertEquals(115200, baud[1], 100);
            // after the text, both LEDs toggle every 10 ms (8051: Timer 0 + a few instructions; RV32I: 125000 × 4 cycles)
            for (List<Long> ts : List.of(t1, t2)) {
                assertTrue(ts.size() >= 8, "toggles: " + ts);
                for (int i = ts.size() - 4; i < ts.size(); i++)
                    assertEquals(10.0, (ts.get(i) - ts.get(i - 1)) / 1e6, 0.1, "toggle interval (ms): " + ts);
            }
            double d1 = ((LedState) e.model("D1")).averageCurrent(e.now());
            assertTrue(d1 > 3e-3, "active-low LED on the 8051 lights (about half the time): " + d1);
            double d3 = ((LedState) e.model("D3")).averageCurrent(e.now());
            assertTrue(d3 < 1e-4, "a weak 8051 pull-up cannot light an LED to ground: " + d3);
            IsaBoardModel b1 = (IsaBoardModel) e.model("U1"), b2 = (IsaBoardModel) e.model("U2");
            assertTrue(b1.stats().instructions > 1000 && b2.stats().instructions > 1000);
            assertEquals(b1.machine().clocks(), b1.stats().cpuCycles * 12);
            assertTrue(b2.stats().cpi() > 1.5, "taken branches in the delay loop cost 2 flush cycles");
        } finally {
            e.dispose();
        }
    }

    @Test void breakpointPausesAtTheLine() {
        Practical p = build();
        CircuitEngine e = new CircuitEngine(p.schematic, reg, new SimEnvironment(p));
        try {
            e.solve();
            IsaBoardModel b = (IsaBoardModel) e.model("U1");
            int blinkLine = 16;                          // "BLINK:  CPL P1.0"
            b.setBreakpointLines(java.util.Set.of(blinkLine));
            e.advanceTo(50 * SimTime.MS);
            assertEquals(IsaBoardModel.State.PAUSED, b.state());
            assertEquals(blinkLine, b.currentLine());
            b.stepInstruction();
            e.advanceTo(51 * SimTime.MS);
            assertEquals(17, b.currentLine(), "one instruction later: ACALL DELAY10");
        } finally {
            e.dispose();
        }
    }

    @Test void cFileOnAnAssemblyBoardIsExplained() {
        Practical p = new Practical();
        p.sources.add(new Practical.SourceFile("main.c", "c", "void main(){}"));
        p.schematic.components.add(comp("U1", "I8051_BOARD", 0, 0, "program", "main.c"));
        SimEnvironment env = new SimEnvironment(p);
        List<SimEnvironment.Report> reports = new java.util.ArrayList<>();
        env.onReport(reports::add);
        new CircuitEngine(p.schematic, reg, env).dispose();
        assertTrue(reports.stream().anyMatch(r -> r.error() && r.message().contains("runs assembly")), reports.toString());
    }
}
