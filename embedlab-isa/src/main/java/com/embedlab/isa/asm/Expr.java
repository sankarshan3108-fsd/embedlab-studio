package com.embedlab.isa.asm;

import java.util.Locale;
import java.util.function.Function;

/**
 * Assembler expressions: numbers (decimal, 0x1F, 1FH, 0b101, 101B, 'c'), symbols, {@code $} (current address),
 * + − * / % & | ^ ~ &lt;&lt; &gt;&gt;, parentheses, LOW(x), HIGH(x) and RISC-V %hi(x) / %lo(x).
 * Unknown symbols throw {@link Undefined} so pass 1 can defer them.
 */
public final class Expr {

    public static final class Undefined extends RuntimeException {
        public final String symbol;
        public Undefined(String s) { super("Unknown symbol '" + s + "'"); symbol = s; }
    }

    public static final class Bad extends RuntimeException {
        public Bad(String m) { super(m); }
    }

    private final String s;
    private final Function<String, Long> lookup;
    private final long here;
    private int i;

    private Expr(String s, Function<String, Long> lookup, long here) { this.s = s; this.lookup = lookup; this.here = here; }

    /** Evaluate; {@code lookup} returns null for unknown symbols. */
    public static long eval(String text, Function<String, Long> lookup, long here) {
        Expr e = new Expr(text.trim(), lookup, here);
        if (e.s.isEmpty()) throw new Bad("missing value");
        long v = e.or();
        e.ws();
        if (e.i < e.s.length()) throw new Bad("unexpected '" + e.s.substring(e.i) + "' in '" + text.trim() + "'");
        return v;
    }

    /** Parse a plain number literal, or null if the text is not one. */
    public static Long number(String t) {
        String x = t.trim().replace("_", "");
        try {
            String l = x.toLowerCase(Locale.ROOT);
            if (l.length() == 3 && l.charAt(0) == '\'' && l.charAt(2) == '\'') return (long) x.charAt(1);
            if (l.startsWith("0x")) return Long.parseLong(l.substring(2), 16);
            // Intel hex suffix before the 0b prefix: "0BH" is eleven, not a binary literal
            if (l.endsWith("h") && Character.isDigit(l.charAt(0))) return Long.parseLong(l.substring(0, l.length() - 1), 16);
            if (l.startsWith("0b")) return Long.parseLong(l.substring(2), 2);
            if (l.endsWith("b") && l.matches("[01]+b")) return Long.parseLong(l.substring(0, l.length() - 1), 2);
            if (l.endsWith("d") && l.matches("\\d+d")) return Long.parseLong(l.substring(0, l.length() - 1));
            if (l.endsWith("o") && l.matches("[0-7]+o")) return Long.parseLong(l.substring(0, l.length() - 1), 8);
            if (l.matches("-?\\d+")) return Long.parseLong(l);
        } catch (NumberFormatException e) {
            return null;
        }
        return null;
    }

    private void ws() { while (i < s.length() && Character.isWhitespace(s.charAt(i))) i++; }

    private boolean eat(String tok) {
        ws();
        if (s.startsWith(tok, i)) { i += tok.length(); return true; }
        return false;
    }

    private long or() { long v = xor(); while (true) { if (eat("|")) v |= xor(); else return v; } }
    private long xor() { long v = and(); while (true) { if (eat("^")) v ^= and(); else return v; } }
    private long and() { long v = shift(); while (true) { if (eat("&")) v &= shift(); else return v; } }

    private long shift() {
        long v = add();
        while (true) {
            if (eat("<<")) v <<= add();
            else if (eat(">>")) v >>= add();
            else return v;
        }
    }

    private long add() {
        long v = mul();
        while (true) {
            if (eat("+")) v += mul();
            else if (eat("-")) v -= mul();
            else return v;
        }
    }

    private long mul() {
        long v = unary();
        while (true) {
            if (eat("*")) v *= unary();
            else if (eat("/")) { long d = unary(); if (d == 0) throw new Bad("division by zero"); v /= d; }
            else if (peekMod()) { i++; long d = unary(); if (d == 0) throw new Bad("division by zero"); v %= d; }
            else return v;
        }
    }

    /** '%' is modulo unless it starts %hi( / %lo(. */
    private boolean peekMod() {
        ws();
        return i < s.length() && s.charAt(i) == '%' && !s.startsWith("%hi(", i) && !s.startsWith("%lo(", i);
    }

    private long unary() {
        if (eat("-")) return -unary();
        if (eat("+")) return unary();
        if (eat("~")) return ~unary();
        return atom();
    }

    private long atom() {
        ws();
        if (i >= s.length()) throw new Bad("missing value");
        char c = s.charAt(i);
        if (c == '(') {
            i++;
            long v = or();
            if (!eat(")")) throw new Bad("missing ')'");
            return v;
        }
        if (c == '$' && (i + 1 >= s.length() || !Character.isLetterOrDigit(s.charAt(i + 1)))) { i++; return here; }
        if (c == '\'') {
            if (i + 2 < s.length() && s.charAt(i + 2) == '\'') { long v = s.charAt(i + 1); i += 3; return v; }
            if (i + 3 < s.length() && s.charAt(i + 1) == '\\' && s.charAt(i + 3) == '\'') {
                char e = s.charAt(i + 2);
                i += 4;
                return switch (e) { case 'n' -> 10; case 'r' -> 13; case 't' -> 9; case '0' -> 0; default -> e; };
            }
            throw new Bad("bad character literal");
        }
        for (String f : new String[]{"%hi(", "%lo("}) {
            if (s.startsWith(f, i)) {
                i += f.length();
                long v = or();
                if (!eat(")")) throw new Bad("missing ')'");
                return f.equals("%hi(") ? ((v + 0x800) >>> 12) & 0xFFFFF : ((v & 0xFFF) << 52) >> 52;
            }
        }
        int start = i;
        while (i < s.length() && (Character.isLetterOrDigit(s.charAt(i)) || s.charAt(i) == '_' || s.charAt(i) == '.' || s.charAt(i) == '?')) i++;
        if (start == i) throw new Bad("unexpected '" + c + "'");
        String word = s.substring(start, i);
        String up = word.toUpperCase(Locale.ROOT);
        if ((up.equals("LOW") || up.equals("HIGH")) && eat("(")) {
            long v = or();
            if (!eat(")")) throw new Bad("missing ')'");
            return up.equals("LOW") ? v & 0xFF : (v >> 8) & 0xFF;
        }
        Long n = number(word);
        if (n != null) return n;
        if (Character.isDigit(word.charAt(0)) && !word.contains(".")) throw new Bad("'" + word + "' is not a valid number");
        Long v = lookup.apply(word);
        if (v == null) throw new Undefined(word);
        return v;
    }
}
