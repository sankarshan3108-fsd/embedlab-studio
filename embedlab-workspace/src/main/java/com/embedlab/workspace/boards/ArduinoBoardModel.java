package com.embedlab.workspace.boards;

import com.embedlab.circuit.api.ModelContext;
import com.embedlab.circuit.api.SolutionView;
import com.embedlab.circuit.api.Stamper;
import com.embedlab.circuit.model.Schematic.PlacedComponent;
import com.embedlab.circuit.sim.NetState;
import com.embedlab.clang.CompileException;
import com.embedlab.clang.Compiler;
import com.embedlab.clang.Diagnostic;
import com.embedlab.clang.Program;
import com.embedlab.clang.Targets;
import com.embedlab.clang.interp.ProgramRunner;
import com.embedlab.core.EventLog;
import com.embedlab.core.PinDrive;
import com.embedlab.core.SimEvent;
import com.embedlab.core.Units;
import com.embedlab.mcu.ArduinoMcu;
import com.embedlab.mcu.BoardProfile;
import com.embedlab.mcu.McuCore;
import com.embedlab.workspace.sim.SerialHub;

import java.util.ArrayList;
import java.util.List;

/** Simulation of an ESP32 DevKit or Arduino Uno: compiles the active program and runs it in step with the circuit. */
public final class ArduinoBoardModel implements ProgrammableModel {

    private final String id;
    private final BoardProfile profile;
    private final ModelContext ctx;
    private final String programFile, activeLabel;
    private final EventLog log;
    private ArduinoMcu mcu;
    private Program program;
    private ProgramRunner runner;
    private String buildError;
    private boolean faultReported;
    private boolean pendingApply;
    private long pendingTimeNs;
    private volatile boolean inCpu;
    private volatile boolean externalChange;
    private boolean pauseRequest;
    private final List<String> warnings = new ArrayList<>();
    private final StringBuilder lineBuf = new StringBuilder();
    private final List<BoardProfile.Pin> pins;

    public ArduinoBoardModel(PlacedComponent pc, ModelContext ctx, BoardProfile profile) {
        this.id = pc.id;
        this.ctx = ctx;
        this.profile = profile;
        boolean dyn = pc.prop("active", "static").equals("dynamic");
        this.activeLabel = dyn ? "Dynamic" : "Static";
        this.programFile = pc.prop(dyn ? "programDynamic" : "program", "");
        this.log = ctx == null ? new EventLog() : ctx.eventLog();
        this.pins = profile.pins();
        this.nvsStore = ctx == null ? null : ctx.service(com.embedlab.workspace.sim.NvsStore.class);
        this.network = ctx == null ? null : ctx.service(com.embedlab.mcu.net.VirtualNetwork.class);
        this.mcu = new ArduinoMcu(profile, pc.id, log);
        attachNvs();
        build();
    }

    private void build() {
        if (programFile.isBlank()) {
            buildError = "No " + activeLabel.toLowerCase() + " program";
            warnings.add(id + " has no " + activeLabel + " program. Choose a source file in its Program properties (Properties panel).");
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
            program = Compiler.compile(programFile, name -> ctx.source(name), Targets.arduino(profile));
            for (Diagnostic d : program.warnings()) report(d.file(), d.line(), false, id + ": " + d.message(), d.hint());
            startRunner();
            SerialHub hub = ctx.service(SerialHub.class);
            // text typed in the Serial Monitor / sent by a stimulus arrives at UART0 (simulation thread)
            if (hub != null) hub.registerReceiver(id, (port, text) -> mcu.uartReceive(text.getBytes(java.nio.charset.StandardCharsets.ISO_8859_1)));
            log.add(0, id, SimEvent.Kind.RESET, "Reset; running " + activeLabel + " program " + programFile);
        } catch (CompileException e) {
            buildError = "Build failed";
            for (Diagnostic d : e.diagnostics()) report(d.file(), d.line(), d.severity() == Diagnostic.Severity.ERROR, id + ": " + d.message(), d.hint());
        }
    }

    private final com.embedlab.workspace.sim.NvsStore nvsStore;
    private boolean powered = true;
    private long powerOnAt = Long.MAX_VALUE;
    private int resets;

    private final com.embedlab.mcu.net.VirtualNetwork network;

    private void attachNvs() {
        if (nvsStore != null) mcu.setNvs(nvsStore.of(id));
        if (network != null) mcu.setNetwork(network);
    }

    public com.embedlab.mcu.Nvs nvs() { return mcu.nvs(); }
    public boolean powered() { return powered; }
    public int resets() { return resets; }

    /** Fresh MCU at the current time: registers and RAM are lost, NVS is kept; the program starts again from setup(). */
    private void restart(long nowNs, String why) {
        if (runner != null) runner.kill();
        long c = mcu.nsToCycles(nowNs);
        mcu = new ArduinoMcu(profile, id, log);
        mcu.continueAt(c);
        attachNvs();
        pendingApply = false;
        externalChange = false;
        faultReported = false;
        if (program != null) startRunner();
        resets++;
        log.add(nowNs, id, SimEvent.Kind.RESET, why);
    }

    /** Reset button (EN): the program restarts; NVS keeps its contents. */
    public void softReset(long nowNs) {
        powered = true;
        powerOnAt = Long.MAX_VALUE;
        restart(nowNs, "Reset (EN): program restarts, RAM cleared, NVS kept");
    }

    /** Power cycle: the board is off for {@code offNs} (outputs and its 3V3 pin drop), then boots with RAM cleared and NVS kept. */
    public void powerCycle(long nowNs, long offNs) {
        if (runner != null) runner.kill();
        runner = null;
        mcu = new ArduinoMcu(profile, id, log);
        mcu.continueAt(mcu.nsToCycles(nowNs));
        attachNvs();
        powered = false;
        powerOnAt = nowNs + offNs;
        log.add(nowNs, id, SimEvent.Kind.RESET, "Power off");
    }

    private void startRunner() {
        runner = new ProgramRunner(program, mcu);
        ArduinoMcu m = mcu;
        ProgramRunner r = runner;
        m.setPinListener((pin, cycle) -> {
            r.pinChanged();
            if (!inCpu) externalChange = true;            // an input edge changed an output (I2C slave ACK): re-solve now
        });
        SerialHub hub = ctx == null ? null : ctx.service(SerialHub.class);
        m.setUartListener((value, cycle) -> {
            String text = String.valueOf((char) value);
            if (hub != null) hub.transmit(m.cyclesToNs(cycle), id, 0, text, m.serialBaud());
            else consoleLines(text);
        });
    }

    private void consoleLines(String text) {
        for (char c : text.toCharArray()) {
            if (c == '\n') {
                warnings.add(id + " Serial: " + lineBuf.toString().replace("\r", ""));
                lineBuf.setLength(0);
            } else lineBuf.append(c);
        }
    }

    private void report(String file, int line, boolean error, String msg, String hint) {
        if (ctx != null) ctx.report(id, file, line, error, msg, hint);
        else warnings.add(msg);
    }

    // ------------------------------------------------------------------ accessors

    @Override public String id() { return id; }
    @Override public String programFile() { return programFile; }
    @Override public String activeProgramLabel() { return activeLabel; }
    @Override public Program program() { return program; }
    @Override public ProgramRunner runner() { return runner; }
    @Override public McuCore mcu() { return mcu; }
    public ArduinoMcu arduino() { return mcu; }
    public BoardProfile profile() { return profile; }
    @Override public String buildError() { return buildError; }
    @Override public double uartBaud(int port) { return port == 0 ? mcu.serialBaud() : 0; }
    @Override public String timingNote() { return profile.timingNote + " " + Targets.arduino(profile).costs().description(); }

    public boolean builtinLedOn() {
        PinDrive d = mcu.pinDrive(profile.builtinLed);
        return d.mode() == PinDrive.Mode.DRIVE && d.voltage() > 1.0;
    }

    @Override public String statusText() {
        if (buildError != null) return buildError;
        if (!powered) return "Power off";
        if (runner == null) return "";
        return switch (runner.state()) {
            case READY -> "Ready";
            case RUNNING -> "Running " + activeLabel;
            case PAUSED -> "Paused at line " + runner.pausedLine();
            case FAULTED -> "FAULT at line " + (runner.fault() == null ? "?" : runner.fault().line);
            case STOPPED -> "Stopped";
        };
    }

    @Override public String statusToken() {
        if (buildError != null || (runner != null && runner.state() == ProgramRunner.State.FAULTED)) return "error";
        if (runner != null && runner.state() == ProgramRunner.State.PAUSED) return "warn-strong";
        return "ok";
    }

    // ------------------------------------------------------------------ circuit model

    @Override public void stamp(Stamper s) {
        int gnd = s.node("GND");
        if (!powered) {                                   // power cut: supply pins dead, every GPIO floating
            s.thevenin(s.node("GND2"), gnd, 0, 0.01);
            for (String p : profile.isEsp32() ? new String[]{"3V3", "VIN"} : new String[]{"3V3", "5V", "VIN", "IOREF"}) s.resistor(s.node(p), gnd, 1e6);
            return;
        }
        s.thevenin(s.node(profile.isEsp32() ? "GND2" : "GND2"), gnd, 0, 0.01);
        s.thevenin(s.node("3V3"), gnd, 3.3, 0.05);
        if (profile.isEsp32()) {
            s.thevenin(s.node("VIN"), gnd, 5.0, 0.05);
        } else {
            s.thevenin(s.node("5V"), gnd, 5.0, 0.05);
            s.thevenin(s.node("VIN"), gnd, 5.0, 0.5);
            s.thevenin(s.node("IOREF"), gnd, 5.0, 0.05);
        }
        for (BoardProfile.Pin p : pins) {
            int n = s.node(p.netName());
            PinDrive d = mcu.pinDrive(p.number());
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
        if (!powered) return;
        double g = sol.v("GND");
        mcu.setInputTime(mcu.nsToCycles(tNs));
        for (BoardProfile.Pin p : pins) {
            NetState st = sol.state(p.netName());
            mcu.sampleInput(p.number(), sol.v(p.netName()) - g, st.floating(), sol.connected(p.netName()));
        }
    }

    /** A board that is only waiting does not hold other boards back. */
    @Override public boolean freeRunning() { return true; }

    @Override public long nextEvent(long now) {
        if (!powered) return powerOnAt;
        if (externalChange) return now;
        if (pendingApply) return pendingTimeNs;
        if (runner == null || runner.state() == ProgramRunner.State.PAUSED || runner.state() == ProgramRunner.State.FAULTED
                || runner.state() == ProgramRunner.State.STOPPED) return Long.MAX_VALUE;
        long t = Math.max(now, mcu.timeNs());
        long idle = runner.state() == ProgramRunner.State.RUNNING ? runner.idleUntil() : -1;
        if (idle > mcu.cycles() && mcu.pendingInterrupt() == null) {
            // only waiting: nothing observable happens before the wait ends or a peripheral acts (other boards run freely)
            long wake = Math.min(idle, mcu.nextPeripheralEventCycle());
            return Math.max(t, mcu.cyclesToNs(wake));
        }
        return t;
    }

    @Override public boolean onTime(long now) {
        if (!powered) {
            if (now < powerOnAt) return false;
            powered = true;
            powerOnAt = Long.MAX_VALUE;
            restart(now, "Power on: boot with RAM cleared, NVS kept");
            return true;
        }
        if (externalChange) { externalChange = false; return true; }
        if (pendingApply && now >= pendingTimeNs) {
            pendingApply = false;
            return true;                               // solve with the pins as they are NOW before the CPU runs on
        }
        if (runner == null || mcu.timeNs() > now) return false;
        // a board that was only waiting catches up with the circuit before it reacts (an interrupt woke it)
        long idle = runner.idleUntil();
        if (idle > mcu.cycles()) mcu.advanceTo(Math.min(idle, mcu.nsToCycles(now)));
        ProgramRunner.Outcome o;
        inCpu = true;
        try {
            o = runner.runUntil(mcu.nsToCycles(ctx == null ? now + 1_000_000 : ctx.horizon()));
        } finally {
            inCpu = false;
        }
        boolean changed = false;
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
        log.add(mcu.timeNs(), id, SimEvent.Kind.ERROR, "Fault: " + f.getMessage());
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
        r.add(new Readout("Program", activeLabel + " · " + (programFile.isBlank() ? "(none)" : programFile)));
        r.add(new Readout("Clock", Units.format(mcu.clockHz(), "Hz")));
        r.add(new Readout("Cycles", String.format("%,d", mcu.cycles())));
        if (program != null) {
            r.add(new Readout("Code size (est.)", program.codeSizeBytes() + " bytes"));
            r.add(new Readout("RAM", program.globalsBytes() + " B globals + " + runner.interpreter().maxStackBytes() + " B stack"));
            r.add(new Readout("Interrupts", String.valueOf(mcu.interruptCount())));
            r.add(new Readout("Serial", mcu.serialStarted() ? mcu.serialBaud() + " baud" : "not started"));
            if (!mcu.wifiStatus.isEmpty()) r.add(new Readout("Wi-Fi", mcu.wifiStatus));
            if (!mcu.mqttStatus.isEmpty()) r.add(new Readout("MQTT", mcu.mqttStatus));
            r.add(new Readout("Timing", "Approximate"));
        }
        return r;
    }

    @Override public void dispose() {
        if (runner != null) runner.kill();
    }
}
