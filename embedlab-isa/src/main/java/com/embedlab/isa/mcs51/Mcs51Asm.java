package com.embedlab.isa.mcs51;

import com.embedlab.isa.asm.AsmResult;
import com.embedlab.isa.asm.Expr;

import java.io.ByteArrayOutputStream;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Two-pass 8051 assembler (Intel/Keil A51 style): labels, ORG, DB, DW, DS, EQU, SET, DATA, IDATA, XDATA, BIT, CODE,
 * END; generic JMP/CALL (assembled as LJMP/LCALL); predefined SFR and bit names; bit addresses like P1.0, ACC.7 or
 * 20H.3. Errors carry the line number and a hint.
 */
public final class Mcs51Asm {

    public static final int CODE_SIZE = 0x10000;

    private record Line(int no, String label, String mnemonic, List<String> operands, String text) {}

    private final AsmResult r;
    private final Map<String, Long> symbols = new HashMap<>();
    private final byte[] code = new byte[CODE_SIZE];
    private final boolean[] used = new boolean[CODE_SIZE];
    private int maxAddr = -1;

    private Mcs51Asm(String file) { r = new AsmResult(file); }

    public static AsmResult assemble(String file, String source) {
        Mcs51Asm a = new Mcs51Asm(file);
        a.run(source);
        return a.r;
    }

    // ------------------------------------------------------------------ parsing

    static String stripComment(String s) {
        boolean q = false;
        char quote = 0;
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (q) { if (c == quote) q = false; }
            else if (c == '\'' || c == '"') { q = true; quote = c; }
            else if (c == ';') return s.substring(0, i);
        }
        return s;
    }

    static List<String> splitOperands(String s) {
        List<String> out = new ArrayList<>();
        int depth = 0;
        boolean q = false;
        char quote = 0;
        StringBuilder cur = new StringBuilder();
        for (char c : s.toCharArray()) {
            if (q) { cur.append(c); if (c == quote) q = false; continue; }
            if (c == '\'' || c == '"') { q = true; quote = c; cur.append(c); continue; }
            if (c == '(') depth++;
            if (c == ')') depth--;
            if (c == ',' && depth == 0) { out.add(cur.toString().trim()); cur.setLength(0); continue; }
            cur.append(c);
        }
        if (!cur.toString().isBlank() || !out.isEmpty()) out.add(cur.toString().trim());
        return out;
    }

    private List<Line> parse(String source) {
        List<Line> lines = new ArrayList<>();
        String[] raw = source.split("\r?\n", -1);
        for (int n = 0; n < raw.length; n++) {
            String text = raw[n];
            String s = stripComment(text).trim();
            if (s.isEmpty() || s.startsWith("$")) { lines.add(new Line(n + 1, null, null, List.of(), text)); continue; }
            String label = null;
            int colon = s.indexOf(':');
            if (colon > 0 && s.substring(0, colon).trim().matches("[A-Za-z_?][A-Za-z0-9_?]*")) {
                label = s.substring(0, colon).trim();
                s = s.substring(colon + 1).trim();
            }
            if (s.isEmpty()) { lines.add(new Line(n + 1, label, null, List.of(), text)); continue; }
            String[] parts = s.split("\\s+", 2);
            String first = parts[0];
            String rest = parts.length > 1 ? parts[1].trim() : "";
            // NAME EQU value  /  NAME DATA value ...
            String[] p2 = rest.split("\\s+", 2);
            String second = p2[0].toUpperCase(Locale.ROOT);
            if (label == null && List.of("EQU", "SET", "DATA", "IDATA", "XDATA", "BIT", "CODE").contains(second) && !Mcs51Isa.isMnemonic(first)) {
                lines.add(new Line(n + 1, first, second, List.of(p2.length > 1 ? p2[1].trim() : ""), text));
                continue;
            }
            lines.add(new Line(n + 1, label, first.toUpperCase(Locale.ROOT), rest.isEmpty() ? List.of() : splitOperands(rest), text));
        }
        return lines;
    }

    // ------------------------------------------------------------------ symbols / expressions

    private Long lookup(String name) {
        String u = name.toUpperCase(Locale.ROOT);
        Long v = symbols.get(u);
        if (v != null) return v;
        Integer sfr = Mcs51Isa.SFR.get(u);
        if (sfr != null) return (long) sfr;
        Integer bit = Mcs51Isa.BITS.get(u);
        if (bit != null) return (long) bit;
        int dot = u.lastIndexOf('.');
        if (dot > 0 && dot == u.length() - 2 && Character.isDigit(u.charAt(dot + 1))) {
            int b = u.charAt(dot + 1) - '0';
            if (b > 7) throw new Expr.Bad("bit number must be 0–7 in '" + name + "'");
            String base = u.substring(0, dot);
            Long addr = Expr.number(base);
            if (addr == null) addr = lookup(base);
            if (addr == null) return null;
            long a = addr;
            if (a >= 0x20 && a <= 0x2F) return (a - 0x20) * 8 + b;
            if (a >= 0x80 && a <= 0xFF && a % 8 == 0) return a + b;
            throw new Expr.Bad(String.format("%02XH is not bit-addressable (only 20H–2FH and SFRs at multiples of 8)", a));
        }
        return null;
    }

    private long eval(String e, long here) { return Expr.eval(e, this::lookup, here); }

    // ------------------------------------------------------------------ operands

    private enum Kind { FIXED, IMM, NOTBIT, EXPR }

    private record Operand(Kind kind, String text) {}

    private static Operand classify(String t) {
        String u = t.toUpperCase(Locale.ROOT).replace(" ", "");
        if (List.of("A", "AB", "C", "DPTR", "@DPTR", "@A+DPTR", "@A+PC", "@R0", "@R1").contains(u) || u.matches("R[0-7]"))
            return new Operand(Kind.FIXED, u);
        if (u.startsWith("#")) return new Operand(Kind.IMM, t.trim().substring(1));
        if (u.startsWith("/")) return new Operand(Kind.NOTBIT, t.trim().substring(1));
        return new Operand(Kind.EXPR, t.trim());
    }

    private static boolean matches(String pattern, Operand o) {
        return switch (o.kind) {
            case FIXED -> pattern.equals(o.text);
            case IMM -> pattern.equals("#d8") || pattern.equals("#d16");
            case NOTBIT -> pattern.equals("/bit");
            case EXPR -> List.of("dir", "bit", "rel", "a11", "a16").contains(pattern);
        };
    }

    private Mcs51Isa.Op find(Line l, List<Operand> ops) {
        String m = l.mnemonic;
        if ((m.equals("JMP") || m.equals("CALL")) && ops.size() == 1 && ops.get(0).kind == Kind.EXPR) m = m.equals("JMP") ? "LJMP" : "LCALL";
        List<Mcs51Isa.Op> cands = Mcs51Isa.BY_MNEMONIC.get(m);
        if (cands == null) return null;
        for (Mcs51Isa.Op op : cands) {
            if (op.operands().size() != ops.size()) continue;
            boolean ok = true;
            for (int i = 0; i < ops.size() && ok; i++) ok = matches(op.operands().get(i), ops.get(i));
            if (ok) return op;
        }
        return null;
    }

    private String forms(String m) {
        List<Mcs51Isa.Op> c = Mcs51Isa.BY_MNEMONIC.get(m);
        if (c == null) return "";
        java.util.LinkedHashSet<String> f = new java.util.LinkedHashSet<>();
        for (Mcs51Isa.Op o : c) f.add(o.form().replaceAll("R[0-7]", "Rn").replaceAll("@R[01]", "@Ri"));
        return String.join("  |  ", f);
    }

    private static String suggest(String m) {
        String best = null;
        int bestD = 3;
        for (String k : Mcs51Isa.BY_MNEMONIC.keySet()) {
            int d = distance(m, k);
            if (d < bestD) { bestD = d; best = k; }
        }
        return best;
    }

    private static int distance(String a, String b) {
        int[][] d = new int[a.length() + 1][b.length() + 1];
        for (int i = 0; i <= a.length(); i++) d[i][0] = i;
        for (int j = 0; j <= b.length(); j++) d[0][j] = j;
        for (int i = 1; i <= a.length(); i++)
            for (int j = 1; j <= b.length(); j++)
                d[i][j] = Math.min(Math.min(d[i - 1][j] + 1, d[i][j - 1] + 1), d[i - 1][j - 1] + (a.charAt(i - 1) == b.charAt(j - 1) ? 0 : 1));
        return d[a.length()][b.length()];
    }

    // ------------------------------------------------------------------ passes

    private int dataSize(Line l, long here, boolean pass2, ByteArrayOutputStream out) {
        int n = 0;
        for (String item : l.operands) {
            if (item.length() >= 2 && (item.startsWith("\"") && item.endsWith("\"") || item.startsWith("'") && item.endsWith("'") && item.length() > 3)) {
                String s = item.substring(1, item.length() - 1);
                for (char c : s.toCharArray()) { if (out != null) out.write(c); n++; }
                if (l.mnemonic.equals("DW") && s.length() % 2 == 1) { if (out != null) out.write(0); n++; }
                continue;
            }
            int w = l.mnemonic.equals("DW") ? 2 : 1;
            if (pass2) {
                long v = eval(item, here + n);
                if (w == 1) {
                    if (v < -128 || v > 255) r.error(l.no, "DB value " + v + " does not fit in a byte", "Use DW for 16-bit values.");
                    out.write((int) v & 0xFF);
                } else {
                    out.write((int) (v >> 8) & 0xFF);
                    out.write((int) v & 0xFF);
                }
            }
            n += w;
        }
        return n;
    }

    private void run(String source) {
        List<Line> lines = parse(source);
        // ---- pass 1: addresses and symbols
        long pc = 0;
        List<Line> pendingEqu = new ArrayList<>();
        boolean ended = false;
        for (Line l : lines) {
            if (ended) break;
            if (l.label != null && l.mnemonic != null && List.of("EQU", "SET", "DATA", "IDATA", "XDATA", "BIT", "CODE").contains(l.mnemonic)) {
                String name = l.label.toUpperCase(Locale.ROOT);
                if (symbols.containsKey(name) && !l.mnemonic.equals("SET")) { r.error(l.no, "'" + l.label + "' is defined twice", "Use a different name."); continue; }
                try { symbols.put(name, eval(l.operands.get(0), pc)); }
                catch (Expr.Undefined u) { pendingEqu.add(l); }
                catch (Expr.Bad b) { r.error(l.no, b.getMessage(), null); }
                continue;
            }
            if (l.label != null) {
                String name = l.label.toUpperCase(Locale.ROOT);
                if (symbols.containsKey(name) || Mcs51Isa.SFR.containsKey(name) || Mcs51Isa.BITS.containsKey(name))
                    r.error(l.no, "label '" + l.label + "' is already defined" + (symbols.containsKey(name) ? "" : " (it is a predefined 8051 name)"),
                            "Pick another label name.");
                else symbols.put(name, pc);
            }
            if (l.mnemonic == null) continue;
            switch (l.mnemonic) {
                case "ORG" -> {
                    try { pc = eval(l.operands.isEmpty() ? "" : l.operands.get(0), pc); }
                    catch (RuntimeException e) { r.error(l.no, "ORG needs a known address: " + e.getMessage(), "Example: ORG 0000H"); }
                }
                case "END" -> ended = true;
                case "DB", "DW" -> pc += dataSize(l, pc, false, null);
                case "DS" -> {
                    try { pc += eval(l.operands.get(0), pc); }
                    catch (RuntimeException e) { r.error(l.no, "DS needs a known size", "Example: DS 10"); }
                }
                case "USING", "CSEG", "DSEG", "NAME", "PUBLIC", "EXTRN" -> { }
                default -> {
                    List<Operand> ops = l.operands.stream().map(Mcs51Asm::classify).toList();
                    Mcs51Isa.Op op = find(l, ops);
                    if (op != null) pc += op.bytes();
                }
            }
        }
        for (int round = 0; round < 4 && !pendingEqu.isEmpty(); round++) {
            List<Line> still = new ArrayList<>();
            for (Line l : pendingEqu) {
                try { symbols.put(l.label.toUpperCase(Locale.ROOT), eval(l.operands.get(0), 0)); }
                catch (RuntimeException e) { still.add(l); }
            }
            pendingEqu = still;
        }
        for (Line l : pendingEqu) r.error(l.no, "cannot work out the value of '" + l.label + "'", "Every symbol used in EQU must be defined somewhere.");
        r.symbols.putAll(symbols);

        // ---- pass 2: encode
        pc = 0;
        ended = false;
        boolean entrySet = false;
        for (Line l : lines) {
            if (ended) { r.listing.add(new AsmResult.ListingLine(l.no, pc, new byte[0], l.text)); continue; }
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            long start = pc;
            if (l.mnemonic == null || l.label != null && List.of("EQU", "SET", "DATA", "IDATA", "XDATA", "BIT", "CODE").contains(l.mnemonic)) {
                r.listing.add(new AsmResult.ListingLine(l.no, pc, new byte[0], l.text));
                continue;
            }
            try {
                switch (l.mnemonic) {
                    case "ORG" -> pc = eval(l.operands.get(0), pc);
                    case "END" -> ended = true;
                    case "DB", "DW" -> {
                        dataSize(l, pc, true, out);
                        pc += out.size();
                    }
                    case "DS" -> pc += eval(l.operands.get(0), pc);
                    case "USING", "CSEG", "DSEG", "NAME", "PUBLIC", "EXTRN" -> { }
                    default -> {
                        encode(l, pc, out);
                        if (out.size() > 0) {
                            if (!entrySet) { r.entry = 0; entrySet = true; }
                            r.lineToAddress.put(l.no, pc);
                            r.addressToLine.put(pc, l.no);
                        }
                        pc += out.size();
                    }
                }
            } catch (Expr.Undefined u) {
                r.error(l.no, "unknown symbol '" + u.symbol + "'", "Define it as a label (name:) or with EQU, or check the spelling.");
            } catch (Expr.Bad b) {
                r.error(l.no, b.getMessage(), null);
            }
            byte[] bytes = out.toByteArray();
            for (int i = 0; i < bytes.length; i++) {
                int a = (int) (start + i);
                if (a < 0 || a >= CODE_SIZE) { r.error(l.no, "code goes beyond 64 KB", null); break; }
                if (used[a]) r.warning(l.no, String.format("address %04XH is written twice (overlapping ORG?)", a), "Check your ORG addresses.");
                used[a] = true;
                code[a] = bytes[i];
                maxAddr = Math.max(maxAddr, a);
            }
            r.listing.add(new AsmResult.ListingLine(l.no, start, bytes, l.text));
        }
        int size = 0;
        for (boolean u : used) if (u) size++;
        r.codeSize = size;
        r.base = 0;
        r.image = java.util.Arrays.copyOf(code, maxAddr + 1);
        if (r.image.length == 0 && r.ok()) r.warning(1, "the program is empty", "Write some instructions, e.g.  MOV P1,#0FFH");
    }

    private void encode(Line l, long pc, ByteArrayOutputStream out) {
        List<Operand> ops = l.operands.stream().map(Mcs51Asm::classify).toList();
        if (Mcs51Isa.BY_MNEMONIC.get(l.mnemonic) == null && !l.mnemonic.equals("CALL")) {
            String s = suggest(l.mnemonic);
            r.error(l.no, "unknown instruction '" + l.mnemonic + "'", s != null ? "Did you mean " + s + "?" : "See the 8051 instruction list in the course notes.");
            return;
        }
        Mcs51Isa.Op op = find(l, ops);
        if (op == null) {
            r.error(l.no, "'" + l.mnemonic + " " + String.join(", ", l.operands) + "' is not a valid 8051 instruction",
                    "Valid forms: " + forms(l.mnemonic.equals("CALL") ? "LCALL" : l.mnemonic.equals("JMP") ? "LJMP" : l.mnemonic));
            return;
        }
        long next = pc + op.bytes();
        if (op.opcode() == 0x85) {     // MOV dir,dir: source byte first
            long dst = eval(ops.get(0).text, pc), src = eval(ops.get(1).text, pc);
            out.write(0x85);
            out.write(checkByte(l, src, "direct address"));
            out.write(checkByte(l, dst, "direct address"));
            return;
        }
        if (op.operands().contains("a11")) {
            long t = eval(ops.get(0).text, pc);
            if ((t & 0xF800) != (next & 0xF800))
                r.error(l.no, String.format("%s target %04XH is outside the current 2 KB page", op.mnemonic(), t & 0xFFFF),
                        "Use LJMP / LCALL (or JMP / CALL) to reach any address.");
            out.write((int) (((t >> 8) & 7) << 5) | (op.opcode() & 0x1F));
            out.write((int) t & 0xFF);
            return;
        }
        out.write(op.opcode());
        for (int i = 0; i < ops.size(); i++) {
            String k = op.operands().get(i);
            Operand o = ops.get(i);
            switch (k) {
                case "#d8" -> {
                    long v = eval(o.text, pc);
                    if (v < -128 || v > 255) r.error(l.no, "#" + o.text + " = " + v + " does not fit in 8 bits", "Immediate data is 0–255 (or −128…127).");
                    out.write((int) v & 0xFF);
                }
                case "#d16" -> {
                    long v = eval(o.text, pc);
                    if (v < -32768 || v > 0xFFFF) r.error(l.no, "#" + o.text + " does not fit in 16 bits", null);
                    out.write((int) (v >> 8) & 0xFF);
                    out.write((int) v & 0xFF);
                }
                case "dir" -> out.write(checkByte(l, eval(o.text, pc), "direct address"));
                case "bit", "/bit" -> out.write(checkByte(l, eval(o.text, pc), "bit address"));
                case "rel" -> {
                    long t = eval(o.text, pc);
                    long d = t - next;
                    if (d < -128 || d > 127)
                        r.error(l.no, String.format("jump to %s is too far for a relative jump (%d bytes; limit −128…+127)", o.text, d),
                                "Jump to a nearby label that does LJMP, or use LJMP/JMP directly.");
                    out.write((int) d & 0xFF);
                }
                case "a16" -> {
                    long t = eval(o.text, pc);
                    out.write((int) (t >> 8) & 0xFF);
                    out.write((int) t & 0xFF);
                }
                default -> { }
            }
        }
    }

    private int checkByte(Line l, long v, String what) {
        if (v < 0 || v > 255) r.error(l.no, what + " " + v + " is out of range (00H–FFH)", null);
        return (int) v & 0xFF;
    }
}
