package com.embedlab.workspace.sim;

import com.embedlab.circuit.api.PinDef;
import com.embedlab.circuit.model.Schematic;
import com.embedlab.circuit.model.Schematic.PlacedComponent;
import com.embedlab.circuit.model.Schematic.Pt;
import com.embedlab.circuit.netlist.Geometry;
import com.embedlab.circuit.registry.ComponentRegistry;
import com.embedlab.circuit.sim.CircuitEngine;
import com.embedlab.core.SimTime;
import com.embedlab.workspace.boards.ArduinoBoardModel;
import com.embedlab.workspace.model.Practical;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Test bench: builds a student-style practical (parts connected with net labels at their pins, exactly as a student
 * could draw them) and runs it synchronously on the circuit engine.
 */
final class Bench {
    final ComponentRegistry reg = ComponentRegistry.loadDefault();
    final Practical p = new Practical();
    private int labels;
    SimEnvironment env;
    CircuitEngine engine;
    final Map<String, StringBuilder> serial = new ConcurrentHashMap<>();
    final List<SimEnvironment.Report> reports = new ArrayList<>();

    Bench part(String id, String type, int x, int y, String... kv) {
        PlacedComponent c = new PlacedComponent(id, type, x, y);
        for (int i = 0; i + 1 < kv.length; i += 2) {
            if (kv[i].equals("rot")) c.rotation = Integer.parseInt(kv[i + 1]);
            else c.props.put(kv[i], kv[i + 1]);
        }
        p.schematic.components.add(c);
        return this;
    }

    /** A board with a Static and a Dynamic program; {@code active} selects the one that runs. */
    Bench board(String id, String type, int x, int y, String staticSrc, String dynamicSrc, String active) {
        String st = id + "_static.ino", dy = id + "_dynamic.ino";
        p.sources.add(new Practical.SourceFile(st, "cpp", staticSrc == null ? "void setup(){}\nvoid loop(){}\n" : staticSrc));
        p.sources.add(new Practical.SourceFile(dy, "cpp", dynamicSrc == null ? "void setup(){}\nvoid loop(){}\n" : dynamicSrc));
        return part(id, type, x, y, "program", st, "programDynamic", dy, "active", active);
    }

    /** A board whose program files have explicit names (".s" assembly, ".c" C …); extra properties as key/value pairs. */
    Bench boardFiles(String id, String type, int x, int y, String staticName, String staticSrc, String dynamicName, String dynamicSrc,
                     String active, String... kv) {
        p.sources.add(new Practical.SourceFile(staticName, staticName.endsWith(".s") ? "arm-asm" : "c", staticSrc));
        if (dynamicName != null) p.sources.add(new Practical.SourceFile(dynamicName, dynamicName.endsWith(".s") ? "arm-asm" : "c", dynamicSrc));
        String[] all = new String[6 + kv.length];
        all[0] = "program"; all[1] = staticName; all[2] = "programDynamic"; all[3] = dynamicName == null ? "" : dynamicName;
        all[4] = "active"; all[5] = active;
        System.arraycopy(kv, 0, all, 6, kv.length);
        return part(id, type, x, y, all);
    }

    /** Connect pins ("U1.GPIO21", "R1.1", …) into one net by placing a net label on each pin. */
    Bench net(String name, String... pins) {
        for (String ref : pins) {
            int dot = ref.indexOf('.');
            Pt at = pin(ref.substring(0, dot), ref.substring(dot + 1));
            p.schematic.labels.add(new Schematic.NetLabel("L" + (++labels), name, at.x, at.y));
        }
        return this;
    }

    /** A wire drawn from one pin to another (horizontal first, then vertical). */
    Bench wire(String from, String to) {
        int d1 = from.indexOf('.'), d2 = to.indexOf('.');
        Pt a = pin(from.substring(0, d1), from.substring(d1 + 1)), c = pin(to.substring(0, d2), to.substring(d2 + 1));
        List<Pt> pts = a.x == c.x || a.y == c.y ? List.of(a, c) : List.of(a, new Pt(c.x, a.y), c);
        p.schematic.wires.add(new Schematic.Wire("w" + (p.schematic.wires.size() + 1), new ArrayList<>(pts)));
        return this;
    }

    Pt pin(String id, String pin) {
        PlacedComponent c = p.schematic.component(id).orElseThrow(() -> new IllegalArgumentException("no part " + id));
        PinDef d = reg.get(c.type).pins(c).stream().filter(x -> x.name().equals(pin)).findFirst()
                .orElseThrow(() -> new IllegalArgumentException(id + " has no pin " + pin));
        return Geometry.pinWorld(c, d);
    }

    Bench start() {
        env = new SimEnvironment(p);
        env.onReport(reports::add);
        env.serial().addListener(c -> serial.computeIfAbsent(c.device(), k -> new StringBuilder()).append(c.text()));
        engine = new CircuitEngine(p.schematic, reg, env);
        engine.solve();
        return this;
    }

    Bench runMs(double ms) {
        engine.advanceTo(engine.now() + (long) (ms * SimTime.MS));
        return this;
    }

    double v(String id, String pin) { return engine.pinVoltage(id, pin); }

    ArduinoBoardModel board(String id) { return (ArduinoBoardModel) engine.model(id); }

    List<String> lines(String device) {
        List<String> out = new ArrayList<>();
        StringBuilder sb = serial.get(device);
        if (sb == null) return out;
        for (String l : sb.toString().split("\n")) if (!l.isBlank()) out.add(l.replace("\r", ""));
        return out;
    }

    void stop() { if (engine != null) engine.dispose(); }
}
