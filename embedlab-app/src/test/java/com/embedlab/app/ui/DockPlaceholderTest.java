package com.embedlab.app.ui;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** Empty dock tabs must explain the actual situation, not always "open a practical". */
class DockPlaceholderTest {

    @Test void noPracticalOpen() {
        assertTrue(Dock.placeholderText(Dock.SERIAL, Dock.Context.NONE).startsWith("Open or create a practical"));
    }

    @Test void runningWithoutAnySerialDeviceExplainsWhy() {
        var running = new Dock.Context(true, true, List.of(), List.of());
        String s = Dock.placeholderText(Dock.SERIAL, running);
        assertTrue(s.contains("No board with UART/Serial is in this circuit"), s);
        assertFalse(s.contains("Open a practical"), s);
        assertFalse(s.contains("press Run"), s);
        assertTrue(Dock.placeholderText(Dock.REGISTERS, running).contains("No programmable board"));
    }

    @Test void serialDevicePresent() {
        assertTrue(Dock.placeholderText(Dock.SERIAL, new Dock.Context(true, false, List.of("U1"), List.of("U1")))
                .contains("Press Run (F5) to see serial output from U1"));
        assertTrue(Dock.placeholderText(Dock.SERIAL, new Dock.Context(true, true, List.of("U1"), List.of("U1")))
                .contains("Waiting for serial output from U1"));
    }
}
