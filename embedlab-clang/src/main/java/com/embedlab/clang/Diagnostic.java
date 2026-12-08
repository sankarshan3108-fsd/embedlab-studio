package com.embedlab.clang;

/** A compiler or runtime message with an exact location and a plain-English fix hint. */
public record Diagnostic(Severity severity, String file, int line, int column, String message, String hint) {

    public enum Severity { ERROR, WARNING, INFO }

    public static Diagnostic error(String file, int line, int col, String msg, String hint) {
        return new Diagnostic(Severity.ERROR, file, line, col, msg, hint == null ? "" : hint);
    }

    public static Diagnostic warning(String file, int line, int col, String msg, String hint) {
        return new Diagnostic(Severity.WARNING, file, line, col, msg, hint == null ? "" : hint);
    }

    @Override public String toString() {
        return (file == null ? "" : file + ":") + line + ":" + column + ": " + severity.name().toLowerCase() + ": " + message
                + (hint.isBlank() ? "" : "  Hint: " + hint);
    }
}
