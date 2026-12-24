package com.embedlab.app.ui.views;

import com.embedlab.content.labmanual.Experiment;
import com.embedlab.content.labmanual.LabManual;
import com.embedlab.workspace.model.Practical;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/** "New practical for this experiment" places only the boards; "Copy into my practical" routes programs to the right board and file. */
class GuideActionsTest {

    private static Experiment exp(String id) { return LabManual.get().experiment(id).orElseThrow(); }

    private static String file(Practical p, String type, String key) {
        return p.schematic.components.stream().filter(c -> c.type.equals(type)).findFirst().orElseThrow().props.get(key);
    }

    @Test void newPracticalHasOnlyTheBoards() {
        Practical p = GuideActions.blankFor(exp("exp01"));
        assertEquals("exp01", p.experimentId);
        assertEquals(1, p.schematic.components.size(), "the student builds the circuit");
        assertEquals("ESP32_DEVKIT", p.schematic.components.get(0).type);
        assertEquals(2, GuideActions.blankFor(exp("exp12")).schematic.components.size());
    }

    @Test void exp7DynamicCGoesIntoACFile() {
        Experiment e = exp("exp07");
        Practical p = GuideActions.blankFor(e);
        String msg = GuideActions.put(p, "ARM7", "dynamic", e.dynamicCode.fileName, e.dynamicCode.text, e.dynamicCode.language);
        String f = file(p, "ARM7_CORE", "programDynamic");
        assertTrue(f.endsWith(".c"), f + " — " + msg);
        assertTrue(p.source(f).orElseThrow().text.contains("arm_dot_product"));
        assertEquals("dynamic", p.schematic.components.get(0).props.get("active"));
    }

    @Test void exp5SlaveGoesToTheUnoAndExp12ToTwoBoards() {
        Experiment e = exp("exp05");
        Practical p = GuideActions.blankFor(e);
        GuideActions.put(p, "ESP32", "dynamic", e.dynamicCode.fileName, e.dynamicCode.text, "cpp");
        GuideActions.put(p, e.dynamicCode.secondaryBoard, "dynamic", e.dynamicCode.secondaryFileName, e.dynamicCode.secondaryText, "cpp");
        assertTrue(p.source(file(p, "ARDUINO_UNO", "programDynamic")).orElseThrow().text.contains("Wire.begin(0x08)"));
        assertTrue(p.source(file(p, "ESP32_DEVKIT", "programDynamic")).orElseThrow().text.contains("parseInt"));

        Experiment x = exp("exp12");
        Practical q = GuideActions.blankFor(x);
        GuideActions.put(q, x.staticCode.board, "static", x.staticCode.fileName, x.staticCode.text, x.staticCode.language);
        GuideActions.put(q, x.dynamicCode.board, "dynamic", x.dynamicCode.fileName, x.dynamicCode.text, x.dynamicCode.language);
        assertTrue(q.source(file(q, "FPGA_BOARD", "program")).orElseThrow().text.contains("entity Pulse_Counter"));
        assertTrue(q.source(file(q, "ESP32_DEVKIT", "programDynamic")).orElseThrow().text.contains("BUS_PINS"));
    }
}
