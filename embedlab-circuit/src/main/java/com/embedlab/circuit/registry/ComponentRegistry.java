package com.embedlab.circuit.registry;

import com.embedlab.circuit.api.ComponentDefinition;
import com.embedlab.circuit.api.ComponentProvider;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.ServiceLoader;

/** All known component types, discovered through {@link ComponentProvider} services. */
public final class ComponentRegistry {

    private final Map<String, ComponentDefinition> byType = new LinkedHashMap<>();

    /** Registry with every provider on the classpath. */
    public static ComponentRegistry loadDefault() {
        ComponentRegistry r = new ComponentRegistry();
        for (ComponentProvider p : ServiceLoader.load(ComponentProvider.class, ComponentRegistry.class.getClassLoader())) {
            r.registerAll(p.definitions());
        }
        // also pick up providers visible to the context class loader (plugins)
        ClassLoader ctx = Thread.currentThread().getContextClassLoader();
        if (ctx != null && ctx != ComponentRegistry.class.getClassLoader()) {
            for (ComponentProvider p : ServiceLoader.load(ComponentProvider.class, ctx)) r.registerAll(p.definitions());
        }
        return r;
    }

    public void register(ComponentDefinition d) {
        byType.putIfAbsent(d.type(), d);
    }

    public void registerAll(Collection<? extends ComponentDefinition> defs) { defs.forEach(this::register); }

    public Optional<ComponentDefinition> find(String type) { return Optional.ofNullable(byType.get(type)); }

    public ComponentDefinition get(String type) {
        ComponentDefinition d = byType.get(type);
        if (d == null) throw new IllegalArgumentException("Unknown component type '" + type + "'");
        return d;
    }

    public Collection<ComponentDefinition> all() { return byType.values(); }

    /** Definitions grouped by category in a stable order. */
    public Map<String, List<ComponentDefinition>> byCategory() {
        List<String> order = List.of("Boards", "Boards & ICs", "Power", "Passives", "Semiconductors", "Inputs", "Sensors", "Outputs", "Actuators",
                "Communication", "Instruments");
        Map<String, List<ComponentDefinition>> m = new LinkedHashMap<>();
        for (String c : order) m.put(c, new ArrayList<>());
        for (ComponentDefinition d : byType.values()) m.computeIfAbsent(d.category(), k -> new ArrayList<>()).add(d);
        m.values().removeIf(List::isEmpty);
        return m;
    }
}
