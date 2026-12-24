package com.embedlab.workspace.model;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import java.util.ArrayList;
import java.util.List;

/**
 * The practicum record of a practical in the OBCFC format (sections I–XIX). Sections I–X and XVII–XVIII start as drafts
 * from the Lab Manual guide; sections XI–XVI are written by the student. Everything is editable and saved in the .embl.
 * List items whose first word is a verb ("Apply …", "Select …") print that verb bold, italic and underlined.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public class PracticumRecord {

    /** Typed by the student ("1", "4b"); never assigned by the app. */
    public String practicumNo = "";
    public String date = "";
    public String title = "";
    /** Lab-manual experiment the drafts came from ("exp01"), or empty. */
    public String draftFrom = "";

    // I–X
    public String significance = "";
    public String competency = "";
    /** a), b), c) … each ending with its (PDO)/(CDO) tag. */
    public List<String> skills = new ArrayList<>();
    public String coText = "";
    public String practicalOutcome = "";
    public List<String> ado = new ArrayList<>();
    public String theory = "";
    public String figureCaption = "";
    public boolean includeSchematic = true;
    public boolean includePinTable = true;
    public List<String> safety = new ArrayList<>();
    public List<String> procedure = new ArrayList<>();

    // listings and sample output
    public boolean includeStatic = true;
    public boolean includeDynamic = true;
    /** Captured Serial output (Sample Input & Sample Output). */
    public String sampleOutput = "";
    public List<String> graphIds = new ArrayList<>();

    // XI–XVI (student)
    public List<ResourceUsed> resourcesUsed = new ArrayList<>();
    public String actualProcedure = "";
    public Table observations = new Table();
    public String results = "";
    public String interpretation = "";
    public String conclusions = "";

    // XVII–XIX
    public List<String> questions = new ArrayList<>();
    public List<String> references = new ArrayList<>();
    public List<Rubric> process = new ArrayList<>();
    public List<Rubric> product = new ArrayList<>();

    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class ResourceUsed {
        public String resource = "";
        public String make = "";
        public String details = "";
        public String quantity = "";
        public String remarks = "";

        public ResourceUsed() {}
        public ResourceUsed(String resource, String make, String details, String quantity, String remarks) {
            this.resource = resource; this.make = make; this.details = details; this.quantity = quantity; this.remarks = remarks;
        }
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class Table {
        public List<String> columns = new ArrayList<>(List.of("S. No.", "Input / Condition", "Observed Output", "Remarks"));
        public List<List<String>> rows = new ArrayList<>();
        public boolean isEmpty() { return rows.stream().allMatch(r -> r.stream().allMatch(c -> c == null || c.isBlank())); }
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class Rubric {
        public String text = "";
        public int marks;

        public Rubric() {}
        public Rubric(String text, int marks) { this.text = text; this.marks = marks; }
    }

    public int processTotal() { return process.stream().mapToInt(r -> r.marks).sum(); }
    public int productTotal() { return product.stream().mapToInt(r -> r.marks).sum(); }

    /** True until any draft or entry has been made (then "Fill from the Lab Manual" asks before overwriting). */
    public boolean isBlank() {
        return significance.isBlank() && theory.isBlank() && procedure.isEmpty() && results.isBlank() && conclusions.isBlank();
    }
}
