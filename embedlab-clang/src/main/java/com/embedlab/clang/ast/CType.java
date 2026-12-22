package com.embedlab.clang.ast;

import java.util.ArrayList;
import java.util.List;

/**
 * C types of EmbedLab's C (every board uses the 32-bit model): char 8, short 16, int 32, long 32, long long 64, pointers 32,
 * float 32, double 64 bits. Qualifiers (const/volatile) live on declarations, not on types.
 */
public abstract sealed class CType permits CType.Int, CType.Flt, CType.Void, CType.Ptr, CType.Arr, CType.Struct, CType.Func {

    public abstract int size();
    public int align() { return Math.max(1, Math.min(8, size())); }
    public abstract String name();
    @Override public String toString() { return name(); }

    public boolean isInteger() { return this instanceof Int; }
    public boolean isFloat() { return this instanceof Flt; }
    public boolean isArithmetic() { return isInteger() || isFloat(); }
    public boolean isPointer() { return this instanceof Ptr; }
    public boolean isScalar() { return isArithmetic() || isPointer(); }
    public boolean isVoid() { return this instanceof Void; }

    // ------------------------------------------------------------------ integers

    public static final class Int extends CType {
        public final String name;
        public final int bytes;
        public final boolean signed;
        /** Conversion rank: bool 0, char 1, short 2, int/long 3, long long 4. */
        public final int rank;
        public final boolean isBool;

        Int(String name, int bytes, boolean signed, int rank, boolean isBool) {
            this.name = name; this.bytes = bytes; this.signed = signed; this.rank = rank; this.isBool = isBool;
        }

        @Override public int size() { return bytes; }
        @Override public String name() { return name; }

        public long min() { return signed ? (bytes == 8 ? Long.MIN_VALUE : -(1L << (bytes * 8 - 1))) : 0; }
        public long max() { return signed ? (bytes == 8 ? Long.MAX_VALUE : (1L << (bytes * 8 - 1)) - 1) : (bytes == 8 ? -1 : (1L << (bytes * 8)) - 1); }

        /** Wrap a value to this type's width (two's complement), sign- or zero-extended into a long. */
        public long normalize(long v) {
            if (isBool) return v != 0 ? 1 : 0;
            if (bytes == 8) return v;
            int bits = bytes * 8;
            long m = (1L << bits) - 1;
            v &= m;
            if (signed && (v & (1L << (bits - 1))) != 0) v |= ~m;
            return v;
        }
    }

    public static final Int BOOL = new Int("bool", 1, false, 0, true);
    public static final Int CHAR = new Int("char", 1, true, 1, false);
    public static final Int SCHAR = new Int("signed char", 1, true, 1, false);
    public static final Int UCHAR = new Int("unsigned char", 1, false, 1, false);
    public static final Int SHORT = new Int("short", 2, true, 2, false);
    public static final Int USHORT = new Int("unsigned short", 2, false, 2, false);
    public static final Int INT = new Int("int", 4, true, 3, false);
    public static final Int UINT = new Int("unsigned int", 4, false, 3, false);
    public static final Int LONG = new Int("long", 4, true, 3, false);
    public static final Int ULONG = new Int("unsigned long", 4, false, 3, false);
    public static final Int LLONG = new Int("long long", 8, true, 4, false);
    public static final Int ULLONG = new Int("unsigned long long", 8, false, 4, false);

    // ------------------------------------------------------------------ floating

    public static final class Flt extends CType {
        public final int bytes;
        Flt(int bytes) { this.bytes = bytes; }
        @Override public int size() { return bytes; }
        @Override public String name() { return bytes == 4 ? "float" : "double"; }
    }

    public static final Flt FLOAT = new Flt(4);
    public static final Flt DOUBLE = new Flt(8);

    // ------------------------------------------------------------------ void

    public static final class Void extends CType {
        @Override public int size() { return 1; }
        @Override public String name() { return "void"; }
    }

    public static final Void VOID = new Void();

    // ------------------------------------------------------------------ derived

    public static final class Ptr extends CType {
        public final CType target;
        public Ptr(CType target) { this.target = target; }
        @Override public int size() { return 4; }
        @Override public String name() { return target.name() + " *"; }
    }

    public static final class Arr extends CType {
        public final CType elem;
        /** -1 = size not yet known (int a[] = {...}). */
        public int length;
        public Arr(CType elem, int length) { this.elem = elem; this.length = length; }
        @Override public int size() { return Math.max(0, length) * elem.size(); }
        @Override public int align() { return elem.align(); }
        @Override public String name() { return elem.name() + "[" + (length < 0 ? "" : length) + "]"; }
    }

    public static final class Struct extends CType {
        public final String tag;
        public final List<Field> fields = new ArrayList<>();
        public int size, align = 1;
        public boolean complete;

        public record Field(String name, CType type, int offset) {}

        public Struct(String tag) { this.tag = tag; }

        public void layout(List<String> names, List<CType> types) {
            int off = 0;
            for (int i = 0; i < names.size(); i++) {
                CType t = types.get(i);
                int a = t.align();
                off = (off + a - 1) / a * a;
                fields.add(new Field(names.get(i), t, off));
                off += t.size();
                align = Math.max(align, a);
            }
            size = (off + align - 1) / align * align;
            complete = true;
        }

        public Field field(String n) {
            for (Field f : fields) if (f.name().equals(n)) return f;
            return null;
        }

        @Override public int size() { return size; }
        @Override public int align() { return align; }
        @Override public String name() { return "struct " + (tag == null ? "<anonymous>" : tag); }
    }

    public static final class Func extends CType {
        public final CType ret;
        public final List<CType> params;
        public final boolean variadic;
        public Func(CType ret, List<CType> params, boolean variadic) { this.ret = ret; this.params = params; this.variadic = variadic; }
        @Override public int size() { return 4; }
        @Override public String name() { return ret.name() + " (*)(...)"; }
    }

    // ------------------------------------------------------------------ conversions

    /** Integer promotion: types narrower than int become int. */
    public static CType promote(CType t) {
        if (t instanceof Int i && i.rank < 3) return INT;
        return t;
    }

    /** Usual arithmetic conversions for binary operators. */
    public static CType common(CType a, CType b) {
        if (a == DOUBLE || b == DOUBLE) return DOUBLE;
        if (a == FLOAT || b == FLOAT) return FLOAT;
        Int x = (Int) promote(a), y = (Int) promote(b);
        if (x.signed == y.signed) return x.rank >= y.rank ? x : y;
        Int u = x.signed ? y : x, s = x.signed ? x : y;
        if (u.rank >= s.rank) return u;
        if (s.bytes > u.bytes) return s;
        return unsignedOf(s);
    }

    public static Int unsignedOf(Int s) {
        return switch (s.bytes) {
            case 1 -> UCHAR;
            case 2 -> USHORT;
            case 8 -> ULLONG;
            default -> s.rank == 3 && s == LONG ? ULONG : UINT;
        };
    }

    /** Arrays decay to pointers in expressions. */
    public static CType decay(CType t) {
        if (t instanceof Arr a) return new Ptr(a.elem);
        if (t instanceof Func) return t;
        return t;
    }

    public static boolean sameType(CType a, CType b) {
        if (a == b) return true;
        if (a instanceof Ptr p && b instanceof Ptr q) return sameType(p.target, q.target) || p.target.isVoid() || q.target.isVoid();
        if (a instanceof Struct s && b instanceof Struct t) return s == t || (s.tag != null && s.tag.equals(t.tag));
        if (a instanceof Int i && b instanceof Int j) return i.bytes == j.bytes && i.signed == j.signed;
        return false;
    }
}
