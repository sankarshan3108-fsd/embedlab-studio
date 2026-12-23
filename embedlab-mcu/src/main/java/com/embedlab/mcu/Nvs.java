package com.embedlab.mcu;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Non-volatile storage of one ESP32 (the NVS flash partition used by Preferences): namespaces → keys → typed values.
 * Survives Reset and Power cycle and is saved inside the practical (.embl), like the flash of a real board.
 * Plain public fields so the practical file can store it as JSON.
 */
public final class Nvs {

    /** One stored value. {@code type} is the Preferences type: float, int, uint, long, ulong, bool, string. */
    public static final class Entry {
        public String type;
        public String value;
        public int writes;

        public Entry() {}
        public Entry(String type, String value) { this.type = type; this.value = value; }
    }

    public Map<String, Map<String, Entry>> namespaces = new LinkedHashMap<>();
    /** Every put…() that changed flash. */
    public long totalWrites;
    /** Incremented on every change (to notice unsaved changes). */
    public transient long version;

    public synchronized Entry get(String ns, String key) {
        Map<String, Entry> m = namespaces.get(ns);
        return m == null ? null : m.get(key);
    }

    /** Stores a value; returns true if flash was written (NVS skips writes of an identical value). */
    public synchronized boolean put(String ns, String key, String type, String value) {
        Map<String, Entry> m = namespaces.computeIfAbsent(ns, k -> new LinkedHashMap<>());
        Entry e = m.get(key);
        if (e != null && type.equals(e.type) && value.equals(e.value)) return false;
        if (e == null) { e = new Entry(type, value); m.put(key, e); }
        else { e.type = type; e.value = value; }
        e.writes++;
        totalWrites++;
        version++;
        return true;
    }

    public synchronized boolean remove(String ns, String key) {
        Map<String, Entry> m = namespaces.get(ns);
        boolean r = m != null && m.remove(key) != null;
        if (r) version++;
        return r;
    }

    public synchronized void clear(String ns) {
        Map<String, Entry> m = namespaces.get(ns);
        if (m != null && !m.isEmpty()) { m.clear(); version++; }
    }

    public synchronized void eraseAll() {
        namespaces.clear();
        totalWrites = 0;
        version++;
    }

    public synchronized int entryCount() {
        int n = 0;
        for (Map<String, Entry> m : namespaces.values()) n += m.size();
        return n;
    }

    /** NVS on a 20 KB partition (5 pages of 126 entries) — Preferences.freeEntries(). */
    public synchronized int freeEntries() { return Math.max(0, 5 * 126 - 126 - entryCount()); }
}
