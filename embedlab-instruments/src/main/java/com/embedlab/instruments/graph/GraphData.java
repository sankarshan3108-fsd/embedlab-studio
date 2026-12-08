package com.embedlab.instruments.graph;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * A captured or generated graph: title, labelled axes with units, one or more series, and the
 * assumptions it was made under. Serialised inside the practical file and exportable to PNG/SVG/CSV.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public class GraphData {

    public enum Kind { LINE, STEP, SCATTER, BAR }

    public String id = UUID.randomUUID().toString();
    public String title = "Graph";
    public String xLabel = "Time";
    public String xUnit = "s";
    public String yLabel = "Value";
    public String yUnit = "";
    public Kind kind = Kind.LINE;
    public List<Series> series = new ArrayList<>();
    /** For BAR graphs: category labels along the x axis. */
    public List<String> categories = new ArrayList<>();
    /** Free text shown under the chart, e.g. "Clock 12 MHz; 8051 cycle-counted model". */
    public String notes = "";
    public long createdAt = System.currentTimeMillis();

    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class Series {
        public String name = "Series";
        public List<Double> x = new ArrayList<>();
        public List<Double> y = new ArrayList<>();

        public Series() {}
        public Series(String name) { this.name = name; }

        public void add(double xv, double yv) { x.add(xv); y.add(yv); }
        public int size() { return Math.min(x.size(), y.size()); }
    }

    public GraphData() {}

    public GraphData(String title, String xLabel, String xUnit, String yLabel, String yUnit) {
        this.title = title; this.xLabel = xLabel; this.xUnit = xUnit; this.yLabel = yLabel; this.yUnit = yUnit;
    }

    public String xAxisTitle() { return xUnit == null || xUnit.isBlank() ? xLabel : xLabel + " (" + xUnit + ")"; }
    public String yAxisTitle() { return yUnit == null || yUnit.isBlank() ? yLabel : yLabel + " (" + yUnit + ")"; }

    public Series addSeries(String name) {
        Series s = new Series(name);
        series.add(s);
        return s;
    }
}
