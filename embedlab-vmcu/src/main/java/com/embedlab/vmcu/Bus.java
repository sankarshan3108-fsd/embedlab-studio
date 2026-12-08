package com.embedlab.vmcu;

/** Byte-addressed little-endian memory bus (sizes 1, 2, 4 or 8 bytes). */
public interface Bus {
    /** Read {@code size} bytes zero-extended into a long. */
    long read(long address, int size);

    /** Write the low {@code size} bytes of value. */
    void write(long address, int size, long value);

    /** Thrown for accesses to unmapped or read-only addresses (a "HardFault" on real chips). */
    final class BusFault extends RuntimeException {
        public final long address;

        public BusFault(long address, String why) {
            super(String.format("Bus fault at address 0x%08X: %s", address, why));
            this.address = address;
        }
    }
}
