package com.embedlab.circuit;

import com.embedlab.circuit.sim.CircuitEngine;
import com.embedlab.core.SimTime;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** DC motor: armature resistance, back-EMF, torque constant and friction give realistic currents and speeds. */
class DcMotorTest {

    /** Bench supply V1 → ammeter AM1 → motor M1 → back to V1, with a voltmeter VM1 across the motor. */
    static TestCircuit circuit(String volts) {
        TestCircuit t = new TestCircuit();
        t.add("DC_SUPPLY", "V1", 0, 0, "voltage", volts);
        t.add("AMMETER", "AM1", 200, -200);
        t.add("DC_MOTOR", "M1", 400, 0);
        t.add("VOLTMETER", "VM1", 600, 0);
        t.add("GROUND", "G1", 0, 200);
        net(t, "SUP", "V1:+", "AM1:+");
        net(t, "MP", "AM1:-", "M1:+", "VM1:+");
        net(t, "0V", "M1:-", "VM1:-", "V1:-", "G1:GND");
        return t;
    }

    /** Connects pins by net label (same name = same node), so no wire can accidentally cross another pin. */
    static void net(TestCircuit t, String name, String... pins) {
        for (String cp : pins) {
            String[] x = cp.split(":");
            var p = t.pin(x[0], x[1]);
            t.s.labels.add(new com.embedlab.circuit.model.Schematic.NetLabel("L" + name + cp, name, p.x, p.y));
        }
    }

    static String readout(CircuitEngine e, String id, String label) {
        return e.model(id).readouts(e.now()).stream().filter(r -> r.label().equals(label)).findFirst().orElseThrow().value();
    }

    static double amps(CircuitEngine e) { return com.embedlab.core.Units.parse(readout(e, "AM1", "Reading")); }

    @Test void reproduceOldBehaviour() {
        for (String v : List.of("4.57", "5", "6", "9", "12")) {
            CircuitEngine e = new CircuitEngine(circuit(v).s, circuit(v).reg);
            e.solve();
            List<String> w = new ArrayList<>(e.drainWarnings());
            double start = amps(e);
            e.advanceTo(2 * SimTime.S);
            w.addAll(e.drainWarnings());
            System.out.println("DIAG V=" + v + " start=" + start + " A, after 2 s: AM1=" + readout(e, "AM1", "Reading")
                    + " motor " + e.model("M1").readouts(e.now()) + " warnings=" + w);
            e.dispose();
        }
    }
}
