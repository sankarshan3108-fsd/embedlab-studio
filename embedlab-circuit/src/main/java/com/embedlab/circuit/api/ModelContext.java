package com.embedlab.circuit.api;

import com.embedlab.core.EventLog;

/**
 * What a component model may use from the running practical: program sources, the time horizon it may run
 * ahead to, diagnostics reporting, the event timeline and shared services (serial hub, buses...).
 */
public interface ModelContext {

    /** Source text of a file in the practical, or null. */
    String source(String fileName);

    /**
     * Simulated time (ns) up to which this model may run ahead without missing anything another component does.
     * Valid inside {@link ComponentModel#onTime}.
     */
    long horizon();

    EventLog eventLog();

    /** Report a build or runtime problem at a source location (shown in the console with a link). */
    void report(String componentId, String file, int line, boolean error, String message, String hint);

    /** A shared service provided by the practical's simulation, or null. */
    <T> T service(Class<T> type);

    /** Environment-supplied part of the context (everything except the horizon, which the engine knows). */
    interface Services {
        String source(String fileName);
        EventLog eventLog();
        void report(String componentId, String file, int line, boolean error, String message, String hint);
        <T> T service(Class<T> type);

        Services NONE = new Services() {
            private final EventLog log = new EventLog();
            @Override public String source(String f) { return null; }
            @Override public EventLog eventLog() { return log; }
            @Override public void report(String c, String f, int l, boolean e, String m, String h) { }
            @Override public <T> T service(Class<T> t) { return null; }
        };
    }
}
