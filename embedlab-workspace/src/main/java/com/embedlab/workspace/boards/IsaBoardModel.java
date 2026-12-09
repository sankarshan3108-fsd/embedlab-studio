package com.embedlab.workspace.boards;

import com.embedlab.circuit.api.ComponentModel;
import com.embedlab.circuit.api.ModelContext;
import com.embedlab.circuit.api.SolutionView;
import com.embedlab.circuit.api.Stamper;
import com.embedlab.circuit.model.Schematic.PlacedComponent;
import com.embedlab.core.EventLog;
import com.embedlab.core.PinDrive;
import com.embedlab.core.SimEvent;
import com.embedlab.core.Units;
import com.embedlab.isa.IsaStats;
import com.embedlab.isa.Machine;
import com.embedlab.isa.asm.AsmResult;
import com.embedlab.isa.mcs51.Mcs51;
import com.embedlab.isa.mcs51.Mcs51Asm;
import com.embedlab.isa.rv32.Rv32Asm;
import com.embedlab.isa.rv32.Rv32Machine;
import com.embedlab.workspace.sim.SerialHub;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Simulation of an 8051 or RV32I board: assembles its program and runs the instruction-set simulator in step with
 * the circuit (synchronously on the simulation thread). Breakpoints are source lines; Step runs one instruction.
 */
public final class IsaBoardModel implements ComponentModel {

    public enum State { RUNNING, PAUSED, HALTED, FAULTED, NO_PROGRAM }

    private final String id;
    private final boolean is8051;
    private final String programFile;
    private final ModelContext ctx;
    private final double vdd;
    private AsmResult asm;
    private Machine machine;
    private volatile State state = State.NO_PROGRAM;
    private String buildError;
    private boolean pendingApply, pauseRequest, pauseNext, stepNext;
    private long pendingTimeNs;
    private volatile Set<Integer> breakpointLines = Set.of();
    private final List<String> warnings = new ArrayList<>();
    private final EventLog log;

    public IsaBoardModel(PlacedComponent pc, ModelContext ctx, boolean is8051) {
        this.id = pc.id;
        this.ctx = ctx;
        this.is8051 = is8051;
        this.vdd = is8051 ? 5.0 : 3.3;
        this.programFile = pc.prop("program", "");
        this.log = ctx == null ? new EventLog() : ctx.eventLog();
        build(IsaBoard.clockHz(pc, is8051));
    }

    private void build(double clock) {
        if (programFile.isBlank()) {
            buildError = "No program";
            warnings.add(id + " has no program. Select an assembly file in its Program property.");
            return;
        }
        String src = ctx == null ? null : ctx.source(programFile);
        if (src == null) {
            buildError = "Program file missing";
            report(programFile, 1, true, id + ": the program file '" + programFile + "' does not exist in this practical.",
                    "Pick an existing file in the board's Program property.");
            return;
        }
        String lower = programFile.toLowerCase(Locale.ROOT);
        if (lower.endsWith(".c") || lower.endsWith(".h")) {
            buildError = "Needs assembly";
            report(programFile, 1, true, id + ": the " + (is8051 ? "8051" : "RV32I") + " board runs assembly, but '" + programFile
                    + "' is a C file.", "Add an " + (is8051 ? ".asm (8051 assembly)" : ".s (RISC-V assembly)") + " file and select it.");
            return;
        }
        asm = is8051 ? Mcs51Asm.assemble(programFile, src) : Rv32Asm.assemble(programFile, src);
        for (AsmResult.Diagnostic d : asm.diagnostics)
            report(d.file(), d.line(), d.severity() == AsmResult.Severity.ERROR, id + ": " + d.message(), d.hint());
        if (!asm.ok()) { buildError = "Assembly failed"; return; }
        machine = is8051 ? new Mcs51(asm.image, clock, vdd) : new Rv32Machine(asm.image, asm.entry, asm.codeSize, clock, vdd);
        SerialHub hub = ctx == null ? null : ctx.service(SerialHub.class);
        machine.setSerialListener((port, value, clk) -> {
            String text = String.valueOf((char) value);
            long t = (long) Math.floor(clk * 1e9 / machine.clockHz());
            if (hub != null) hub.transmit(t, id, port, text, machine.uartBaud(port));
            else warnings.add(id + " serial: " + text);
        });
        if (hub != null) hub.registerReceiver(id, (port, text) -> machine.uartReceive(port, text.getBytes(StandardCharsets.ISO_8859_1)));
        state = State.RUNNING;
        log.add(0, id, SimEvent.Kind.RESET, "Reset; running " + programFile + " (" + asm.codeSize + " bytes)");
    }

    private void report(String file, int line, boolean error, String msg, String hint) {
        if (ctx != null) ctx.report(id, file, line, error, msg, hint);
        else warnings.add(msg);
    }

    // ------------------------------------------------------------------ control (simulation thread)

    public void setBreakpointLines(Set<Integer> lines) {
        breakpointLines = Set.copyOf(lines);
        if (machine == null || asm == null) return;
        Set<Long> addrs = new HashSet<>();
        for (int l : lines) { Long a = asm.lineToAddress.get(l); if (a != null) addrs.add(a); }
        machine.setBreakpoints(addrs);
    }

    /** Pause at the next opportunity. */
    public void requestPause() { pauseNext = true; }

    /** Execute one instruction, then pause. */
    public void stepInstruction() { if (state == State.PAUSED) stepNext = true; }

    public void resume() { if (state == State.PAUSED) state = State.RUNNING; }

    // ------------------------------------------------------------------ accessors (UI)

    public boolean is8051() { return is8051; }
    public Machine machine() { return machine; }
    public AsmResult program() { return asm; }
    public State state() { return state; }
    public String programFile() { return programFile; }
    public String buildError() { return buildError; }
    public IsaStats stats() { return machine == null ? new IsaStats() : machine.stats(); }

    /** Source line of the next instruction (when paused), or -1. */
    public int currentLine() { return machine == null || asm == null ? -1 : asm.lineAt(machine.pc()); }

    public String statusText() {
        if (buildError != null) return buildError;
        return switch (state) {
            case RUNNING -> "Running";
            case PAUSED -> "Paused at line " + currentLine();
            case HALTED -> "Program ended";
            case FAULTED -> "FAULT";
            case NO_PROGRAM -> "";
        };
    }

    public String statusColor() {
        if (buildError != null || state == State.FAULTED) return "#FCA5A5";
        if (state == State.PAUSED) return "#FDE68A";
        if (state == State.HALTED) return "#BFDBFE";
        return "#A7F3D0";
    }

    // ------------------------------------------------------------------ circuit model

    @Override public void stamp(Stamper s) {
        int gnd = s.node("GND");
        s.thevenin(s.node(is8051 ? "5V" : "3V3"), gnd, vdd, 0.05);
        if (machine == null) return;
        for (int i = 0; i < machine.pinCount(); i++) {
            int n = s.node(machine.pinName(i));
            PinDrive d = machine.pinDrive(i);
            switch (d.mode()) {
                case DRIVE -> { s.thevenin(n, gnd, d.voltage(), d.resistance()); s.markDriver(n, d.voltage()); }
                case PULL_UP -> s.thevenin(n, gnd, d.voltage(), d.resistance());
                case PULL_DOWN -> s.resistor(n, gnd, d.resistance());
                case OPEN_DRAIN_LOW -> { s.resistor(n, gnd, d.resistance()); s.markDriver(n, 0); }
                case HIGH_Z -> { }
            }
        }
    }

    @Override public void commit(SolutionView sol, long tNs) {
        if (machine == null) return;
        double g = sol.v("GND");
        for (int i = 0; i < machine.pinCount(); i++) {
            String name = machine.pinName(i);
            machine.sampleInput(i, sol.v(name) - g, sol.state(name).floating());
        }
    }

    @Override public boolean freeRunning() { return true; }

    @Override public long nextEvent(long now) {
        if (pendingApply) return pendingTimeNs;
        if (machine == null) return Long.MAX_VALUE;
        if (stepNext || pauseNext) return now;
        if (state != State.RUNNING) return Long.MAX_VALUE;
        return Math.max(now, machine.timeNs());
    }

    @Override public boolean onTime(long now) {
        if (pendingApply && now >= pendingTimeNs) { pendingApply = false; return true; }
        if (machine == null) return false;
        if (pauseNext) {
            pauseNext = false;
            if (state == State.RUNNING) { state = State.PAUSED; pauseRequest = true; }
        }
        if (stepNext) {
            stepNext = false;
            Machine.Stop s = machine.step();
            handle(s);
            if (state == State.RUNNING) state = State.PAUSED;
            pauseRequest = true;
            return true;
        }
        if (state != State.RUNNING || machine.timeNs() > now) return false;
        long limit = machine.nsToClocks(ctx == null ? now + 1_000_000 : ctx.horizon());
        Machine.Stop s = machine.run(Math.max(limit, machine.clocks() + 1));
        if (s == Machine.Stop.PIN_CHANGE) {
            long t = machine.timeNs();
            if (t <= now) return true;
            pendingApply = true;
            pendingTimeNs = t;
            return false;
        }
        handle(s);
        return false;
    }

    private void handle(Machine.Stop s) {
        switch (s) {
            case BREAKPOINT -> { state = State.PAUSED; pauseRequest = true; }
            case HALTED -> {
                state = State.HALTED;
                log.add(machine.timeNs(), id, SimEvent.Kind.INFO, "Program ended after " + machine.stats().instructions + " instructions");
            }
            case FAULT -> {
                state = State.FAULTED;
                int line = currentLine();
                report(programFile, Math.max(1, line), true, id + " stopped: " + machine.fault(),
                        is8051 ? "Check the instruction at this line and the addresses it uses."
                                : "Check addresses (RAM 0x00000000–0x0001FFFF, I/O 0x40000000+) and alignment.");
                log.add(machine.timeNs(), id, SimEvent.Kind.ERROR, "Fault: " + machine.fault());
            }
            default -> { }
        }
    }

    @Override public boolean consumePauseRequest() {
        boolean p = pauseRequest;
        pauseRequest = false;
        return p;
    }

    @Override public List<String> drainWarnings() {
        List<String> out = new ArrayList<>(warnings);
        warnings.clear();
        if (machine != null) for (String w : machine.drainWarnings()) out.add(id + ": " + w);
        return out;
    }

    @Override public List<Readout> readouts(long now) {
        List<Readout> r = new ArrayList<>();
        r.add(new Readout("State", statusText()));
        r.add(new Readout("ISA", is8051 ? "8051 (CISC, 8-bit)" : "RV32I (RISC, 32-bit)"));
        if (machine == null) return r;
        IsaStats s = machine.stats();
        r.add(new Readout("Clock", Units.format(machine.clockHz(), "Hz")));
        r.add(new Readout("Instructions", String.format("%,d", s.instructions)));
        r.add(new Readout(is8051 ? "Machine cycles" : "CPU cycles", String.format("%,d", s.cpuCycles)));
        r.add(new Readout(is8051 ? "Clocks per instruction" : "CPI", String.format(Locale.ROOT, "%.2f",
                s.instructions == 0 ? 0 : machine.clocks() / (double) s.instructions)));
        r.add(new Readout("Code size", asm.codeSize + " bytes"));
        r.add(new Readout("PC", String.format(is8051 ? "%04XH" : "0x%08X", machine.pc())));
        r.add(new Readout("Timing", is8051 ? "Cycle-exact (12 clocks/machine cycle)" : "5-stage pipeline model"));
        return r;
    }
}
