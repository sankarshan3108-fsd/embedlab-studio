package com.embedlab.circuit.parts;

import com.embedlab.circuit.api.ComponentDefinition;
import com.embedlab.circuit.api.Datasheet;
import com.embedlab.circuit.api.PinDef;
import com.embedlab.circuit.api.PropertyDef;

import java.util.ArrayList;
import java.util.List;

/** Convenience base for component definitions: holds the static metadata. */
public abstract class BaseDef implements ComponentDefinition {
    private final String type, name, category, prefix, summary;
    protected List<PinDef> pins = new ArrayList<>();
    protected Bounds bounds = new Bounds(-40, -20, 80, 40);
    protected List<PropertyDef> props = new ArrayList<>();
    protected Datasheet datasheet;

    protected BaseDef(String type, String name, String category, String prefix, String summary) {
        this.type = type; this.name = name; this.category = category; this.prefix = prefix; this.summary = summary;
    }

    @Override public String type() { return type; }
    @Override public String displayName() { return name; }
    @Override public String category() { return category; }
    @Override public String prefix() { return prefix; }
    @Override public String summary() { return summary; }
    @Override public List<PinDef> pins() { return pins; }
    @Override public Bounds bounds() { return bounds; }
    @Override public List<PropertyDef> properties() { return props; }
    @Override public Datasheet datasheet() { return datasheet; }

    protected void pin(String n, int x, int y, PinDef.Kind kind, String function) {
        pins.add(new PinDef(n, x, y, kind, function));
    }
}
