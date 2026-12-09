package com.embedlab.vmcu;

import com.embedlab.core.SimEvent;

/**
 * Independent watchdog at 0x40003000, clocked from a 32 kHz low-speed oscillator. Once started it cannot be
 * stopped; if the program does not refresh it in time the whole MCU is reset (SYS_RSTCAUSE.WDT = 1).
 * Timeout = (RLR + 1) × 4 × 2^PR / 32 000 s (PR 0–6: 125 µs … 8 ms per count; RLR up to 4095).
 *
 * Registers: KEY (+0, write only) 0xCCCC start, 0xAAAA refresh, 0x5555 unlock PR/RLR · PR (+4) · RLR (+8) · CNT (+C, read).
 */
final class Wdt implements Vmcu.Periph {
    static final long BASE = 0x4000_3000L;
    static final double LSI_HZ = 32_000;

    private final Vmcu m;
    int pr, rlr = 0xFFF;
    private boolean running, unlocked;
    private long deadline = Long.MAX_VALUE;
    private long lastReload;

    Wdt(Vmcu m) { this.m = m; }

    boolean running() { return running; }

    long timeoutCycles() { return (long) Math.ceil((rlr + 1) * 4.0 * (1 << pr) / LSI_HZ * m.clockHz()); }

    int read(int off) {
        return switch (off) {
            case 4 -> pr;
            case 8 -> rlr;
            case 0xC -> running ? (int) Math.max(0, (deadline - m.cyc()) * (rlr + 1) / Math.max(1, timeoutCycles())) : rlr;
            default -> 0;
        };
    }

    void write(int off, int v, int mask) {
        switch (off) {
            case 0 -> {
                switch (v & 0xFFFF) {
                    case 0xCCCC -> { running = true; reload(); m.log().add(m.timeNs(), m.mcuName(), SimEvent.Kind.PERIPHERAL,
                            String.format("Watchdog started (timeout %.1f ms)", timeoutCycles() * 1e3 / m.clockHz())); }
                    case 0xAAAA -> { if (running) reload(); }
                    case 0x5555 -> unlocked = true;
                    default -> { }
                }
            }
            case 4 -> { if (unlocked) pr = Math.min(6, v & 7); else m.warn("WDT_PR is locked. Write 0x5555 to WDT_KEY first."); }
            case 8 -> { if (unlocked) rlr = v & 0xFFF; else m.warn("WDT_RLR is locked. Write 0x5555 to WDT_KEY first."); }
            default -> { }
        }
    }

    private void reload() {
        unlocked = false;
        lastReload = m.cyc();
        deadline = lastReload + timeoutCycles();
    }

    @Override public long nextEventCycle() { return running ? deadline : Long.MAX_VALUE; }

    @Override public void handleEvent(long c) {
        if (!running || c < deadline) return;
        running = false;
        deadline = Long.MAX_VALUE;
        m.log().add(m.timeNs(), m.mcuName(), SimEvent.Kind.RESET, "Watchdog timeout: the program did not refresh the watchdog in time → reset");
        m.requestReset(Vmcu.RESET_WDT);
    }
}
