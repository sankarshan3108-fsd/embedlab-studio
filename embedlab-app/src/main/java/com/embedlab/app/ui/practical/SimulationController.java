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
import com.embedlab.workspace.sim.SimulationRunner;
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

    private void build() {
        pc.view().flushAll();
        runErc(false);
        runner = new SimulationRunner(pc.practical().schematic, pc.registry());
        runner.setSpeed(speed);
        runner.onWarning(w -> javafx.application.Platform.runLater(() ->
                pc.app().console(AppContext.ConsoleLevel.WARN, "Simulation", w)));
        pc.app().console(AppContext.ConsoleLevel.INFO, "Simulation",
                "Started. SIMULATED — not real hardware. " + CircuitEngine.MODEL_NOTE);
        timer.start();
        activeListeners.forEach(l -> l.accept(true));
        refreshDock();
    }

    @Override public void run() {
        if (runner == null) build();
        runner.resume();
        pc.window().simControls().runningProperty().set(true);
    }

    @Override public void pause() {
        if (runner == null) return;
        runner.pause();
        pc.window().simControls().runningProperty().set(false);
    }

    @Override public void step() {
        if (runner == null) build();
        runner.step(SimTime.MS);
        pc.window().simControls().runningProperty().set(false);
    }

    @Override public void reset() {
        if (runner != null) {
            runner.stop();
            runner = null;
            timer.stop();
            pc.app().console(AppContext.ConsoleLevel.INFO, "Simulation", "Reset. Time back to 0; edit mode.");
        }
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
            reset();
            pc.app().console(AppContext.ConsoleLevel.INFO, "Simulation", "The circuit was edited, so the simulation was reset.");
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
        if (r.state() != SimulationRunner.State.RUNNING) pc.window().simControls().runningProperty().set(false);
        frameListeners.forEach(Runnable::run);
    }

    void dispose() {
        if (runner != null) runner.stop();
        runner = null;
        timer.stop();
    }
}
