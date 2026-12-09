package com.embedlab.isa;

/** One register for the Registers pane: name, value, width in bits and a short description (flags decoded etc.). */
public record RegisterView(String name, long value, int bits, String description) {
    public String hex() {
        int digits = Math.max(1, (bits + 3) / 4);
        return String.format("0x%0" + digits + "X", value & (bits >= 64 ? -1L : (1L << bits) - 1));
    }
}
