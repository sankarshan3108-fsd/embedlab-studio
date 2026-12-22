package com.embedlab.clang.interp;

import com.embedlab.clang.Program;
import com.embedlab.mcu.McuCore;

import java.util.Collections;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Runs a {@link Program} on an {@link McuCore} as a coroutine of the simulation thread: the interpreter has its own
 * thread, but only one of the two ever runs at a time. {@link #runUntil} lets the CPU run until a cycle limit,
 * a pin change (so the circuit can react at the exact time), a breakpoint, or a fault.
 */
public final class ProgramRunner {

    public enum State { READY, RUNNING, PAUSED, FAULTED, STOPPED }
    public enum Outcome { LIMIT, PIN_CHANGE, PAUSED, FAULT, STOPPED }
    private enum Step { NONE, INTO, OVER, OUT }

    private final Program program;
    private final McuCore mcu;
    private final Interpreter interp;
    private final Object lock = new Object();
    private Thread thread;
    private boolean cpuTurn;
    private volatile boolean killed;
    private volatile State state = State.READY;
    private Outcome outcome = Outcome.LIMIT;
    private long limit;
    private volatile boolean yieldRequested;
    private RuntimeFault fault;

    // debugging
    private final Set<String> breakpoints = ConcurrentHashMap.newKeySet();
    private volatile Step step = Step.NONE;
    private volatile int stepDepth;
    private volatile boolean pauseRequested;
    private String lastPausedAt;
    private volatile String pausedFile;
    private volatile int pausedLine;

    public ProgramRunner(Program program, McuCore mcu) {
        this.program = program;
        this.mcu = mcu;
        this.interp = new Interpreter(program, mcu, new Interpreter.Hooks() {
            @Override public void statement(Interpreter in, String file, int line) { onStatement(file, line); }
            @Override public long idleLimit(Interpreter in) { return limit; }
            @Override public void yieldNow(Interpreter in) { maybeYield(); }
        });
        mcu.setPinListener((pin, cycle) -> yieldRequested = true);
    }

    public Program program() { return program; }
    public Interpreter interpreter() { return interp; }
    public McuCore mcu() { return mcu; }

    /** A pin changed outside the CPU (an input edge or a peripheral): the CPU should yield at the next statement. */
    public void pinChanged() { yieldRequested = true; }

    /** Cycle until which the CPU is only waiting (delay, empty loop), or -1 while it executes. */
    public long idleUntil() { return interp.idleUntil(); }
    public State state() { return state; }
    public RuntimeFault fault() { return fault; }
    public String pausedFile() { return pausedFile; }
    public int pausedLine() { return pausedLine; }

    // ------------------------------------------------------------------ simulation-thread API

    /**
     * Let the CPU run until {@code limitCycle}. Returns early when an output pin changes, a breakpoint is hit or
     * the program faults. Must be called from the simulation thread only.
     */
    public Outcome runUntil(long limitCycle) {
        if (killed) return Outcome.STOPPED;
        if (state == State.FAULTED) return Outcome.FAULT;
        if (state == State.PAUSED) return Outcome.PAUSED;
        limit = limitCycle;
        yieldRequested = false;
        if (thread == null) {
            thread = new Thread(this::cpuMain, "cpu-" + mcu.name());
            thread.setDaemon(true);
            state = State.RUNNING;
            thread.start();
        }
        state = State.RUNNING;
        synchronized (lock) {
            cpuTurn = true;
            lock.notifyAll();
            while (cpuTurn && !killed) {
                try {
                    lock.wait();
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    return Outcome.STOPPED;
                }
            }
        }
        return outcome;
    }

    /** Stop the CPU thread for good (simulation reset/closed). */
    public void kill() {
        killed = true;
        state = State.STOPPED;
        synchronized (lock) { lock.notifyAll(); }
    }

    // ------------------------------------------------------------------ debugging (any thread)

    public void setBreakpoints(Set<String> fileLines) {
        breakpoints.clear();
        breakpoints.addAll(fileLines);
    }

    public Set<String> breakpoints() { return Collections.unmodifiableSet(breakpoints); }

    /** Ask the CPU to pause at the next statement. */
    public void requestPause() { pauseRequested = true; }

    public void resume() { step = Step.NONE; resumeFromPause(); }
    public void stepInto() { step = Step.INTO; stepDepth = interp.depth(); resumeFromPause(); }
    public void stepOver() { step = Step.OVER; stepDepth = interp.depth(); resumeFromPause(); }
    public void stepOut() { step = Step.OUT; stepDepth = interp.depth(); resumeFromPause(); }

    private void resumeFromPause() {
        if (state == State.PAUSED) state = State.RUNNING;
        else if (state == State.READY) pauseRequested = false;
    }

    public List<Interpreter.Frame> callStack() { return interp.callStack(); }

    // ------------------------------------------------------------------ CPU thread

    private void cpuMain() {
        try {
            awaitTurn();
            interp.runProgram();
        } catch (Killed k) {
            return;
        } catch (RuntimeFault f) {
            fault = f;
            state = State.FAULTED;
            handBack(Outcome.FAULT);
            return;
        } catch (StackOverflowError so) {
            fault = new RuntimeFault(interp.currentFile(), interp.currentLine(), "Recursion is too deep.",
                    "Make sure the recursive function has a base case that stops it.");
            state = State.FAULTED;
            handBack(Outcome.FAULT);
            return;
        } catch (RuntimeException e) {
            fault = new RuntimeFault(interp.currentFile(), interp.currentLine(), "Internal interpreter error: " + e, "");
            state = State.FAULTED;
            handBack(Outcome.FAULT);
            return;
        }
        state = State.STOPPED;
        handBack(Outcome.STOPPED);
    }

    private static final class Killed extends RuntimeException {
        Killed() { super(null, null, false, false); }
    }

    private void awaitTurn() {
        synchronized (lock) {
            while (!cpuTurn && !killed) {
                try {
                    lock.wait();
                } catch (InterruptedException e) {
                    throw new Killed();
                }
            }
        }
        if (killed) throw new Killed();
    }

    private void handBack(Outcome o) {
        synchronized (lock) {
            outcome = o;
            cpuTurn = false;
            lock.notifyAll();
        }
    }

    /** CPU thread: give control back to the simulator and wait to be resumed. */
    private void yieldToSim(Outcome o) {
        interp.sync();
        synchronized (lock) {
            outcome = o;
            cpuTurn = false;
            lock.notifyAll();
            while (!cpuTurn && !killed) {
                try {
                    lock.wait();
                } catch (InterruptedException e) {
                    throw new Killed();
                }
            }
        }
        if (killed) throw new Killed();
    }

    private void maybeYield() {
        if (killed) throw new Killed();
        if (yieldRequested) { yieldRequested = false; yieldToSim(Outcome.PIN_CHANGE); return; }
        if (mcu.cycles() >= limit) yieldToSim(Outcome.LIMIT);
    }

    private void onStatement(String file, int line) {
        interp.sync();
        interp.serviceInterrupts();
        String key = file + ":" + line;
        boolean pause = false;
        if (pauseRequested) { pause = true; pauseRequested = false; }
        else if (breakpoints.contains(key) && !key.equals(lastPausedAt)) pause = true;
        else {
            switch (step) {
                case INTO -> pause = true;
                case OVER -> pause = interp.depth() <= stepDepth;
                case OUT -> pause = interp.depth() < stepDepth;
                default -> { }
            }
        }
        if (!breakpoints.contains(key) || !key.equals(lastPausedAt)) {
            if (!key.equals(lastPausedAt)) lastPausedAt = null;
        }
        if (pause) {
            step = Step.NONE;
            lastPausedAt = key;
            pausedFile = file;
            pausedLine = line;
            state = State.PAUSED;
            while (state == State.PAUSED) yieldToSim(Outcome.PAUSED);
            return;
        }
        maybeYield();
    }
}
