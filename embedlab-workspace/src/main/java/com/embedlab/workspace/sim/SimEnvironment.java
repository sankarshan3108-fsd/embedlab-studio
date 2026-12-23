package com.embedlab.workspace.sim;

import com.embedlab.circuit.api.ModelContext;
import com.embedlab.core.EventLog;
import com.embedlab.workspace.model.Practical;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;

/** Practical-level services for a simulation run: program sources, diagnostics, event log and the serial hub. */
public final class SimEnvironment implements ModelContext.Services {

    /** A build/runtime problem reported by a board, with a source location. */
    public record Report(String componentId, String file, int line, boolean error, String message, String hint) {}

    private final Map<String, String> sources = new HashMap<>();
    private final EventLog log = new EventLog();
    private final SerialHub serial = new SerialHub();
    private final List<Consumer<Report>> reportListeners = new CopyOnWriteArrayList<>();
    private final Map<Class<?>, Object> services = new HashMap<>();

    public SimEnvironment(Practical p) {
        if (p != null) for (Practical.SourceFile f : p.sources) sources.put(f.name, f.text);
        services.put(SerialHub.class, serial);
        services.put(EventLog.class, log);
        services.put(NvsStore.class, new NvsStore(p != null ? p.nvs : new java.util.LinkedHashMap<>()));
        com.embedlab.mcu.net.VirtualNetwork net = new com.embedlab.mcu.net.VirtualNetwork();
        if (p != null) net.setRejectPassword(p.network.rejectPassword);
        services.put(com.embedlab.mcu.net.VirtualNetwork.class, net);
    }

    public SimEnvironment() { this(null); }

    public SimEnvironment withSource(String name, String text) {
        sources.put(name, text);
        return this;
    }

    public <T> void putService(Class<T> type, T value) { services.put(type, value); }

    public void onReport(Consumer<Report> l) { reportListeners.add(l); }

    public SerialHub serial() { return serial; }

    /** The simulated Wi-Fi access point + MQTT broker of this run. */
    public com.embedlab.mcu.net.VirtualNetwork network() { return service(com.embedlab.mcu.net.VirtualNetwork.class); }

    @Override public String source(String fileName) { return sources.get(fileName); }

    @Override public EventLog eventLog() { return log; }

    @Override public void report(String componentId, String file, int line, boolean error, String message, String hint) {
        Report r = new Report(componentId, file, line, error, message, hint);
        for (Consumer<Report> l : reportListeners) l.accept(r);
    }

    @Override @SuppressWarnings("unchecked")
    public <T> T service(Class<T> type) { return (T) services.get(type); }
}
