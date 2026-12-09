package com.embedlab.workspace.boards;

import com.embedlab.circuit.api.ComponentModel;
import com.embedlab.circuit.api.Datasheet;
import com.embedlab.circuit.api.DrawContext;
import com.embedlab.circuit.api.ModelContext;
import com.embedlab.circuit.api.PinDef;
import com.embedlab.circuit.api.PropertyDef;
import com.embedlab.circuit.api.SymbolPainter;
import com.embedlab.circuit.api.SymbolPainter.Align;
import com.embedlab.circuit.model.Schematic.PlacedComponent;
import com.embedlab.circuit.parts.BaseDef;
import com.embedlab.core.Units;

import java.util.List;
import java.util.Set;

/**
 * Instruction-set boards programmed in assembly: an 8051 board (P0–P3, 5 V, crystal 11.0592 MHz by default) and an
 * RV32I board (GPIO0–GPIO15, UART TX/RX, 3.3 V, 50 MHz by default). The simulators count every cycle.
 */
public final class IsaBoard extends BaseDef {

    public static final String TYPE_8051 = "I8051_BOARD", TYPE_RV32I = "RV32I_BOARD";

    private final boolean is8051;

    private IsaBoard(boolean is8051) {
        super(is8051 ? TYPE_8051 : TYPE_RV32I, is8051 ? "8051 board" : "RV32I board", "Boards & ICs", "U",
                is8051 ? "8051-family microcontroller board, programmed in 8051 assembly. Cycle-counted. SIMULATED."
                        : "32-bit RISC-V (RV32I) microcontroller board, programmed in RISC-V assembly. Pipeline-timed. SIMULATED.");
        this.is8051 = is8051;
        if (is8051) {
            for (int i = 0; i < 8; i++) pin("P1." + i, -190, -150 + 20 * i, PinDef.Kind.BIDIR, "P1." + i + " — quasi-bidirectional I/O (weak pull-up)");
            for (int i = 0; i < 8; i++) pin("P0." + i, -190, 30 + 20 * i, PinDef.Kind.BIDIR, "P0." + i + " — open-drain I/O (needs an external pull-up for HIGH)");
            String[] p3 = {"RXD (serial in)", "TXD (serial out)", "INT0", "INT1", "T0 (counter input)", "T1 (counter input)", "WR", "RD"};
            for (int i = 0; i < 8; i++) pin("P3." + i, 190, -150 + 20 * i, PinDef.Kind.BIDIR, "P3." + i + " — I/O / " + p3[i]);
            for (int i = 0; i < 8; i++) pin("P2." + i, 190, 30 + 20 * i, PinDef.Kind.BIDIR, "P2." + i + " — quasi-bidirectional I/O");
            pin("5V", -20, -190, PinDef.Kind.POWER_OUT, "5 V supply output");
            pin("GND", 20, -190, PinDef.Kind.GROUND, "Ground");
            props.add(PropertyDef.program());
            props.add(PropertyDef.number("clock", "Crystal", "11.0592", "MHz", "Oscillator frequency (1–40 MHz). One machine cycle = 12 clocks. "
                    + "11.0592 MHz gives exact standard baud rates."));
            datasheet = Datasheet.of("8051 (MCS-51 compatible, simulated)",
                    "Classic 8-bit CISC microcontroller with an accumulator architecture: 4 register banks, 128 B + 128 B internal RAM, "
                            + "64 KB code and 64 KB external data space, two 16-bit timers, a full-duplex UART and 5 interrupt sources.",
                    List.of("P1, P2, P3 — quasi-bidirectional: '0' sinks strongly, '1' is only a weak pull-up (~50 kΩ here). Drive LEDs "
                                    + "active-low: 5V → resistor → LED → pin.",
                            "P0 — open drain: '1' floats; add a 10 kΩ pull-up resistor for HIGH.",
                            "P3.0 RXD, P3.1 TXD, P3.2 INT0, P3.3 INT1, P3.4 T0, P3.5 T1", "5V, GND — supply"),
                    List.of("12 clocks per machine cycle; most instructions 1–2 machine cycles, MUL/DIV 4",
                            "Timers 0/1: modes 0 (13-bit), 1 (16-bit), 2 (8-bit auto-reload), 3 (split)",
                            "Serial mode 1: baud = 2^SMOD / 32 × Timer 1 overflow rate", "Not simulated: serial modes 0/2/3, power-down, ALE/PSEN"),
                    "Write 8051 assembly (.asm) on the Code tab and select it in the Program property. End your main code with  SJMP $ .");
        } else {
            for (int i = 0; i < 8; i++) pin("GPIO" + i, -190, -150 + 20 * i, PinDef.Kind.BIDIR, "GPIO" + i);
            for (int i = 8; i < 16; i++) pin("GPIO" + i, 190, -150 + 20 * (i - 8), PinDef.Kind.BIDIR, "GPIO" + i);
            pin("TX", -20, 190, PinDef.Kind.OUTPUT, "UART transmit (8N1)");
            pin("RX", 20, 190, PinDef.Kind.INPUT, "UART receive (internal pull-up)");
            pin("3V3", -20, -190, PinDef.Kind.POWER_OUT, "3.3 V supply output");
            pin("GND", 20, -190, PinDef.Kind.GROUND, "Ground");
            props.add(PropertyDef.program());
            props.add(PropertyDef.number("clock", "Clock", "50", "MHz", "CPU clock (1–200 MHz). One pipeline cycle per clock."));
            datasheet = Datasheet.of("RV32I microcontroller (simulated)",
                    "32-bit RISC load/store machine: 32 registers (x0 = 0), 128 KB RAM, memory-mapped I/O, machine-mode interrupts and a "
                            + "classic 5-stage pipeline (IF ID EX MEM WB) with forwarding.",
                    List.of("GPIO0–GPIO15 — 0x40000000 DIR, +4 OUT, +8 IN, +0x0C SET, +0x10 CLR, +0x14 TOGGLE, +0x18 PULLUP",
                            "UART — 0x40001000 TX, +4 RX, +8 STATUS (b0 TX busy, b1 RX ready), +0x0C BAUDDIV (clocks per bit), +0x10 CTRL (b0 RX irq)",
                            "Timer — 0x40002000 mtime (lo, hi), +8 mtimecmp (lo, hi): machine timer interrupt",
                            "TX, RX — UART pins; 3V3, GND — supply"),
                    List.of("RAM 0x00000000–0x0001FFFF: code from 0, .data from 0x10000, sp starts at 0x20000",
                            "CPI = 1 + load-use stalls (1 cycle) + taken branches/jumps (2-cycle flush)",
                            "ecall services (a7): 1 print int, 4 print string, 11 print char, 34 print hex, 10 exit, 93 exit(a0)",
                            "RV32I only: no multiply/divide (M extension)"),
                    "Write RISC-V assembly (.s) on the Code tab and select it in the Program property.");
        }
        bounds = new Bounds(-190, -190, 380, 380);
    }

    public static IsaBoard mcs51() { return new IsaBoard(true); }
    public static IsaBoard rv32i() { return new IsaBoard(false); }

    public boolean is8051() { return is8051; }

    static double clockHz(PlacedComponent pc, boolean is8051) {
        double mhz = Units.parseOr(pc.props.get("clock"), is8051 ? 11.0592 : 50);
        return Math.max(1, Math.min(is8051 ? 40 : 200, mhz)) * 1e6;
    }

    @Override public Set<String> capabilities() { return Set.of(CAP_SERIAL, CAP_PROGRAMMABLE); }

    @Override public boolean requiresConnection(PinDef p) { return p.name().equals("GND"); }

    @Override public double nominalVoltage(PlacedComponent pc, String pin) {
        return switch (pin) { case "5V" -> 5.0; case "3V3" -> 3.3; default -> Double.NaN; };
    }

    @Override public double pinMaxVoltage(PlacedComponent pc, String pin) {
        if (pin.equals("5V") || pin.equals("3V3") || pin.equals("GND")) return Double.POSITIVE_INFINITY;
        return is8051 ? 5.5 : 3.6;
    }

    @Override public ComponentModel createModel(PlacedComponent pc) { return createModel(pc, null); }

    @Override public ComponentModel createModel(PlacedComponent pc, ModelContext ctx) { return new IsaBoardModel(pc, ctx, is8051); }

    @Override public void draw(SymbolPainter p, DrawContext dc) {
        p.stroke(SymbolPainter.FG);
        p.lineWidth(1.4);
        for (PinDef pin : pins) {
            double x = pin.x(), y = pin.y();
            if (x == -190) p.line(-190, y, -170, y);
            else if (x == 190) p.line(170, y, 190, y);
            else if (y == 190) p.line(x, 170, x, 190);
            else p.line(x, -190, x, -170);
        }
        p.fill(is8051 ? "#1D4E89" : "#5B2A86");
        p.fillRoundRect(-170, -170, 340, 340, 12);
        p.stroke(is8051 ? "#0E2A4D" : "#341650");
        p.lineWidth(2);
        p.roundRect(-170, -170, 340, 340, 12);
        p.fill("#1F2328");
        p.fillRoundRect(-60, -60, 120, 120, 6);
        p.fill("#E6EDF3");
        p.text(0, -14, is8051 ? "8051" : "RV32I", 16, Align.CENTER);
        p.text(0, 4, Units.format(dc.num("clock", is8051 ? 11.0592 : 50) * 1e6, "Hz"), 10, Align.CENTER);
        String prog = dc.prop("program", "");
        p.text(0, 20, prog.isBlank() ? "(no program)" : prog, 10, Align.CENTER);
        if (dc.model() instanceof IsaBoardModel m && !m.statusText().isEmpty()) {
            p.fill(m.statusColor());
            p.text(0, 38, m.statusText(), 10, Align.CENTER);
        }
        p.fill("#DBEAFE");
        for (PinDef pin : pins) {
            if (pin.x() == -190) p.text(-164, pin.y() + 4, pin.name(), 8, Align.LEFT);
            else if (pin.x() == 190) p.text(164, pin.y() + 4, pin.name(), 8, Align.RIGHT);
            else if (pin.y() == 190) p.text(pin.x(), 162, pin.name(), 8, Align.CENTER);
            else p.text(pin.x(), -158, pin.name(), 8, Align.CENTER);
        }
        p.fill(SymbolPainter.MUTED);
        p.text(0, -198, dc.id(), 11, Align.CENTER);
    }
}
