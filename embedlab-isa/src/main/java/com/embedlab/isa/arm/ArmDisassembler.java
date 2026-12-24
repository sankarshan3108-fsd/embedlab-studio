package com.embedlab.isa.arm;

/** Disassembles one ARM-state instruction word into GNU (unified) syntax, for listings and the memory view. */
public final class ArmDisassembler {
    private ArmDisassembler() {}

    private static final String[] COND = {"EQ", "NE", "CS", "CC", "MI", "PL", "VS", "VC", "HI", "LS", "GE", "LT", "GT", "LE", "", "NV"};
    private static final String[] SHIFT = {"LSL", "LSR", "ASR", "ROR"};

    private static String r(int n) {
        return switch (n) { case 13 -> "SP"; case 14 -> "LR"; case 15 -> "PC"; default -> "R" + n; };
    }

    public static String disassemble(int i, long address) {
        String c = COND[i >>> 28];
        if (i == 0xE1A00000) return "NOP";
        if ((i & 0x0FFFFFF0) == 0x012FFF10) return "BX" + c + " " + r(i & 0xF);
        if ((i & 0x0FC000F0) == 0x00000090) {
            boolean acc = (i & (1 << 21)) != 0;
            String s = (i & (1 << 20)) != 0 ? "S" : "";
            String base = (acc ? "MLA" : "MUL") + s + c + " " + r((i >>> 16) & 0xF) + ", " + r(i & 0xF) + ", " + r((i >>> 8) & 0xF);
            return acc ? base + ", " + r((i >>> 12) & 0xF) : base;
        }
        if ((i & 0x0F8000F0) == 0x00800090) {
            String n = ((i & (1 << 22)) != 0 ? "S" : "U") + ((i & (1 << 21)) != 0 ? "MLAL" : "MULL") + ((i & (1 << 20)) != 0 ? "S" : "");
            return n + c + " " + r((i >>> 12) & 0xF) + ", " + r((i >>> 16) & 0xF) + ", " + r(i & 0xF) + ", " + r((i >>> 8) & 0xF);
        }
        if ((i & 0x0FB00FF0) == 0x01000090)
            return "SWP" + ((i & (1 << 22)) != 0 ? "B" : "") + c + " " + r((i >>> 12) & 0xF) + ", " + r(i & 0xF) + ", [" + r((i >>> 16) & 0xF) + "]";
        if ((i & 0x0E000090) == 0x00000090 && (i & 0x60) != 0) {
            boolean load = (i & (1 << 20)) != 0;
            int sh = (i >>> 5) & 3;
            String n = load ? (sh == 1 ? "LDRH" : sh == 2 ? "LDRSB" : "LDRSH") : "STRH";
            boolean immOff = (i & (1 << 22)) != 0;
            int off = ((i >>> 4) & 0xF0) | (i & 0xF);
            String o = immOff ? (off == 0 ? "" : ", #" + ((i & (1 << 23)) != 0 ? "" : "-") + off) : ", " + ((i & (1 << 23)) != 0 ? "" : "-") + r(i & 0xF);
            return n + c + " " + r((i >>> 12) & 0xF) + ", " + address(i, (i >>> 16) & 0xF, o);
        }
        if ((i & 0x0FBF0FFF) == 0x010F0000) return "MRS" + c + " " + r((i >>> 12) & 0xF) + ", " + ((i & (1 << 22)) != 0 ? "SPSR" : "CPSR");
        if ((i & 0x0FB0FFF0) == 0x0120F000 || (i & 0x0FB0F000) == 0x0320F000) {
            int f = (i >>> 16) & 0xF;
            String fields = ((f & 8) != 0 ? "f" : "") + ((f & 4) != 0 ? "s" : "") + ((f & 2) != 0 ? "x" : "") + ((f & 1) != 0 ? "c" : "");
            String src = (i & (1 << 25)) != 0 ? String.format("#0x%X", Integer.rotateRight(i & 0xFF, ((i >>> 8) & 0xF) * 2)) : r(i & 0xF);
            return "MSR" + c + " " + ((i & (1 << 22)) != 0 ? "SPSR_" : "CPSR_") + fields + ", " + src;
        }
        switch ((i >>> 25) & 7) {
            case 0, 1 -> {
                int op = (i >>> 21) & 0xF;
                String name = ArmCore.DP[op];
                boolean s = (i & (1 << 20)) != 0;
                String o2 = op2(i);
                int rd = (i >>> 12) & 0xF, rn = (i >>> 16) & 0xF;
                if (op >= 8 && op <= 11) return name + c + " " + r(rn) + ", " + o2;
                if (op == 13 || op == 15) return name + (s ? "S" : "") + c + " " + r(rd) + ", " + o2;
                return name + (s ? "S" : "") + c + " " + r(rd) + ", " + r(rn) + ", " + o2;
            }
            case 2, 3 -> {
                if ((i & 0x02000010) == 0x02000010) return String.format(".word 0x%08X   @ undefined", i);
                boolean load = (i & (1 << 20)) != 0, b = (i & (1 << 22)) != 0;
                int rn = (i >>> 16) & 0xF;
                String o;
                if ((i & (1 << 25)) == 0) {
                    int off = i & 0xFFF;
                    if (rn == 15 && (i & (1 << 24)) != 0) {
                        long target = address + 8 + ((i & (1 << 23)) != 0 ? off : -off);
                        return (load ? "LDR" : "STR") + (b ? "B" : "") + c + " " + r((i >>> 12) & 0xF) + String.format(", [PC, #%s%d]   @ 0x%08X",
                                (i & (1 << 23)) != 0 ? "" : "-", off, target);
                    }
                    o = off == 0 ? "" : ", #" + ((i & (1 << 23)) != 0 ? "" : "-") + off;
                } else o = ", " + ((i & (1 << 23)) != 0 ? "" : "-") + shifted(i);
                return (load ? "LDR" : "STR") + (b ? "B" : "") + c + " " + r((i >>> 12) & 0xF) + ", " + address(i, rn, o);
            }
            case 4 -> {
                boolean load = (i & (1 << 20)) != 0;
                String mode = ((i & (1 << 23)) != 0 ? "I" : "D") + ((i & (1 << 24)) != 0 ? "B" : "A");
                int rn = (i >>> 16) & 0xF;
                StringBuilder l = new StringBuilder();
                for (int k = 0; k < 16; k++) if ((i & (1 << k)) != 0) l.append(l.length() > 0 ? ", " : "").append(r(k));
                boolean wb = (i & (1 << 21)) != 0;
                if (rn == 13 && wb && ((load && mode.equals("IA")) || (!load && mode.equals("DB"))))
                    return (load ? "POP" : "PUSH") + c + " {" + l + "}";
                return (load ? "LDM" : "STM") + mode + c + " " + r(rn) + (wb ? "!" : "") + ", {" + l + "}" + ((i & (1 << 22)) != 0 ? "^" : "");
            }
            case 5 -> {
                long target = address + 8 + ((i << 8) >> 6);
                return ((i & (1 << 24)) != 0 ? "BL" : "B") + c + String.format(" 0x%08X", target & 0xFFFFFFFFL);
            }
            case 7 -> {
                if ((i & 0x0F000000) == 0x0F000000) return "SWI" + c + String.format(" #0x%X", i & 0xFFFFFF);
            }
            default -> { }
        }
        return String.format(".word 0x%08X", i);
    }

    private static String address(int i, int rn, String off) {
        boolean pre = (i & (1 << 24)) != 0, wb = (i & (1 << 21)) != 0;
        return pre ? "[" + r(rn) + off + "]" + (wb ? "!" : "") : "[" + r(rn) + "]" + off;
    }

    private static String op2(int i) {
        if ((i & (1 << 25)) != 0) {
            int v = Integer.rotateRight(i & 0xFF, ((i >>> 8) & 0xF) * 2);
            return v >= 0 && v < 256 ? "#" + v : String.format("#0x%X", v);
        }
        return shifted(i);
    }

    private static String shifted(int i) {
        int rm = i & 0xF, type = (i >>> 5) & 3;
        if ((i & 0x10) != 0) return r(rm) + ", " + SHIFT[type] + " " + r((i >>> 8) & 0xF);
        int amt = (i >>> 7) & 0x1F;
        if (amt == 0 && type == 0) return r(rm);
        if (amt == 0 && type == 3) return r(rm) + ", RRX";
        if (amt == 0) amt = 32;
        return r(rm) + ", " + SHIFT[type] + " #" + amt;
    }
}
