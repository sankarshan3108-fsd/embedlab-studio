package com.embedlab.isa.mcs51;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.IntUnaryOperator;

/**
 * The 8051 instruction set as data: every opcode with mnemonic, operand pattern, length, machine cycles and class.
 * Used by the assembler (pattern matching), the disassembler and the statistics. Also the predefined SFR and bit
 * symbols of the standard 8051.
 *
 * Operand pattern tokens: fixed registers (A, AB, C, DPTR, @DPTR, @A+DPTR, @A+PC, R0–R7, @R0, @R1) and value kinds
 * #d8, #d16, dir, bit, /bit, rel, a11, a16.
 */
public final class Mcs51Isa {
    private Mcs51Isa() {}

    public record Op(int opcode, String mnemonic, List<String> operands, int bytes, int cycles, String cls) {
        public String form() { return operands.isEmpty() ? mnemonic : mnemonic + " " + String.join(", ", operands); }
    }

    public static final Op[] BY_OPCODE = new Op[256];
    public static final Map<String, List<Op>> BY_MNEMONIC = new LinkedHashMap<>();

    private static int size(String kind) {
        return switch (kind) {
            case "#d8", "dir", "bit", "/bit", "rel", "a11" -> 1;
            case "#d16", "a16" -> 2;
            default -> 0;
        };
    }

    private static final java.util.Set<String> TWO_CYCLE = java.util.Set.of("AJMP", "ACALL", "LJMP", "LCALL", "RET", "RETI", "SJMP",
            "JMP", "JC", "JNC", "JZ", "JNZ", "JB", "JNB", "JBC", "CJNE", "DJNZ", "MOVC", "MOVX", "PUSH", "POP");

    private static String classOf(String m, List<String> ops) {
        boolean bitOp = ops.contains("C") || ops.contains("bit") || ops.contains("/bit");
        return switch (m) {
            case "MOV" -> bitOp ? "Bit" : "Data transfer";
            case "MOVC", "MOVX", "PUSH", "POP", "XCH", "XCHD" -> "Data transfer";
            case "ADD", "ADDC", "SUBB", "INC", "DEC", "MUL", "DIV", "DA" -> "Arithmetic";
            case "ANL", "ORL" -> bitOp ? "Bit" : "Logic";
            case "CLR", "CPL" -> bitOp ? "Bit" : "Logic";
            case "SETB" -> "Bit";
            case "XRL", "RL", "RLC", "RR", "RRC", "SWAP" -> "Logic";
            case "NOP" -> "Other";
            default -> "Branch";
        };
    }

    private static void op(int opcode, String m, String... operands) {
        List<String> ops = List.of(operands);
        int bytes = 1;
        for (String o : ops) bytes += size(o);
        int cycles = 1;
        if (TWO_CYCLE.contains(m)) cycles = 2;
        if (m.equals("MUL") || m.equals("DIV")) cycles = 4;
        if (opcode == 0x90 || opcode == 0xA3 || opcode == 0x43 || opcode == 0x53 || opcode == 0x63 || opcode == 0x72 || opcode == 0x82
                || opcode == 0xA0 || opcode == 0xB0 || opcode == 0x92 || opcode == 0x75 || opcode == 0x85 || opcode == 0x86 || opcode == 0x87
                || (opcode >= 0x88 && opcode <= 0x8F) || opcode == 0xA6 || opcode == 0xA7 || (opcode >= 0xA8 && opcode <= 0xAF)) cycles = 2;
        Op o = new Op(opcode, m, ops, bytes, cycles, classOf(m, ops));
        if (BY_OPCODE[opcode] != null) throw new IllegalStateException("duplicate opcode " + Integer.toHexString(opcode));
        BY_OPCODE[opcode] = o;
        BY_MNEMONIC.computeIfAbsent(m, k -> new ArrayList<>()).add(o);
    }

    static {
        op(0x00, "NOP");
        for (int p = 0; p < 8; p++) { op((p << 5) | 0x01, "AJMP", "a11"); op((p << 5) | 0x11, "ACALL", "a11"); }
        op(0x02, "LJMP", "a16"); op(0x12, "LCALL", "a16"); op(0x22, "RET"); op(0x32, "RETI");
        op(0x42, "ORL", "dir", "A"); op(0x52, "ANL", "dir", "A"); op(0x62, "XRL", "dir", "A");
        op(0x72, "ORL", "C", "bit"); op(0x82, "ANL", "C", "bit"); op(0x92, "MOV", "bit", "C"); op(0xA2, "MOV", "C", "bit");
        op(0xB2, "CPL", "bit"); op(0xC2, "CLR", "bit"); op(0xD2, "SETB", "bit");
        op(0xE2, "MOVX", "A", "@R0"); op(0xE3, "MOVX", "A", "@R1"); op(0xF2, "MOVX", "@R0", "A"); op(0xF3, "MOVX", "@R1", "A");
        op(0x03, "RR", "A"); op(0x13, "RRC", "A"); op(0x23, "RL", "A"); op(0x33, "RLC", "A");
        op(0x43, "ORL", "dir", "#d8"); op(0x53, "ANL", "dir", "#d8"); op(0x63, "XRL", "dir", "#d8");
        op(0x73, "JMP", "@A+DPTR"); op(0x83, "MOVC", "A", "@A+PC"); op(0x93, "MOVC", "A", "@A+DPTR"); op(0xA3, "INC", "DPTR");
        op(0xB3, "CPL", "C"); op(0xC3, "CLR", "C"); op(0xD3, "SETB", "C");
        op(0x04, "INC", "A"); op(0x14, "DEC", "A"); op(0x24, "ADD", "A", "#d8"); op(0x34, "ADDC", "A", "#d8");
        op(0x44, "ORL", "A", "#d8"); op(0x54, "ANL", "A", "#d8"); op(0x64, "XRL", "A", "#d8"); op(0x74, "MOV", "A", "#d8");
        op(0x84, "DIV", "AB"); op(0x94, "SUBB", "A", "#d8"); op(0xA4, "MUL", "AB"); op(0xB4, "CJNE", "A", "#d8", "rel");
        op(0xC4, "SWAP", "A"); op(0xD4, "DA", "A"); op(0xE4, "CLR", "A"); op(0xF4, "CPL", "A");
        op(0x05, "INC", "dir"); op(0x15, "DEC", "dir"); op(0x25, "ADD", "A", "dir"); op(0x35, "ADDC", "A", "dir");
        op(0x45, "ORL", "A", "dir"); op(0x55, "ANL", "A", "dir"); op(0x65, "XRL", "A", "dir"); op(0x75, "MOV", "dir", "#d8");
        op(0x85, "MOV", "dir", "dir"); op(0x95, "SUBB", "A", "dir"); op(0xB5, "CJNE", "A", "dir", "rel"); op(0xC5, "XCH", "A", "dir");
        op(0xD5, "DJNZ", "dir", "rel"); op(0xE5, "MOV", "A", "dir"); op(0xF5, "MOV", "dir", "A");
        for (int i = 0; i < 2; i++) {
            String r = "@R" + i;
            op(0x06 + i, "INC", r); op(0x16 + i, "DEC", r); op(0x26 + i, "ADD", "A", r); op(0x36 + i, "ADDC", "A", r);
            op(0x46 + i, "ORL", "A", r); op(0x56 + i, "ANL", "A", r); op(0x66 + i, "XRL", "A", r); op(0x76 + i, "MOV", r, "#d8");
            op(0x86 + i, "MOV", "dir", r); op(0x96 + i, "SUBB", "A", r); op(0xA6 + i, "MOV", r, "dir"); op(0xB6 + i, "CJNE", r, "#d8", "rel");
            op(0xC6 + i, "XCH", "A", r); op(0xD6 + i, "XCHD", "A", r); op(0xE6 + i, "MOV", "A", r); op(0xF6 + i, "MOV", r, "A");
        }
        for (int n = 0; n < 8; n++) {
            String r = "R" + n;
            op(0x08 + n, "INC", r); op(0x18 + n, "DEC", r); op(0x28 + n, "ADD", "A", r); op(0x38 + n, "ADDC", "A", r);
            op(0x48 + n, "ORL", "A", r); op(0x58 + n, "ANL", "A", r); op(0x68 + n, "XRL", "A", r); op(0x78 + n, "MOV", r, "#d8");
            op(0x88 + n, "MOV", "dir", r); op(0x98 + n, "SUBB", "A", r); op(0xA8 + n, "MOV", r, "dir"); op(0xB8 + n, "CJNE", r, "#d8", "rel");
            op(0xC8 + n, "XCH", "A", r); op(0xD8 + n, "DJNZ", r, "rel"); op(0xE8 + n, "MOV", "A", r); op(0xF8 + n, "MOV", r, "A");
        }
        op(0x10, "JBC", "bit", "rel"); op(0x20, "JB", "bit", "rel"); op(0x30, "JNB", "bit", "rel");
        op(0x40, "JC", "rel"); op(0x50, "JNC", "rel"); op(0x60, "JZ", "rel"); op(0x70, "JNZ", "rel"); op(0x80, "SJMP", "rel");
        op(0x90, "MOV", "DPTR", "#d16"); op(0xA0, "ORL", "C", "/bit"); op(0xB0, "ANL", "C", "/bit");
        op(0xC0, "PUSH", "dir"); op(0xD0, "POP", "dir"); op(0xE0, "MOVX", "A", "@DPTR"); op(0xF0, "MOVX", "@DPTR", "A");
        // 0xA5 is the only undefined opcode
    }

    // ------------------------------------------------------------------ symbols

    public static final Map<String, Integer> SFR = new LinkedHashMap<>();
    public static final Map<String, Integer> BITS = new LinkedHashMap<>();
    static {
        Object[][] sfr = {{"P0", 0x80}, {"SP", 0x81}, {"DPL", 0x82}, {"DPH", 0x83}, {"PCON", 0x87}, {"TCON", 0x88}, {"TMOD", 0x89},
                {"TL0", 0x8A}, {"TL1", 0x8B}, {"TH0", 0x8C}, {"TH1", 0x8D}, {"P1", 0x90}, {"SCON", 0x98}, {"SBUF", 0x99}, {"P2", 0xA0},
                {"IE", 0xA8}, {"P3", 0xB0}, {"IP", 0xB8}, {"PSW", 0xD0}, {"ACC", 0xE0}, {"B", 0xF0}};
        for (Object[] s : sfr) SFR.put((String) s[0], (Integer) s[1]);
        String[][] bits = {
                {"IT0", "88"}, {"IE0", "89"}, {"IT1", "8A"}, {"IE1", "8B"}, {"TR0", "8C"}, {"TF0", "8D"}, {"TR1", "8E"}, {"TF1", "8F"},
                {"RI", "98"}, {"TI", "99"}, {"RB8", "9A"}, {"TB8", "9B"}, {"REN", "9C"}, {"SM2", "9D"}, {"SM1", "9E"}, {"SM0", "9F"},
                {"EX0", "A8"}, {"ET0", "A9"}, {"EX1", "AA"}, {"ET1", "AB"}, {"ES", "AC"}, {"EA", "AF"},
                {"RXD", "B0"}, {"TXD", "B1"}, {"INT0", "B2"}, {"INT1", "B3"}, {"T0", "B4"}, {"T1", "B5"}, {"WR", "B6"}, {"RD", "B7"},
                {"PX0", "B8"}, {"PT0", "B9"}, {"PX1", "BA"}, {"PT1", "BB"}, {"PS", "BC"},
                {"P", "D0"}, {"OV", "D2"}, {"RS0", "D3"}, {"RS1", "D4"}, {"F0", "D5"}, {"AC", "D6"}, {"CY", "D7"}};
        for (String[] b : bits) BITS.put(b[0], Integer.parseInt(b[1], 16));
    }

    /** Name of a direct address for disassembly (SFR name, or hex). */
    public static String dirName(int a) {
        for (var e : SFR.entrySet()) if (e.getValue() == a) return e.getKey();
        return String.format("%02XH", a);
    }

    /** Name of a bit address: named bit, SFR.n, or byte.n for the bit-addressable RAM. */
    public static String bitName(int b) {
        for (var e : BITS.entrySet()) if (e.getValue() == b) return e.getKey();
        if (b < 0x80) return String.format("%02XH.%d", 0x20 + b / 8, b % 8);
        return dirName(b & 0xF8) + "." + (b & 7);
    }

    /** Byte address and bit number of a bit address. */
    public static int bitByte(int b) { return b < 0x80 ? 0x20 + (b >> 3) : b & 0xF8; }

    // ------------------------------------------------------------------ disassembler

    /** Disassemble the instruction at {@code addr} reading code bytes through {@code code}. */
    public static String[] disassemble(IntUnaryOperator code, int addr) {
        int opc = code.applyAsInt(addr) & 0xFF;
        Op op = BY_OPCODE[opc];
        if (op == null) return new String[]{String.format("DB %02XH ; undefined opcode", opc), "1"};
        List<String> parts = new ArrayList<>();
        int p = addr + 1;
        String[] ops = op.operands().toArray(new String[0]);
        if (opc == 0x85) {   // MOV dir,dir is encoded src, dst
            int src = code.applyAsInt(p) & 0xFF, dst = code.applyAsInt(p + 1) & 0xFF;
            return new String[]{"MOV " + dirName(dst) + ", " + dirName(src), "3"};
        }
        for (String k : ops) {
            switch (k) {
                case "#d8" -> { parts.add(String.format("#%02XH", code.applyAsInt(p) & 0xFF)); p++; }
                case "#d16" -> { parts.add(String.format("#%04XH", ((code.applyAsInt(p) & 0xFF) << 8) | (code.applyAsInt(p + 1) & 0xFF))); p += 2; }
                case "dir" -> { parts.add(dirName(code.applyAsInt(p) & 0xFF)); p++; }
                case "bit" -> { parts.add(bitName(code.applyAsInt(p) & 0xFF)); p++; }
                case "/bit" -> { parts.add("/" + bitName(code.applyAsInt(p) & 0xFF)); p++; }
                case "rel" -> { int r = (byte) code.applyAsInt(p); p++; parts.add(String.format("%04XH", (addr + op.bytes() + r) & 0xFFFF)); }
                case "a11" -> { int t = ((addr + 2) & 0xF800) | ((opc >> 5) << 8) | (code.applyAsInt(p) & 0xFF); p++; parts.add(String.format("%04XH", t)); }
                case "a16" -> { parts.add(String.format("%04XH", ((code.applyAsInt(p) & 0xFF) << 8) | (code.applyAsInt(p + 1) & 0xFF))); p += 2; }
                default -> parts.add(k);
            }
        }
        String text = parts.isEmpty() ? op.mnemonic() : op.mnemonic() + " " + String.join(", ", parts);
        return new String[]{text, String.valueOf(op.bytes())};
    }

    public static boolean isMnemonic(String m) { return BY_MNEMONIC.containsKey(m.toUpperCase(Locale.ROOT)) || m.equalsIgnoreCase("CALL"); }
}
