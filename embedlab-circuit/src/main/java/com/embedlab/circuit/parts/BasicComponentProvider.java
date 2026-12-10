package com.embedlab.circuit.parts;

import com.embedlab.circuit.api.ComponentDefinition;
import com.embedlab.circuit.api.ComponentProvider;

import java.util.ArrayList;
import java.util.List;

/** Built-in basic parts (registered in META-INF/services). */
public final class BasicComponentProvider implements ComponentProvider {
    @Override public List<ComponentDefinition> definitions() {
        List<ComponentDefinition> list = new ArrayList<>();
        list.addAll(PowerParts.all());
        list.addAll(PassiveParts.all());
        list.addAll(InputParts.all());
        list.addAll(OutputParts.all());
        list.addAll(SensorParts.all());
        list.addAll(BusParts.all());
        list.addAll(DisplayParts.all());
        list.addAll(ActuatorParts.all());
        list.addAll(InstrumentParts.all());
        return list;
    }
}
