package com.embedlab.mcu;

import java.util.List;

/**
 * A documented MCU register (LPC2148 and other register-level targets): name, absolute address, access, reset value and bit fields.
 * Used by the register view, the generated headers and the "what does this call do" trace.
 */
public record RegisterDef(String name, long address, Access access, int resetValue, String description,
                          List<Field> fields, String peripheral) {

    public enum Access {
        RW("read/write"), RO("read-only"), W1C("write 1 to clear"), WO("write-only");
        public final String label;
        Access(String l) { label = l; }
    }

    /** A bit field: bits [lsb, lsb+width). */
    public record Field(String name, int lsb, int width, String description) {
        public int mask() { return (width >= 32 ? -1 : ((1 << width) - 1)) << lsb; }
        public int extract(int value) { return (value & mask()) >>> lsb; }
        public String bits() { return width == 1 ? String.valueOf(lsb) : (lsb + width - 1) + ":" + lsb; }
    }

    public static Field f(String name, int lsb, int width, String desc) { return new Field(name, lsb, width, desc); }

    /** One field per pin bit (GPIO-style registers). */
    public static List<Field> perPin(String prefix, String desc) {
        Field[] fs = new Field[16];
        for (int i = 0; i < 16; i++) fs[i] = new Field(prefix + i, i, 1, desc.replace("{n}", String.valueOf(i)));
        return List.of(fs);
    }

    public String addressHex() { return String.format("0x%08X", address); }
}
