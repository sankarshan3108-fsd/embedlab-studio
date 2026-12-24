package com.embedlab.hdl;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** Tokens of VHDL: identifiers (case-insensitive), numbers, 'c' characters, "strings", x"F"/b"01" bit strings, delimiters. */
final class VhdlLexer {
    private VhdlLexer() {}

    enum Kind { IDENT, NUMBER, CHAR, STRING, BITSTRING, DELIM, EOF }

    record Token(Kind kind, String text, int line, int col) {
        /** Lower-case text for identifiers and keywords. */
        String lower() { return text.toLowerCase(Locale.ROOT); }
        boolean is(String s) { return (kind == Kind.IDENT || kind == Kind.DELIM) && text.equalsIgnoreCase(s); }
    }

    private static final String[] DELIMS2 = {"<=", ">=", "/=", ":=", "=>", "**", "<>"};

    static List<Token> lex(String src) {
        List<Token> out = new ArrayList<>();
        int i = 0, line = 1, lineStart = 0, n = src.length();
        while (i < n) {
            char c = src.charAt(i);
            if (c == '\n') { line++; i++; lineStart = i; continue; }
            if (Character.isWhitespace(c)) { i++; continue; }
            int col = i - lineStart + 1;
            if (c == '-' && i + 1 < n && src.charAt(i + 1) == '-') {          // comment to end of line
                while (i < n && src.charAt(i) != '\n') i++;
                continue;
            }
            if (Character.isLetter(c)) {
                int s = i;
                while (i < n && (Character.isLetterOrDigit(src.charAt(i)) || src.charAt(i) == '_')) i++;
                String word = src.substring(s, i);
                if (i < n && src.charAt(i) == '"' && word.length() == 1 && "xXbBoO".indexOf(word.charAt(0)) >= 0) {
                    int e = src.indexOf('"', i + 1);
                    if (e < 0) throw new VhdlException(line, col, "Unterminated bit string.", "Close it with \".");
                    out.add(new Token(Kind.BITSTRING, word.toLowerCase(Locale.ROOT) + src.substring(i + 1, e).replace("_", ""), line, col));
                    i = e + 1;
                    continue;
                }
                out.add(new Token(Kind.IDENT, word, line, col));
                continue;
            }
            if (Character.isDigit(c)) {
                int s = i;
                while (i < n && (Character.isLetterOrDigit(src.charAt(i)) || src.charAt(i) == '_' || src.charAt(i) == '#')) i++;
                out.add(new Token(Kind.NUMBER, src.substring(s, i).replace("_", ""), line, col));
                continue;
            }
            if (c == '\'' && i + 2 < n && src.charAt(i + 2) == '\'' && !afterName(out)) {
                out.add(new Token(Kind.CHAR, String.valueOf(src.charAt(i + 1)), line, col));
                i += 3;
                continue;
            }
            if (c == '"') {
                int e = src.indexOf('"', i + 1);
                if (e < 0 || src.substring(i, e).contains("\n")) throw new VhdlException(line, col, "Unterminated string literal.", "Close it with \".");
                out.add(new Token(Kind.STRING, src.substring(i + 1, e), line, col));
                i = e + 1;
                continue;
            }
            String two = i + 1 < n ? src.substring(i, i + 2) : "";
            boolean matched = false;
            for (String d : DELIMS2) if (d.equals(two)) { out.add(new Token(Kind.DELIM, d, line, col)); i += 2; matched = true; break; }
            if (matched) continue;
            if ("();:,.&+-*/=<>|'".indexOf(c) >= 0) { out.add(new Token(Kind.DELIM, String.valueOf(c), line, col)); i++; continue; }
            throw new VhdlException(line, col, "Unexpected character '" + c + "'.", "");
        }
        out.add(new Token(Kind.EOF, "", line, 1));
        return out;
    }

    /** A tick right after a name or ')' is an attribute (clk'event), not a character literal. */
    private static boolean afterName(List<Token> out) {
        if (out.isEmpty()) return false;
        Token t = out.get(out.size() - 1);
        return (t.kind() == Kind.IDENT && !isKeyword(t.lower())) || t.is(")");
    }

    static boolean isKeyword(String s) {
        return switch (s) {
            case "and", "or", "nand", "nor", "xor", "xnor", "not", "when", "else", "elsif", "then", "is", "of", "in", "out", "inout",
                 "buffer", "select", "with", "others", "return", "report", "severity", "mod", "rem", "abs", "to", "downto", "if", "case",
                 "begin", "end", "process", "signal", "variable", "constant", "type", "loop", "for", "while", "null", "port", "entity",
                 "architecture", "library", "use", "all", "sll", "srl", "after", "wait", "until", "assert" -> true;
            default -> false;
        };
    }
}
