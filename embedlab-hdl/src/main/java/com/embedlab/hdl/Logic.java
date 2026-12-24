package com.embedlab.hdl;

/** IEEE 1164 std_logic: the nine values 'U' 'X' '0' '1' 'Z' 'W' 'L' 'H' '-' and their operator tables. */
public final class Logic {
    private Logic() {}

    public static final byte U = 0, X = 1, L0 = 2, L1 = 3, Z = 4, W = 5, WL = 6, WH = 7, DC = 8;
    private static final String CHARS = "UX01ZWLH-";

    public static char toChar(byte v) { return CHARS.charAt(v); }

    public static byte of(char c) {
        int i = CHARS.indexOf(Character.toUpperCase(c));
        if (i < 0) throw new IllegalArgumentException("'" + c + "' is not a std_logic value (use 'U','X','0','1','Z','W','L','H','-').");
        return (byte) i;
    }

    public static boolean isOne(byte v) { return v == L1 || v == WH; }
    public static boolean isZero(byte v) { return v == L0 || v == WL; }
    public static byte fromBool(boolean b) { return b ? L1 : L0; }

    /** To-X01 reduction used by the logical operators. */
    private static byte x01(byte v) { return isOne(v) ? L1 : isZero(v) ? L0 : X; }

    public static byte and(byte a, byte b) {
        if (a == U || b == U) return isZero(a) || isZero(b) ? L0 : U;
        a = x01(a); b = x01(b);
        if (a == L0 || b == L0) return L0;
        if (a == L1 && b == L1) return L1;
        return X;
    }

    public static byte or(byte a, byte b) {
        if (a == U || b == U) return isOne(a) || isOne(b) ? L1 : U;
        a = x01(a); b = x01(b);
        if (a == L1 || b == L1) return L1;
        if (a == L0 && b == L0) return L0;
        return X;
    }

    public static byte not(byte a) {
        if (a == U) return U;
        a = x01(a);
        return a == L0 ? L1 : a == L1 ? L0 : X;
    }

    public static byte xor(byte a, byte b) {
        if (a == U || b == U) return U;
        a = x01(a); b = x01(b);
        if (a == X || b == X) return X;
        return a == b ? L0 : L1;
    }

    /** Resolution of two drivers on one std_logic net (IEEE resolution table). */
    public static byte resolve(byte a, byte b) {
        if (a == b) return a;
        if (a == U || b == U) return U;
        if (a == X || b == X || a == DC || b == DC) return X;
        if (a == Z) return b;
        if (b == Z) return a;
        boolean aStrong = a == L0 || a == L1, bStrong = b == L0 || b == L1;
        if (aStrong && bStrong) return X;
        if (aStrong) return a;
        if (bStrong) return b;
        if (a == W || b == W) return W;
        return W;                                                  // L vs H
    }
}
