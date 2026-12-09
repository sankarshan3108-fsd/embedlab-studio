package com.embedlab.isa.rv32;

import com.embedlab.isa.asm.AsmResult;
import com.embedlab.isa.asm.Expr;

import java.io.ByteArrayOutputStream;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Two-pass RV32I assembler (GNU-style syntax): labels, .text/.data, .word/.half/.byte/.string/.ascii/.space/.align,
 * .equ, all RV32I instructions, Zicsr (csrrw… and csrr/csrw), mret/wfi and the usual pseudo-instructions
 * (li, la, mv, not, neg, seqz, snez, j, jr, call, tail, ret, nop, beqz/bnez/blez/bgez/bltz/bgtz, bgt/ble/bgtu/bleu).
 * Code starts at {@link #TEXT_BASE}, data at {@link #DATA_BASE}.
 */
public final class Rv32Asm {

    public static final long TEXT_BASE = 0x0000_0000L, DATA_BASE = 0x0001_0000L;

    private record Line(int no, List<String> labels, String op, List<String> args, String text) {}

    private final AsmResult r;
    private final Map<String, Long> symbols = new HashMap<>();
    private final Map<Integer, Integer> sizes = new HashMap<>();       // pass-1 size decision per line (li)
    private final byte[] mem = new byte[(int) DATA_BASE * 2];
    private long textEnd, dataEnd;

    private Rv32Asm(String file) { r = new AsmResult(file); }

    public static AsmResult assemble(String file, String source) {
        Rv32Asm a = new Rv32Asm(file);
        a.run(source);
        return a.r;
    }

    // ------------------------------------------------------------------ parsing

    private static String stripComment(String s) {
        boolean q = false;
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '"' && (i == 0 || s.charAt(i - 1) != '\\')) q = !q;
            if (q) continue;
            if (c == '#' || c == ';' || (c == '/' && i + 1 < s.length() && s.charAt(i + 1) == '/')) return s.substring(0, i);
        }
        return s;
    }

    private static List<String> split(String s) {
        List<String> out = new ArrayList<>();
        boolean q = false;
        int depth = 0;
        StringBuilder cur = new StringBuilder();
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '"' && (i == 0 || s.charAt(i - 1) != '\\')) q = !q;
            if (!q && c == '(') depth++;
            if (!q && c == ')') depth--;
            if (!q && depth == 0 && c == ',') { out.add(cur.toString().trim()); cur.setLength(0); continue; }
            cur.append(c);
        }
        if (!cur.toString().isBlank()) out.add(cur.toString().trim());
        return out;
    }

    private List<Line> parse(String src) {
        List<Line> out = new ArrayList<>();
        String[] raw = src.split("\r?\n", -1);
        for (int n = 0; n < raw.length; n++) {
            String s = stripComment(raw[n]).trim();
            List<String> labels = new ArrayList<>();
            while (true) {
                int c = s.indexOf(':');
                if (c <= 0 || !s.substring(0, c).trim().matches("[A-Za-z_.$][A-Za-z0-9_.$]*")) break;
                labels.add(s.substring(0, c).trim());
                s = s.substring(c + 1).trim();
            }
            if (s.isEmpty()) { out.add(new Line(n + 1, labels, null, List.of(), raw[n])); continue; }
            String[] p = s.split("\\s+", 2);
            out.add(new Line(n + 1, labels, p[0].toLowerCase(Locale.ROOT), p.length > 1 ? split(p[1]) : List.of(), raw[n]));
        }
        return out;
    }

    // ------------------------------------------------------------------ helpers

    private long eval(String e, long here) { return Expr.eval(e, k -> symbols.get(k), here); }

    private int reg(Line l, String s) {
        int x = Rv32Isa.reg(s);
        if (x < 0) throw new Expr.Bad("'" + s + "' is not a register (use x0–x31 or names like t0, a0, sp, ra)");
        return x;
    }

    /** "imm(reg)" or "(reg)". */
    private int[] mem(Line l, String s, long pc) {
        int open = s.lastIndexOf('('), close = s.lastIndexOf(')');
        if (open < 0 || close < open) throw new Expr.Bad("'" + s + "' should look like 8(sp) — offset(register)");
        String off = s.substring(0, open).trim();
        int base = reg(l, s.substring(open + 1, close));
        long imm = off.isEmpty() ? 0 : eval(off, pc);
        return new int[]{(int) imm, base};
    }

    private void need(Line l, int n, String form) {
        if (l.args.size() != n) throw new Expr.Bad(l.op + " needs " + n + " operand" + (n == 1 ? "" : "s") + ": " + form);
    }

    private static boolean fits12(long v) { return v >= -2048 && v <= 2047; }

    private void check12(Line l, long v, String what) {
        if (!fits12(v)) throw new Expr.Bad(what + " " + v + " does not fit in 12 bits (−2048…2047). Use li with a register, or lui + addi.");
    }

    private static final Map<String, int[]> RTYPE = Map.of("add", new int[]{0, 0}, "sub", new int[]{0x20, 0}, "sll", new int[]{0, 1},
            "slt", new int[]{0, 2}, "sltu", new int[]{0, 3}, "xor", new int[]{0, 4}, "srl", new int[]{0, 5}, "sra", new int[]{0x20, 5},
            "or", new int[]{0, 6}, "and", new int[]{0, 7});
    private static final Map<String, Integer> ITYPE = Map.of("addi", 0, "slti", 2, "sltiu", 3, "xori", 4, "ori", 6, "andi", 7);
    private static final Map<String, Integer> LOADS = Map.of("lb", 0, "lh", 1, "lw", 2, "lbu", 4, "lhu", 5);
    private static final Map<String, Integer> STORES = Map.of("sb", 0, "sh", 1, "sw", 2);
    private static final Map<String, Integer> BRANCH = Map.of("beq", 0, "bne", 1, "blt", 4, "bge", 5, "bltu", 6, "bgeu", 7);
    private static final Map<String, Integer> CSRF = Map.of("csrrw", 1, "csrrs", 2, "csrrc", 3, "csrrwi", 5, "csrrsi", 6, "csrrci", 7);
    private static final List<String> PSEUDO = List.of("nop", "li", "la", "mv", "not", "neg", "seqz", "snez", "sltz", "sgtz", "j", "jr",
            "ret", "call", "tail", "beqz", "bnez", "blez", "bgez", "bltz", "bgtz", "bgt", "ble", "bgtu", "bleu", "csrr", "csrw", "csrs",
            "csrc", "csrwi", "csrsi", "csrci", "ecall", "ebreak", "mret", "wfi", "fence", "lui", "auipc", "jal", "jalr", "slli", "srli", "srai");

    private static boolean known(String op) {
        return RTYPE.containsKey(op) || ITYPE.containsKey(op) || LOADS.containsKey(op) || STORES.containsKey(op) || BRANCH.containsKey(op)
                || CSRF.containsKey(op) || PSEUDO.contains(op);
    }

    private int csr(String s, long pc) {
        Integer n = Rv32Isa.CSR.get(s.trim().toLowerCase(Locale.ROOT));
        return n != null ? n : (int) eval(s, pc) & 0xFFF;
    }

    /** Size of an instruction line in bytes (pass 1). */
    private int size(Line l, long pc) {
        if (l.op.equals("la")) return 8;
        if (l.op.equals("li") && l.args.size() == 2) {
            try { return fits12(eval(l.args.get(1), pc)) ? 4 : 8; }
            catch (RuntimeException e) { return 8; }
        }
        return 4;
    }

    /** Encode one instruction line into words. */
    private List<Integer> encode(Line l, long pc) {
        String op = l.op;
        List<String> a = l.args;
        List<Integer> w = new ArrayList<>();
        if (RTYPE.containsKey(op)) {
            need(l, 3, op + " rd, rs1, rs2");
            int[] f = RTYPE.get(op);
            w.add(Rv32Isa.r(f[0], reg(l, a.get(2)), reg(l, a.get(1)), f[1], reg(l, a.get(0)), 0x33));
        } else if (ITYPE.containsKey(op)) {
            need(l, 3, op + " rd, rs1, imm");
            if (Rv32Isa.reg(a.get(2)) >= 0) throw new Expr.Bad(op + " takes a number as its third operand; for a register use "
                    + op.substring(0, op.length() - 1));
            long imm = eval(a.get(2), pc);
            if ((op.equals("andi") || op.equals("ori") || op.equals("xori")) && imm >= 2048 && imm <= 4095) imm -= 4096;
            check12(l, imm, "immediate");
            w.add(Rv32Isa.i((int) imm, reg(l, a.get(1)), ITYPE.get(op), reg(l, a.get(0)), 0x13));
        } else if (op.equals("slli") || op.equals("srli") || op.equals("srai")) {
            need(l, 3, op + " rd, rs1, shamt");
            long sh = eval(a.get(2), pc);
            if (sh < 0 || sh > 31) throw new Expr.Bad("shift amount must be 0–31");
            int f3 = op.equals("slli") ? 1 : 5, imm = (int) sh | (op.equals("srai") ? 0x400 : 0);
            w.add(Rv32Isa.i(imm, reg(l, a.get(1)), f3, reg(l, a.get(0)), 0x13));
        } else if (LOADS.containsKey(op)) {
            need(l, 2, op + " rd, offset(rs1)");
            int[] m = mem(l, a.get(1), pc);
            check12(l, m[0], "offset");
            w.add(Rv32Isa.i(m[0], m[1], LOADS.get(op), reg(l, a.get(0)), 0x03));
        } else if (STORES.containsKey(op)) {
            need(l, 2, op + " rs2, offset(rs1)");
            int[] m = mem(l, a.get(1), pc);
            check12(l, m[0], "offset");
            w.add(Rv32Isa.s(m[0], reg(l, a.get(0)), m[1], STORES.get(op), 0x23));
        } else if (BRANCH.containsKey(op)) {
            need(l, 3, op + " rs1, rs2, label");
            w.add(branch(l, BRANCH.get(op), reg(l, a.get(0)), reg(l, a.get(1)), a.get(2), pc));
        } else if (CSRF.containsKey(op)) {
            need(l, 3, op + " rd, csr, rs1");
            int f3 = CSRF.get(op);
            int src = f3 >= 5 ? (int) eval(a.get(2), pc) & 31 : reg(l, a.get(2));
            w.add(Rv32Isa.i(csr(a.get(1), pc), src, f3, reg(l, a.get(0)), 0x73));
        } else {
            switch (op) {
                case "nop" -> w.add(0x13);
                case "ecall" -> w.add(0x73);
                case "ebreak" -> w.add(0x00100073);
                case "mret" -> w.add(0x30200073);
                case "wfi" -> w.add(0x10500073);
                case "fence" -> w.add(0x0FF0000F);
                case "lui", "auipc" -> {
                    need(l, 2, op + " rd, imm20");
                    long v = eval(a.get(1), pc);
                    if (v < -524288 || v > 0xFFFFF) throw new Expr.Bad("upper immediate must fit in 20 bits (0–0xFFFFF)");
                    w.add(Rv32Isa.u((int) v, reg(l, a.get(0)), op.equals("lui") ? 0x37 : 0x17));
                }
                case "jal" -> {
                    if (a.size() == 1) w.add(jal(1, a.get(0), pc));
                    else { need(l, 2, "jal rd, label"); w.add(jal(reg(l, a.get(0)), a.get(1), pc)); }
                }
                case "jalr" -> {
                    if (a.size() == 1) w.add(Rv32Isa.i(0, reg(l, a.get(0)), 0, 1, 0x67));
                    else if (a.size() == 2) { int[] m = mem(l, a.get(1), pc); check12(l, m[0], "offset"); w.add(Rv32Isa.i(m[0], m[1], 0, reg(l, a.get(0)), 0x67)); }
                    else { long off = eval(a.get(2), pc); check12(l, off, "offset"); w.add(Rv32Isa.i((int) off, reg(l, a.get(1)), 0, reg(l, a.get(0)), 0x67)); }
                }
                case "li" -> {
                    need(l, 2, "li rd, value");
                    int rd = reg(l, a.get(0));
                    long v = eval(a.get(1), pc);
                    if (v < -2147483648L || v > 0xFFFFFFFFL) throw new Expr.Bad("li value does not fit in 32 bits");
                    if (sizes.getOrDefault(l.no, 8) == 4) w.add(Rv32Isa.i((int) v, 0, 0, rd, 0x13));
                    else {
                        int hi = (int) (((v + 0x800) >> 12) & 0xFFFFF), lo = (int) (((v & 0xFFF) << 52) >> 52);
                        w.add(Rv32Isa.u(hi, rd, 0x37));
                        w.add(Rv32Isa.i(lo, rd, 0, rd, 0x13));
                    }
                }
                case "la" -> {
                    need(l, 2, "la rd, label");
                    int rd = reg(l, a.get(0));
                    long d = eval(a.get(1), pc) - pc;
                    w.add(Rv32Isa.u((int) (((d + 0x800) >> 12) & 0xFFFFF), rd, 0x17));
                    w.add(Rv32Isa.i((int) (((d & 0xFFF) << 52) >> 52), rd, 0, rd, 0x13));
                }
                case "mv" -> { need(l, 2, "mv rd, rs"); w.add(Rv32Isa.i(0, reg(l, a.get(1)), 0, reg(l, a.get(0)), 0x13)); }
                case "not" -> { need(l, 2, "not rd, rs"); w.add(Rv32Isa.i(-1, reg(l, a.get(1)), 4, reg(l, a.get(0)), 0x13)); }
                case "neg" -> { need(l, 2, "neg rd, rs"); w.add(Rv32Isa.r(0x20, reg(l, a.get(1)), 0, 0, reg(l, a.get(0)), 0x33)); }
                case "seqz" -> { need(l, 2, "seqz rd, rs"); w.add(Rv32Isa.i(1, reg(l, a.get(1)), 3, reg(l, a.get(0)), 0x13)); }
                case "snez" -> { need(l, 2, "snez rd, rs"); w.add(Rv32Isa.r(0, reg(l, a.get(1)), 0, 3, reg(l, a.get(0)), 0x33)); }
                case "sltz" -> { need(l, 2, "sltz rd, rs"); w.add(Rv32Isa.r(0, 0, reg(l, a.get(1)), 2, reg(l, a.get(0)), 0x33)); }
                case "sgtz" -> { need(l, 2, "sgtz rd, rs"); w.add(Rv32Isa.r(0, reg(l, a.get(1)), 0, 2, reg(l, a.get(0)), 0x33)); }
                case "j" -> { need(l, 1, "j label"); w.add(jal(0, a.get(0), pc)); }
                case "call" -> { need(l, 1, "call label"); w.add(jal(1, a.get(0), pc)); }
                case "tail" -> { need(l, 1, "tail label"); w.add(jal(0, a.get(0), pc)); }
                case "jr" -> { need(l, 1, "jr rs"); w.add(Rv32Isa.i(0, reg(l, a.get(0)), 0, 0, 0x67)); }
                case "ret" -> w.add(Rv32Isa.i(0, 1, 0, 0, 0x67));
                case "beqz" -> { need(l, 2, "beqz rs, label"); w.add(branch(l, 0, reg(l, a.get(0)), 0, a.get(1), pc)); }
                case "bnez" -> { need(l, 2, "bnez rs, label"); w.add(branch(l, 1, reg(l, a.get(0)), 0, a.get(1), pc)); }
                case "bltz" -> { need(l, 2, "bltz rs, label"); w.add(branch(l, 4, reg(l, a.get(0)), 0, a.get(1), pc)); }
                case "bgez" -> { need(l, 2, "bgez rs, label"); w.add(branch(l, 5, reg(l, a.get(0)), 0, a.get(1), pc)); }
                case "blez" -> { need(l, 2, "blez rs, label"); w.add(branch(l, 5, 0, reg(l, a.get(0)), a.get(1), pc)); }
                case "bgtz" -> { need(l, 2, "bgtz rs, label"); w.add(branch(l, 4, 0, reg(l, a.get(0)), a.get(1), pc)); }
                case "bgt" -> { need(l, 3, "bgt rs, rt, label"); w.add(branch(l, 4, reg(l, a.get(1)), reg(l, a.get(0)), a.get(2), pc)); }
                case "ble" -> { need(l, 3, "ble rs, rt, label"); w.add(branch(l, 5, reg(l, a.get(1)), reg(l, a.get(0)), a.get(2), pc)); }
                case "bgtu" -> { need(l, 3, "bgtu rs, rt, label"); w.add(branch(l, 6, reg(l, a.get(1)), reg(l, a.get(0)), a.get(2), pc)); }
                case "bleu" -> { need(l, 3, "bleu rs, rt, label"); w.add(branch(l, 7, reg(l, a.get(1)), reg(l, a.get(0)), a.get(2), pc)); }
                case "csrr" -> { need(l, 2, "csrr rd, csr"); w.add(Rv32Isa.i(csr(a.get(1), pc), 0, 2, reg(l, a.get(0)), 0x73)); }
                case "csrw" -> { need(l, 2, "csrw csr, rs"); w.add(Rv32Isa.i(csr(a.get(0), pc), reg(l, a.get(1)), 1, 0, 0x73)); }
                case "csrs" -> { need(l, 2, "csrs csr, rs"); w.add(Rv32Isa.i(csr(a.get(0), pc), reg(l, a.get(1)), 2, 0, 0x73)); }
                case "csrc" -> { need(l, 2, "csrc csr, rs"); w.add(Rv32Isa.i(csr(a.get(0), pc), reg(l, a.get(1)), 3, 0, 0x73)); }
                case "csrwi" -> { need(l, 2, "csrwi csr, imm5"); w.add(Rv32Isa.i(csr(a.get(0), pc), (int) eval(a.get(1), pc) & 31, 5, 0, 0x73)); }
                case "csrsi" -> { need(l, 2, "csrsi csr, imm5"); w.add(Rv32Isa.i(csr(a.get(0), pc), (int) eval(a.get(1), pc) & 31, 6, 0, 0x73)); }
                case "csrci" -> { need(l, 2, "csrci csr, imm5"); w.add(Rv32Isa.i(csr(a.get(0), pc), (int) eval(a.get(1), pc) & 31, 7, 0, 0x73)); }
                default -> throw new IllegalStateException(op);
            }
        }
        return w;
    }

    private int branch(Line l, int f3, int rs1, int rs2, String target, long pc) {
        long d = eval(target, pc) - pc;
        if (d < -4096 || d > 4094) throw new Expr.Bad("branch target " + target + " is too far (" + d + " bytes; limit ±4 KB)."
                + " Branch over a  j  instruction instead.");
        if ((d & 1) != 0) throw new Expr.Bad("branch target must be at an even address");
        return Rv32Isa.b((int) d, rs2, rs1, f3);
    }

    private int jal(int rd, String target, long pc) {
        long d = eval(target, pc) - pc;
        if (d < -(1 << 20) || d >= (1 << 20)) throw new Expr.Bad("jump target is more than 1 MB away");
        return Rv32Isa.j((int) d, rd);
    }

    // ------------------------------------------------------------------ data directives

    private static String unescape(String s) {
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '\\' && i + 1 < s.length()) {
                char e = s.charAt(++i);
                b.append(switch (e) { case 'n' -> '\n'; case 't' -> '\t'; case 'r' -> '\r'; case '0' -> '\0'; default -> e; });
            } else b.append(c);
        }
        return b.toString();
    }

    private byte[] data(Line l, long pc, boolean pass2) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        switch (l.op) {
            case ".word", ".half", ".byte" -> {
                int w = l.op.equals(".word") ? 4 : l.op.equals(".half") ? 2 : 1;
                for (String item : l.args) {
                    long v = pass2 ? eval(item, pc + out.size()) : 0;
                    for (int i = 0; i < w; i++) out.write((int) (v >> (8 * i)) & 0xFF);   // little-endian
                }
            }
            case ".string", ".asciz", ".ascii" -> {
                for (String item : l.args) {
                    if (!item.startsWith("\"") || !item.endsWith("\"") || item.length() < 2) throw new Expr.Bad(l.op + " needs a \"quoted string\"");
                    for (char c : unescape(item.substring(1, item.length() - 1)).toCharArray()) out.write(c);
                    if (!l.op.equals(".ascii")) out.write(0);
                }
            }
            case ".space", ".zero" -> { long n = eval(l.args.get(0), pc); for (long i = 0; i < n; i++) out.write(0); }
            case ".align", ".balign", ".p2align" -> {
                long n = eval(l.args.get(0), pc);
                long al = l.op.equals(".balign") ? n : 1L << n;
                while ((pc + out.size()) % al != 0) out.write(0);
            }
            default -> { }
        }
        return out.toByteArray();
    }

    private static boolean isData(String op) {
        return List.of(".word", ".half", ".byte", ".string", ".asciz", ".ascii", ".space", ".zero", ".align", ".balign", ".p2align").contains(op);
    }

    // ------------------------------------------------------------------ passes

    private void run(String src) {
        List<Line> lines = parse(src);
        for (int pass = 1; pass <= 2; pass++) {
            long text = TEXT_BASE, dataPc = DATA_BASE;
            boolean inData = false;
            for (Line l : lines) {
                boolean lineInData = inData;
                // .word and .half are aligned to their size automatically (as in RARS), labels on the line included
                if (".word".equals(l.op) || ".half".equals(l.op)) {
                    int al = l.op.equals(".word") ? 4 : 2;
                    if (inData) dataPc = (dataPc + al - 1) / al * al; else text = (text + al - 1) / al * al;
                }
                long pc = inData ? dataPc : text;
                if (pass == 1) for (String lab : l.labels) {
                    if (symbols.containsKey(lab)) r.error(l.no, "label '" + lab + "' is defined twice", "Rename one of them.");
                    symbols.put(lab, pc);
                }
                if (l.op == null) { if (pass == 2) r.listing.add(new AsmResult.ListingLine(l.no, pc, new byte[0], l.text)); continue; }
                byte[] bytes = new byte[0];
                try {
                    switch (l.op) {
                        case ".text" -> inData = false;
                        case ".data", ".bss", ".rodata" -> inData = true;
                        case ".section" -> inData = !l.args.isEmpty() && !l.args.get(0).startsWith(".text");
                        case ".globl", ".global", ".type", ".size", ".option", ".file", ".local", ".attribute" -> { }
                        case ".equ", ".set" -> {
                            if (l.args.size() != 2) throw new Expr.Bad(".equ needs a name and a value: .equ LED, 0x40000004");
                            try { symbols.put(l.args.get(0), eval(l.args.get(1), pc)); }
                            catch (Expr.Undefined u) { if (pass == 2) throw u; }
                        }
                        default -> {
                            if (isData(l.op)) {
                                bytes = data(l, pc, pass == 2);
                            } else if (l.op.startsWith(".")) {
                                if (pass == 2) r.warning(l.no, "directive " + l.op + " is ignored", null);
                            } else if (!known(l.op)) {
                                if (pass == 2) r.error(l.no, "unknown instruction '" + l.op + "'", hint(l.op));
                            } else if (pass == 1) {
                                int n = size(l, pc);
                                sizes.put(l.no, n);
                                bytes = new byte[n];
                            } else {
                                if (inData) r.warning(l.no, "instruction placed in the .data section", "Put code after .text.");
                                List<Integer> words = encode(l, pc);
                                bytes = new byte[words.size() * 4];
                                for (int k = 0; k < words.size(); k++) {
                                    int wv = words.get(k);
                                    for (int b = 0; b < 4; b++) bytes[k * 4 + b] = (byte) (wv >> (8 * b));
                                    r.addressToLine.put(pc + 4L * k, l.no);
                                }
                                r.lineToAddress.put(l.no, pc);
                                if ((pc & 3) != 0) r.error(l.no, "instruction at a misaligned address", "Add .align 2 before code.");
                            }
                        }
                    }
                } catch (Expr.Undefined u) {
                    if (pass == 2) r.error(l.no, "unknown symbol '" + u.symbol + "'", "Define it as a label (name:) or with .equ, or check the spelling.");
                    else if (!l.op.startsWith(".")) bytes = new byte[size(l, pc)];
                } catch (Expr.Bad b) {
                    if (pass == 2) r.error(l.no, b.getMessage(), null);
                } catch (IndexOutOfBoundsException e) {
                    if (pass == 2) r.error(l.no, "missing operand for " + l.op, null);
                }
                if (pass == 2) {
                    for (int k = 0; k < bytes.length; k++) {
                        long ad = pc + k;
                        if (ad < 0 || ad >= mem.length) { r.error(l.no, "program too large", null); break; }
                        mem[(int) ad] = bytes[k];
                    }
                    r.listing.add(new AsmResult.ListingLine(l.no, pc, bytes, l.text));
                }
                if (lineInData) dataPc += bytes.length;
                else text += bytes.length;
            }
            textEnd = text;
            dataEnd = dataPc;
        }
        r.symbols.putAll(symbols);
        r.base = 0;
        int end = (int) (dataEnd > DATA_BASE ? dataEnd : textEnd);
        r.image = java.util.Arrays.copyOf(mem, end);
        r.codeSize = (int) (textEnd - TEXT_BASE);
        Long start = symbols.containsKey("_start") ? symbols.get("_start") : symbols.get("main");
        r.entry = start == null ? TEXT_BASE : start;
        if (textEnd == TEXT_BASE && r.ok()) r.warning(1, "the program has no instructions", "Write code under .text, e.g.  li a0, 1");
    }

    private static String hint(String op) {
        String best = null;
        int bestD = 3;
        List<String> all = new ArrayList<>(PSEUDO);
        all.addAll(RTYPE.keySet()); all.addAll(ITYPE.keySet()); all.addAll(LOADS.keySet()); all.addAll(STORES.keySet()); all.addAll(BRANCH.keySet());
        for (String k : all) {
            int d = lev(op, k);
            if (d < bestD) { bestD = d; best = k; }
        }
        if (op.equals("mul") || op.equals("div") || op.equals("rem")) return "RV32I has no multiply/divide (that is the M extension). Use shifts and adds, or a loop.";
        return best != null ? "Did you mean " + best + "?" : "See the RV32I instruction list.";
    }

    private static int lev(String a, String b) {
        int[][] d = new int[a.length() + 1][b.length() + 1];
        for (int i = 0; i <= a.length(); i++) d[i][0] = i;
        for (int j = 0; j <= b.length(); j++) d[0][j] = j;
        for (int i = 1; i <= a.length(); i++)
            for (int j = 1; j <= b.length(); j++)
                d[i][j] = Math.min(Math.min(d[i - 1][j] + 1, d[i][j - 1] + 1), d[i - 1][j - 1] + (a.charAt(i - 1) == b.charAt(j - 1) ? 0 : 1));
        return d[a.length()][b.length()];
    }
}
