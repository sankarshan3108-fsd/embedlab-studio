package com.embedlab.app;

import com.embedlab.circuit.api.PinDef;
import com.embedlab.circuit.registry.ComponentRegistry;
import com.embedlab.clang.Compiler;
import com.embedlab.clang.Targets;
import com.embedlab.content.ContentRepository;
import com.embedlab.content.labmanual.Experiment;
import com.embedlab.content.labmanual.LabManual;
import com.embedlab.hdl.VhdlSim;
import com.embedlab.isa.arm.ArmAssembler;
import com.embedlab.mcu.BoardProfile;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

/** Every Lab Manual guide is complete, consistent with the parts library, and its programs build for their boards. */
class LabManualContentTest {

    static final Map<String, String> BOARD_TYPES = Map.of("ESP32", "ESP32_DEVKIT", "UNO", "ARDUINO_UNO", "LPC2148", "LPC2148", "FPGA", "FPGA_BOARD", "ARM7", "ARM7_CORE");
    static final ComponentRegistry REG = ComponentRegistry.loadDefault();

    @Test void fifteenCompleteGuides() {
        List<Experiment> all = LabManual.get().experiments();
        assertEquals(15, all.size());
        ContentRepository course = new ContentRepository();
        assertTrue(course.problems().isEmpty(), course.problems().toString());
        for (Experiment e : all) {
            String id = e.id;
            assertNotNull(e.description, id);
            assertNotNull(e.figureCaption, id);
            assertTrue(e.figureCaption.startsWith("Figure " + e.number + ":"), id);
            assertNotNull(e.staticCode, id);
            assertNotNull(e.dynamicCode, id);
            assertFalse(e.staticCode.text.isBlank(), id);
            assertFalse(e.dynamicCode.text.isBlank(), id);
            assertNotNull(e.expectedStatic, id);
            assertNotNull(e.expectedDynamic, id);
            assertTrue(e.viva.size() >= 8 && e.viva.size() <= 10, id + " viva " + e.viva.size());
            assertTrue(e.troubleshooting.size() >= 4, id);
            assertFalse(e.topics.isEmpty(), id);
            for (String t : e.topics) assertNotNull(course.topic(t).orElse(null), id + " topic " + t);
            for (Experiment.Component c : e.components) if (c.type != null) assertTrue(REG.find(c.type).isPresent(), id + " part type " + c.type);
            for (Experiment.Connection c : e.connections) { endpoint(id, c.from); endpoint(id, c.to); }
        }
    }

    private static void endpoint(String exp, String e) {
        if (Set.of("GND", "3V3", "5V", "VSUPPLY").contains(e)) return;
        int dot = e.indexOf('.');
        assertTrue(dot > 0, exp + ": endpoint " + e);
        String type = BOARD_TYPES.getOrDefault(e.substring(0, dot), e.substring(0, dot)), pin = e.substring(dot + 1);
        var def = REG.find(type).orElse(null);
        assertNotNull(def, exp + ": unknown part type in " + e);
        List<String> pins = def.pins(new com.embedlab.circuit.model.Schematic.PlacedComponent("X", type, 0, 0)).stream().map(PinDef::name).toList();
        assertTrue(pins.contains(pin), exp + ": " + type + " has no pin " + pin + " (" + pins + ")");
    }

    @Test void correctionNotesArePresent() {
        LabManual m = LabManual.get();
        assertTrue(note(m, "exp13").contains("[-0.269, -0.119, 0.131, -0.469, 0.631, 0.381, -0.319, 0.031]"));
        assertTrue(note(m, "exp07").contains("N=0 Z=1 C=1 V=0"));
        assertTrue(note(m, "exp04").contains("TMP36") && note(m, "exp04").contains("voltage × 100"));
        assertTrue(note(m, "exp05").contains("level shifter") && note(m, "exp05").contains("No line ending"));
        assertTrue(note(m, "exp09").contains("Auto vector table"));
    }

    private static String note(LabManual m, String id) {
        StringBuilder sb = new StringBuilder();
        for (Experiment.Note n : m.experiment(id).orElseThrow().notes) sb.append(n.title).append(' ').append(n.text).append('\n');
        return sb.toString();
    }

    /** Builds every program of the manual for the board it runs on. */
    @Test void everyProgramBuilds() throws Exception {
        List<String> failures = new ArrayList<>();
        for (Experiment e : LabManual.get().experiments()) {
            for (Experiment.Code c : new Experiment.Code[]{e.staticCode, e.dynamicCode}) {
                String board = c.board == null || c.board.isBlank() ? e.boards.get(0) : c.board;
                try {
                    build(c.fileName, c.text, c.language, board);
                    if (c.secondaryText != null) build(c.secondaryFileName, c.secondaryText, "cpp", c.secondaryBoard);
                } catch (Exception ex) {
                    failures.add(e.id + " " + c.fileName + ": " + ex.getMessage());
                }
            }
        }
        assertTrue(failures.isEmpty(), String.join("\n", failures));
    }

    private static void build(String file, String text, String language, String board) throws Exception {
        switch (language) {
            case "cpp" -> Compiler.compile(file, n -> n.equals(file) ? text : null, Targets.arduino(board.equals("UNO") ? BoardProfile.UNO : BoardProfile.ESP32));
            case "c" -> Compiler.compile(file, n -> n.equals(file) ? text : null, Targets.lpc2148());
            case "asm" -> {
                ArmAssembler.Result r = ArmAssembler.assemble(file, text, ArmAssembler.Options.DEFAULT);
                if (!r.ok()) throw new IllegalStateException(r.asm.errors().toString());
            }
            case "vhdl" -> VhdlSim.elaborate(text);
            case "python" -> assertTrue(text.contains("TFLiteConverter"));
            default -> fail("unknown language " + language);
        }
    }
}
