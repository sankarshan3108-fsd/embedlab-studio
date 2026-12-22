package com.embedlab.app.session;

import com.embedlab.circuit.model.Schematic;
import com.embedlab.circuit.registry.ComponentRegistry;
import com.embedlab.workspace.model.Practical;

import java.util.Arrays;
import java.util.List;

/**
 * Builds blank practicals. Boards are optional starting points; the circuit is never pre-built. Each programmable
 * board gets a Static and a Dynamic program file (the manual's format); the student writes both.
 */
public final class NewPracticals {
    private NewPracticals() {}

    public enum Board {
        ESP32("ESP32_DEVKIT", "ESP32 DevKit V1", "sketch", ".ino", "cpp"),
        UNO("ARDUINO_UNO", "Arduino Uno", "uno", ".ino", "cpp"),
        LPC2148("LPC2148", "LPC2148 board (ARM7TDMI-S)", "lpc", ".c", "c"),
        ARM7("ARM7_CORE", "ARM7TDMI core (assembly)", "kernel", ".s", "arm-asm"),
        FPGA("FPGA_BOARD", "FPGA board (VHDL)", "design", ".vhd", "vhdl");

        public final String type, label, baseName, extension, language;
        Board(String type, String label, String baseName, String extension, String language) {
            this.type = type; this.label = label; this.baseName = baseName; this.extension = extension; this.language = language;
        }

        /** Board for a lab-manual board id ("ESP32", "UNO", "LPC2148", "ARM7", "FPGA"). */
        public static Board fromManualId(String id) {
            return Arrays.stream(values()).filter(b -> b.name().equals(id)).findFirst().orElse(null);
        }
    }

    /** Boards whose part exists in this build (all of them once v2.0 is complete). */
    public static List<Board> available(ComponentRegistry reg) {
        return Arrays.stream(Board.values()).filter(b -> reg.find(b.type).isPresent()).toList();
    }

    public static Practical blank(String title, List<Board> boards) {
        Practical p = new Practical();
        p.title = title == null || title.isBlank() ? "Untitled practical" : title.trim();
        p.record.practicalTitle = p.title;
        int x = 200;
        for (Board b : boards) {
            Schematic.PlacedComponent c = new Schematic.PlacedComponent(p.schematic.nextId("U"), b.type, x, 200);
            String st = uniqueName(p, b.baseName + "_static" + b.extension);
            p.sources.add(new Practical.SourceFile(st, b.language, template(b, "Static")));
            String dy = uniqueName(p, b.baseName + "_dynamic" + b.extension);
            p.sources.add(new Practical.SourceFile(dy, b.language, template(b, "Dynamic")));
            c.props.put("program", st);
            c.props.put("programDynamic", dy);
            c.props.put("active", "static");
            p.schematic.components.add(c);
            x += 420;
        }
        return p;
    }

    public static String uniqueName(Practical p, String name) {
        if (p.source(name).isEmpty()) return name;
        int dot = name.lastIndexOf('.');
        String base = dot < 0 ? name : name.substring(0, dot), ext = dot < 0 ? "" : name.substring(dot);
        for (int i = 2; ; i++) {
            String n = base + "_" + i + ext;
            if (p.source(n).isEmpty()) return n;
        }
    }

    /** Minimal empty program skeletons (comments only; the student writes the program). */
    public static String template(Board b, String which) {
        return switch (b) {
            case ESP32, UNO -> "// " + which + " program — " + b.label + "\n\nvoid setup() {\n  // runs once\n}\n\nvoid loop() {\n  // runs repeatedly\n}\n";
            case LPC2148 -> "// " + which + " program — LPC2148 (register-level C)\n#include <lpc214x.h>\n\nint main(void) {\n    while (1) {\n    }\n}\n";
            case ARM7 -> "@ " + which + " program — ARM7TDMI (ARM state, GNU syntax)\n    .syntax unified\n    .text\n    .global main\nmain:\n    BX    LR\n";
            case FPGA -> "-- " + which + " design — VHDL\nlibrary IEEE;\nuse IEEE.STD_LOGIC_1164.ALL;\n";
        };
    }
}
