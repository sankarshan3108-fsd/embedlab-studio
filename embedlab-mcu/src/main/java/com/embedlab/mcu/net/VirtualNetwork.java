package com.embedlab.mcu.net;

import java.nio.charset.StandardCharsets;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Deque;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

/**
 * The simulated network of one running practical: a Wi-Fi access point that accepts any SSID (or rejects the password,
 * to test failure handling) and one MQTT broker that every host name resolves to (broker.hivemq.com:1883 …).
 * Thread-safe: boards call it from their program threads, the MQTT panel from the UI thread.
 */
public final class VirtualNetwork {

    /** Wi-Fi association time after WiFi.begin(). */
    public static final long WIFI_CONNECT_NS = 1_200_000_000L;
    /** Time until WiFi.status() reports a wrong password. */
    public static final long WIFI_FAIL_NS = 3_000_000_000L;
    /** TCP connect + MQTT CONNECT/CONNACK round trip. */
    public static final long MQTT_CONNECT_NS = 40_000_000L;
    /** WiFiClient connect timeout when the broker cannot be reached. */
    public static final long MQTT_TIMEOUT_NS = 3_000_000_000L;

    public enum Kind { WIFI, CONNECT, DISCONNECT, SUBSCRIBE, PUBLISH, DELIVER, LINK }

    /** One line of the broker log. {@code client} is the MQTT client id (or "panel"). */
    public record Entry(long timeNs, Kind kind, String client, String topic, String payload, boolean retained) {}

    /** A message waiting in a client's queue until its next mqtt.loop(). */
    public record Message(String topic, byte[] payload, boolean retained) {}

    /** A client connection on the broker. */
    public final class Session {
        public final String clientId;
        private final Set<String> filters = new LinkedHashSet<>();
        private final Deque<Message> queue = new ArrayDeque<>();
        private boolean open = true;
        private String closeReason = "";

        Session(String clientId) { this.clientId = clientId; }

        public boolean open() { synchronized (VirtualNetwork.this) { return open && linkUp; } }
        public String closeReason() { synchronized (VirtualNetwork.this) { return linkUp ? closeReason : "link dropped"; } }
        public Message poll() { synchronized (VirtualNetwork.this) { return queue.poll(); } }
        public Set<String> filters() { synchronized (VirtualNetwork.this) { return new LinkedHashSet<>(filters); } }
    }

    private boolean rejectPassword;
    private boolean linkUp = true;
    private long lastNs;
    private final Map<String, Session> sessions = new LinkedHashMap<>();
    private final Map<String, Message> retained = new TreeMap<>();
    private final Map<String, String> lastPayload = new TreeMap<>();
    private final List<Entry> log = new ArrayList<>();

    // ------------------------------------------------------------------ settings

    public synchronized boolean rejectPassword() { return rejectPassword; }
    public synchronized void setRejectPassword(boolean b) { rejectPassword = b; }
    public synchronized boolean linkUp() { return linkUp; }

    /** "Drop link": every broker connection is lost until the link is restored (Wi-Fi itself stays associated). */
    public synchronized void setLinkUp(boolean up) {
        if (up == linkUp) return;
        linkUp = up;
        if (!up) for (Session s : sessions.values()) { s.open = false; s.closeReason = "link dropped"; }
        if (!up) sessions.clear();
        add(new Entry(lastNs, Kind.LINK, "", "", up ? "Link restored" : "Link dropped — broker unreachable", false));
    }

    // ------------------------------------------------------------------ Wi-Fi

    public synchronized void wifiEvent(long tNs, String board, String text) { add(new Entry(tNs, Kind.WIFI, board, "", text, false)); }

    // ------------------------------------------------------------------ MQTT

    /** Opens a session (a second connect with the same client id takes over, as on a real broker). Null if unreachable. */
    public synchronized Session connect(long tNs, String clientId) {
        if (!linkUp) return null;
        Session old = sessions.remove(clientId);
        if (old != null) { old.open = false; old.closeReason = "another client connected with the same id"; }
        Session s = new Session(clientId);
        sessions.put(clientId, s);
        add(new Entry(tNs, Kind.CONNECT, clientId, "", "", false));
        return s;
    }

    public synchronized void disconnect(long tNs, Session s) {
        if (s == null || !s.open) return;
        s.open = false;
        s.closeReason = "disconnected";
        sessions.remove(s.clientId, s);
        add(new Entry(tNs, Kind.DISCONNECT, s.clientId, "", "", false));
    }

    public synchronized boolean subscribe(long tNs, Session s, String filter) {
        if (s == null || !s.open() || !validFilter(filter)) return false;
        s.filters.add(filter);
        add(new Entry(tNs, Kind.SUBSCRIBE, s.clientId, filter, "", false));
        for (Message m : retained.values()) if (matches(filter, m.topic())) s.queue.add(m);
        return true;
    }

    public synchronized boolean unsubscribe(long tNs, Session s, String filter) {
        return s != null && s.open() && s.filters.remove(filter);
    }

    /** Publishes from a client (or {@code from == null}: the MQTT panel). Returns false if the sender is not connected. */
    public synchronized boolean publish(long tNs, Session from, String topic, byte[] payload, boolean retain) {
        if (from != null && !from.open()) return false;
        if (!linkUp && from == null) return false;
        if (topic.isEmpty() || topic.contains("+") || topic.contains("#")) return false;
        long t = from == null ? lastNs : tNs;
        String text = new String(payload, StandardCharsets.UTF_8);
        add(new Entry(t, Kind.PUBLISH, from == null ? "panel" : from.clientId, topic, text, retain));
        lastPayload.put(topic, text);
        Message m = new Message(topic, payload.clone(), false);
        if (retain) {
            if (payload.length == 0) retained.remove(topic);
            else retained.put(topic, new Message(topic, payload.clone(), true));
        }
        for (Session s : sessions.values()) {
            if (!s.open) continue;
            for (String f : s.filters) if (matches(f, topic)) { s.queue.add(m); break; }
        }
        return true;
    }

    /** A message handed to a program's callback (logged so the panel shows the delivery). */
    public synchronized void delivered(long tNs, Session s, Message m) {
        add(new Entry(tNs, Kind.DELIVER, s.clientId, m.topic(), new String(m.payload(), StandardCharsets.UTF_8), m.retained()));
    }

    public synchronized List<Entry> log() { return new ArrayList<>(log); }
    public synchronized int logSize() { return log.size(); }
    public synchronized List<Entry> logFrom(int index) { return index >= log.size() ? List.of() : new ArrayList<>(log.subList(Math.max(0, index), log.size())); }

    /** Every topic published so far with its last payload (for the topic tree). */
    public synchronized Map<String, String> topics() { return Collections.unmodifiableMap(new TreeMap<>(lastPayload)); }

    public synchronized List<String> connectedClients() { return new ArrayList<>(sessions.keySet()); }

    /** Time stamp for messages from the panel: the latest simulation time a board reported. */
    public synchronized void touch(long tNs) { lastNs = Math.max(lastNs, tNs); }

    private void add(Entry e) {
        lastNs = Math.max(lastNs, e.timeNs());
        log.add(e);
        if (log.size() > 5000) log.subList(0, 1000).clear();
    }

    /** MQTT topic filter matching with + (one level) and # (all remaining levels). */
    public static boolean matches(String filter, String topic) {
        String[] f = filter.split("/", -1), t = topic.split("/", -1);
        for (int i = 0; i < f.length; i++) {
            if (f[i].equals("#")) return true;
            if (i >= t.length) return false;
            if (!f[i].equals("+") && !f[i].equals(t[i])) return false;
        }
        return f.length == t.length;
    }

    static boolean validFilter(String f) {
        if (f.isEmpty()) return false;
        String[] parts = f.split("/", -1);
        for (int i = 0; i < parts.length; i++) {
            String p = parts[i];
            if (p.contains("#") && (!p.equals("#") || i != parts.length - 1)) return false;
            if (p.contains("+") && !p.equals("+")) return false;
        }
        return true;
    }
}
