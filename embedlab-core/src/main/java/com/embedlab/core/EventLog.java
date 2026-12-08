package com.embedlab.core;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;

/** Bounded, thread-safe event timeline shared by all simulated devices in a run. */
public final class EventLog {
    private final int capacity;
    private final ArrayList<SimEvent> events = new ArrayList<>();
    private final List<Consumer<SimEvent>> listeners = new CopyOnWriteArrayList<>();

    public EventLog() { this(20_000); }
    public EventLog(int capacity) { this.capacity = capacity; }

    public void add(SimEvent e) {
        synchronized (this) {
            if (events.size() >= capacity) events.subList(0, capacity / 10).clear();
            events.add(e);
        }
        for (Consumer<SimEvent> l : listeners) l.accept(e);
    }

    public void add(long t, String src, SimEvent.Kind kind, String msg) { add(new SimEvent(t, src, kind, msg)); }

    public synchronized List<SimEvent> snapshot() { return Collections.unmodifiableList(new ArrayList<>(events)); }
    public synchronized void clear() { events.clear(); }
    public synchronized int size() { return events.size(); }
    public synchronized long count(SimEvent.Kind kind) { return events.stream().filter(e -> e.kind() == kind).count(); }
    public void addListener(Consumer<SimEvent> l) { listeners.add(l); }
    public void removeListener(Consumer<SimEvent> l) { listeners.remove(l); }
}
