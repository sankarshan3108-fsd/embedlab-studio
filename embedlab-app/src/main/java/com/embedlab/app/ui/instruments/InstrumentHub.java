package com.embedlab.app.ui.instruments;

import com.embedlab.app.ui.practical.PracticalContext;
import com.embedlab.circuit.api.ComponentDefinition;
import com.embedlab.circuit.api.PinDef;
import com.embedlab.circuit.model.Schematic.PlacedComponent;
import com.embedlab.circuit.sim.CircuitEngine;
import com.embedlab.instruments.decode.SerialLine;
import com.embedlab.instruments.signal.SignalRecorder;
import com.embedlab.workspace.boards.VmcuBoardModel;
import com.embedlab.workspace.model.Practical;
import com.embedlab.workspace.sim.SerialHub;
import com.embedlab.workspace.sim.SimulationRunner;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;

/**
 * Instrument data of one open practical: records the pin voltages chosen as logic-analyzer, oscilloscope and plot
 * channels at every circuit solve (simulation thread), and collects serial output. Cleared when a new simulation
 * is built.
 */
public final class InstrumentHub {

    public static final String PLOT_X = "plot.x", PLOT_Y1 = "plot.y1", PLOT_Y2 = "plot.y2";

    /** One serial port of a device in the circuit. */
    public record SerialPort(String device, int port, String name) {
        public String label() { return device + " · " + name; }
        @Override public String toString() { return label(); }
    }

    private final PracticalContext pc;
    private final SignalRecorder recorder = new SignalRecorder();
    private final List<SerialHub.Chunk> serial = new ArrayList<>();
    private final List<Consumer<SerialHub.Chunk>> serialListeners = new CopyOnWriteArrayList<>();
    private final List<Runnable> resetListeners = new CopyOnWriteArrayList<>();
    private volatile SimulationRunner runner;

    public InstrumentHub(PracticalContext pc) {
        this.pc = pc;
        pc.sim().onBuilt(this::attach);
        pc.sim().onActiveChanged(a -> { if (!a) runner = null; });
        updateChannels();
    }

    private void attach(SimulationRunner r) {
        recorder.clear();
        synchronized (serial) { serial.clear(); }
        updateChannels();
        CircuitEngine e = r.engine();
        e.addSolveListener(t -> recorder.sample(t, key -> {
            int dot = key.indexOf('.');
            return dot < 0 ? Double.NaN : e.pinVoltage(key.substring(0, dot), key.substring(dot + 1));
        }));
        r.environment().serial().addListener(c -> {
            synchronized (serial) {
                serial.add(c);
                if (serial.size() > 200_000) serial.subList(0, 50_000).clear();
            }
            for (Consumer<SerialHub.Chunk> l : serialListeners) l.accept(c);
        });
        runner = r;
        resetListeners.forEach(Runnable::run);
    }

    public SignalRecorder recorder() { return recorder; }
    public SimulationRunner runner() { return runner; }
    public long now() { SimulationRunner r = runner; return r == null ? 0 : r.simTime(); }
    public PracticalContext context() { return pc; }

    /** Called (simulation thread) for every serial chunk. */
    public void onSerial(Consumer<SerialHub.Chunk> l) { serialListeners.add(l); }
    /** A new simulation was built (data cleared). Called on the thread that built it (FX). */
    public void onReset(Runnable r) { resetListeners.add(r); }

    public List<SerialHub.Chunk> serialSnapshot() { synchronized (serial) { return List.copyOf(serial); } }

    /** Record exactly the channels the instruments currently use. */
    public void updateChannels() {
        Practical.InstrumentSetup s = pc.practical().instruments;
        Set<String> keys = new LinkedHashSet<>();
        for (String k : s.logicChannels) if (valid(k)) keys.add(k);
        for (String k : s.scopeChannels) if (valid(k)) keys.add(k);
        for (String k : List.of(PLOT_X, PLOT_Y1, PLOT_Y2)) {
            String v = s.extra.get(k);
            if (valid(v)) keys.add(v);
        }
        recorder.setChannels(List.copyOf(keys), "V");
    }

    private static boolean valid(String k) { return k != null && !k.isBlank() && k.contains("."); }

    /** Every probe-able pin in the circuit as "COMPONENT.PIN" (power symbols and ground excluded). */
    public List<String> pinKeys() {
        List<String> out = new ArrayList<>();
        for (PlacedComponent c : pc.practical().schematic.components) {
            ComponentDefinition d = pc.registry().find(c.type).orElse(null);
            if (d == null || c.type.equals("GROUND")) continue;
            for (PinDef p : d.pins(c)) out.add(c.id + "." + p.name());
        }
        return out;
    }

    /** Serial ports of devices in the circuit (boards with the serial capability). */
    public List<SerialPort> serialPorts() {
        List<SerialPort> out = new ArrayList<>();
        for (PlacedComponent c : pc.practical().schematic.components) {
            ComponentDefinition d = pc.registry().find(c.type).orElse(null);
            if (d == null || !d.capabilities().contains(ComponentDefinition.CAP_SERIAL)) continue;
            switch (c.type) {
                case com.embedlab.workspace.boards.IsaBoard.TYPE_8051 -> out.add(new SerialPort(c.id, 0, "serial port (TXD/RXD)"));
                case com.embedlab.workspace.boards.IsaBoard.TYPE_RV32I -> {
                    out.add(new SerialPort(c.id, 0, "UART (TX/RX)"));
                    out.add(new SerialPort(c.id, 1, "ecall console"));
                }
                default -> {
                    out.add(new SerialPort(c.id, 0, "UART0 (Serial)"));
                    out.add(new SerialPort(c.id, 1, "UART1 (Serial1)"));
                }
            }
        }
        return out;
    }

    /**
     * Send text typed in the Serial Monitor at {@code monitorBaud}. On the simulation thread the bytes are re-read
     * at the device's actual baud rate, so a mismatch arrives garbled just as on real hardware.
     * Returns false when no simulation is running.
     */
    public boolean send(SerialPort port, String text, double monitorBaud) {
        SimulationRunner r = runner;
        if (r == null) return false;
        byte[] data = text.getBytes(StandardCharsets.ISO_8859_1);
        r.post(e -> {
            double deviceBaud = e.model(port.device()) instanceof VmcuBoardModel b ? b.mcu().uartBaud(port.port())
                    : e.model(port.device()) instanceof com.embedlab.workspace.boards.IsaBoardModel ib && ib.machine() != null ? ib.machine().uartBaud(port.port()) : 0;
            byte[] rx = deviceBaud > 0 ? SerialLine.receive(data, monitorBaud, deviceBaud).bytes() : data;
            r.environment().serial().send(port.device(), port.port(), new String(rx, StandardCharsets.ISO_8859_1));
        });
        return true;
    }
}
