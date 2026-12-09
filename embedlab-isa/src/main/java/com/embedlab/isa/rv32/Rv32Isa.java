package com.embedlab.isa.rv32;

import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;

/** RV32I encodings, register names, CSR names and a disassembler. */
public final class Rv32Isa {
    private Rv32Isa() {}

    public static final String[] ABI = {"zero", "ra", "sp", "gp", "tp", "t0", "t1", "t2", "s0", "s1", "a0", "a1", "a2", "a3", "a4", "a5",
            "a6", "a7", "s2", "s3", "s4", "s5", "s6", "s7", "s8", "s9", "s10", "s11", "t3", "t4", "t5", "t6"};

    public static final Map<String, Integer> CSR = new LinkedHashMap<>();
    static {
        CSR.put("mstatus", 0x300); CSR.put("mie", 0x304); CSR.put("mtvec", 0x305); CSR.put("mscratch", 0x340);
        CSR.put("mepc", 0x341); CSR.put("mcause", 0x342); CSR.put("mip", 0x344);
        CSR.put("mcycle", 0xB00); CSR.put("minstret", 0xB02); CSR.put("cycle", 0xC00); CSR.put("instret", 0xC02);
        CSR.put("mhartid", 0xF14);
    }

    /** Register number of "x5", "t0", "fp"..., or -1. */
    public static int reg(String s) {
        String t = s.trim().toLowerCase(Locale.ROOT);
        if (t.equals("fp")) return 8;
        if (t.matches("x([0-9]|[12][0-9]|3[01])")) return Integer.parseInt(t.substring(1));
        for (int i = 0; i < 32; i++) if (ABI[i].equals(t)) return i;
        return -1;
    }

    public static String csrName(int n) {
        for (var e : CSR.entrySet()) if (e.getValue() == n) return e.getKey();
        return String.format("0x%03x", n);
    }

    // ------------------------------------------------------------------ encoders

    public static int r(int f7, int rs2, int rs1, int f3, int rd, int op) { return f7 << 25 | rs2 << 20 | rs1 << 15 | f3 << 12 | rd << 7 | op; }
    public static int i(int imm, int rs1, int f3, int rd, int op) { return (imm & 0xFFF) << 20 | rs1 << 15 | f3 << 12 | rd << 7 | op; }
    public static int s(int imm, int rs2, int rs1, int f3, int op) {
        return ((imm >> 5) & 0x7F) << 25 | rs2 << 20 | rs1 << 15 | f3 << 12 | (imm & 0x1F) << 7 | op;
    }
    public static int b(int imm, int rs2, int rs1, int f3) {
        return ((imm >> 12) & 1) << 31 | ((imm >> 5) & 0x3F) << 25 | rs2 << 20 | rs1 << 15 | f3 << 12 | ((imm >> 1) & 0xF) << 8
                | ((imm >> 11) & 1) << 7 | 0x63;
    }
    public static int u(int imm20, int rd, int op) { return (imm20 & 0xFFFFF) << 12 | rd << 7 | op; }
    public static int j(int imm, int rd) {
        return ((imm >> 20) & 1) << 31 | ((imm >> 1) & 0x3FF) << 21 | ((imm >> 11) & 1) << 20 | ((imm >> 12) & 0xFF) << 12 | rd << 7 | 0x6F;
    }

    // ------------------------------------------------------------------ decoding helpers

    public static int rd(int w) { return (w >> 7) & 31; }
    public static int rs1(int w) { return (w >> 15) & 31; }
    public static int rs2(int w) { return (w >> 20) & 31; }
    public static int f3(int w) { return (w >> 12) & 7; }
    public static int f7(int w) { return w >>> 25; }
    public static int immI(int w) { return w >> 20; }
    public static int immS(int w) { return (w >> 25) << 5 | (w >> 7) & 0x1F; }
    public static int immB(int w) { return (w >> 31) << 12 | ((w >> 7) & 1) << 11 | ((w >> 25) & 0x3F) << 5 | ((w >> 8) & 0xF) << 1; }
    public static int immU(int w) { return w & 0xFFFFF000; }
    public static int immJ(int w) { return (w >> 31) << 20 | ((w >> 12) & 0xFF) << 12 | ((w >> 20) & 1) << 11 | ((w >> 21) & 0x3FF) << 1; }

    /** Mnemonic and class of an instruction word ({@code null} mnemonic = illegal). */
    public static String[] classify(int w) {
        int op = w & 0x7F, f3 = f3(w), f7 = f7(w);
        return switch (op) {
            case 0x37 -> new String[]{"lui", "ALU"};
            case 0x17 -> new String[]{"auipc", "ALU"};
            case 0x6F -> new String[]{"jal", "Jump"};
            case 0x67 -> new String[]{f3 == 0 ? "jalr" : null, "Jump"};
            case 0x63 -> new String[]{new String[]{"beq", "bne", null, null, "blt", "bge", "bltu", "bgeu"}[f3], "Branch"};
            case 0x03 -> new String[]{new String[]{"lb", "lh", "lw", null, "lbu", "lhu", null, null}[f3], "Load"};
            case 0x23 -> new String[]{new String[]{"sb", "sh", "sw", null, null, null, null, null}[f3], "Store"};
            case 0x13 -> new String[]{switch (f3) {
                case 0 -> "addi"; case 2 -> "slti"; case 3 -> "sltiu"; case 4 -> "xori"; case 6 -> "ori"; case 7 -> "andi";
                case 1 -> f7 == 0 ? "slli" : null;
                default -> f7 == 0 ? "srli" : f7 == 0x20 ? "srai" : null;
            }, "ALU"};
            case 0x33 -> new String[]{f7 == 0 ? new String[]{"add", "sll", "slt", "sltu", "xor", "srl", "or", "and"}[f3]
                    : f7 == 0x20 && (f3 == 0 || f3 == 5) ? (f3 == 0 ? "sub" : "sra") : null, "ALU"};
            case 0x0F -> new String[]{"fence", "System"};
            case 0x73 -> new String[]{switch (f3) {
                case 0 -> w == 0x00000073 ? "ecall" : w == 0x00100073 ? "ebreak" : w == 0x30200073 ? "mret" : w == 0x10500073 ? "wfi" : null;
                case 1 -> "csrrw"; case 2 -> "csrrs"; case 3 -> "csrrc"; case 5 -> "csrrwi"; case 6 -> "csrrsi"; case 7 -> "csrrci";
                default -> null;
            }, "System"};
            default -> new String[]{null, "Illegal"};
        };
    }

    private static String x(int r) { return ABI[r]; }

    /** Disassemble one word at {@code pc} (targets shown as absolute addresses). */
    public static String disassemble(int w, long pc) {
        String m = classify(w)[0];
        if (m == null) return String.format(".word 0x%08x  # illegal", w);
        int op = w & 0x7F;
        return switch (op) {
            case 0x37, 0x17 -> String.format("%s %s, 0x%x", m, x(rd(w)), immU(w) >>> 12);
            case 0x6F -> rd(w) == 0 ? String.format("j 0x%x", pc + immJ(w)) : String.format("jal %s, 0x%x", x(rd(w)), pc + immJ(w));
            case 0x67 -> rd(w) == 0 && rs1(w) == 1 && immI(w) == 0 ? "ret" : String.format("jalr %s, %d(%s)", x(rd(w)), immI(w), x(rs1(w)));
            case 0x63 -> String.format("%s %s, %s, 0x%x", m, x(rs1(w)), x(rs2(w)), pc + immB(w));
            case 0x03 -> String.format("%s %s, %d(%s)", m, x(rd(w)), immI(w), x(rs1(w)));
            case 0x23 -> String.format("%s %s, %d(%s)", m, x(rs2(w)), immS(w), x(rs1(w)));
            case 0x13 -> {
                if (w == 0x00000013) yield "nop";
                if (m.equals("addi") && rs1(w) == 0) yield String.format("li %s, %d", x(rd(w)), immI(w));
                if (m.equals("addi") && immI(w) == 0) yield String.format("mv %s, %s", x(rd(w)), x(rs1(w)));
                yield m.startsWith("sl") && !m.startsWith("slt") || m.startsWith("sr")
                        ? String.format("%s %s, %s, %d", m, x(rd(w)), x(rs1(w)), rs2(w))
                        : String.format("%s %s, %s, %d", m, x(rd(w)), x(rs1(w)), immI(w));
            }
            case 0x33 -> String.format("%s %s, %s, %s", m, x(rd(w)), x(rs1(w)), x(rs2(w)));
            case 0x73 -> m.startsWith("csr") ? m.endsWith("i")
                    ? String.format("%s %s, %s, %d", m, x(rd(w)), csrName(w >>> 20), rs1(w))
                    : String.format("%s %s, %s, %s", m, x(rd(w)), csrName(w >>> 20), x(rs1(w))) : m;
            default -> m;
        };
    }
}
