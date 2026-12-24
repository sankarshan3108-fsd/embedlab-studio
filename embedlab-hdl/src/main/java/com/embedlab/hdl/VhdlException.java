package com.embedlab.hdl;

/** A VHDL error with its source position and a hint in plain English. */
public final class VhdlException extends RuntimeException {
    public final int line, col;
    public final String hint;

    public VhdlException(int line, int col, String message, String hint) {
        super(message);
        this.line = line;
        this.col = col;
        this.hint = hint == null ? "" : hint;
    }

    @Override public String toString() { return "line " + line + ": " + getMessage() + (hint.isEmpty() ? "" : " — " + hint); }
}
