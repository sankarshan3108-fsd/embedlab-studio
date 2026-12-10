package com.embedlab.content;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import java.util.ArrayList;
import java.util.List;

/**
 * Block diagram of one programmable platform for the Architecture Explorer, loaded from
 * {@code content/architecture/<id>.json}. Coordinates are in a logical canvas of {@link #width} × {@link #height}.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public class Architecture {
    public String id;
    public String name;
    public String summary = "";
    public double width = 900, height = 520;
    public List<Block> blocks = new ArrayList<>();
    public List<Link> links = new ArrayList<>();
    /** Step-by-step data flow of example instructions (fetch → decode → execute …). */
    public List<Flow> flows = new ArrayList<>();

    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class Block {
        public String id;
        public String label;
        /** cpu, memory, peripheral, bus, io, clock — selects the colour. */
        public String kind = "peripheral";
        public double x, y, w, h;
        public String description = "";
        /** Short facts (sizes, addresses, counts). */
        public List<String> facts = new ArrayList<>();
        /** Register names with a one-line meaning, "NAME — meaning". */
        public List<String> registers = new ArrayList<>();
        /** Course topic that explains this block (may be empty). */
        public String topic = "";
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class Link {
        public String from, to;
        public String label = "";
        /** A wide bus line (true) or a single signal (false). */
        public boolean bus = true;
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class Flow {
        public String name;
        /** The instruction or statement being followed. */
        public String code = "";
        public List<Step> steps = new ArrayList<>();

        @Override public String toString() { return name; }
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class Step {
        /** Stage name, e.g. "Fetch". */
        public String stage;
        /** Blocks active during this step. */
        public List<String> blocks = new ArrayList<>();
        public String text = "";
    }

    public Block block(String id) {
        for (Block b : blocks) if (b.id.equals(id)) return b;
        return null;
    }

    @Override public String toString() { return name; }
}
