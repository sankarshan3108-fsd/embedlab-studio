package com.embedlab.app.ui.instruments;

import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class SerialPlotterParseTest {

    @Test void plainNumbers() {
        assertEquals(Map.of("value 1", 35.0, "value 2", 29.9), SerialPlotter.parse("35.0,29.9"));
        assertEquals(Map.of("value 1", 1.0, "value 2", 2.0, "value 3", -3.5), SerialPlotter.parse("1 2\t-3.5"));
    }

    @Test void namedValuesAndText() {
        Map<String, Double> m = SerialPlotter.parse("temp:29.9 raw:245");
        assertEquals(29.9, m.get("temp"));
        assertEquals(245.0, m.get("raw"));
        assertEquals(Map.of("value 1", 12.5), SerialPlotter.parse("Distance 12.5 cm"));
        assertTrue(SerialPlotter.parse("hello").isEmpty());
    }

    @Test void niceTicks() {
        assertEquals(0.2, GraphCanvas.niceStep(0.18), 1e-12);
        assertEquals(5.0, GraphCanvas.niceStep(3.1), 1e-12);
        assertEquals(10.0, GraphCanvas.niceStep(7), 1e-12);
        assertEquals(1e-3, GraphCanvas.niceStep(0.0009), 1e-15);
    }
}
