package com.embedlab.circuit.api;

import java.util.List;

/**
 * Service-provider interface: modules list their components in
 * {@code META-INF/services/com.embedlab.circuit.api.ComponentProvider}.
 */
public interface ComponentProvider {
    List<ComponentDefinition> definitions();
}
