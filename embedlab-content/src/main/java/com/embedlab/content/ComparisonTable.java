package com.embedlab.content;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import java.util.ArrayList;
import java.util.List;

/**
 * A comparison table (e.g. UART vs SPI vs I2C vs CAN), loaded from {@code content/tables/<id>.json}. Shown in the
 * Architecture Explorer and embedded in topic pages with a line {@code <!-- table:<id> -->}.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public class ComparisonTable {
    public String id;
    public String title;
    public String caption = "";
    public List<String> columns = new ArrayList<>();
    public List<List<String>> rows = new ArrayList<>();
    /** Topic to read for more detail (may be empty). */
    public String topic = "";

    @Override public String toString() { return title; }
}
