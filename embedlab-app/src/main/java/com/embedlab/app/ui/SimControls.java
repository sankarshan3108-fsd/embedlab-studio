package com.embedlab.app.ui;

import javafx.beans.property.BooleanProperty;
import javafx.beans.property.DoubleProperty;
import javafx.beans.property.LongProperty;
import javafx.beans.property.SimpleBooleanProperty;
import javafx.beans.property.SimpleDoubleProperty;
import javafx.beans.property.SimpleLongProperty;
import javafx.beans.property.SimpleStringProperty;
import javafx.beans.property.StringProperty;

/**
 * Run ▶ / Pause ⏸ / Step ⏭ / Reset ⟲ controls in the top bar. The open practical's simulation
 * installs its handlers here; the top bar only binds to these properties.
 */
public final class SimControls {
    public interface Handler {
        void run();
        void pause();
        void step();
        void reset();
        /** 0 means "max" (as fast as possible). */
        void setSpeed(double factor);
    }

    private Handler handler;
    private final BooleanProperty available = new SimpleBooleanProperty(false);
    private final BooleanProperty running = new SimpleBooleanProperty(false);
    private final LongProperty simTimeNs = new SimpleLongProperty(0);
    private final DoubleProperty speed = new SimpleDoubleProperty(1.0);
    private final StringProperty assumptions = new SimpleStringProperty("");

    public void setHandler(Handler h) {
        handler = h;
        available.set(h != null);
        if (h != null) h.setSpeed(speed.get());
        else running.set(false);
    }

    public Handler handler() { return handler; }
    public void run() { if (handler != null) handler.run(); }
    public void pause() { if (handler != null) handler.pause(); }
    public void step() { if (handler != null) handler.step(); }
    public void reset() { if (handler != null) handler.reset(); }

    public void setSpeed(double f) {
        speed.set(f);
        if (handler != null) handler.setSpeed(f);
    }

    public BooleanProperty availableProperty() { return available; }
    public BooleanProperty runningProperty() { return running; }
    public LongProperty simTimeProperty() { return simTimeNs; }
    public DoubleProperty speedProperty() { return speed; }
    public StringProperty assumptionsProperty() { return assumptions; }
}
