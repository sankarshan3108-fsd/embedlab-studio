package com.embedlab.clang.lex;

import com.embedlab.clang.CompileException;
import com.embedlab.clang.Diagnostic;

import java.util.ArrayList;
import java.util.List;

/**
 * C lexer. Produces tokens line by line; preprocessor directives are returned as a single
 * HASH_DIRECTIVE token per line (with continuation lines joined) for the preprocessor to handle.
 */
public final class Lexer {

    private static final String[] PUNCT = {
            "<<=", ">>=", "...", "->", "++", "--", "<<", ">>", "<=", ">=", "==", "!=", "&&", "||", "+=", "-=", "*=", "/=",
            "%=", "&=", "|=", "^=", "::", "##",
            "{", "}", "(", ")", "[", "]", ";", ",", ".", "+", "-", "*", "/", "%", "&", "|", "^", "~", "!", "?", ":", "=",
            "<", ">", "#"
    };

    private final String src;
    private final String file;
    private int pos, line = 1, col = 1;
    private final List<Token> out = new ArrayList<>();
    private boolean atLineStart = true;

    private Lexer(String src, String file) {
        this.src = src.replace("\r\n", "\n").replace('\r', '\n');
        this.file = file;
    }

    public static List<Token> lex(String src, String file) throws CompileException {
        Lexer l = new Lexer(src, file);
        l.run();
        return l.out;
    }

    private CompileException err(String msg, String hint) {
        return new CompileException(Diagnostic.error(file, line, col, msg, hint));
    }

    private char peek(int k) { return pos + k < src.length() ? src.charAt(pos + k) : '\0'; }

    private void advance() {
        if (src.charAt(pos) == '\n') { line++; col = 1; atLineStart = true; }
        else col++;
        pos++;
    }

    private void run() throws CompileException {
        while (pos < src.length()) {
            char c = src.charAt(pos);
            if (c == '\n') { advance(); continue; }
            if (Character.isWhitespace(c)) { advance(); continue; }
            if (c == '/' && peek(1) == '/') { while (pos < src.length() && src.charAt(pos) != '\n') advance(); continue; }
            if (c == '/' && peek(1) == '*') {
                int sl = line, sc = col;
                advance(); advance();
                while (pos < src.length() && !(src.charAt(pos) == '*' && peek(1) == '/')) advance();
                if (pos >= src.length()) throw new CompileException(Diagnostic.error(file, sl, sc, "Comment started with /* is never closed.", "Add */ at the end of the comment."));
                advance(); advance();
                continue;
            }
            if (c == '#' && atLineStart) { directive(); continue; }
            atLineStart = false;
            int sl = line, sc = col;
            if (Character.isLetter(c) || c == '_') {
                int s = pos;
                while (pos < src.length() && (Character.isLetterOrDigit(src.charAt(pos)) || src.charAt(pos) == '_')) advance();
                out.add(Token.of(Token.Kind.IDENT, src.substring(s, pos), file, sl, sc));
                continue;
            }
            if (Character.isDigit(c) || (c == '.' && Character.isDigit(peek(1)))) { number(sl, sc); continue; }
            if (c == '\'') { charLit(sl, sc); continue; }
            if (c == '"') { stringLit(sl, sc); continue; }
            String p = null;
            for (String cand : PUNCT) if (src.startsWith(cand, pos)) { p = cand; break; }
            if (p == null) throw err("Unexpected character '" + c + "'.", "Remove it, or check for a missing quote.");
            for (int i = 0; i < p.length(); i++) advance();
            out.add(Token.of(Token.Kind.PUNCT, p, file, sl, sc));
        }
        out.add(Token.of(Token.Kind.EOF, "", file, line, col));
    }

    private void directive() {
        int sl = line, sc = col;
        StringBuilder sb = new StringBuilder();
        while (pos < src.length() && src.charAt(pos) != '\n') {
            if (src.charAt(pos) == '\\' && peek(1) == '\n') { advance(); advance(); sb.append(' '); continue; }
            if (src.charAt(pos) == '/' && peek(1) == '/') { while (pos < src.length() && src.charAt(pos) != '\n') advance(); break; }
            if (src.charAt(pos) == '/' && peek(1) == '*') {
                advance(); advance();
                while (pos < src.length() && !(src.charAt(pos) == '*' && peek(1) == '/')) advance();
                if (pos < src.length()) { advance(); advance(); }
                sb.append(' ');
                continue;
            }
            sb.append(src.charAt(pos));
            advance();
        }
        out.add(Token.of(Token.Kind.HASH_DIRECTIVE, sb.toString().trim(), file, sl, sc));
    }

    private void number(int sl, int sc) throws CompileException {
        int s = pos;
        boolean isFloat = false;
        if (src.charAt(pos) == '0' && (peek(1) == 'x' || peek(1) == 'X')) {
            advance(); advance();
            while (pos < src.length() && Character.digit(src.charAt(pos), 16) >= 0) advance();
        } else if (src.charAt(pos) == '0' && (peek(1) == 'b' || peek(1) == 'B')) {
            advance(); advance();
            while (pos < src.length() && (src.charAt(pos) == '0' || src.charAt(pos) == '1')) advance();
        } else {
            while (pos < src.length() && Character.isDigit(src.charAt(pos))) advance();
            if (pos < src.length() && src.charAt(pos) == '.') { isFloat = true; advance(); while (pos < src.length() && Character.isDigit(src.charAt(pos))) advance(); }
            if (pos < src.length() && (src.charAt(pos) == 'e' || src.charAt(pos) == 'E')) {
                isFloat = true;
                advance();
                if (src.charAt(pos) == '+' || src.charAt(pos) == '-') advance();
                while (pos < src.length() && Character.isDigit(src.charAt(pos))) advance();
            }
        }
        String body = src.substring(s, pos);
        boolean u = false, l = false, f = false;
        while (pos < src.length() && "uUlLfF".indexOf(src.charAt(pos)) >= 0) {
            char x = Character.toLowerCase(src.charAt(pos));
            if (x == 'u') u = true;
            else if (x == 'l') l = true;
            else f = true;
            advance();
        }
        if (pos < src.length() && (Character.isLetterOrDigit(src.charAt(pos)) || src.charAt(pos) == '_'))
            throw err("Invalid number '" + src.substring(s, pos + 1) + "'.", "Numbers look like 42, 0x2A, 0b101010 or 3.14.");
        String text = src.substring(s, pos);
        if (isFloat || (f && !body.startsWith("0x"))) {
            out.add(new Token(Token.Kind.FLOAT, text, file, sl, sc, 0, Double.parseDouble(body), false, false, f));
            return;
        }
        long v;
        try {
            if (body.startsWith("0x") || body.startsWith("0X")) v = Long.parseUnsignedLong(body.substring(2), 16);
            else if (body.startsWith("0b") || body.startsWith("0B")) v = Long.parseUnsignedLong(body.substring(2), 2);
            else if (body.length() > 1 && body.startsWith("0")) v = Long.parseUnsignedLong(body, 8);
            else v = Long.parseUnsignedLong(body);
        } catch (NumberFormatException e) {
            throw new CompileException(Diagnostic.error(file, sl, sc, "Number '" + text + "' is too large.", "Values must fit in 64 bits."));
        }
        out.add(new Token(Token.Kind.INT, text, file, sl, sc, v, 0, u, l, false));
    }

    private int escape() throws CompileException {
        advance(); // backslash
        char c = src.charAt(pos);
        advance();
        return switch (c) {
            case 'n' -> '\n';
            case 't' -> '\t';
            case 'r' -> '\r';
            case '0' -> 0;
            case '\\' -> '\\';
            case '\'' -> '\'';
            case '"' -> '"';
            case 'a' -> 7;
            case 'b' -> 8;
            case 'f' -> 12;
            case 'v' -> 11;
            case 'x' -> {
                int v = 0, n = 0;
                while (pos < src.length() && Character.digit(src.charAt(pos), 16) >= 0 && n < 2) { v = v * 16 + Character.digit(src.charAt(pos), 16); advance(); n++; }
                yield v;
            }
            default -> throw err("Unknown escape sequence '\\" + c + "'.", "Use \\n, \\t, \\r, \\0, \\\\, \\' , \\\" or \\xNN.");
        };
    }

    private void charLit(int sl, int sc) throws CompileException {
        int start = pos;
        advance();                                   // opening '
        if (pos >= src.length() || src.charAt(pos) == '\n' || src.charAt(pos) == '\'')
            throw new CompileException(Diagnostic.error(file, sl, sc, "Empty or unclosed character literal.", "Write one character between single quotes, e.g. 'A'."));
        int v;
        if (src.charAt(pos) == '\\') v = escape();
        else { v = src.charAt(pos); advance(); }
        if (pos >= src.length() || src.charAt(pos) != '\'')
            throw new CompileException(Diagnostic.error(file, sl, sc, "Character literal must contain exactly one character.",
                    "Use double quotes for strings: \"text\"."));
        advance();                                   // closing '
        out.add(new Token(Token.Kind.CHAR, src.substring(start, pos), file, sl, sc, v, 0, false, false, false));
    }

    private void stringLit(int sl, int sc) throws CompileException {
        advance();
        StringBuilder sb = new StringBuilder();
        while (true) {
            if (pos >= src.length() || src.charAt(pos) == '\n')
                throw new CompileException(Diagnostic.error(file, sl, sc, "String is not closed.", "Add a closing \" on the same line."));
            char c = src.charAt(pos);
            if (c == '"') { advance(); break; }
            if (c == '\\') sb.append((char) escape());
            else { sb.append(c); advance(); }
        }
        out.add(Token.of(Token.Kind.STRING, sb.toString(), file, sl, sc));
    }
}
