package com.embedlab.workspace.sim;

import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;

/**
 * Shared service connecting device serial ports (UART0/UART1 of boards, USB-UART bridges...) to the
 * Serial Monitor and to stimulus scripts. Text is timestamped with simulated time.
 */
public final class SerialHub {

    /** {@code baud} is the sender's actual line rate (0 = unknown, e.g. a stimulus). */
    public record Chunk(long timeNs, String device, int port, String text, double baud) {}

    /** Something that can receive text typed into the monitor or sent by a stimulus. */
    public interface Receiver { void receive(int port, String text); }

    private final List<Consumer<Chunk>> listeners = new CopyOnWriteArrayList<>();
    private final Map<String, Receiver> receivers = new ConcurrentHashMap<>();

    public void transmit(long timeNs, String device, int port, String text) { transmit(timeNs, device, port, text, 0); }

    public void transmit(long timeNs, String device, int port, String text, double baud) {
        Chunk c = new Chunk(timeNs, device, port, text, baud);
        for (Consumer<Chunk> l : listeners) l.accept(c);
    }

    public void addListener(Consumer<Chunk> l) { listeners.add(l); }

    public void registerReceiver(String device, Receiver r) { receivers.put(device, r); }

    public java.util.Set<String> devices() { return receivers.keySet(); }

    /** Send text to a device's serial input (returns false if no such device). */
    public boolean send(String device, int port, String text) {
        Receiver r = receivers.get(device);
        if (r == null) return false;
        r.receive(port, text);
        return true;
    }
}
