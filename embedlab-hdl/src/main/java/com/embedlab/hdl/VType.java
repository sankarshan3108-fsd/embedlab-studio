package com.embedlab.hdl;

import java.util.List;
import java.util.Locale;

/** VHDL types of the supported subset. */
public sealed interface VType {

    String name();

    /** std_logic (and bit, treated as std_logic). */
    record StdLogic() implements VType { public String name() { return "std_logic"; } }

    /** Kind of a one-dimensional logic array. */
    enum VecKind { SLV, UNSIGNED, SIGNED }

    /** std_logic_vector / unsigned / signed with a range "left downto right" or "left to right". */
    record Vec(VecKind kind, int left, int right, boolean downto) implements VType {
        public int length() { return Math.abs(left - right) + 1; }
        /** Array position (0 = leftmost) of an index, or -1 if out of range. */
        public int pos(long index) {
            long p = downto ? left - index : index - left;
            return p < 0 || p >= length() ? -1 : (int) p;
        }
        public long indexAt(int pos) { return downto ? left - pos : left + pos; }
        public String name() {
            String k = switch (kind) { case SLV -> "std_logic_vector"; case UNSIGNED -> "unsigned"; case SIGNED -> "signed"; };
            return k + "(" + left + (downto ? " downto " : " to ") + right + ")";
        }
        public boolean numeric() { return kind != VecKind.SLV; }
        public Vec withLength(int n) { return downto ? new Vec(kind, n - 1, 0, true) : new Vec(kind, 0, n - 1, false); }
        public Vec withKind(VecKind k) { return new Vec(k, left, right, downto); }
    }

    record Int(long low, long high) implements VType {
        public String name() { return low == 0 && high == Integer.MAX_VALUE ? "natural" : low == Integer.MIN_VALUE ? "integer" : "integer range " + low + " to " + high; }
    }

    record Bool() implements VType { public String name() { return "boolean"; } }

    record Enum(String name, List<String> literals) implements VType {
        public int indexOf(String lit) { return literals.indexOf(lit.toLowerCase(Locale.ROOT)); }
    }

    VType STD_LOGIC = new StdLogic();
    VType BOOLEAN = new Bool();
    Int INTEGER = new Int(Integer.MIN_VALUE, Integer.MAX_VALUE);
    Int NATURAL = new Int(0, Integer.MAX_VALUE);
}
