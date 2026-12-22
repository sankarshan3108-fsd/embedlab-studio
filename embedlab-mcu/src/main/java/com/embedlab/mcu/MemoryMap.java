package com.embedlab.mcu;

/**
 * Where the C runtime places data: globals from the bottom of SRAM, the stack from the top, string literals in the
 * read-only (flash) area. Addresses at or above {@code peripheralBase} are memory-mapped registers.
 */
public record MemoryMap(long sramBase, long sramSize, long flashBase, long flashSize, long peripheralBase) {

    public long sramEnd() { return sramBase + sramSize; }

    public boolean inSram(long a, int size) { return a >= sramBase && a + size <= sramBase + sramSize; }

    public boolean inFlash(long a, int size) { return a >= flashBase && a + size <= flashBase + flashSize; }

    public boolean isPeripheral(long a) { return a >= peripheralBase && !inSram(a, 1) && !inFlash(a, 1); }
}
