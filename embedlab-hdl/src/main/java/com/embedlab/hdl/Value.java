package com.embedlab.hdl;

import java.math.BigInteger;
import java.util.Arrays;

/** A runtime value: one std_logic, a logic array (leftmost element first), an integer, a boolean or an enumeration literal. */
public sealed interface Value {

    VType type();

    String text();

    record Bit(byte v) implements Value {
        public VType type() { return VType.STD_LOGIC; }
        public String text() { return String.valueOf(Logic.toChar(v)); }
    }

    record Vec(VType.Vec type, byte[] bits) implements Value {
        public Vec {
            if (bits.length != type.length()) throw new IllegalArgumentException("vector length mismatch");
        }
        public String text() {
            StringBuilder sb = new StringBuilder();
            for (byte b : bits) sb.append(Logic.toChar(b));
            return sb.toString();
        }
        public boolean known() {
            for (byte b : bits) if (!Logic.isOne(b) && !Logic.isZero(b)) return false;
            return true;
        }
        /** Unsigned value (only when every bit is 0/1/L/H). */
        public BigInteger unsigned() {
            BigInteger v = BigInteger.ZERO;
            for (byte b : bits) v = v.shiftLeft(1).or(Logic.isOne(b) ? BigInteger.ONE : BigInteger.ZERO);
            return v;
        }
        public BigInteger signed() {
            BigInteger u = unsigned();
            return bits.length > 0 && Logic.isOne(bits[0]) ? u.subtract(BigInteger.ONE.shiftLeft(bits.length)) : u;
        }
        public BigInteger number() { return type.kind() == VType.VecKind.SIGNED ? signed() : unsigned(); }
        @Override public boolean equals(Object o) { return o instanceof Vec v && Arrays.equals(bits, v.bits); }
        @Override public int hashCode() { return Arrays.hashCode(bits); }

        public static Vec of(VType.Vec t, BigInteger n) {
            byte[] b = new byte[t.length()];
            for (int i = 0; i < b.length; i++) b[b.length - 1 - i] = n.testBit(i) ? Logic.L1 : Logic.L0;
            return new Vec(t, b);
        }

        public static Vec filled(VType.Vec t, byte v) {
            byte[] b = new byte[t.length()];
            Arrays.fill(b, v);
            return new Vec(t, b);
        }
    }

    record Int(VType.Int type, long v) implements Value {
        public String text() { return Long.toString(v); }
    }

    record Bool(boolean v) implements Value {
        public VType type() { return VType.BOOLEAN; }
        public String text() { return v ? "true" : "false"; }
    }

    record Enum(VType.Enum type, int index) implements Value {
        public String text() { return type.literals().get(index); }
    }

    /** The default initial value of a type (VHDL: the leftmost value — 'U' for std_logic). */
    static Value initial(VType t) {
        return switch (t) {
            case VType.StdLogic s -> new Bit(Logic.U);
            case VType.Vec v -> Vec.filled(v, Logic.U);
            case VType.Int i -> new Int(i, i.low() == Integer.MIN_VALUE ? Integer.MIN_VALUE : i.low());
            case VType.Bool b -> new Bool(false);
            case VType.Enum e -> new Enum(e, 0);
        };
    }
}
