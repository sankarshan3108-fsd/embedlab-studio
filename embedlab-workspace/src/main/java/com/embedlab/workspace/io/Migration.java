package com.embedlab.workspace.io;

import com.embedlab.workspace.model.Practical;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Opens practicals made with EmbedLab 1.x. Parts and programs for removed boards (generic VMCU, 8051, RV32I) and
 * removed components are KEPT in the file — they are shown as "removed in 2.0" placeholders and skipped by the
 * simulation — so nothing is lost and the file never fails to open. {@link #check} lists what the student should know.
 */
public final class Migration {
    private Migration() {}

    /** Component types removed in 2.0 → plain-English name. */
    public static final Map<String, String> REMOVED = new LinkedHashMap<>();

    static {
        REMOVED.put("VMCU_BOARD", "VMCU virtual board (replaced by ESP32 DevKit, Arduino Uno and LPC2148)");
        REMOVED.put("I8051_BOARD", "8051 board");
        REMOVED.put("RV32I_BOARD", "RV32I (RISC-V) board");
        for (String t : List.of("SERVO", "L293D", "STEPPER", "ULN2003", "KEYPAD4X4", "RADIO", "EEPROM_24C02", "TMP102", "DS1307",
                "PCF8574", "HC595", "MCP3008", "CAN_XCVR", "LCD1602", "SSD1306", "SEVEN_SEG", "SEVEN_SEG4", "RGB_LED", "LDR", "NTC",
                "PIR", "IR_OBSTACLE", "HALL", "REED", "HC_SR04", "ENCODER", "ANALOG_SOURCE"))
            REMOVED.put(t, t);
    }

    public static boolean isRemoved(String type) { return REMOVED.containsKey(type); }

    /** Display name of a removed part type for placeholders. */
    public static String removedName(String type) { return REMOVED.getOrDefault(type, type); }

    public record Report(List<String> removedParts, List<String> oldPrograms, boolean hadPinnedRuns) {
        public boolean isEmpty() { return removedParts.isEmpty() && oldPrograms.isEmpty() && !hadPinnedRuns; }

        /** The notice shown when the file is opened. */
        public String message() {
            StringBuilder sb = new StringBuilder("This practical was made with EmbedLab 1.x. EmbedLab 2.0 is focused on the 25CS211 lab "
                    + "manual, so some of its contents are no longer simulated. Nothing was deleted from the file.\n");
            if (!removedParts.isEmpty())
                sb.append("\nParts shown as \"removed in 2.0\" placeholders (not simulated):\n  • ").append(String.join("\n  • ", removedParts)).append('\n');
            if (!oldPrograms.isEmpty())
                sb.append("\nPrograms kept as text only (their board no longer exists):\n  • ").append(String.join("\n  • ", oldPrograms)).append('\n');
            if (hadPinnedRuns) sb.append("\nCompare Runs was removed; pinned runs are no longer shown.\n");
            sb.append("\nTo continue, place an ESP32 DevKit, Arduino Uno or LPC2148 board and move your code to it, or delete the placeholders.");
            return sb.toString();
        }
    }

    /** What in this practical needs the student's attention after the move to 2.0; also bumps the format version. */
    public static Report check(Practical p, boolean hadPinnedRuns) {
        List<String> parts = new ArrayList<>(), programs = new ArrayList<>();
        for (var c : p.schematic.components)
            if (isRemoved(c.type)) parts.add(c.id + " — " + removedName(c.type));
        for (var s : p.sources)
            if ("asm8051".equals(s.language) || "rv32i".equals(s.language)) programs.add(s.name + " (" + s.language + ")");
        if (p.formatVersion < Practical.FORMAT_VERSION) p.formatVersion = Practical.FORMAT_VERSION;
        return new Report(parts, programs, hadPinnedRuns);
    }
}
