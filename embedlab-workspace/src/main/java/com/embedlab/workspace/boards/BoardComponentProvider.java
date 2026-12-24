package com.embedlab.workspace.boards;

import com.embedlab.circuit.api.ComponentDefinition;
import com.embedlab.circuit.api.ComponentProvider;

import java.util.List;

/** Programmable boards (registered in META-INF/services). */
public final class BoardComponentProvider implements ComponentProvider {
    @Override public List<ComponentDefinition> definitions() {
        return List.of(ArduinoBoard.esp32(), ArduinoBoard.uno(), Lpc2148Board.lpc2148(), Lpc2148Board.arm7Core(), new FpgaBoard());
    }
}
