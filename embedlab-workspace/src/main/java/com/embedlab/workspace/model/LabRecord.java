package com.embedlab.workspace.model;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

/**
 * The lab record of a practical. The practical/exercise number is typed by the student and is never
 * assigned by the app.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public class LabRecord {
    public String practicalTitle = "";
    /** Optional, typed by the student (e.g. "4" or "Ex 2b"). */
    public String practicalNumber = "";
    public String date = LocalDate.now().toString();
    public List<Section> sections = defaultSections();

    public enum Kind {
        AIM("Aim"), COMPONENTS("Components Required"), CIRCUIT("Circuit Diagram"), CONNECTIONS("Connections"),
        THEORY("Principle / Theory"), PROGRAM("Program"), OUTPUT("Output & Graphs"),
        OBSERVATIONS("Observation Table"), CALCULATIONS("Calculations"), RESULT("Result"), VIVA("Viva Notes"),
        CUSTOM("Notes");

        public final String defaultTitle;
        Kind(String t) { defaultTitle = t; }
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class Section {
        public Kind kind = Kind.CUSTOM;
        public String title = "";
        public String text = "";
        public boolean enabled = true;
        /** OUTPUT: ids of graphs to include. */
        public List<String> graphIds = new ArrayList<>();
        /** PROGRAM: names of source files to list. */
        public List<String> programFiles = new ArrayList<>();
        /** OBSERVATIONS: student-defined table. */
        public ObservationTable table;

        public Section() {}
        public Section(Kind kind) { this.kind = kind; this.title = kind.defaultTitle; }
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class ObservationTable {
        public List<String> columns = new ArrayList<>(List.of("Sl. No.", "Input", "Output"));
        public List<List<String>> rows = new ArrayList<>();
    }

    public static List<Section> defaultSections() {
        List<Section> list = new ArrayList<>();
        for (Kind k : Kind.values()) {
            if (k == Kind.CUSTOM) continue;
            Section s = new Section(k);
            if (k == Kind.OBSERVATIONS) s.table = new ObservationTable();
            list.add(s);
        }
        return list;
    }

    public Section section(Kind kind) {
        return sections.stream().filter(s -> s.kind == kind).findFirst().orElse(null);
    }
}
