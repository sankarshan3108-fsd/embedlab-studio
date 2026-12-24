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

import java.util.List;
import java.util.Set;

/**
 * FPGA development board for Module IV: on-board oscillator (50 MHz, or slowed down to 1 Hz to watch it), slide
 * switches SW0–SW3, LEDs LED0–LED7 (LED0 green, LED1 yellow, LED2 red for the traffic light) and a 3.3 V header
 * IO0–IO15 to wire to a microcontroller. Its logic is a VHDL design (Static / Dynamic program).
 */
public final class FpgaBoard extends BaseDef {

    public static final String TYPE = "FPGA_BOARD";
    public static final List<String> CLOCKS = List.of("1 Hz", "2 Hz", "10 Hz", "100 Hz", "1 kHz", "10 kHz", "50 MHz");

    public FpgaBoard() {
        super(TYPE, "FPGA board (VHDL)", "Boards", "U", "FPGA board: clock, 4 switches, 8 LEDs and a 16-pin 3.3 V header; logic from a VHDL file. SIMULATED.");
        for (int i = 0; i < 16; i++) pin("IO" + i, 150, -150 + 20 * i, PinDef.Kind.BIDIR, "Header pin IO" + i + " (3.3 V)" + (i < 8 ? " — default: output bit " + i : " — default: extra inputs"));
        pin("3V3", 150, 190, PinDef.Kind.POWER_OUT, "3.3 V");
        pin("GND", 150, 210, PinDef.Kind.GROUND, "Ground");
        bounds = new Bounds(-150, -200, 300, 430);
        props.add(PropertyDef.program());
        props.add(new PropertyDef("programDynamic", "Dynamic design", PropertyDef.Type.PROGRAM, "", "", List.of(), false, Double.NaN, Double.NaN,
                "The VHDL file of the Dynamic design."));
        props.add(PropertyDef.choice("active", "Runs", "static", List.of("static", "dynamic"), "Which design is loaded: Static or Dynamic."));
        props.add(PropertyDef.choice("clock", "Clock (CLK)", "1 Hz", CLOCKS,
                "On-board oscillator. The real board has 50 MHz; slow it down to watch a state machine step by step."));
        for (int i = 0; i < 4; i++) props.add(PropertyDef.liveBool("sw" + i, "SW" + i, false, "Slide switch SW" + i + (i == 0 ? " (reset by default)" : "") + "."));
        props.add(PropertyDef.text("pins", "Pin map", "",
                "Port → resource, e.g. pulse_in=IO8, rst=SW0, count_out(0)=IO0. Empty = automatic: clk→CLK, rst→SW0, other inputs→SW1–SW3 then IO8…, "
                        + "output bits in order → LED0… and IO0… together."));
        datasheet = Datasheet.of("FPGA development board (generic, 3.3 V)",
                "A behavioural FPGA board: the VHDL design runs with delta-cycle event semantics (not a gate-level or timing simulation). SIMULATED.",
                List.of("CLK — 50 MHz oscillator (selectable 1 Hz … 50 MHz in EmbedLab)", "SW0–SW3 — slide switches (properties)",
                        "LED0–LED7 — LED0 green, LED1 yellow, LED2 red (traffic light), LED3–LED7 amber", "IO0–IO15 — 3.3 V header, outputs drive ±8 mA",
                        "Automatic pin map: outputs bit by bit to LEDn and IOn; inputs clk → CLK, rst → SW0, others → SW1–SW3, then IO8–IO15"),
                List.of("Logic 3.3 V (LVCMOS33): V_IH ≥ 2.0 V, V_IL ≤ 0.8 V (EmbedLab threshold 1.65 V)", "Outputs: 'Z' releases the pin, 'U'/'X' leave it undriven",
                        "Clock at 50 MHz simulates 25 million edges per second — use a slow clock to watch the logic"),
                "Exp 10 (traffic-light FSM on LED2/1/0) and Exp 12 (pulse counter on IO0–IO4 read by the ESP32).");
    }

    static double clockHz(String label) {
        String l = label.trim().toLowerCase(java.util.Locale.ROOT);
        double f = Double.parseDouble(l.replaceAll("[^0-9.]", ""));
        return l.contains("mhz") ? f * 1e6 : l.contains("khz") ? f * 1e3 : f;
    }

    static boolean validResource(String r) {
        if (r.equals("CLK")) return true;
        if (r.matches("SW[0-3]")) return true;
        if (r.matches("LED[0-7]")) return true;
        if (r.matches("IO([0-9]|1[0-5])")) return true;
        return r.matches("OUT([0-9]|1[0-5])");
    }

    @Override public Set<String> capabilities() { return Set.of(CAP_PROGRAMMABLE); }
    @Override public boolean requiresConnection(PinDef p) { return false; }
    @Override public double nominalVoltage(PlacedComponent pc, String pin) { return pin.equals("3V3") ? 3.3 : Double.NaN; }
    @Override public double pinMaxVoltage(PlacedComponent pc, String pin) { return pin.startsWith("IO") ? 3.6 : Double.POSITIVE_INFINITY; }

    @Override public ComponentModel createModel(PlacedComponent pc) { return createModel(pc, null); }
    @Override public ComponentModel createModel(PlacedComponent pc, ModelContext ctx) { return new FpgaBoardModel(pc, ctx); }

    private static final String[] LED_ON = {"#3FB34F", "#F2C230", "#E5483A", "#FFB020", "#FFB020", "#FFB020", "#FFB020", "#FFB020"};

    @Override public void draw(SymbolPainter p, DrawContext dc) {
        p.stroke(SymbolPainter.FG);
        p.lineWidth(1.4);
        for (PinDef pin : pins) p.line(pin.x(), pin.y(), 134, pin.y());
        p.fill("#2B2440");
        p.fillRoundRect(-134, -186, 268, 410, 6);
        p.stroke(SymbolPainter.FG);
        p.lineWidth(1.2);
        p.roundRect(-134, -186, 268, 410, 6);
        p.fill("#15121F");
        p.fillRoundRect(-70, -160, 100, 100, 3);
        p.fill("#C8CCD0");
        p.text(-20, -114, "FPGA", 11, Align.CENTER);
        FpgaBoardModel m = dc.model() instanceof FpgaBoardModel fm ? fm : null;
        p.text(-20, -98, m != null && m.sim() != null ? m.sim().entity() : "VHDL", 7, Align.CENTER);
        // clock indicator
        boolean clk = m != null && m.clockHigh();
        p.fill(clk ? "#4FA3FF" : "#4A4F55");
        p.fillCircle(60, -150, 4);
        p.fill("#E8E6E1");
        p.text(68, -147, "CLK " + dc.prop("clock", "1 Hz"), 7, Align.LEFT);
        // LEDs
        for (int i = 0; i < 8; i++) {
            double x = -110 + 26 * i, y = -30;
            boolean on = m != null && m.led(i);
            p.fill(on ? LED_ON[i] : "#4A4F55");
            p.fillCircle(x, y, 7);
            p.fill("#E8E6E1");
            p.text(x, y + 18, "LED" + i, 6.5, Align.CENTER);
        }
        // switches
        for (int i = 0; i < 4; i++) {
            double x = -100 + 40 * i, y = 30;
            boolean on = m != null ? m.switchOn(i) : "true".equals(dc.prop("sw" + i, "false"));
            p.fill("#15121F");
            p.fillRoundRect(x - 8, y - 16, 16, 32, 3);
            p.fill("#D9D4C7");
            p.fillRoundRect(x - 6, on ? y - 14 : y, 12, 14, 2);
            p.fill("#E8E6E1");
            p.text(x, y + 30, "SW" + i, 7, Align.CENTER);
        }
        p.fill("#E8E6E1");
        for (PinDef pin : pins) p.text(130, pin.y() + 3, pin.name(), 7.5, Align.RIGHT);
        String active = dc.prop("active", "static");
        String file = dc.prop(active.equals("dynamic") ? "programDynamic" : "program", "");
        p.text(-20, 90, (active.equals("dynamic") ? "Dynamic" : "Static") + ": " + (file.isBlank() ? "(none)" : file), 7.5, Align.CENTER);
        if (m != null) {
            p.fill(m.statusToken());
            p.text(-20, 106, m.statusText(), 8, Align.CENTER);
        }
        p.fill(SymbolPainter.MUTED);
        p.text(0, -194, dc.id(), 11, Align.CENTER);
    }
}
