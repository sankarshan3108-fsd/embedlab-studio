package com.embedlab.clang.rt;

import com.embedlab.clang.ast.CType;

/** A typed value passed to/from builtin functions. Integers and pointers use {@link #i}, floats {@link #d}. */
public final class Val {
    public final CType type;
    public final long i;
    public final double d;
    /** Function references (attachInterrupt handlers) and other non-numeric arguments. */
    public final Object obj;

    private Val(CType type, long i, double d, Object obj) { this.type = type; this.i = i; this.d = d; this.obj = obj; }

    public static final Val VOID = new Val(CType.VOID, 0, 0, null);

    public static Val ofInt(CType type, long v) { return new Val(type, v, v, null); }
    public static Val ofInt(long v) { return new Val(CType.INT, v, v, null); }
    public static Val ofUInt(long v) { return new Val(CType.UINT, v & 0xFFFF_FFFFL, v & 0xFFFF_FFFFL, null); }
    public static Val ofFloat(CType type, double v) { return new Val(type, (long) v, v, null); }
    public static Val ofObject(CType type, Object o) { return new Val(type, 0, 0, o); }

    public boolean isFloat() { return type.isFloat(); }

    /** Numeric value as a double (respecting unsigned 32/64-bit values). */
    public double asDouble() {
        if (type.isFloat()) return d;
        if (type instanceof CType.Int it && !it.signed && it.bytes == 8 && i < 0) return (double) (i >>> 1) * 2.0 + (i & 1);
        return i;
    }

    public long asLong() { return type.isFloat() ? (long) d : i; }

    @Override public String toString() { return type.isFloat() ? String.valueOf(d) : String.valueOf(i); }
}
