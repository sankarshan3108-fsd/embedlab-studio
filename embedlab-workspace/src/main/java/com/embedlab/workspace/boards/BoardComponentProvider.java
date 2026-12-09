package com.embedlab.workspace.boards;

import com.embedlab.circuit.api.ComponentDefinition;
import com.embedlab.circuit.api.ComponentProvider;

import java.util.List;

/** Programmable boards (registered in META-INF/services). */
public final class BoardComponentProvider implements ComponentProvider {
    @Override public List<ComponentDefinition> definitions() {
        return List.of(new VmcuBoard(), IsaBoard.mcs51(), IsaBoard.rv32i());
    }
}
