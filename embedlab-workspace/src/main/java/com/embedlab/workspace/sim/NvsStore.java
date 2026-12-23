package com.embedlab.workspace.sim;

import com.embedlab.mcu.Nvs;

import java.util.Map;

/** The non-volatile storage of every board in a running practical (the practical's own map, so it is saved with it). */
public final class NvsStore {
    private final Map<String, Nvs> images;

    public NvsStore(Map<String, Nvs> images) { this.images = images; }

    public synchronized Nvs of(String boardId) { return images.computeIfAbsent(boardId, k -> new Nvs()); }

    /** Sum of the change counters (to notice that the practical has unsaved NVS changes). */
    public synchronized long version() {
        long v = 0;
        for (Nvs n : images.values()) v += n.version;
        return v;
    }
}
