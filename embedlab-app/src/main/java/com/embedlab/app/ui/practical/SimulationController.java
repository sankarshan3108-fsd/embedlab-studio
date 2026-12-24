package com.embedlab.app.ui.practical;

import com.embedlab.app.AppContext;
import com.embedlab.app.ui.SimControls;
import com.embedlab.circuit.api.ComponentModel;
import com.embedlab.circuit.erc.Erc;
import com.embedlab.circuit.netlist.NetlistBuilder;
import com.embedlab.circuit.render.SchematicRenderer;
import com.embedlab.circuit.sim.CircuitEngine;
import com.embedlab.circuit.sim.NetState;
import com.embedlab.core.SimTime;
import com.embedlab.workspace.sim.SimEnvironment;
import com.embedlab.workspace.sim.SimulationRunner;
import com.embedlab.workspace.sim.StimulusPlayer;
import javafx.animation.AnimationTimer;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;

/**
 * Owns the simulation of one open practical and implements the top-bar Run/Pause/Step/Reset controls.
 * Editing the circuit structure while a simulation exists resets it.
 */
public final class SimulationController implements SimControls.Handler {

    private final PracticalContext pc;
    private SimulationRunner runner;
    private double speed = 1.0;
    private final List<Runnable> frameListeners = new CopyOnWriteArrayList<>();
    private final List<Consumer<Boolean>> activeListeners = new CopyOnWriteArrayList<>();
    private final List<Consumer<List<Erc.Issue>>> ercListeners = new CopyOnWriteArrayList<>();
    private final AnimationTimer timer;
    private long lastFrame;

    SimulationController(PracticalContext pc) {
        this.pc = pc;
        timer = new AnimationTimer() {
            @Override public void handle(long now) {
                if (now - lastFrame < 33_000_000L) return;   // ~30 fps
                lastFrame = now;
                frame();
            }
        };
    }

    public boolean active() { return runner != null; }
    public SimulationRunner runner() { return runner; }

    public void onFrame(Runnable r) { frameListeners.add(r); }
    public void onActiveChanged(Consumer<Boolean> c) { activeListeners.add(c); }
    public void onErc(Consumer<List<Erc.Issue>> c) { ercListeners.add(c); }

    /** Live view for the schematic renderer (null when not simulating). */
    public SchematicRenderer.Live live() {
        SimulationRunner r = runner;
        if (r == null) return null;
        CircuitEngine e = r.engine();
        return new SchematicRenderer.Live() {
            @Override public ComponentModel model(String id) { return e.model(id); }
            @Override public long now() { return r.simTime(); }
            @Override public NetState netState(int net) { return e.netState(net); }
            @Override public double pinVoltage(String c, String p) { return e.pinVoltage(c, p); }
        };
    }

    /** Run a command on the simulation thread (no-op when not simulating). */
    public void post(Consumer<CircuitEngine> cmd) {
        if (runner != null) runner.post(cmd);
    }

    /** Run the electrical rule check, report to the console and return the issues. */
    public List<Erc.Issue> runErc(boolean announceClean) {
        var s = pc.practical().schematic;
        var nl = NetlistBuilder.build(s, pc.registry());
        List<Erc.Issue> issues = Erc.check(s, pc.registry(), nl);
        AppContext app = pc.app();
        for (Erc.Issue i : issues) {
            AppContext.ConsoleLevel lvl = i.severity() == Erc.Severity.ERROR ? AppContext.ConsoleLevel.ERROR : AppContext.ConsoleLevel.WARN;
            String target = i.componentId();
            app.console(lvl, "ERC", i.message() + "  Fix: " + i.hint(), target == null ? null : () -> pc.focusComponent(target));
        }
        if (issues.isEmpty() && announceClean) app.console(AppContext.ConsoleLevel.INFO, "ERC", "No electrical rule problems found.");
        for (Consumer<List<Erc.Issue>> l : ercListeners) l.accept(issues);
        return issues;
    }

    private final List<Runnable> pausedListeners = new CopyOnWriteArrayList<>();
    private final List<Consumer<SimulationRunner>> builtListeners = new CopyOnWriteArrayList<>();
    private final List<Consumer<SimEnvironment.Report>> reportListeners = new CopyOnWriteArrayList<>();

    /** A board paused the simulation (breakpoint or finished step). Called on the FX thread. */
    public void onPaused(Runnable r) { pausedListeners.add(r); }
    /** A new simulation was built (before it starts running). */
    public void onBuilt(Consumer<SimulationRunner> c) { builtListeners.add(c); }
    /** Build/runtime problems reported by boards (compile errors, faults). */
    public void onReport(Consumer<SimEnvironment.Report> c) { reportListeners.add(c); }

    public void buildIfNeeded() { if (runner == null) build(); }

    private void build() {
        pc.view().flushAll();
        runErc(false);
        pc.view().codeTabClearProblems();
        SimEnvironment env = new SimEnvironment(pc.practical());
        env.onReport(r -> {
            reportListeners.forEach(l -> l.accept(r));
            javafx.application.Platform.runLater(() -> pc.app().console(
                    r.error() ? AppContext.ConsoleLevel.ERROR : AppContext.ConsoleLevel.WARN, r.componentId(),
                    r.file() + ":" + r.line() + "  " + r.message() + (r.hint() == null || r.hint().isBlank() ? "" : "  Hint: " + r.hint()),
                    () -> pc.view().openCode(r.file(), r.line())));
        });
        StimulusPlayer stim = null;
        try {
            stim = StimulusPlayer.of(pc.practical().stimulus, env.serial());
        } catch (RuntimeException e) {
            pc.app().console(AppContext.ConsoleLevel.ERROR, "Stimulus", "The stimulus could not be used: " + e.getMessage()
                    + " Fix it on the Stimulus tab.", () -> pc.view().select(PracticalView.STIMULUS));
        }
        runner = new SimulationRunner(pc.practical().schematic, pc.registry(), env, stim);
        runner.setSpeed(speed);
        runner.onWarning(w -> javafx.application.Platform.runLater(() ->
                pc.app().console(AppContext.ConsoleLevel.WARN, "Simulation", w)));
        runner.onPause(() -> javafx.application.Platform.runLater(() -> {
            pc.window().simControls().runningProperty().set(false);
            frameListeners.forEach(Runnable::run);
            pausedListeners.forEach(Runnable::run);
        }));
        builtListeners.forEach(l -> l.accept(runner));
        pc.app().console(AppContext.ConsoleLevel.INFO, "Simulation",
                "Started. SIMULATED — not real hardware. " + CircuitEngine.MODEL_NOTE
                        + (hasBoards() ? " Board code uses approximate timing." : ""));
        timer.start();
        activeListeners.forEach(l -> l.accept(true));
        refreshDock();
    }

    private boolean hasBoards() {
        return pc.practical().schematic.components.stream().anyMatch(c -> c.props.containsKey("program"));
    }

    @Override public void run() {
        if (runner == null) { build(); noteExperimentRun(); }
        runner.resume();
        pc.window().simControls().runningProperty().set(true);
    }

    /** Progress: a Static or Dynamic run of a practical that belongs to a Lab Manual experiment. */
    private void noteExperimentRun() {
        String exp = pc.practical().experimentId;
        if (exp == null || exp.isBlank()) return;
        var store = pc.app().progress();
        for (var c : pc.practical().schematic.components) {
            if (!c.props.containsKey("program")) continue;
            boolean dyn = "dynamic".equals(c.props.get("active"));
            store.experimentStep(exp, dyn ? com.embedlab.assess.progress.ProgressStore.Step.DYNAMIC_RUN : com.embedlab.assess.progress.ProgressStore.Step.STATIC_RUN,
                    (dyn ? "Dynamic" : "Static") + " run of " + exp);
        }
    }

    @Override public void pause() {
        if (runner == null) return;
        runner.pause();
        pc.window().simControls().runningProperty().set(false);
    }

    /** Step: with programmable boards, run one statement on each board; otherwise advance 1 ms of circuit time. */
    @Override public void step() {
        boolean fresh = runner == null;
        if (fresh) build();
        List<com.embedlab.workspace.boards.ProgrammableModel> boards = new java.util.ArrayList<>();
        for (var s : runner.engine().slots()) if (s.model() instanceof com.embedlab.workspace.boards.ProgrammableModel b && b.runner() != null) boards.add(b);
        if (boards.isEmpty()) {
            runner.step(SimTime.MS);
            pc.window().simControls().runningProperty().set(false);
            return;
        }
        for (var b : boards) {
            if (fresh || b.runner().state() != com.embedlab.clang.interp.ProgramRunner.State.PAUSED) b.runner().requestPause();
            else b.runner().stepOver();
        }
        runner.resume();
        pc.window().simControls().runningProperty().set(true);
    }

    /** Soft reset (EN button) of every board: programs restart, RAM is cleared, NVS keeps its contents. */
    @Override public void reset() {
        if (runner == null) return;
        runner.post(e -> {
            for (var s : e.slots()) if (s.model() instanceof com.embedlab.workspace.boards.ArduinoBoardModel b) b.softReset(e.now());
            e.markDirty();
        });
        pc.app().console(AppContext.ConsoleLevel.INFO, "Simulation", "Reset: every board restarts its program (RAM cleared, NVS kept).");
    }

    /** Power cycle: the boards are switched off for 0.5 s, then boot again (RAM lost, NVS kept). */
    @Override public void powerCycle() {
        if (runner == null) return;
        runner.post(e -> {
            for (var s : e.slots()) if (s.model() instanceof com.embedlab.workspace.boards.ArduinoBoardModel b) b.powerCycle(e.now(), 500 * SimTime.MS);
            e.markDirty();
        });
        pc.app().console(AppContext.ConsoleLevel.INFO, "Simulation", "Power cycle: boards off for 0.5 s, then they boot again (RAM lost, NVS kept).");
    }

    /** Stop: end the simulation, time back to 0, edit mode. */
    @Override public void stop() {
        if (runner != null) {
            runner.stop();
            runner = null;
            timer.stop();
            pc.app().console(AppContext.ConsoleLevel.INFO, "Simulation", "Stopped. Time back to 0; edit mode.");
        }
        pc.window().simControls().powerCycleSupportedProperty().set(false);
        pc.window().simControls().runningProperty().set(false);
        pc.window().simControls().simTimeProperty().set(0);
        activeListeners.forEach(l -> l.accept(false));
        refreshDock();
        frameListeners.forEach(Runnable::run);
    }

    @Override public void setSpeed(double factor) {
        speed = factor;
        if (runner != null) runner.setSpeed(factor);
    }

    /** The circuit structure changed: an existing simulation no longer matches it. */
    public void structureChanged() {
        if (runner != null) {
            stop();
            pc.app().console(AppContext.ConsoleLevel.INFO, "Simulation", "The circuit was edited, so the simulation was stopped.");
        }
        refreshDock();
    }

    /** Tell the bottom dock which serial/programmable devices exist so empty tabs explain themselves. */
    public void refreshDock() {
        List<String> serial = new java.util.ArrayList<>(), boards = new java.util.ArrayList<>();
        for (var c : pc.practical().schematic.components) {
            pc.registry().find(c.type).ifPresent(d -> {
                if (d.capabilities().contains(com.embedlab.circuit.api.ComponentDefinition.CAP_SERIAL)) serial.add(c.id);
                if (d.capabilities().contains(com.embedlab.circuit.api.ComponentDefinition.CAP_PROGRAMMABLE)) boards.add(c.id);
            });
        }
        pc.window().dock().updateContext(new com.embedlab.app.ui.Dock.Context(true, runner != null, serial, boards));
    }

    private void frame() {
        SimulationRunner r = runner;
        if (r == null) return;
        pc.window().simControls().simTimeProperty().set(r.simTime());
        pc.window().simControls().powerCycleSupportedProperty().set(true);
        var store = r.environment().service(com.embedlab.workspace.sim.NvsStore.class);
        if (store != null && store.version() != lastNvsVersion) {
            lastNvsVersion = store.version();
            pc.session().markDirty();                     // NVS writes are part of the practical file
        }
        if (r.state() != SimulationRunner.State.RUNNING) pc.window().simControls().runningProperty().set(false);
        frameListeners.forEach(Runnable::run);
    }

    private long lastNvsVersion;

    void dispose() {
        if (runner != null) runner.stop();
        runner = null;
        timer.stop();
    }
}
