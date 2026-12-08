package com.embedlab.content;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import java.util.ArrayList;
import java.util.List;

/**
 * One course topic. Loaded from {@code content/modules/<module>/<topic>.json} with an optional Markdown body
 * {@code <topic>.md}. Every field is optional so authors can add topics incrementally without code changes.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public class Topic {
    public String id;
    public String title;
    public String summary = "";
    public List<String> objectives = new ArrayList<>();
    /** Markdown body (filled from the .md file if present). May contain inline SVG diagrams. */
    public String body = "";
    public List<Diagram> diagrams = new ArrayList<>();
    public WorkedExample workedExample;
    public TryIt tryIt;
    public List<String> keyPoints = new ArrayList<>();
    public List<Mcq> quiz = new ArrayList<>();
    public List<Viva> viva = new ArrayList<>();
    public List<FormulaEntry> formulas = new ArrayList<>();
    public List<CodeExample> examples = new ArrayList<>();
    /** Tags such as "component:LED" or "register:GPIOA_OUT" that make "Learn more" links land here. */
    public List<String> tags = new ArrayList<>();

    /** Set by the loader. */
    public transient String moduleId;

    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class Diagram {
        public String title = "";
        /** Inline SVG markup, or a resource file name relative to the module folder. */
        public String svg = "";
        public String caption = "";
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class WorkedExample {
        public String problem = "";
        /** Markdown. */
        public String solution = "";
    }

    /** Starting point for "Try it in Workspace": a blank practical with these parts pre-placed. */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class TryIt {
        public String title = "";
        public List<String> boards = new ArrayList<>();
        public List<Part> components = new ArrayList<>();
        public List<Code> code = new ArrayList<>();
        public String hint = "";

        @JsonIgnoreProperties(ignoreUnknown = true)
        public static class Part {
            public String type;
            public String id;
            public int x, y;
            public int rotation;
            public java.util.Map<String, String> props = new java.util.LinkedHashMap<>();
        }

        @JsonIgnoreProperties(ignoreUnknown = true)
        public static class Code {
            public String name;
            public String language = "c";
            public String source = "";
            /** Board id that should run this file. */
            public String board;
        }
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class Mcq {
        public String q;
        public List<String> options = new ArrayList<>();
        public int answer;
        public String explain = "";
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class Viva {
        public String q;
        public String a;
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class FormulaEntry {
        public String name;
        public String expr;
        public String note = "";
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class CodeExample {
        public String title;
        /** "register" or "hal" or "asm8051" or "rv32i". */
        public String style = "register";
        public String language = "c";
        public String code;
        public String explain = "";
    }

    @Override public String toString() { return title; }
}
