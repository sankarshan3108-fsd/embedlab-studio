package com.embedlab.app.ui;

import javafx.beans.property.BooleanProperty;
import javafx.beans.property.DoubleProperty;
import javafx.beans.property.IntegerProperty;
import javafx.beans.property.LongProperty;
import javafx.beans.property.SimpleBooleanProperty;
import javafx.beans.property.SimpleDoubleProperty;
import javafx.beans.property.SimpleIntegerProperty;
import javafx.beans.property.SimpleLongProperty;
import javafx.beans.property.SimpleStringProperty;
import javafx.beans.property.StringProperty;

/**
 * Run / Pause / Step / Reset / Power-cycle controls of the top bar and the live values of the status bar. The open
 * practical's simulation installs its handler here; the shell only binds to these properties.
 */
public final class SimControls {
    public interface Handler {
        void run();
        void pause();
        void step();
        /** End the simulation: time back to 0, edit mode. */
        void stop();
        /** Soft reset: every program restarts, RAM is cleared, NVS kept. */
        void reset();
        /** Cut power and power up again: RAM lost, NVS kept. */
        void powerCycle();
        /** 0 means "max" (as fast as possible). */
        void setSpeed(double factor);
    }

    private Handler handler;
    private final BooleanProperty available = new SimpleBooleanProperty(false);
    private final BooleanProperty running = new SimpleBooleanProperty(false);
    private final BooleanProperty powerCycleSupported = new SimpleBooleanProperty(false);
    private final LongProperty simTimeNs = new SimpleLongProperty(0);
    private final DoubleProperty speed = new SimpleDoubleProperty(1.0);
    private final StringProperty assumptions = new SimpleStringProperty("");
    /** "Stopped", "Running", "Paused", "Fault" — shown in the status bar. */
    private final StringProperty state = new SimpleStringProperty("No practical");
    /** Boards of the open practical, e.g. "ESP32 DevKit + Arduino Uno". */
    private final StringProperty boards = new SimpleStringProperty("");
    private final IntegerProperty errors = new SimpleIntegerProperty(0);

    public SimControls() {
        Runnable upd = () -> {
            if (handler == null) return;
            state.set(running.get() ? "Running" : simTimeNs.get() > 0 ? "Paused" : "Stopped");
        };
        running.addListener((o, a, b) -> upd.run());
        simTimeNs.addListener((o, a, b) -> { if (b.longValue() == 0) errors.set(0); upd.run(); });
    }

    public void setHandler(Handler h) {
        handler = h;
        available.set(h != null);
        if (h != null) { h.setSpeed(speed.get()); state.set("Stopped"); }
        else { running.set(false); state.set("No practical"); boards.set(""); errors.set(0); }
    }

    public Handler handler() { return handler; }
    public void run() { if (handler != null) handler.run(); }
    public void pause() { if (handler != null) handler.pause(); }
    public void step() { if (handler != null) handler.step(); }
    public void reset() { if (handler != null) handler.reset(); }
    public void stop() { if (handler != null) handler.stop(); }
    public void powerCycle() { if (handler != null) handler.powerCycle(); }

    public void setSpeed(double f) {
        speed.set(f);
        if (handler != null) handler.setSpeed(f);
    }

    public BooleanProperty availableProperty() { return available; }
    public BooleanProperty runningProperty() { return running; }
    public BooleanProperty powerCycleSupportedProperty() { return powerCycleSupported; }
    public LongProperty simTimeProperty() { return simTimeNs; }
    public DoubleProperty speedProperty() { return speed; }
    public StringProperty assumptionsProperty() { return assumptions; }
    public StringProperty stateProperty() { return state; }
    public StringProperty boardsProperty() { return boards; }
    public IntegerProperty errorsProperty() { return errors; }
}
