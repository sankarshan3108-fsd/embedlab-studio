package com.embedlab.workspace.boards;

import com.embedlab.circuit.api.ComponentDefinition;
import com.embedlab.circuit.api.ComponentProvider;

import java.util.List;

/** Programmable boards (registered in META-INF/services). */
public final class BoardComponentProvider implements ComponentProvider {
    @Override public List<ComponentDefinition> definitions() {
        // v2.0: the ESP32 DevKit, Arduino Uno, LPC2148 and FPGA boards replace the generic VMCU (Phase 3+).
        return List.of();
    }
}
