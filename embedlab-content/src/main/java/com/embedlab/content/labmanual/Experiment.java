package com.embedlab.content.labmanual;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import java.util.ArrayList;
import java.util.List;

/**
 * One experiment of the 25CS211 Embedded Systems lab manual, shown as a guide. Students build the circuit themselves;
 * the guide never builds it for them. Text comes from {@code content/labmanual/expNN.json}.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public class Experiment {
    /** "exp01" … "exp15". */
    public String id;
    public int number;
    /** Roman module number "I" … "V". */
    public String module;
    public String moduleTitle;
    /** "CO1" … "CO5". */
    public String co;
    /** Full OBCFC-format title: "DC Motor Pump — Modulates Duty Cycle — Under Sensor Threshold Trigger — For …". */
    public String title;
    /** Short name for lists, e.g. "PWM pump control". */
    public String shortTitle;
    public String description;
    /** Boards to pre-select in "New practical for this experiment": ESP32, UNO, LPC2148, FPGA, ARM7. */
    public List<String> boards = new ArrayList<>();
    /** The kind of practical: "circuit" (board + parts), "arm-asm", "lpc-c", "vhdl", "tinyml". */
    public String kind = "circuit";
    public String figureCaption;
    public List<Component> components = new ArrayList<>();
    /** Reference connections "U1.GPIO25 — R1.1" used for the redrawn circuit and "Check my circuit". */
    public List<Connection> connections = new ArrayList<>();
    public Code staticCode;
    public Code dynamicCode;
    public String expectedStatic;
    public String expectedDynamic;
    public List<String> troubleshooting = new ArrayList<>();
    public List<Viva> viva = new ArrayList<>();
    /** Corrections to the manual, shown as Note boxes. */
    public List<Note> notes = new ArrayList<>();
    /** Theory topic ids in the course content. */
    public List<String> topics = new ArrayList<>();
    /** Pre-filled drafts for the practicum record (sections I–X, XVII–XVIII). */
    public RecordDraft record = new RecordDraft();

    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class Component {
        public String name;
        public String spec;
        public String quantity = "1";
        /** Component type id in the Workbench palette (for Check my circuit and Wokwi export), may be null. */
        public String type;
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class Connection {
        /** "BOARD.GPIO25" style endpoint; BOARD means the experiment's main board. */
        public String from;
        public String to;
        /** "R" when the two ends are joined through a resistor (any position, either orientation), else empty. */
        public String via = "";
        /** Plain-words description, e.g. "GPIO 25 drives the MOSFET gate through 220 Ω". */
        public String note;
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class Code {
        public String title;
        /** "cpp" (Arduino/ESP32), "c" (LPC2148/ARM C), "asm" (ARM assembly), "vhdl", "python". */
        public String language = "cpp";
        public String fileName;
        /** Board that runs this program ("ESP32", "UNO", "LPC2148", "ARM7", "FPGA"); empty = the experiment's first board. */
        public String board = "";
        public String text;
        /** Optional second program (Exp 5 slave on the Uno). */
        public String secondaryFileName;
        public String secondaryText;
        public String secondaryBoard;
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class Viva {
        public String q;
        public String a;
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class Note {
        public String title;
        public String text;
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class RecordDraft {
        public String significance;
        public String competency;
        public List<String> skills = new ArrayList<>();
        public String coText;
        public String practicalOutcome;
        public List<String> ado = new ArrayList<>();
        public String theory;
        public List<String> safety = new ArrayList<>();
        public List<String> procedure = new ArrayList<>();
        public List<String> questions = new ArrayList<>();
        public List<String> references = new ArrayList<>();
        public List<Rubric> process = new ArrayList<>();
        public List<Rubric> product = new ArrayList<>();
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class Rubric {
        public String text;
        public int marks;
    }
}
