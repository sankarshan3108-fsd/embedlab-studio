package com.embedlab.workspace.model;

import com.embedlab.circuit.model.Schematic;
import com.embedlab.instruments.graph.GraphData;
import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * One student practical = one {@code .embl} file. Contains everything: schematic, code, stimulus,
 * instrument setup, graphs and the lab record. The app never assigns numbers to practicals.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public class Practical {
    /** 1 = EmbedLab 1.x; 2 = EmbedLab 2.0 (25CS211 boards, Static/Dynamic programs, OBCFC record). */
    public static final int FORMAT_VERSION = 2;

    public int formatVersion = FORMAT_VERSION;
    public String title = "Untitled practical";
    public long created = System.currentTimeMillis();
    public long modified = System.currentTimeMillis();

    public Schematic schematic = new Schematic();
    public List<SourceFile> sources = new ArrayList<>();
    public StimulusScript stimulus = new StimulusScript();
    public InstrumentSetup instruments = new InstrumentSetup();
    public List<GraphData> graphs = new ArrayList<>();
    public LabRecord record = new LabRecord();
    /** Non-volatile storage (ESP32 NVS / Preferences) of each board, by component id: survives resets and is saved here. */
    public Map<String, com.embedlab.mcu.Nvs> nvs = new LinkedHashMap<>();
    /** The OBCFC practicum record (Record tab, PDF/DOCX export). */
    public PracticumRecord practicum = new PracticumRecord();

    /** Simulated Wi-Fi access point settings. */
    public NetworkSettings network = new NetworkSettings();

    public static final class NetworkSettings {
        /** The access point rejects every password (to test what the program does when Wi-Fi fails). */
        public boolean rejectPassword;
    }

    /** The lab-manual experiment this practical was started from ("exp01" …), or empty. */
    public String experimentId = "";

    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class SourceFile {
        public String name;
        /** "c", "asm8051" or "rv32i". */
        public String language = "c";
        public String text = "";

        public SourceFile() {}
        public SourceFile(String name, String language, String text) { this.name = name; this.language = language; this.text = text; }
    }

    /** Instrument configuration saved with the practical (channels, scale settings, serial options). */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class InstrumentSetup {
        /** Logic analyzer channels: index → "componentId.pin" or net label. */
        public List<String> logicChannels = new ArrayList<>();
        public List<String> scopeChannels = new ArrayList<>();
        public double scopeTimePerDiv = 1e-3;
        public double scopeVoltsPerDiv = 1.0;
        public int serialBaud = 115200;
        public Map<String, String> extra = new LinkedHashMap<>();
    }

    @JsonIgnore
    public Optional<SourceFile> source(String name) {
        return sources.stream().filter(s -> s.name.equals(name)).findFirst();
    }

    @JsonIgnore
    public Optional<GraphData> graph(String id) {
        return graphs.stream().filter(g -> g.id.equals(id)).findFirst();
    }

    public void touch() { modified = System.currentTimeMillis(); }
}
