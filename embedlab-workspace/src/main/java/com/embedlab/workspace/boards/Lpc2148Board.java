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
import com.embedlab.mcu.lpc.Lpc2148Mcu;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/**
 * The LPC2148 development board (ARM7TDMI-S, 60 MHz, 3.3 V) and the bare "ARM7TDMI core" board for the assembly
 * experiments (same core and memory map, only a benchmark pin). Both have an on-board EINT0 push-button on P0.16.
 */
public final class Lpc2148Board extends BaseDef {

    public static final String TYPE_LPC2148 = "LPC2148", TYPE_ARM7 = "ARM7_CORE";

    private final boolean core;

    public static Lpc2148Board lpc2148() { return new Lpc2148Board(false); }
    public static Lpc2148Board arm7Core() { return new Lpc2148Board(true); }

    /** GPIO pins on the symbol: LPC2148 = P0.0–P0.31 (no P0.24) and P1.16–P1.31; core board = P0.10 (benchmark pin). */
    static List<Integer> boardPins(boolean core) {
        List<Integer> l = new ArrayList<>();
        if (core) { l.add(10); return l; }
        for (int p = 0; p < 64; p++) if (Lpc2148Mcu.exists(p)) l.add(p);
        return l;
    }

    private Lpc2148Board(boolean core) {
        super(core ? TYPE_ARM7 : TYPE_LPC2148, core ? "ARM7TDMI core (assembly)" : "LPC2148 board", "Boards", "U",
                core ? "ARM7TDMI-S core with the LPC2148 memory map, for ARM assembly (Exp 7–9). SIMULATED."
                        : "NXP LPC2148 (ARM7TDMI-S, 60 MHz, 3.3 V): register-level C or ARM assembly (Exp 9, 11). SIMULATED.");
        this.core = core;
        if (core) {
            pin("P0.10", 110, -20, PinDef.Kind.BIDIR, "P0.10 — GPIO benchmark pin (IOSET0/IOCLR0 bit 10)");
            pin("3V3", 110, 20, PinDef.Kind.POWER_OUT, "3.3 V");
            pin("GND", 110, 40, PinDef.Kind.GROUND, "Ground");
            bounds = new Bounds(-110, -90, 220, 170);
        } else {
            int i = 0;
            for (int p = 0; p < 16; p++) pin(Lpc2148Mcu.pinName(p), -170, -170 + 20 * i++, PinDef.Kind.BIDIR, describe(p));
            pin("3V3", -170, 170, PinDef.Kind.POWER_OUT, "3.3 V regulator output");
            pin("GND", -170, 190, PinDef.Kind.GROUND, "Ground");
            i = 0;
            for (int p = 16; p < 32; p++) if (Lpc2148Mcu.exists(p)) pin(Lpc2148Mcu.pinName(p), 170, -170 + 20 * i++, PinDef.Kind.BIDIR, describe(p));
            pin("GND2", 170, 190, PinDef.Kind.GROUND, "Ground");
            for (int k = 0; k < 16; k++) pin(Lpc2148Mcu.pinName(48 + k), -150 + 20 * k, 230, PinDef.Kind.BIDIR, describe(48 + k));
            bounds = new Bounds(-170, -230, 340, 470);
        }
        props.add(PropertyDef.program());
        props.add(new PropertyDef("programDynamic", "Dynamic program", PropertyDef.Type.PROGRAM, "", "", List.of(), false,
                Double.NaN, Double.NaN, "The source file of the Dynamic program (.c or .s)."));
        props.add(PropertyDef.choice("active", "Runs", "static", List.of("static", "dynamic"), "Which program runs: Static or Dynamic."));
        props.add(PropertyDef.bool("autoVectors", "Auto vector table", true,
                "Teaching aid (ON by default): assembly gets a vector table at 0x00–0x1C that branches SWI to swi_handler and IRQ to an IRQ label "
                        + "(or VICVectAddr); C gets EINT0_IRQHandler installed in the VIC. Switch it off to write your own."));
        props.add(PropertyDef.text("entry", "Call label (assembly)", "",
                "Optional: run one routine (e.g. dynamic_buffer_scale) with R0–R3 below and LR = return; empty = start at the reset vector."));
        props.add(PropertyDef.text("args", "R0–R3 (assembly)", "", "Arguments for the call label, e.g. 0x40000100, 0x40000200, 4, 3"));
        props.add(PropertyDef.text("memInit", "Input memory (assembly)", "", "Words to preload, e.g. 0x40000100: 10 20 30 40"));
        datasheet = core ? coreDatasheet() : lpcDatasheet();
    }

    private static String describe(int p) {
        String n = Lpc2148Mcu.pinName(p);
        return switch (p) {
            case 0 -> n + " — GPIO / TXD0";
            case 1 -> n + " — GPIO / RXD0 / EINT0 (PINSEL0[3:2] = 11)";
            case 2, 3 -> n + " — GPIO / I2C0 (open drain, no pull-up)";
            case 14 -> n + " — GPIO / EINT1 (ISP entry at reset on real boards)";
            case 16 -> n + " — GPIO / EINT0 (PINSEL1[1:0] = 01) — on-board EINT0 button";
            case 31 -> n + " — GPIO output only";
            default -> n + " — GPIO";
        };
    }

    public boolean coreBoard() { return core; }

    @Override public Set<String> capabilities() { return Set.of(CAP_SERIAL, CAP_PROGRAMMABLE); }
    @Override public boolean requiresConnection(PinDef p) { return false; }
    @Override public boolean interactive() { return true; }

    @Override public double nominalVoltage(PlacedComponent pc, String pin) { return pin.equals("3V3") ? 3.3 : Double.NaN; }

    /** LPC2148 GPIOs are 5 V tolerant (except when used as ADC inputs). */
    @Override public double pinMaxVoltage(PlacedComponent pc, String pin) { return pin.startsWith("P") ? 5.5 : Double.POSITIVE_INFINITY; }

    @Override public ComponentModel createModel(PlacedComponent pc) { return createModel(pc, null); }
    @Override public ComponentModel createModel(PlacedComponent pc, ModelContext ctx) { return new Lpc2148BoardModel(pc, ctx, core); }

    // ------------------------------------------------------------------ symbol

    @Override public void draw(SymbolPainter p, DrawContext dc) {
        int l = core ? -94 : -154, r = core ? 94 : 154, t = core ? -80 : -214, b = core ? 70 : 214;
        p.stroke(SymbolPainter.FG);
        p.lineWidth(1.4);
        for (PinDef pin : pins) {
            if (pin.y() >= 230) p.line(pin.x(), pin.y(), pin.x(), b);
            else p.line(pin.x(), pin.y(), pin.x() < 0 ? l : r, pin.y());
        }
        p.fill("#1F3B2C");
        p.fillRoundRect(l, t, r - l, b - t, 6);
        p.stroke(SymbolPainter.FG);
        p.lineWidth(1.2);
        p.roundRect(l, t, r - l, b - t, 6);
        // the chip
        p.fill("#1C1F22");
        int cx = core ? -20 : 0, cy = core ? -20 : -20;
        p.fillRoundRect(cx - 42, cy - 42, 84, 84, 3);
        p.fill("#C8CCD0");
        p.text(cx, cy - 8, core ? "ARM7TDMI-S" : "LPC2148", 9, Align.CENTER);
        p.text(cx, cy + 6, "60 MHz · 3.3 V", 7, Align.CENTER);
        p.fill("#E8E6E1");
        for (PinDef pin : pins) {
            String lab = pin.name().equals("GND2") ? "GND" : pin.name();
            if (pin.y() >= 230) p.text(pin.x(), b - 6, lab.replace("P1.", "1."), 6.5, Align.CENTER);
            else if (pin.x() < 0) p.text(l + 4, pin.y() + 3, lab, 7.5, Align.LEFT);
            else p.text(r - 4, pin.y() + 3, lab, 7.5, Align.RIGHT);
        }
        // on-board EINT0 button
        boolean down = dc.model() instanceof Lpc2148BoardModel m && m.buttonDown();
        double bx = core ? 50 : 0, by = core ? -50 : 60;
        p.fill(down ? "#8A8579" : "#D9D4C7");
        p.fillCircle(bx, by, 9);
        p.stroke(SymbolPainter.FG);
        p.circle(bx, by, 11);
        p.fill("#E8E6E1");
        p.text(bx, by + 22, core ? "EINT0" : "EINT0 (P0.16) — click", 7, Align.CENTER);
        String active = dc.prop("active", "static");
        String file = dc.prop(active.equals("dynamic") ? "programDynamic" : "program", "");
        p.text(cx, core ? -64 : 110, (active.equals("dynamic") ? "Dynamic" : "Static") + ": " + (file.isBlank() ? "(none)" : file), 7.5, Align.CENTER);
        if (dc.model() instanceof Lpc2148BoardModel m) {
            p.fill(m.statusToken());
            p.text(core ? 0 : cx, core ? 50 : 126, m.statusText(), 8, Align.CENTER);
        }
        p.fill(SymbolPainter.MUTED);
        p.text(0, t - 8, dc.id(), 11, Align.CENTER);
    }

    // ------------------------------------------------------------------ datasheet

    private static Datasheet lpcDatasheet() {
        return Datasheet.of("NXP LPC2148 (ARM7TDMI-S)",
                "32-bit ARM7TDMI-S at 60 MHz (12 MHz crystal × PLL 5), 512 KB flash at 0x00000000, 32 KB SRAM at 0x40000000, peripherals at "
                        + "0xE0000000, VIC at 0xFFFFF000. Register addresses as in NXP UM10139. SIMULATED: GPIO, PINSEL, EXTINT, VIC and UART0 output.",
                List.of("P0.0–P0.31 (no P0.24), P1.16–P1.31 — GPIO after reset (PINSEL = 0)",
                        "P0.16 — EINT0 when PINSEL1[1:0] = 01 (on-board button) · P0.1 — EINT0 when PINSEL0[3:2] = 11",
                        "IODIR0 0xE0028008 (1 = output) · IOSET0 0xE0028004 · IOCLR0 0xE002800C · IOPIN0 0xE0028000",
                        "EXTINT 0xE01FC140 (write 1 to clear) · EXTMODE 0xE01FC148 · EXTPOLAR 0xE01FC14C",
                        "VICIntEnable 0xFFFFF010 (EINT0 = bit 14) · VICVectAddr0 0xFFFFF100 · VICVectCntl0 0xFFFFF200 · VICVectAddr 0xFFFFF030",
                        "printf → UART0 → Serial Monitor (115200 8N1)"),
                List.of("3.3 V logic, 5 V tolerant inputs", "Output ≈ 4 mA; inputs have weak pull-ups (P0.2/P0.3 open drain)",
                        "EINT0 is LOW-level sensitive after reset (EXTMODE = 0): while the button is held the flag cannot be cleared and the IRQ repeats",
                        "End every IRQ handler with VICVectAddr = 0, or the VIC blocks further interrupts",
                        "Reset: SVC mode, IRQ and FIQ disabled; EmbedLab's startup sets one stack per mode (like Keil Startup.s)"),
                "Exp 9 (EINT0 IRQ, mode switch) and Exp 11 (GPIO switches and LEDs on Port 0).");
    }

    private static Datasheet coreDatasheet() {
        return Datasheet.of("ARM7TDMI-S core (ARMv4T, ARM state)",
                "16 × 32-bit registers (R13 SP, R14 LR, R15 PC) with banks for FIQ, IRQ, SVC, Abort and Undefined; CPSR N Z C V I F T M[4:0]. "
                        + "Memory map as on the LPC2148: code at 0x00000000, SRAM at 0x40000000 (Exp 8 buffers at 0x40000100 / 0x40000200).",
                List.of("Modes: User 0x10, FIQ 0x11, IRQ 0x12, SVC 0x13, Abort 0x17, Undefined 0x1B, System 0x1F",
                        "Vectors: 0x00 Reset, 0x04 Undef, 0x08 SWI, 0x0C Prefetch abort, 0x10 Data abort, 0x18 IRQ, 0x1C FIQ",
                        "P0.10 — GPIO benchmark pin (toggle with IOSET0/IOCLR0 to time code on the oscilloscope)",
                        "Call label + R0–R3 + input memory: run one routine until BX LR (properties)"),
                List.of("Cycles (zero wait states): data processing 1, LDR 3, STR 2, B/BL 3, MUL 2–5, MLA 3–6, LDM n+2, STM n+1, exception entry 3",
                        "ARMv4: MUL Rd must differ from Rm (the assembler swaps Rm/Rs when it can)", "Thumb state is not simulated"),
                "Exp 7 (MUL/MLA and flags), Exp 8 (addressing modes), Exp 9 static (SWI and modes).");
    }
}
