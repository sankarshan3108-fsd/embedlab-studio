package com.embedlab.clang.lex;

/** A lexical token with its source position. */
public record Token(Kind kind, String text, String file, int line, int col, long intValue, double floatValue,
                    boolean unsignedSuffix, boolean longSuffix, boolean floatSuffix) {

    public enum Kind { IDENT, INT, FLOAT, CHAR, STRING, PUNCT, HASH_DIRECTIVE, EOF }

    public static Token of(Kind k, String text, String file, int line, int col) {
        return new Token(k, text, file, line, col, 0, 0, false, false, false);
    }

    public boolean is(String s) { return (kind == Kind.PUNCT || kind == Kind.IDENT) && text.equals(s); }

    public Token at(String file, int line, int col) {
        return new Token(kind, text, file, line, col, intValue, floatValue, unsignedSuffix, longSuffix, floatSuffix);
    }

    @Override public String toString() { return kind == Kind.EOF ? "end of file" : "'" + text + "'"; }
}
