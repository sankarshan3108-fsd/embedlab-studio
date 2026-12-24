package com.embedlab.isa.arm;

import com.embedlab.isa.asm.AsmResult;
import com.embedlab.isa.asm.Expr;

import java.io.ByteArrayOutputStream;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Two-pass assembler for ARM state (ARMv4T) in GNU syntax: labels, @ and // comments, .syntax unified, .text, .data,
 * .global, .word/.hword/.byte/.ascii/.asciz/.space/.align/.equ, literal pools (LDR Rd, =value) and every instruction
 * the ARM7TDMI core executes. Condition codes and the S suffix are accepted in unified (ADDSEQ) and divided (ADDEQS)
 * order. Code goes to flash at 0x00000000 (after the auto vector table when it is on), .data to SRAM 0x40000000.
 */
public final class ArmAssembler {

    public static final long TEXT_BASE = 0x0000_0000L, DATA_BASE = 0x4000_0000L, AUTO_CODE_BASE = 0x40;

    /** Options: the auto vector table (teaching aid) and where code starts. */
    public record Options(boolean autoVectorTable) {
        public static final Options DEFAULT = new Options(true);
    }

    /** Assembly result: the flash image plus initialised SRAM data and the vector-table note. */
    public static final class Result {
        public final AsmResult asm;
        public byte[] data = new byte[0];
        public long dataBase = DATA_BASE;
        public String vectorNote = "";
        public final List<String> notes = new ArrayList<>();
        Result(AsmResult a) { asm = a; }
        public boolean ok() { return asm.ok(); }
        public Long symbol(String name) { return asm.symbols.get(name); }
    }

    private static final String[] CONDS = {"EQ", "NE", "CS", "CC", "MI", "PL", "VS", "VC", "HI", "LS", "GE", "LT", "GT", "LE", "AL"};
    private static final Map<String, Integer> COND = new HashMap<>();
    static {
        for (int i = 0; i < CONDS.length; i++) COND.put(CONDS[i], i);
        COND.put("HS", 2);
        COND.put("LO", 3);
    }
    private static final Map<String, Integer> DP_OPS = new LinkedHashMap<>();
    static { for (int i = 0; i < ArmCore.DP.length; i++) DP_OPS.put(ArmCore.DP[i], i); }

    private final String file;
    private final Options opt;
    private Result res;
    private int pass;
    private final Map<String, Long> symbols = new LinkedHashMap<>();
    private ByteArrayOutputStream text, data;
    private boolean inData;
    private long textBase;
    // literal pool: value expressions waiting to be placed, with the instruction addresses that use them
    private final List<long[]> poolRefs = new ArrayList<>();
    private final List<String> poolExprs = new ArrayList<>();
    private final Map<Integer, Long> poolAddrByIndex = new HashMap<>();
    private int poolCounter;
    private int line;

    private ArmAssembler(String file, Options opt) { this.file = file; this.opt = opt; }

    public static Result assemble(String file, String source, Options opt) {
        ArmAssembler a = new ArmAssembler(file, opt == null ? Options.DEFAULT : opt);
        return a.run(source);
    }

    // ================================================================== driver

    private Result run(String source) {
        String[] lines = source.replace("\r\n", "\n").replace('\r', '\n').split("\n", -1);
        textBase = opt.autoVectorTable() ? AUTO_CODE_BASE : TEXT_BASE;
        for (pass = 1; pass <= 2; pass++) {
            res = new Result(new AsmResult(file));
            text = new ByteArrayOutputStream();
            data = new ByteArrayOutputStream();
            inData = false;
            poolCounter = 0;
            if (pass == 2) { poolRefs.clear(); poolExprs.clear(); }
            for (line = 1; line <= lines.length; line++) {
                String src = lines[line - 1];
                try {
                    statement(stripComment(src), src);
                } catch (Expr.Undefined u) {
                    if (pass == 2) res.asm.error(line, "Unknown label or symbol '" + u.symbol + "'.", "Check the spelling; labels end with ':' where they are defined.");
                } catch (Expr.Bad | IllegalArgumentException e) {
                    if (pass == 2) res.asm.error(line, e.getMessage(), hintFor(e.getMessage()));
                }
            }
            flushPool(lines.length);
        }
        finish();
        return res;
    }

    private void finish() {
        AsmResult a = res.asm;
        byte[] code = text.toByteArray();
        int size = (int) (textBase + code.length);
        byte[] image = new byte[size];
        System.arraycopy(code, 0, image, (int) textBase, code.length);
        long entry = symbols.containsKey("_start") ? symbols.get("_start") : symbols.containsKey("main") ? symbols.get("main")
                : firstGlobal() != null ? symbols.get(firstGlobal()) : textBase;
        a.entry = entry;
        if (opt.autoVectorTable()) {
            Long swi = find("swi_handler", "SWI_Handler", "SVC_Handler", "svc_handler", "SWI_handler");
            Long irq = find("irq_handler", "IRQ_Handler", "IRQHandler", "irq_isr", "EINT0_IRQHandler", "eint0_handler");
            Long fiq = find("fiq_handler", "FIQ_Handler");
            int[] vt = new int[8];
            vt[0] = branch(0x00, entry);
            vt[1] = 0xEAFFFFFE;                                   // B . (undefined instruction)
            vt[2] = swi != null ? branch(0x08, swi) : 0xEAFFFFFE;
            vt[3] = 0xEAFFFFFE;
            vt[4] = 0xEAFFFFFE;
            vt[5] = 0xE1A00000;                                   // reserved: NOP
            vt[6] = irq != null ? branch(0x18, irq) : 0xE51FFFF0;  // LDR PC, [PC, #-0xFF0] → VICVectAddr
            vt[7] = fiq != null ? branch(0x1C, fiq) : 0xEAFFFFFE;
            for (int i = 0; i < 8; i++) putWord(image, i * 4, vt[i]);
            String[] names = {"Reset", "Undefined", "SWI", "Prefetch abort", "Data abort", "(reserved)", "IRQ", "FIQ"};
            String[] targets = {label(entry), "B . (stop)", swi != null ? label(swi) : "B . (no swi_handler)", "B . (stop)", "B . (stop)", "NOP",
                    irq != null ? label(irq) : "LDR PC, [PC, #-0xFF0]  (jump to VICVectAddr)", fiq != null ? label(fiq) : "B . (stop)"};
            StringBuilder note = new StringBuilder("Auto vector table (teaching aid, can be switched off): ");
            for (int i = 0; i < 8; i++) {
                a.listing.add(i, new AsmResult.ListingLine(0, i * 4L, word(vt[i]), String.format("@ 0x%02X %-15s → %s", i * 4, names[i], targets[i])));
                if (i == 0 || i == 2 || i == 6) note.append(String.format("0x%02X %s → %s; ", i * 4, names[i], targets[i]));
            }
            res.vectorNote = note.toString().trim().replaceAll(";$", ".");
        }
        a.image = image;
        a.base = 0;
        a.codeSize = code.length;
        a.symbols.putAll(symbols);
        res.data = data.toByteArray();
    }

    private String firstGlobal() { return globals.isEmpty() ? null : globals.get(0); }
    private final List<String> globals = new ArrayList<>();

    private Long find(String... names) {
        for (String n : names) if (symbols.containsKey(n)) return symbols.get(n);
        return null;
    }

    private String label(long addr) {
        for (Map.Entry<String, Long> e : symbols.entrySet()) if (e.getValue() == addr && !e.getKey().startsWith(".")) return e.getKey();
        return String.format("0x%08X", addr);
    }

    private static int branch(long from, long to) { return 0xEA000000 | (int) (((to - from - 8) >> 2) & 0xFFFFFF); }

    private static void putWord(byte[] m, int off, int v) { for (int i = 0; i < 4; i++) m[off + i] = (byte) (v >>> (8 * i)); }

    private static byte[] word(int v) { return new byte[]{(byte) v, (byte) (v >>> 8), (byte) (v >>> 16), (byte) (v >>> 24)}; }

    private static String hintFor(String msg) {
        if (msg.contains("cannot be encoded")) return "ARM immediates are 8 bits rotated by an even amount. Load other constants with LDR Rd, =value.";
        if (msg.contains("Thumb")) return "Use ARM state: remove .thumb / .code 16 (the ARM7TDMI core here runs 32-bit ARM instructions).";
        return "";
    }

    private static String stripComment(String s) {
        StringBuilder out = new StringBuilder();
        boolean str = false;
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '"') str = !str;
            if (!str && (c == '@' || c == ';' || (c == '/' && i + 1 < s.length() && s.charAt(i + 1) == '/'))) break;
            out.append(c);
        }
        return out.toString().trim();
    }

    private long here() { return inData ? DATA_BASE + data.size() : textBase + text.size(); }

    private void emit(int w, String src) {
        long at = here();
        if (inData) for (int i = 0; i < 4; i++) data.write(w >>> (8 * i));
        else for (int i = 0; i < 4; i++) text.write(w >>> (8 * i));
        if (pass == 2) {
            res.asm.listing.add(new AsmResult.ListingLine(line, at, word(w), src.strip()));
            res.asm.lineToAddress.putIfAbsent(line, at);
            res.asm.addressToLine.put(at, line);
        }
    }

    private void emitBytes(byte[] b, String src) {
        long at = here();
        (inData ? data : text).write(b, 0, b.length);
        if (pass == 2) res.asm.listing.add(new AsmResult.ListingLine(line, at, b, src.strip()));
    }

    // ================================================================== statements

    private static final Pattern LABEL = Pattern.compile("^([A-Za-z_.$][A-Za-z0-9_.$]*)\\s*:(.*)$");

    private void statement(String s, String src) {
        if (s.isEmpty()) { if (pass == 2) res.asm.listing.add(new AsmResult.ListingLine(line, -1, new byte[0], src.strip())); return; }
        Matcher m = LABEL.matcher(s);
        while (m.matches()) {
            define(m.group(1), here());
            s = m.group(2).trim();
            if (s.isEmpty()) {
                if (pass == 2) res.asm.listing.add(new AsmResult.ListingLine(line, here(), new byte[0], src.strip()));
                return;
            }
            m = LABEL.matcher(s);
        }
        Matcher eq = Pattern.compile("^([A-Za-z_.$][A-Za-z0-9_.$]*)\\s*=\\s*(.+)$").matcher(s);
        if (eq.matches() && !s.startsWith(".")) { define(eq.group(1), eval(eq.group(2))); listOnly(src); return; }
        String[] parts = s.split("\\s+", 2);
        String op = parts[0];
        String args = parts.length > 1 ? parts[1].trim() : "";
        if (op.startsWith(".")) { directive(op.toLowerCase(Locale.ROOT), args, src); return; }
        if (inData) throw new IllegalArgumentException("Instructions belong in .text, not in .data.");
        instruction(op.toUpperCase(Locale.ROOT), args, src);
    }

    private void listOnly(String src) {
        if (pass == 2) res.asm.listing.add(new AsmResult.ListingLine(line, -1, new byte[0], src.strip()));
    }

    private void define(String name, long value) {
        if (pass == 1) {
            if (symbols.containsKey(name) && !name.startsWith(".")) throw new IllegalArgumentException("Label '" + name + "' is defined twice.");
            symbols.put(name, value);
        } else symbols.put(name, value);
    }

    private long eval(String e) {
        String t = e.trim();
        if (t.equals(".")) t = "$";
        else if (t.startsWith(".") && t.length() > 1 && (t.charAt(1) == '+' || t.charAt(1) == '-' || t.charAt(1) == ' ')) t = "$" + t.substring(1);
        final String expr = t;
        return Expr.eval(expr, name -> {
            Long v = symbols.get(name);
            if (v == null && pass == 1) return 0L;
            return v;
        }, here());
    }

    private void directive(String d, String args, String src) {
        switch (d) {
            case ".syntax", ".arm", ".type", ".size", ".func", ".endfunc", ".fnstart", ".fnend", ".cpu", ".fpu", ".arch", ".file",
                 ".ident", ".eabi_attribute", ".weak", ".extern", ".end", ".list", ".nolist", ".p2align_no" -> listOnly(src);
            case ".code" -> {
                if (args.trim().equals("16")) throw new IllegalArgumentException(".code 16 selects Thumb state, which is not simulated.");
                listOnly(src);
            }
            case ".thumb", ".thumb_func" -> throw new IllegalArgumentException(d + " selects Thumb state, which is not simulated (ARM state only).");
            case ".global", ".globl" -> {
                for (String g : args.split(",")) if (!globals.contains(g.trim())) globals.add(g.trim());
                listOnly(src);
            }
            case ".text" -> { inData = false; listOnly(src); }
            case ".data", ".bss" -> { inData = true; listOnly(src); }
            case ".section" -> { inData = args.contains("data") || args.contains("bss"); listOnly(src); }
            case ".word", ".long", ".int", ".4byte" -> {
                for (String v : splitArgs(args)) emit((int) eval(v), src);
            }
            case ".hword", ".short", ".2byte", ".half" -> {
                for (String v : splitArgs(args)) { int x = (int) eval(v); emitBytes(new byte[]{(byte) x, (byte) (x >>> 8)}, src); }
            }
            case ".byte" -> {
                for (String v : splitArgs(args)) emitBytes(new byte[]{(byte) eval(v)}, src);
            }
            case ".ascii", ".asciz", ".string" -> {
                byte[] b = unquote(args).getBytes(java.nio.charset.StandardCharsets.ISO_8859_1);
                if (!d.equals(".ascii")) { b = java.util.Arrays.copyOf(b, b.length + 1); }
                emitBytes(b, src);
            }
            case ".space", ".skip", ".zero" -> {
                List<String> a = splitArgs(args);
                int n = (int) eval(a.get(0));
                byte fill = a.size() > 1 ? (byte) eval(a.get(1)) : 0;
                byte[] b = new byte[n];
                java.util.Arrays.fill(b, fill);
                emitBytes(b, src);
            }
            case ".align", ".p2align", ".balign" -> {
                long n = args.isBlank() ? 2 : eval(splitArgs(args).get(0));
                long align = d.equals(".balign") ? n : 1L << n;
                while (here() % align != 0) (inData ? data : text).write(0);
                listOnly(src);
            }
            case ".equ", ".set" -> {
                List<String> a = splitArgs(args);
                define(a.get(0).trim(), eval(a.get(1)));
                listOnly(src);
            }
            case ".ltorg", ".pool" -> { flushPool(line); listOnly(src); }
            default -> throw new IllegalArgumentException("Unknown directive " + d + ".");
        }
    }

    private static String unquote(String s) {
        s = s.trim();
        if (s.length() < 2 || s.charAt(0) != '"' || s.charAt(s.length() - 1) != '"') throw new IllegalArgumentException("Expected a \"quoted string\".");
        StringBuilder out = new StringBuilder();
        for (int i = 1; i < s.length() - 1; i++) {
            char c = s.charAt(i);
            if (c == '\\' && i + 1 < s.length() - 1) {
                char n = s.charAt(++i);
                out.append(switch (n) { case 'n' -> '\n'; case 'r' -> '\r'; case 't' -> '\t'; case '0' -> '\0'; default -> n; });
            } else out.append(c);
        }
        return out.toString();
    }

    private static List<String> splitArgs(String s) {
        List<String> out = new ArrayList<>();
        int depth = 0;
        StringBuilder cur = new StringBuilder();
        boolean str = false;
        for (char c : s.toCharArray()) {
            if (c == '"') str = !str;
            if (!str && (c == '[' || c == '{' || c == '(')) depth++;
            if (!str && (c == ']' || c == '}' || c == ')')) depth--;
            if (c == ',' && depth == 0 && !str) { out.add(cur.toString().trim()); cur.setLength(0); }
            else cur.append(c);
        }
        if (!cur.toString().isBlank() || !out.isEmpty()) out.add(cur.toString().trim());
        return out;
    }

    // ================================================================== literal pool

    private int literal(String expr, long insAddr) {
        int idx = poolCounter++;
        poolExprs.add(expr);
        poolRefs.add(new long[]{insAddr, idx});
        Long at = poolAddrByIndex.get(idx);
        return at == null ? 0 : (int) (at - insAddr - 8);
    }

    private void flushPool(int atLine) {
        if (poolExprs.isEmpty()) return;
        boolean wasData = inData;
        inData = false;
        int start = poolCounter - poolExprs.size();
        for (int k = 0; k < poolExprs.size(); k++) {
            long at = here();
            poolAddrByIndex.put(start + k, at);
            int v = (int) eval(poolExprs.get(k));
            for (int i = 0; i < 4; i++) text.write(v >>> (8 * i));
            if (pass == 2) res.asm.listing.add(new AsmResult.ListingLine(atLine, at, word(v), "@ literal pool: =" + poolExprs.get(k)));
        }
        poolExprs.clear();
        inData = wasData;
    }

    // ================================================================== instructions

    private record Mn(String base, int cond, boolean s, String extra) {}

    private static final String[] BASES = {"SMLAL", "SMULL", "UMLAL", "UMULL", "PUSH", "POP", "SWPB", "SWP", "MRS", "MSR", "MLA", "MUL",
            "LDM", "STM", "LDR", "STR", "ADR", "SWI", "SVC", "NOP", "BX", "BL", "B",
            "AND", "EOR", "SUB", "RSB", "ADD", "ADC", "SBC", "RSC", "TST", "TEQ", "CMP", "CMN", "ORR", "MOV", "BIC", "MVN",
            "LSL", "LSR", "ASR", "ROR", "RRX"};

    /** Split a mnemonic into base, condition, S flag and extra suffix (B/H/SB/SH/T for loads, IA/FD… for LDM/STM). */
    private static Mn parseMnemonic(String op) {
        for (String b : BASES) {
            if (!op.startsWith(b)) continue;
            String rest = op.substring(b.length());
            Mn m = suffixes(b, rest);
            if (m != null) return m;
        }
        throw new IllegalArgumentException("Unknown instruction '" + op + "'.");
    }

    private static Mn suffixes(String b, String rest) {
        boolean ldst = b.equals("LDR") || b.equals("STR");
        boolean block = b.equals("LDM") || b.equals("STM");
        boolean canS = DP_OPS.containsKey(b) || b.equals("MUL") || b.equals("MLA") || b.endsWith("MULL") || b.endsWith("MLAL")
                || b.equals("LSL") || b.equals("LSR") || b.equals("ASR") || b.equals("ROR") || b.equals("RRX");
        List<String> extras = ldst ? List.of("", "B", "H", "SB", "SH", "T", "BT") : block ? List.of("", "IA", "IB", "DA", "DB", "FD", "ED", "FA", "EA") : List.of("");
        List<String> conds = new ArrayList<>(COND.keySet());
        conds.add("");
        for (String c : conds) for (String e : extras) for (String sf : canS ? List.of("", "S") : List.of("")) {
            for (String combo : new String[]{sf + e + c, e + sf + c, c + sf + e, c + e + sf, sf + c + e, e + c + sf}) {
                if (combo.equals(rest)) {
                    if (block && e.isEmpty()) return new Mn(b, c.isEmpty() ? 14 : COND.get(c), false, "IA");
                    return new Mn(b, c.isEmpty() ? 14 : COND.get(c), sf.equals("S"), e);
                }
            }
        }
        return null;
    }

    private void instruction(String op, String args, String src) {
        Mn m = parseMnemonic(op);
        int cond = m.cond() << 28;
        long at = here();
        List<String> a = splitArgs(args);
        int w;
        switch (m.base()) {
            case "NOP" -> w = cond | 0x01A00000;                        // MOV R0, R0
            case "B", "BL" -> {
                need(a, 1, m.base() + " label");
                long target = eval(a.get(0));
                long off = target - at - 8;
                if ((off & 3) != 0) throw new IllegalArgumentException("Branch target is not word-aligned.");
                if (off < -(1L << 25) || off >= (1L << 25)) throw new IllegalArgumentException("Branch target is out of range (±32 MB).");
                w = cond | 0x0A000000 | (m.base().equals("BL") ? 1 << 24 : 0) | (int) ((off >> 2) & 0xFFFFFF);
            }
            case "BX" -> { need(a, 1, "BX Rm"); w = cond | 0x012FFF10 | reg(a.get(0)); }
            case "SWI", "SVC" -> {
                long n = a.isEmpty() ? 0 : eval(a.get(0).replace("#", ""));
                w = cond | 0x0F000000 | (int) (n & 0xFFFFFF);
            }
            case "MUL" -> {
                need(a, 3, "MUL Rd, Rm, Rs");
                int rdn = reg(a.get(0)), rm = reg(a.get(1)), rs = reg(a.get(2));
                if (rdn == rm && rdn != rs) { int t = rm; rm = rs; rs = t; note("MUL Rd, Rm, Rs with Rd = Rm: operands swapped (ARMv4 needs Rd ≠ Rm; the product is the same)."); }
                else if (rdn == rm) warn("MUL with Rd = Rm = Rs is unpredictable on the ARM7TDMI.");
                w = cond | (m.s() ? 1 << 20 : 0) | rdn << 16 | rs << 8 | 0x90 | rm;
            }
            case "MLA" -> {
                need(a, 4, "MLA Rd, Rm, Rs, Rn");
                int rdn = reg(a.get(0)), rm = reg(a.get(1)), rs = reg(a.get(2)), rn = reg(a.get(3));
                if (rdn == rm && rdn != rs) { int t = rm; rm = rs; rs = t; note("MLA with Rd = Rm: Rm and Rs swapped (ARMv4 needs Rd ≠ Rm)."); }
                w = cond | 1 << 21 | (m.s() ? 1 << 20 : 0) | rdn << 16 | rn << 12 | rs << 8 | 0x90 | rm;
            }
            case "UMULL", "UMLAL", "SMULL", "SMLAL" -> {
                need(a, 4, m.base() + " RdLo, RdHi, Rm, Rs");
                int lo = reg(a.get(0)), hi = reg(a.get(1)), rm = reg(a.get(2)), rs = reg(a.get(3));
                w = cond | 0x00800090 | (m.base().startsWith("S") ? 1 << 22 : 0) | (m.base().endsWith("MLAL") ? 1 << 21 : 0)
                        | (m.s() ? 1 << 20 : 0) | hi << 16 | lo << 12 | rs << 8 | rm;
            }
            case "SWP", "SWPB" -> {
                need(a, 3, "SWP Rd, Rm, [Rn]");
                String mem = a.get(2).trim();
                if (!mem.startsWith("[") || !mem.endsWith("]")) throw new IllegalArgumentException("SWP needs [Rn] as its third operand.");
                w = cond | 0x01000090 | (m.base().equals("SWPB") ? 1 << 22 : 0) | reg(mem.substring(1, mem.length() - 1)) << 16 | reg(a.get(0)) << 12 | reg(a.get(1));
            }
            case "MRS" -> {
                need(a, 2, "MRS Rd, CPSR");
                String p = a.get(1).trim().toUpperCase(Locale.ROOT);
                if (!p.equals("CPSR") && !p.equals("SPSR") && !p.equals("APSR")) throw new IllegalArgumentException("MRS reads CPSR or SPSR.");
                w = cond | 0x010F0000 | (p.equals("SPSR") ? 1 << 22 : 0) | reg(a.get(0)) << 12;
            }
            case "MSR" -> w = cond | msr(a);
            case "ADR" -> {
                need(a, 2, "ADR Rd, label");
                long off = eval(a.get(1)) - at - 8;
                int rdn = reg(a.get(0));
                Integer imm = encodeImm((int) Math.abs(off));
                if (imm == null) throw new IllegalArgumentException("ADR target is too far for one ADD/SUB (offset " + off + ").");
                w = cond | (1 << 25) | (off >= 0 ? 4 : 2) << 21 | 15 << 16 | rdn << 12 | imm;
            }
            case "PUSH", "POP" -> {
                need(a, 1, m.base() + " {registers}");
                int list = regList(a.get(0));
                w = m.base().equals("PUSH") ? cond | 0x092D0000 | list : cond | 0x08BD0000 | list;
            }
            case "LDM", "STM" -> w = cond | block(m, a);
            case "LDR", "STR" -> w = cond | transfer(m, a, at);
            case "LSL", "LSR", "ASR", "ROR", "RRX" -> {
                // UAL shift aliases: LSL Rd, Rm, #n  →  MOV Rd, Rm, LSL #n
                int rdn = reg(a.get(0));
                String operand = m.base().equals("RRX") ? a.get(1) + ", RRX" : a.get(1) + ", " + m.base() + " " + a.get(2);
                w = cond | (m.s() ? 1 << 20 : 0) | 0xD << 21 | rdn << 12 | operand2(operand, false);
            }
            default -> w = cond | dataProcessing(m, a);
        }
        emit(w, src);
    }

    private void note(String s) { if (pass == 2) res.notes.add("line " + line + ": " + s); }
    private void warn(String s) { if (pass == 2) res.asm.warning(line, s, ""); }

    private static void need(List<String> a, int n, String form) {
        if (a.size() < n || a.subList(0, n).stream().anyMatch(String::isBlank)) throw new IllegalArgumentException("Expected " + form + ".");
    }

    static int reg(String s) {
        String t = s.trim().toUpperCase(Locale.ROOT).replace("!", "");
        switch (t) {
            case "SP": return 13;
            case "LR": return 14;
            case "PC": return 15;
            case "FP": return 11;
            case "IP": return 12;
            case "SB": return 9;
            case "SL": return 10;
            default:
        }
        if (t.matches("R\\d{1,2}")) {
            int n = Integer.parseInt(t.substring(1));
            if (n <= 15) return n;
        }
        throw new IllegalArgumentException("'" + s.trim() + "' is not a register (R0–R15, SP, LR, PC).");
    }

    private static boolean isReg(String s) {
        try { reg(s); return true; } catch (IllegalArgumentException e) { return false; }
    }

    /** Rotated 8-bit immediate encoding, or null. */
    static Integer encodeImm(int v) {
        for (int rot = 0; rot < 16; rot++) {
            int x = Integer.rotateLeft(v, rot * 2);
            if ((x & ~0xFF) == 0) return rot << 8 | x;
        }
        return null;
    }

    private long imm(String s) {
        String t = s.trim();
        if (!t.startsWith("#") && !t.startsWith("$")) throw new IllegalArgumentException("Expected an immediate value like #12, found '" + t + "'.");
        return eval(t.substring(1));
    }

    private static final Pattern SHIFT = Pattern.compile("(?i)^(LSL|LSR|ASR|ROR|ASL)\\s+(.+)$");

    /** Operand 2: #imm, Rm, "Rm, LSL #n", "Rm, LSL Rs" or "Rm, RRX" (bit 25 for immediates is included). */
    private int operand2(String text, boolean allowInvertHint) {
        List<String> p = splitArgs(text);
        String first = p.get(0).trim();
        if (first.startsWith("#")) {
            int v = (int) imm(first);
            Integer e = encodeImm(v);
            if (e == null) throw new IllegalArgumentException(String.format("The constant %d (0x%X) cannot be encoded as an ARM immediate.", v, v));
            return (1 << 25) | e;
        }
        int rm = reg(first);
        if (p.size() == 1) return rm;
        String sh = p.get(1).trim();
        if (sh.equalsIgnoreCase("RRX")) return rm | 3 << 5;
        Matcher mm = SHIFT.matcher(sh);
        if (!mm.matches()) throw new IllegalArgumentException("Expected a shift such as LSL #2, found '" + sh + "'.");
        String type = mm.group(1).toUpperCase(Locale.ROOT);
        int t = switch (type) { case "LSL", "ASL" -> 0; case "LSR" -> 1; case "ASR" -> 2; default -> 3; };
        String amt = mm.group(2).trim();
        if (amt.startsWith("#")) {
            int n = (int) imm(amt);
            if (n < 0 || n > 32 || (n == 32 && (t == 0 || t == 3)) || (n == 0 && t != 0))
                throw new IllegalArgumentException("Shift amount " + n + " is out of range for " + type + ".");
            if (n == 32) n = 0;
            return rm | t << 5 | (n & 31) << 7;
        }
        return rm | t << 5 | 1 << 4 | reg(amt) << 8;
    }

    private int dataProcessing(Mn m, List<String> a) {
        int op = DP_OPS.get(m.base());
        boolean cmp = op >= 8 && op <= 11, mov = op == 13 || op == 15;
        int s = (m.s() || cmp) ? 1 << 20 : 0;
        int rdn = 0, rn = 0;
        String rest;
        if (cmp) { need(a, 2, m.base() + " Rn, operand"); rn = reg(a.get(0)); rest = String.join(", ", a.subList(1, a.size())); }
        else if (mov) { need(a, 2, m.base() + " Rd, operand"); rdn = reg(a.get(0)); rest = String.join(", ", a.subList(1, a.size())); }
        else {
            need(a, 2, m.base() + " Rd, Rn, operand");
            rdn = reg(a.get(0));
            if (a.size() == 2) { rn = rdn; rest = a.get(1); }           // ADD R0, #1 → ADD R0, R0, #1
            else { rn = reg(a.get(1)); rest = String.join(", ", a.subList(2, a.size())); }
        }
        try {
            return op << 21 | s | rn << 16 | rdn << 12 | operand2(rest, true);
        } catch (IllegalArgumentException e) {
            // try the complementary instruction with an inverted/negated constant (MOV ↔ MVN, ADD ↔ SUB, CMP ↔ CMN, AND ↔ BIC)
            String r = rest.trim();
            if (!r.startsWith("#") || splitArgs(r).size() != 1) throw e;
            int v = (int) imm(r);
            int[][] pairs = {{13, 15, 0}, {4, 2, 1}, {10, 11, 1}, {0, 14, 0}, {5, 6, 0}};
            for (int[] pr : pairs) {
                int alt = op == pr[0] ? pr[1] : op == pr[1] ? pr[0] : -1;
                if (alt < 0) continue;
                int alt2 = pr[2] == 1 ? -v : ~v;
                if (pr[0] == 5) alt2 = ~v;                               // ADC ↔ SBC with inverted constant
                Integer enc = encodeImm(alt2);
                if (enc != null) return alt << 21 | s | rn << 16 | rdn << 12 | (1 << 25) | enc;
            }
            throw e;
        }
    }

    private int msr(List<String> a) {
        need(a, 2, "MSR CPSR_c, #imm or MSR CPSR_c, Rm");
        String psr = a.get(0).trim().toUpperCase(Locale.ROOT);
        boolean spsr = psr.startsWith("SPSR");
        if (!spsr && !psr.startsWith("CPSR") && !psr.startsWith("APSR")) throw new IllegalArgumentException("MSR writes CPSR_<fields> or SPSR_<fields>.");
        int fields = 0;
        int us = psr.indexOf('_');
        String f = us < 0 ? (psr.startsWith("APSR") ? "F" : "CF") : psr.substring(us + 1);
        if (f.equals("ALL")) f = "CF";
        if (f.equals("NZCVQ") || f.equals("NZCV") || f.equals("FLG")) f = "F";
        if (f.equals("CTL")) f = "C";
        for (char c : f.toCharArray()) {
            switch (c) {
                case 'C' -> fields |= 1;
                case 'X' -> fields |= 2;
                case 'S' -> fields |= 4;
                case 'F' -> fields |= 8;
                case 'G' -> fields |= 8;
                default -> throw new IllegalArgumentException("Unknown PSR field '" + c + "' in " + psr + " (use _c, _x, _s, _f).");
            }
        }
        String src = a.get(1).trim();
        int base = 0x0120F000 | (spsr ? 1 << 22 : 0) | fields << 16;
        if (src.startsWith("#")) {
            int v = (int) imm(src);
            Integer e = encodeImm(v);
            if (e == null) throw new IllegalArgumentException(String.format("The constant 0x%X cannot be encoded as an ARM immediate.", v));
            return base | (1 << 25) | e;
        }
        return base | reg(src);
    }

    private static int regList(String s) {
        String t = s.trim();
        if (!t.startsWith("{") || !t.contains("}")) throw new IllegalArgumentException("Expected a register list like {R4-R6, LR}.");
        String inner = t.substring(1, t.indexOf('}'));
        int list = 0;
        for (String part : inner.split(",")) {
            String p = part.trim();
            if (p.isEmpty()) continue;
            if (p.contains("-")) {
                String[] r = p.split("-");
                int lo = reg(r[0]), hi = reg(r[1]);
                if (lo > hi) throw new IllegalArgumentException("Register range " + p + " must go upwards.");
                for (int i = lo; i <= hi; i++) list |= 1 << i;
            } else list |= 1 << reg(p);
        }
        if (list == 0) throw new IllegalArgumentException("Empty register list.");
        return list;
    }

    private int block(Mn m, List<String> a) {
        need(a, 2, m.base() + " Rn{!}, {registers}");
        boolean load = m.base().equals("LDM");
        String base = a.get(0).trim();
        boolean wb = base.endsWith("!");
        int rn = reg(base);
        String listText = String.join(", ", a.subList(1, a.size())).trim();
        boolean user = listText.endsWith("^");
        if (user) listText = listText.substring(0, listText.length() - 1).trim();
        int list = regList(listText);
        String mode = m.extra();
        // stack aliases: full descending = STMDB / LDMIA, empty descending = STMDA / LDMIB, full ascending = STMIB / LDMDA, empty ascending = STMIA / LDMDB
        String real = switch (mode) {
            case "FD" -> load ? "IA" : "DB";
            case "ED" -> load ? "IB" : "DA";
            case "FA" -> load ? "DA" : "IB";
            case "EA" -> load ? "DB" : "IA";
            default -> mode;
        };
        int p = real.endsWith("B") ? 1 : 0, u = real.startsWith("I") ? 1 : 0;
        return 0x08000000 | p << 24 | u << 23 | (user ? 1 << 22 : 0) | (wb ? 1 << 21 : 0) | (load ? 1 << 20 : 0) | rn << 16 | list;
    }

    private int transfer(Mn m, List<String> a, long at) {
        need(a, 2, m.base() + " Rd, [Rn, #offset]");
        boolean load = m.base().equals("LDR");
        int rdn = reg(a.get(0));
        String e = m.extra();
        boolean half = e.equals("H") || e.equals("SB") || e.equals("SH");
        if (e.contains("T")) throw new IllegalArgumentException(m.base() + "T (user-mode translation) is not supported.");
        String addr = String.join(", ", a.subList(1, a.size())).trim();
        if (addr.startsWith("=")) {                                    // LDR Rd, =value
            if (!load || !e.isEmpty()) throw new IllegalArgumentException("Only LDR Rd, =value takes a literal.");
            String expr = addr.substring(1).trim();
            if (pass == 2 || isConstant(expr)) {
                try {
                    int v = (int) eval(expr);
                    Integer enc = encodeImm(v);
                    if (enc != null && isConstant(expr)) return 0xD << 21 | rdn << 12 | (1 << 25) | enc;           // MOV
                    Integer inv = encodeImm(~v);
                    if (inv != null && isConstant(expr)) return 0xF << 21 | rdn << 12 | (1 << 25) | inv;          // MVN
                } catch (Expr.Undefined ignored) { /* label resolved in the pool */ }
            }
            int off = literal(expr, at);
            return 0x05900000 | (off < 0 ? 0 : 1 << 23) | 15 << 16 | rdn << 12 | Math.abs(off) & 0xFFF;
        }
        if (!addr.startsWith("[")) {                                   // LDR Rd, label  (PC-relative)
            long off = eval(addr) - at - 8;
            if (Math.abs(off) > (half ? 255 : 4095)) throw new IllegalArgumentException("Label is too far for a PC-relative " + m.base() + ".");
            return half ? halfwordEncoding(load, e, rdn, 15, true, off >= 0, false, true, (int) Math.abs(off), 0)
                    : 0x04000000 | 1 << 24 | (off >= 0 ? 1 << 23 : 0) | (e.equals("B") ? 1 << 22 : 0) | (load ? 1 << 20 : 0) | 15 << 16 | rdn << 12 | (int) Math.abs(off);
        }
        int close = addr.indexOf(']');
        if (close < 0) throw new IllegalArgumentException("Missing ']' in the address.");
        String inside = addr.substring(1, close).trim();
        String after = addr.substring(close + 1).trim();
        boolean wb = after.startsWith("!");
        if (wb) after = after.substring(1).trim();
        List<String> in = splitArgs(inside);
        int rn = reg(in.get(0));
        boolean pre;
        String offText;
        if (after.startsWith(",")) {                                   // post-indexed: [Rn], offset
            if (in.size() > 1) throw new IllegalArgumentException("Use either [Rn, offset] (pre-indexed) or [Rn], offset (post-indexed).");
            pre = false;
            offText = after.substring(1).trim();
            wb = false;
        } else {
            if (!after.isEmpty()) throw new IllegalArgumentException("Unexpected '" + after + "' after the address.");
            pre = true;
            offText = in.size() > 1 ? String.join(", ", in.subList(1, in.size())) : "";
        }
        boolean byteOp = e.equals("B");
        if (offText.isEmpty()) {
            return half ? halfwordEncoding(load, e, rdn, rn, pre, true, wb, true, 0, 0)
                    : 0x04000000 | 1 << 24 | 1 << 23 | (byteOp ? 1 << 22 : 0) | (wb ? 1 << 21 : 0) | (load ? 1 << 20 : 0) | rn << 16 | rdn << 12;
        }
        if (offText.startsWith("#")) {
            int off = (int) imm(offText);
            boolean up = off >= 0;
            off = Math.abs(off);
            if (half) {
                if (off > 255) throw new IllegalArgumentException("Half-word/signed transfers take offsets up to ±255.");
                return halfwordEncoding(load, e, rdn, rn, pre, up, wb, true, off, 0);
            }
            if (off > 4095) throw new IllegalArgumentException("Offsets are limited to ±4095 bytes.");
            return 0x04000000 | (pre ? 1 << 24 : 0) | (up ? 1 << 23 : 0) | (byteOp ? 1 << 22 : 0) | (wb ? 1 << 21 : 0) | (load ? 1 << 20 : 0) | rn << 16 | rdn << 12 | off;
        }
        boolean up = true;
        String rmText = offText;
        if (rmText.startsWith("-")) { up = false; rmText = rmText.substring(1).trim(); }
        else if (rmText.startsWith("+")) rmText = rmText.substring(1).trim();
        if (half) {
            if (splitArgs(rmText).size() > 1) throw new IllegalArgumentException("Half-word transfers cannot shift the offset register.");
            return halfwordEncoding(load, e, rdn, rn, pre, up, wb, false, 0, reg(rmText));
        }
        int op2 = operand2(rmText, false);
        return 0x06000000 | (pre ? 1 << 24 : 0) | (up ? 1 << 23 : 0) | (byteOp ? 1 << 22 : 0) | (wb ? 1 << 21 : 0) | (load ? 1 << 20 : 0) | rn << 16 | rdn << 12 | op2;
    }

    private static final Pattern IDENT = Pattern.compile("(?<![\\w.$'])[A-Za-z_.$][\\w.$]*");

    /** A plain number expression (no symbol names): the same decision (MOV/MVN or literal pool) in both passes. */
    private static boolean isConstant(String expr) {
        if (IDENT.matcher(expr).find()) return false;
        try {
            Expr.eval(expr.trim(), n -> null, 0);
            return true;
        } catch (RuntimeException e) {
            return false;
        }
    }

    private static int halfwordEncoding(boolean load, String e, int rdn, int rn, boolean pre, boolean up, boolean wb, boolean immOff, int off, int rm) {
        if (!load && !e.equals("H")) throw new IllegalArgumentException("STR stores bytes (STRB), half-words (STRH) or words; there is no STRSB/STRSH.");
        int sh = e.equals("H") ? 1 : e.equals("SB") ? 2 : 3;
        int w = (pre ? 1 << 24 : 0) | (up ? 1 << 23 : 0) | (immOff ? 1 << 22 : 0) | (wb ? 1 << 21 : 0) | (load ? 1 << 20 : 0)
                | rn << 16 | rdn << 12 | 0x90 | sh << 5;
        return immOff ? w | (off & 0xF0) << 4 | (off & 0xF) : w | rm;
    }
}
