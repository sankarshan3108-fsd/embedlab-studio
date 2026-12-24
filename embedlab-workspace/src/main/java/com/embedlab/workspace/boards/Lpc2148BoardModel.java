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
import com.embedlab.isa.arm.ArmAssembler;
import com.embedlab.isa.arm.ArmCore;
import com.embedlab.isa.arm.ArmHarness;
import com.embedlab.isa.asm.AsmResult;
import com.embedlab.mcu.McuCore;
import com.embedlab.mcu.lpc.Lpc2148Mcu;
import com.embedlab.workspace.sim.SerialHub;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Simulation of the LPC2148 board and of the bare ARM7TDMI core board. A ".s" program is assembled and runs on the
 * ARM7TDMI core; a ".c" program runs as register-level C. Both use the same LPC2148 peripheral model, so EINT0 → VIC →
 * IRQ behaves the same either way.
 */
public final class Lpc2148BoardModel implements ProgrammableModel {

    private final String id;
    private final ModelContext ctx;
    private final String programFile, activeLabel;
    private final boolean coreBoard, autoVectors;
    private final PlacedComponent pc;
    private final EventLog log;
    private final Lpc2148Mcu mcu;
    private final List<Integer> pins;
    private final List<String> warnings = new ArrayList<>();
    private String buildError;
    private boolean faultReported, pauseRequest, buttonDown;
    private volatile boolean inCpu, externalChange;
    private boolean pendingApply;
    private long pendingTimeNs;
    // C program
    private Program program;
    private ProgramRunner runner;
    // assembly program
    private ArmAssembler.Result asm;
    private ArmCore core;
    private ArmCore.Stop asmStop = ArmCore.Stop.LIMIT;
    private boolean asmPaused, asmStepOnce;
    private volatile boolean asmPauseRequested;

    public Lpc2148BoardModel(PlacedComponent pc, ModelContext ctx, boolean coreBoard) {
        this.pc = pc;
        this.id = pc.id;
        this.ctx = ctx;
        this.coreBoard = coreBoard;
        boolean dyn = pc.prop("active", "static").equals("dynamic");
        this.activeLabel = dyn ? "Dynamic" : "Static";
        this.programFile = pc.prop(dyn ? "programDynamic" : "program", "");
        this.autoVectors = !pc.prop("autoVectors", "true").equals("false");
        this.log = ctx == null ? new EventLog() : ctx.eventLog();
        this.mcu = new Lpc2148Mcu(pc.id, log);
        this.pins = Lpc2148Board.boardPins(coreBoard);
        build();
    }

    public boolean isAssembly() { return isAssemblyFile(programFile); }

    static boolean isAssemblyFile(String f) {
        String l = f.toLowerCase(Locale.ROOT);
        return l.endsWith(".s") || l.endsWith(".asm");
    }

    // ================================================================== build

    private void build() {
        if (programFile.isBlank()) {
            buildError = "No " + activeLabel.toLowerCase() + " program";
            warnings.add(id + " has no " + activeLabel + " program. Choose a source file in its Program properties.");
            return;
        }
        String src = ctx == null ? null : ctx.source(programFile);
        if (src == null) {
            buildError = "Program file missing";
            report(programFile, 1, true, id + ": the program file '" + programFile + "' does not exist in this practical.", "");
            return;
        }
        SerialHub hub = ctx.service(SerialHub.class);
        mcu.setUartListener((v, cycle) -> {
            if (hub != null) hub.transmit(mcu.cyclesToNs(cycle), id, 0, String.valueOf((char) v), 115200);
        });
        mcu.setPinListener((pin, cycle) -> {
            if (runner != null) runner.pinChanged();
            if (!inCpu) externalChange = true;
            else if (core != null) asmPinChanged = true;
        });
        if (isAssembly()) buildAssembly(src);
        else buildC(src);
    }

    private boolean asmPinChanged;

    private void buildAssembly(String src) {
        asm = ArmAssembler.assemble(programFile, src, new ArmAssembler.Options(autoVectors));
        for (AsmResult.Diagnostic d : asm.asm.diagnostics) report(d.file(), d.line(), d.severity() == AsmResult.Severity.ERROR, id + ": " + d.message(), d.hint());
        if (!asm.ok()) { buildError = "Assembly failed"; return; }
        for (String n : asm.notes) warnings.add(id + ": " + n);
        core = ArmHarness.load(asm, mcu);
        core.setTakeAborts(!autoVectors);
        String entry = pc.prop("entry", "").trim();
        if (!entry.isEmpty()) {
            Long a = asm.symbol(entry);
            if (a == null) { buildError = "No label " + entry; report(programFile, 1, true, id + ": the call label '" + entry + "' is not in " + programFile + ".", ""); return; }
            core.setPc((int) (long) a);
            core.setReg(14, ArmCore.RETURN_SENTINEL);
            int[] args = parseArgs(pc.prop("args", ""));
            for (int i = 0; i < args.length && i < 4; i++) core.setReg(i, args[i]);
        } else core.setPc(0);
        for (ArmHarness.MemInit m : parseMemory(pc.prop("memInit", ""))) for (int i = 0; i < m.words().length; i++) mcu.write(m.address() + 4L * i, 4, m.words()[i]);
        core.markBefore();
        if (autoVectors) log.add(0, id, SimEvent.Kind.PERIPHERAL, asm.vectorNote);
        log.add(0, id, SimEvent.Kind.RESET, "Reset (SVC mode, IRQ/FIQ disabled); running " + activeLabel + " program " + programFile
                + (entry.isEmpty() ? "" : " from " + entry));
    }

    private void buildC(String src) {
        try {
            program = Compiler.compile(programFile, name -> ctx.source(name), Targets.lpc2148());
            for (Diagnostic d : program.warnings()) report(d.file(), d.line(), false, id + ": " + d.message(), d.hint());
            runner = new ProgramRunner(program, mcu);
            runner.interpreter().registerInlineAsm(new ArmInlineAsm(mcu));
            Map<Long, String> names = new HashMap<>();
            program.functionAddresses().forEach((n, a) -> names.put(a, n));
            mcu.setHandlerNames(names);
            if (autoVectors) {
                Long h = program.functionAddresses().get("EINT0_IRQHandler");
                boolean programsVic = src.contains("VICVectAddr0") || src.contains("VICIntEnable") || src.contains("0xFFFFF100") || src.contains("0xFFFFF010");
                if (h != null && !programsVic) {
                    mcu.autoVectorEint0(h);
                    warnings.add(id + ": Auto vector table (teaching aid): EINT0_IRQHandler is installed for EINT0 on P0.16 (VIC slot 0, channel 14). "
                            + "On a real LPC2148 your code must set PINSEL1, VICVectAddr0, VICVectCntl0 and VICIntEnable — switch the aid off in "
                            + id + "'s properties to practise that.");
                }
            }
            log.add(0, id, SimEvent.Kind.RESET, "Reset; running " + activeLabel + " program " + programFile + " (register-level C, 60 MHz)");
        } catch (CompileException e) {
            buildError = "Build failed";
            for (Diagnostic d : e.diagnostics()) report(d.file(), d.line(), d.severity() == Diagnostic.Severity.ERROR, id + ": " + d.message(), d.hint());
        }
    }

    static int[] parseArgs(String s) {
        if (s.isBlank()) return new int[0];
        String[] p = s.split("[,\\s]+");
        int[] v = new int[p.length];
        for (int i = 0; i < p.length; i++) v[i] = (int) parseNumber(p[i]);
        return v;
    }

    /** "0x40000100: 1 2 3 4; 0x40000200: 0" → memory blocks. */
    static List<ArmHarness.MemInit> parseMemory(String s) {
        List<ArmHarness.MemInit> out = new ArrayList<>();
        if (s.isBlank()) return out;
        for (String block : s.split(";")) {
            int c = block.indexOf(':');
            if (c < 0) continue;
            long addr = parseNumber(block.substring(0, c).trim());
            String[] vals = block.substring(c + 1).trim().split("[,\\s]+");
            int[] w = new int[vals.length];
            for (int i = 0; i < vals.length; i++) w[i] = (int) parseNumber(vals[i]);
            out.add(new ArmHarness.MemInit(addr, w));
        }
        return out;
    }

    static long parseNumber(String t) {
        t = t.trim().replace("#", "");
        return t.toLowerCase(Locale.ROOT).startsWith("0x") ? Long.parseLong(t.substring(2), 16) : Long.parseLong(t);
    }

    private void report(String file, int line, boolean error, String msg, String hint) {
        if (ctx != null) ctx.report(id, file, line, error, msg, hint);
        else warnings.add(msg);
    }

    // ================================================================== accessors

    @Override public String id() { return id; }
    @Override public String programFile() { return programFile; }
    @Override public String activeProgramLabel() { return activeLabel; }
    @Override public Program program() { return program; }
    @Override public ProgramRunner runner() { return runner; }
    @Override public McuCore mcu() { return mcu; }
    public Lpc2148Mcu lpc() { return mcu; }
    public ArmCore core() { return core; }
    public ArmAssembler.Result assembly() { return asm; }
    public boolean coreBoard() { return coreBoard; }
    @Override public String buildError() { return buildError; }
    @Override public double uartBaud(int port) { return port == 0 ? 115200 : 0; }

    @Override public String timingNote() {
        return isAssembly() ? "ARM7TDMI-S at 60 MHz, ARM state: cycle counts from the ARM7TDMI datasheet (data processing 1, LDR 3, STR 2, "
                + "branch 3, MUL 2–5, exception entry 3) with zero flash wait states (MAM fully on)."
                : Targets.lpc2148().costs().description();
    }

    @Override public String statusText() {
        if (buildError != null) return buildError;
        if (core != null) {
            if (core.fault() != null) return "FAULT";
            if (asmPaused) return "Paused at line " + Math.max(asmPausedLine(), 0);
            return switch (asmStop) {
                case RETURNED -> "Returned (BX LR)";
                case IDLE -> "Waiting (B .) · " + ArmCore.shortModeName(core.mode());
                case HALTED -> "Halted";
                default -> "Running · " + ArmCore.shortModeName(core.mode()) + " mode";
            };
        }
        if (runner == null) return "";
        return switch (runner.state()) {
            case READY -> "Ready";
            case RUNNING -> runner.interpreter().mainReturned() ? "main() returned" : "Running " + activeLabel;
            case PAUSED -> "Paused at line " + runner.pausedLine();
            case FAULTED -> "FAULT at line " + (runner.fault() == null ? "?" : runner.fault().line);
            case STOPPED -> "main() returned";
        };
    }

    @Override public String statusToken() {
        if (buildError != null || (core != null && core.fault() != null) || (runner != null && runner.state() == ProgramRunner.State.FAULTED)) return "error";
        if (asmPaused || (runner != null && runner.state() == ProgramRunner.State.PAUSED)) return "warn-strong";
        return "ok";
    }

    // ---- assembly debugging (Code tab)

    public void setAsmBreakpointLines(Set<Integer> lines) {
        if (asm == null) return;
        Set<Long> a = new HashSet<>();
        for (int l : lines) { Long addr = asm.asm.lineToAddress.get(l); if (addr != null) a.add(addr); }
        core.setBreakpoints(a);
    }

    public boolean asmPaused() { return asmPaused; }
    public int asmPausedLine() { return core == null ? -1 : asm.asm.lineAt(core.pc() & 0xFFFFFFFFL); }
    public void asmRequestPause() { asmPauseRequested = true; }
    public void asmResume() { asmPaused = false; asmStepOnce = false; externalChange = true; }
    public void asmStep() { if (core != null) { core.markBefore(); asmPaused = false; asmStepOnce = true; externalChange = true; } }

    // ================================================================== circuit model


    /** The on-board EINT0 push-button (P0.16 to GND). */
    @Override public boolean press(boolean down, long now) {
        buttonDown = down;
        log.add(now, id, SimEvent.Kind.STIMULUS, "On-board EINT0 button " + (down ? "pressed" : "released"));
        return true;
    }

    public boolean buttonDown() { return buttonDown; }

    @Override public void stamp(Stamper s) {
        int gnd = s.node("GND");
        s.thevenin(s.node("3V3"), gnd, 3.3, 0.05);
        if (!coreBoard) s.thevenin(s.node("GND2"), gnd, 0, 0.01);
        for (int p : pins) {
            int n = s.node(Lpc2148Mcu.pinName(p));
            PinDrive d = mcu.pinDrive(p);
            switch (d.mode()) {
                case DRIVE -> { s.thevenin(n, gnd, d.voltage(), d.resistance()); s.markDriver(n, d.voltage()); }
                case PULL_UP -> s.thevenin(n, gnd, d.voltage(), d.resistance());
                case PULL_DOWN -> s.resistor(n, gnd, d.resistance());
                case OPEN_DRAIN_LOW -> { s.resistor(n, gnd, d.resistance()); s.markDriver(n, 0); }
                case HIGH_Z -> { }
            }
        }
        // on-board EINT0 button with its 10 kΩ pull-up on P0.16
        int b = s.node(Lpc2148Mcu.pinName(16));
        s.thevenin(b, gnd, 3.3, 10_000);
        if (buttonDown) s.resistor(b, gnd, 100);
    }

    @Override public void commit(SolutionView sol, long tNs) {
        double g = sol.v("GND");
        for (int p : pins) {
            String n = Lpc2148Mcu.pinName(p);
            NetState st = sol.state(n);
            mcu.sampleInput(p, sol.v(n) - g, st.floating() && !sol.connected(n) && p != 16);
        }
        if (!pins.contains(16)) mcu.sampleInput(16, sol.v(Lpc2148Mcu.pinName(16)) - g, false);
    }

    @Override public boolean freeRunning() { return true; }

    @Override public long nextEvent(long now) {
        if (externalChange) return now;
        if (pendingApply) return pendingTimeNs;
        long t = Math.max(now, mcu.timeNs());
        if (core != null) {
            if (core.fault() != null || asmPaused || asmStop == ArmCore.Stop.RETURNED || asmStop == ArmCore.Stop.HALTED) return Long.MAX_VALUE;
            if (asmStop == ArmCore.Stop.IDLE && !(mcu.irqLine() && (core.cpsr() & ArmCore.I_BIT) == 0)) return Long.MAX_VALUE;   // B . until an IRQ
            return t;
        }
        if (runner == null || runner.state() == ProgramRunner.State.PAUSED || runner.state() == ProgramRunner.State.FAULTED
                || runner.state() == ProgramRunner.State.STOPPED) return Long.MAX_VALUE;
        long idle = runner.state() == ProgramRunner.State.RUNNING ? runner.idleUntil() : -1;
        if (idle > mcu.cycles() && mcu.pendingInterrupt() == null) return Math.max(t, mcu.cyclesToNs(Math.min(idle, mcu.nextPeripheralEventCycle())));
        return t;
    }

    @Override public boolean onTime(long now) {
        if (externalChange) {
            externalChange = false;
            if (core != null && asmStop == ArmCore.Stop.IDLE) asmStop = ArmCore.Stop.LIMIT;   // re-check the IRQ line
            if (core == null || asmPaused) return true;
        }
        if (pendingApply && now >= pendingTimeNs) { pendingApply = false; return true; }
        if (mcu.timeNs() > now) return false;
        long limit = mcu.nsToCycles(ctx == null ? now + 1_000_000 : ctx.horizon());
        return core != null ? runAssembly(now, limit) : runC(now, limit);
    }

    private boolean runAssembly(long now, long limitCycle) {
        if (asmStop == ArmCore.Stop.IDLE) {                   // waiting in B .: catch up with the circuit, then take the IRQ
            core.setCycles(Math.max(core.cycles(), mcu.nsToCycles(now)));
            mcu.advanceTo(core.cycles());
            asmStop = ArmCore.Stop.LIMIT;
        }
        asmPinChanged = false;
        inCpu = true;
        try {
            while (core.cycles() < limitCycle) {
                if (asmPauseRequested) { asmPauseRequested = false; asmPaused = true; pauseRequest = true; break; }
                mcu.setCpuIrqDisabled((core.cpsr() & ArmCore.I_BIT) != 0);
                ArmCore.Stop s = core.step();
                mcu.advanceTo(core.cycles());
                asmStop = s;
                if (s == ArmCore.Stop.BREAKPOINT) { asmPaused = true; pauseRequest = true; break; }
                if (s == ArmCore.Stop.FAULT) { reportAsmFault(); break; }
                if (s == ArmCore.Stop.RETURNED) {
                    log.add(mcu.timeNs(), id, SimEvent.Kind.INFO, "Returned from " + pc.prop("entry", "the routine") + String.format(" after %,d instructions, %,d cycles",
                            core.stats().instructions, core.cycles()));
                    break;
                }
                if (s == ArmCore.Stop.IDLE) {
                    if (mcu.irqLine() && (core.cpsr() & ArmCore.I_BIT) == 0) { asmStop = ArmCore.Stop.LIMIT; continue; }
                    break;
                }
                if (asmStepOnce) { asmStepOnce = false; asmPaused = true; pauseRequest = true; break; }
                if (asmPinChanged) break;
            }
        } finally {
            inCpu = false;
        }
        for (String w : core.drainWarnings()) warnings.add(id + ": " + w);
        if (asmPinChanged) {
            asmPinChanged = false;
            long t = mcu.timeNs();
            if (t <= now) return true;
            pendingApply = true;
            pendingTimeNs = t;
        }
        return false;
    }

    private void reportAsmFault() {
        if (faultReported) return;
        faultReported = true;
        int line = asm.asm.lineAt(core.lastPc() & 0xFFFFFFFFL);
        report(programFile, Math.max(line, 1), true, id + " stopped: " + core.fault(), "");
        log.add(mcu.timeNs(), id, SimEvent.Kind.ERROR, "Fault: " + core.fault());
    }

    private boolean runC(long now, long limitCycle) {
        if (runner == null) return false;
        long idle = runner.idleUntil();
        if (idle > mcu.cycles()) mcu.advanceTo(Math.min(idle, mcu.nsToCycles(now)));
        ProgramRunner.Outcome o;
        inCpu = true;
        try {
            o = runner.runUntil(limitCycle);
        } finally {
            inCpu = false;
        }
        switch (o) {
            case PIN_CHANGE -> {
                long t = mcu.timeNs();
                if (t <= now) return true;
                pendingApply = true;
                pendingTimeNs = t;
            }
            case PAUSED -> pauseRequest = true;
            case FAULT -> {
                if (!faultReported && runner.fault() != null) {
                    faultReported = true;
                    var f = runner.fault();
                    report(f.file == null ? programFile : f.file, f.line, true, id + " stopped: " + f.getMessage(), f.hint);
                }
            }
            default -> { }
        }
        return false;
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
        r.add(new Readout("Program", activeLabel + " · " + (programFile.isBlank() ? "(none)" : programFile) + (isAssembly() ? " (ARM assembly)" : " (C)")));
        r.add(new Readout("Clock", Units.format(mcu.clockHz(), "Hz")));
        r.add(new Readout("Cycles", String.format("%,d", core != null ? core.cycles() : mcu.cycles())));
        if (core != null) {
            r.add(new Readout("Instructions", String.format("%,d", core.stats().instructions)));
            r.add(new Readout("Mode", ArmCore.modeName(core.mode())));
            r.add(new Readout("CPSR", String.format("0x%08X  ", core.cpsr()) + ArmCore.flags(core.cpsr())));
        }
        r.add(new Readout("IRQs", String.valueOf(mcu.interruptCount())));
        r.add(new Readout("Vector table", autoVectors ? "Auto (teaching aid)" : "Program's own"));
        return r;
    }

    @Override public void dispose() {
        if (runner != null) runner.kill();
    }
}
