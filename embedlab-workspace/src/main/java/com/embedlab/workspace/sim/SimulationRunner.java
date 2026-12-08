package com.embedlab.workspace.sim;

import com.embedlab.circuit.model.Schematic;
import com.embedlab.circuit.registry.ComponentRegistry;
import com.embedlab.circuit.sim.CircuitEngine;
import com.embedlab.core.SimTime;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

/**
 * Runs a {@link CircuitEngine} on its own thread, paced against wall-clock time at the chosen speed
 * (0 = as fast as possible). All interaction with the engine goes through {@link #post} so it happens on the
 * simulation thread. The engine works on a private copy of the schematic.
 */
public final class SimulationRunner {

    public enum State { RUNNING, PAUSED, STOPPED }

    private final CircuitEngine engine;
    private final Thread thread;
    private final LinkedBlockingQueue<Consumer<CircuitEngine>> commands = new LinkedBlockingQueue<>();
    private final List<Consumer<String>> warningListeners = new CopyOnWriteArrayList<>();
    private volatile State state = State.PAUSED;
    private volatile double speed = 1.0;
    private volatile long simTime;
    private volatile double achievedSpeed;
    private volatile Throwable failure;

    // pacing reference
    private long wallRef, simRef;

    public SimulationRunner(Schematic schematic, ComponentRegistry registry) {
        this.engine = new CircuitEngine(schematic.deepCopy(), registry);
        this.thread = new Thread(this::loop, "embedlab-sim");
        this.thread.setDaemon(true);
        this.thread.start();
        post(e -> e.solve());
    }

    public CircuitEngine engine() { return engine; }
    public State state() { return state; }
    public long simTime() { return simTime; }
    /** Measured simulation speed relative to real time (1.0 = real time). */
    public double achievedSpeed() { return achievedSpeed; }
    public Throwable failure() { return failure; }

    public void onWarning(Consumer<String> l) { warningListeners.add(l); }

    /** Run a command on the simulation thread. */
    public void post(Consumer<CircuitEngine> cmd) { commands.add(cmd); }

    public void resume() {
        post(e -> {
            wallRef = System.nanoTime();
            simRef = e.now();
            state = State.RUNNING;
        });
    }

    public void pause() { post(e -> state = State.PAUSED); }

    /** Advance by a fixed amount of simulated time while paused. */
    public void step(long ns) {
        post(e -> {
            state = State.PAUSED;
            e.advanceTo(e.now() + ns);
            publish();
        });
    }

    public void setSpeed(double factor) {
        post(e -> {
            speed = factor;
            wallRef = System.nanoTime();
            simRef = e.now();
        });
    }

    public void stop() {
        state = State.STOPPED;
        thread.interrupt();
    }

    private void publish() {
        simTime = engine.now();
        List<String> w = engine.drainWarnings();
        for (String s : w) for (Consumer<String> l : warningListeners) l.accept(s);
    }

    private void loop() {
        long lastWall = System.nanoTime(), lastSim = 0;
        try {
            while (state != State.STOPPED) {
                Consumer<CircuitEngine> c = state == State.RUNNING ? commands.poll() : commands.poll(20, TimeUnit.MILLISECONDS);
                while (c != null) {
                    c.accept(engine);
                    c = commands.poll();
                }
                if (state != State.RUNNING) {
                    publish();
                    continue;
                }
                long now = System.nanoTime();
                long target;
                if (speed <= 0) {
                    // "max": advance in chunks until ~15 ms of wall time is used
                    long deadline = now + 15_000_000L;
                    while (System.nanoTime() < deadline && commands.isEmpty()) engine.advanceTo(engine.now() + SimTime.MS);
                    target = engine.now();
                } else {
                    target = simRef + (long) ((now - wallRef) * speed);
                    long maxChunk = Math.max(SimTime.MS, (long) (50 * SimTime.MS * speed));
                    if (target - engine.now() > maxChunk) {
                        // cannot keep up: drop the backlog so the UI stays responsive
                        target = engine.now() + maxChunk;
                        wallRef = now;
                        simRef = target;
                    }
                    engine.advanceTo(target);
                }
                publish();
                long wall = System.nanoTime();
                if (wall - lastWall > 250_000_000L) {
                    achievedSpeed = (engine.now() - lastSim) / (double) (wall - lastWall);
                    lastWall = wall;
                    lastSim = engine.now();
                }
                if (speed > 0) Thread.sleep(2);
            }
        } catch (InterruptedException ie) {
            Thread.currentThread().interrupt();
        } catch (Throwable t) {
            failure = t;
            state = State.PAUSED;
            for (Consumer<String> l : warningListeners) l.accept("Simulation stopped because of an internal error: " + t);
        }
    }
}
