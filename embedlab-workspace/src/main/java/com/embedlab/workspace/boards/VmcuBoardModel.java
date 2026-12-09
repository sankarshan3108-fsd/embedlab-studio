package com.embedlab.workspace.boards;

import com.embedlab.circuit.api.ComponentModel;
import com.embedlab.circuit.api.ModelContext;
import com.embedlab.circuit.api.SolutionView;
import com.embedlab.circuit.api.Stamper;
import com.embedlab.circuit.model.Schematic.PlacedComponent;
import com.embedlab.circuit.sim.NetState;
import com.embedlab.clang.CompileException;
import com.embedlab.clang.Compiler;
import com.embedlab.clang.Diagnostic;
import com.embedlab.clang.Program;
import com.embedlab.clang.hal.VmcuHal;
import com.embedlab.clang.interp.Costs;
import com.embedlab.clang.interp.ProgramRunner;
import com.embedlab.core.EventLog;
import com.embedlab.core.PinDrive;
import com.embedlab.core.SimEvent;
import com.embedlab.core.Units;
import com.embedlab.vmcu.Vmcu;
import com.embedlab.workspace.sim.SerialHub;

import java.util.ArrayList;
import java.util.List;

/** Simulation of a VMCU board: compiles its program and runs the CPU in step with the circuit. */
public final class VmcuBoardModel implements ComponentModel {

    private final String id;
    private final String programFile;
    private Vmcu mcu;
    private final long clockHz;
    private final double vddV;
    private final EventLog log;
    private int resets;
    private final ModelContext ctx;
    private Program program;
    private ProgramRunner runner;
    private String buildError;
    private boolean faultReported;
    private boolean pendingApply;
    private long pendingTimeNs;
    private boolean pauseRequest;
    private final List<String> warnings = new ArrayList<>();
    private final StringBuilder[] lineBuf = {new StringBuilder(), new StringBuilder()};

    public VmcuBoardModel(PlacedComponent pc, ModelContext ctx) {
        this.id = pc.id;
        this.ctx = ctx;
        this.programFile = pc.prop("program", "");
        this.log = ctx == null ? new EventLog() : ctx.eventLog();
        this.clockHz = VmcuBoard.clock(pc);
        this.vddV = VmcuBoard.vdd(pc);
        this.mcu = new Vmcu(pc.id, clockHz, vddV, log);
        build();
    }

    private void build() {
        if (programFile.isBlank()) {
            buildError = "No program selected";
            warnings.add(id + " has no program. Select a source file in its Program property (Properties panel).");
            return;
        }
        String src = ctx == null ? null : ctx.source(programFile);
        if (src == null) {
            buildError = "Program file missing";
            report(programFile, 1, true, id + ": the program file '" + programFile + "' does not exist in this practical.",
                    "Pick an existing file in the board's Program property.");
            return;
        }
        try {
            program = Compiler.compile(programFile, name -> ctx.source(name), VmcuHal.create(),
                    new Compiler.Options(mcu.clockHz(), mcu.vdd()));
            for (Diagnostic d : program.warnings()) report(d.file(), d.line(), false, id + ": " + d.message(), d.hint());
            startRunner();
            SerialHub hub = ctx == null ? null : ctx.service(SerialHub.class);
            // text typed in the Serial Monitor / sent by a stimulus arrives at the UART receiver (simulation thread)
            if (hub != null) hub.registerReceiver(id, (port, text) ->
                    mcu.uartReceive(port, text.getBytes(java.nio.charset.StandardCharsets.ISO_8859_1)));
            mcu.log().add(0, id, SimEvent.Kind.RESET, "Reset; running " + programFile);
        } catch (CompileException e) {
            buildError = "Build failed";
            for (Diagnostic d : e.diagnostics()) report(d.file(), d.line(), d.severity() == Diagnostic.Severity.ERROR, id + ": " + d.message(), d.hint());
        }
    }

    /** Start (or restart after a reset) the program on the current MCU. */
    private void startRunner() {
        runner = new ProgramRunner(program, mcu);
        SerialHub hub = ctx == null ? null : ctx.service(SerialHub.class);
        Vmcu m = mcu;
        m.setUartListener((port, value, cycle) -> {
            String text = String.valueOf((char) value);
            if (hub != null) hub.transmit(m.cyclesToNs(cycle), id, port, text, m.uartBaud(port));
            else consoleLines(port, text);
        });
    }

    /** Watchdog timeout or software reset: a fresh MCU (registers and RAM cleared) starts the program again. */
    private void performReset(int cause, long now) {
        runner.kill();
        resets++;
        long c = mcu.cycles();
        mcu = new Vmcu(id, clockHz, vddV, log, cause);
        mcu.continueAt(c);                     // circuit time goes on; the program starts from scratch
        startRunner();
        warnings.add(id + (cause == Vmcu.RESET_WDT ? ": WATCHDOG RESET — the program did not refresh the watchdog in time; it starts again from main()."
                : ": software reset — the program starts again from main()."));
    }

    private void consoleLines(int port, String text) {
        for (char c : text.toCharArray()) {
            if (c == '\n') {
                warnings.add(id + " UART" + port + ": " + lineBuf[port].toString().replace("\r", ""));
                lineBuf[port].setLength(0);
            } else lineBuf[port].append(c);
        }
    }

    private void report(String file, int line, boolean error, String msg, String hint) {
        if (ctx != null) ctx.report(id, file, line, error, msg, hint);
        else warnings.add(msg);
    }

    // ------------------------------------------------------------------ accessors (UI)

    public Vmcu mcu() { return mcu; }
    public Program program() { return program; }
    public ProgramRunner runner() { return runner; }
    public String programFile() { return programFile; }
    public String buildError() { return buildError; }

    public boolean builtinLedOn() {
        PinDrive d = mcu.pinDrive(5);
        return d.mode() == PinDrive.Mode.DRIVE && d.voltage() > 1.0;
    }

    public String statusText() {
        if (buildError != null) return buildError;
        if (runner == null) return "";
        return switch (runner.state()) {
            case READY -> "Ready";
            case RUNNING -> "Running";
            case PAUSED -> "Paused at line " + runner.pausedLine();
            case FAULTED -> "FAULT at line " + (runner.fault() == null ? "?" : runner.fault().line);
            case STOPPED -> "Stopped";
        };
    }

    public String statusColor() {
        if (buildError != null) return "#FCA5A5";
        if (runner != null && runner.state() == ProgramRunner.State.FAULTED) return "#FCA5A5";
        if (runner != null && runner.state() == ProgramRunner.State.PAUSED) return "#FDE68A";
        return "#A7F3D0";
    }

    // ------------------------------------------------------------------ circuit model

    @Override public void stamp(Stamper s) {
        int gnd = s.node("GND");
        s.thevenin(s.node("GND2"), gnd, 0, 0.01);
        s.thevenin(s.node("5V"), gnd, 5.0, 0.05);
        s.thevenin(s.node("3V3"), gnd, 3.3, 0.05);
        for (int i = 0; i < Vmcu.PINS; i++) {
            int n = s.node(Vmcu.pinName(i));
            PinDrive d = mcu.pinDrive(i);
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
        double g = sol.v("GND");
        mcu.setInputTime(mcu.nsToCycles(tNs));
        for (int i = 0; i < Vmcu.PINS; i++) {
            String name = Vmcu.pinName(i);
            NetState st = sol.state(name);
            mcu.sampleInput(i, sol.v(name) - g, st.floating(), sol.connected(name));
        }
    }

    @Override public boolean freeRunning() { return true; }

    @Override public long nextEvent(long now) {
        if (pendingApply) return pendingTimeNs;
        if (runner == null || runner.state() == ProgramRunner.State.PAUSED || runner.state() == ProgramRunner.State.FAULTED
                || runner.state() == ProgramRunner.State.STOPPED) return Long.MAX_VALUE;
        return Math.max(now, mcu.timeNs());
    }

    @Override public boolean onTime(long now) {
        boolean changed = false;
        if (pendingApply && now >= pendingTimeNs) {
            // the circuit must be solved with the pins as they are NOW before the CPU runs any further
            pendingApply = false;
            return true;
        }
        if (runner == null || mcu.timeNs() > now) return changed;
        ProgramRunner.Outcome o = runner.runUntil(mcu.nsToCycles(ctx == null ? now + 1_000_000 : ctx.horizon()));
        if (mcu.pendingReset() != 0) {
            performReset(mcu.pendingReset(), now);
            return true;                            // every pin is an input again: solve the circuit
        }
        switch (o) {
            case PIN_CHANGE -> {
                long t = mcu.timeNs();
                if (t <= now) changed = true;
                else { pendingApply = true; pendingTimeNs = t; }
            }
            case PAUSED -> pauseRequest = true;
            case FAULT -> reportFault();
            default -> { }
        }
        return changed;
    }

    private void reportFault() {
        if (faultReported || runner.fault() == null) return;
        faultReported = true;
        var f = runner.fault();
        report(f.file == null ? programFile : f.file, f.line, true, id + " stopped: " + f.getMessage(), f.hint);
        mcu.log().add(mcu.timeNs(), id, SimEvent.Kind.ERROR, "Fault: " + f.getMessage());
    }

    @Override public boolean consumePauseRequest() {
        boolean p = pauseRequest;
        pauseRequest = false;
        return p;
    }

    @Override public List<String> drainWarnings() {
        List<String> out = new ArrayList<>(warnings);
        warnings.clear();
        out.addAll(mcu.drainWarnings());
        if (runner != null) for (String w : runner.interpreter().drainWarnings()) out.add(id + ": " + w);
        return out;
    }

    @Override public List<Readout> readouts(long now) {
        List<Readout> r = new ArrayList<>();
        r.add(new Readout("State", statusText()));
        r.add(new Readout("Clock", Units.format(mcu.clockHz(), "Hz")));
        r.add(new Readout("Cycles", String.format("%,d", mcu.cycles())));
        if (program != null) {
            r.add(new Readout("Code size (est.)", program.codeSizeBytes() + " bytes"));
            r.add(new Readout("RAM", program.globalsBytes() + " B globals + " + runner.interpreter().maxStackBytes() + " B stack"));
            r.add(new Readout("Statements run", String.format("%,d", runner.interpreter().statementsExecuted())));
            r.add(new Readout("Interrupts", String.valueOf(mcu.interruptCount())));
            r.add(new Readout("Timing", "Approximate"));
        }
        return r;
    }

    @Override public void dispose() {
        if (runner != null) runner.kill();
    }

    public static String timingNote() { return Costs.DESCRIPTION; }
}
