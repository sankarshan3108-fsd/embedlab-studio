package com.embedlab.app.session;

import com.embedlab.circuit.model.Schematic;
import com.embedlab.workspace.model.Practical;

import java.util.List;

/** Builds blank practicals. Boards are optional starting points; nothing else is pre-filled. */
public final class NewPracticals {
    private NewPracticals() {}

    public enum Board {
        VMCU("VMCU_BOARD", "VMCU virtual board", "main.c", "c"),
        MCS51(com.embedlab.workspace.boards.IsaBoard.TYPE_8051, "8051 board", "main_8051.asm", "asm8051"),
        RV32I(com.embedlab.workspace.boards.IsaBoard.TYPE_RV32I, "RV32I board", "main_rv32i.s", "rv32i");

        public final String type, label, defaultFile, language;
        Board(String type, String label, String defaultFile, String language) {
            this.type = type; this.label = label; this.defaultFile = defaultFile; this.language = language;
        }
    }

    public static Practical blank(String title, List<Board> boards) {
        Practical p = new Practical();
        p.title = title == null || title.isBlank() ? "Untitled practical" : title.trim();
        p.record.practicalTitle = p.title;
        int x = 160;
        for (Board b : boards) {
            Schematic.PlacedComponent c = new Schematic.PlacedComponent(p.schematic.nextId("U"), b.type, x, 160);
            String file = uniqueName(p, b.defaultFile);
            c.props.put("program", file);
            p.schematic.components.add(c);
            p.sources.add(new Practical.SourceFile(file, b.language, template(b)));
            x += 360;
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
    public static String template(Board b) {
        return switch (b) {
            case VMCU -> """
                    #include "vmcu.h"

                    int main(void) {
                        // setup code here

                        while (1) {
                            // loop code here
                        }
                    }
                    """;
            case MCS51 -> """
                    ; 8051 program
                            ORG 0000H
                    START:
                            ; your code here
                            SJMP $
                            END
                    """;
            case RV32I -> """
                    # RV32I program
                        .text
                    main:
                        # your code here
                    end:
                        j end
                    """;
        };
    }
}
