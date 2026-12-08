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
import com.embedlab.vmcu.Vmcu;

import java.util.List;
import java.util.Set;

/**
 * The VMCU virtual board: 48 GPIO pins (PA0–PA15 left, PB0–PB15 right, PC0–PC15 bottom), USB-powered 5 V and 3.3 V
 * outputs, two GND pins and an on-board LED "L" on PA5. Runs the C program selected in its Program property.
 */
public final class VmcuBoard extends BaseDef {

    public static final String TYPE = "VMCU_BOARD";

    public VmcuBoard() {
        super(TYPE, "VMCU board", "Boards & ICs", "U",
                "Virtual teaching microcontroller (not a real chip). Programs in Embedded C. SIMULATED.");
        for (int i = 0; i < 16; i++) pin("PA" + i, -190, -150 + 20 * i, PinDef.Kind.BIDIR, gpioFunction(i));
        for (int i = 0; i < 16; i++) pin("PB" + i, 190, -150 + 20 * i, PinDef.Kind.BIDIR, gpioFunction(16 + i));
        for (int i = 0; i < 16; i++) pin("PC" + i, -150 + 20 * i, 190, PinDef.Kind.BIDIR, gpioFunction(32 + i));
        pin("5V", -60, -190, PinDef.Kind.POWER_OUT, "5 V from USB (on-board)");
        pin("3V3", -20, -190, PinDef.Kind.POWER_OUT, "3.3 V regulator output");
        pin("GND", 20, -190, PinDef.Kind.GROUND, "Ground (connect to the circuit's ground)");
        pin("GND2", 60, -190, PinDef.Kind.GROUND, "Ground");
        bounds = new Bounds(-190, -190, 380, 380);
        props.add(PropertyDef.program());
        props.add(PropertyDef.number("clock", "Clock", "16", "MHz", "System clock, 1–240 MHz. Sets the speed of code and timers."));
        props.add(PropertyDef.choice("io", "I/O voltage", "3.3 V", List.of("3.3 V", "5 V"),
                "3.3 V mode: pins are NOT 5 V tolerant (max 3.6 V). 5 V mode: max 5.5 V."));
        datasheet = Datasheet.of("EmbedLab VMCU (virtual)",
                "A documented 32-bit teaching microcontroller: 64 KB SRAM, 3 × 16 GPIO, EXTI, NVIC, 4 timers with PWM/capture. "
                        + "It is not a clone of any real chip; timing of C code is approximate.",
                List.of("PA0–PA15, PB0–PB15, PC0–PC15 — GPIO (every pin can raise an EXTI interrupt)",
                        "PA6/PA7/PB0/PB1 — TIM0..TIM3 channel 1 (PWM / input capture)",
                        "PA5 — on-board LED 'L' (LED_BUILTIN)", "5V, 3V3 — supply outputs (from USB)", "GND, GND2 — ground"),
                List.of("Clock 1–240 MHz (default 16 MHz)", "GPIO output ~25 Ω, internal pull-up/down ~40 kΩ",
                        "Recommended 20 mA per pin", "3.3 V mode: VIL 0.99 V / VIH 2.31 V, not 5 V tolerant"),
                "Write register-level or Arduino-style C on the Code tab and select it in the Program property.");
    }

    private static String gpioFunction(int pin) {
        String n = Vmcu.pinName(pin);
        for (int t = 0; t < 4; t++) if (Vmcu.TIMER_PIN[t] == pin) return n + " — GPIO / TIM" + t + "_CH1 (PWM, capture)";
        if (pin == 5) return n + " — GPIO / on-board LED 'L'";
        return n + " — GPIO";
    }

    static double vdd(PlacedComponent pc) { return pc.prop("io", "3.3 V").startsWith("5") ? 5.0 : 3.3; }

    static long clock(PlacedComponent pc) {
        double mhz = Units.parseOr(pc.props.get("clock"), 16);
        return (long) (Math.max(1, Math.min(240, mhz)) * 1_000_000);
    }

    @Override public Set<String> capabilities() { return Set.of(CAP_SERIAL, CAP_PROGRAMMABLE); }

    @Override public boolean requiresConnection(PinDef p) { return p.name().equals("GND"); }

    @Override public double nominalVoltage(PlacedComponent pc, String pin) {
        return switch (pin) { case "5V" -> 5.0; case "3V3" -> 3.3; default -> Double.NaN; };
    }

    @Override public double pinMaxVoltage(PlacedComponent pc, String pin) {
        if (pin.startsWith("P")) return vdd(pc) < 4 ? 3.6 : 5.5;
        return Double.POSITIVE_INFINITY;
    }

    @Override public ComponentModel createModel(PlacedComponent pc) { return createModel(pc, null); }

    @Override public ComponentModel createModel(PlacedComponent pc, ModelContext ctx) { return new VmcuBoardModel(pc, ctx); }

    @Override public void draw(SymbolPainter p, DrawContext dc) {
        // pin stubs
        p.stroke(SymbolPainter.FG);
        p.lineWidth(1.4);
        for (PinDef pin : pins) {
            double x = pin.x(), y = pin.y();
            if (x == -190) p.line(-190, y, -170, y);
            else if (x == 190) p.line(170, y, 190, y);
            else if (y == 190) p.line(x, 170, x, 190);
            else p.line(x, -190, x, -170);
        }
        // board body
        p.fill("#1E6B52");
        p.fillRoundRect(-170, -170, 340, 340, 12);
        p.stroke("#0F3D2E");
        p.lineWidth(2);
        p.roundRect(-170, -170, 340, 340, 12);
        // chip
        p.fill("#1F2328");
        p.fillRoundRect(-55, -55, 110, 110, 6);
        p.fill("#E6EDF3");
        p.text(0, -12, "VMCU", 16, Align.CENTER);
        p.text(0, 6, Units.format(dc.num("clock", 16) * 1e6, "Hz") + " · " + dc.prop("io", "3.3 V"), 10, Align.CENTER);
        String prog = dc.prop("program", "");
        p.text(0, 22, prog.isBlank() ? "(no program)" : prog, 10, Align.CENTER);
        String status = "";
        String statusColor = "#E6EDF3";
        boolean led = false;
        if (dc.model() instanceof VmcuBoardModel m) {
            status = m.statusText();
            statusColor = m.statusColor();
            led = m.builtinLedOn();
        }
        if (!status.isEmpty()) {
            p.fill(statusColor);
            p.text(0, 40, status, 10, Align.CENTER);
        }
        // pin labels
        p.fill("#D1FAE5");
        for (int i = 0; i < 16; i++) {
            p.text(-164, -146 + 20 * i, "PA" + i, 8, Align.LEFT);
            p.text(164, -146 + 20 * i, "PB" + i, 8, Align.RIGHT);
        }
        for (int i = 0; i < 16; i += 2) p.text(-150 + 20 * i, 164, "PC" + i, 7, Align.CENTER);
        for (int i = 1; i < 16; i += 2) p.text(-150 + 20 * i, 154, "PC" + i, 7, Align.CENTER);
        p.text(-60, -158, "5V", 8, Align.CENTER);
        p.text(-20, -158, "3V3", 8, Align.CENTER);
        p.text(20, -158, "GND", 8, Align.CENTER);
        p.text(60, -158, "GND", 8, Align.CENTER);
        // on-board LED "L" (PA5) and USB connector
        p.fill(led ? "#FFB020" : "#5B3A00");
        p.fillRoundRect(-120, -120, 14, 8, 2);
        p.fill("#D1FAE5");
        p.text(-100, -112, "L", 9, Align.LEFT);
        p.fill("#A0AEC0");
        p.fillRect(110, -170, 40, 22);
        p.fill("#1F2328");
        p.text(130, -154, "USB", 8, Align.CENTER);
        p.fill(SymbolPainter.MUTED);
        p.text(0, -198, dc.id(), 11, Align.CENTER);
    }
}
