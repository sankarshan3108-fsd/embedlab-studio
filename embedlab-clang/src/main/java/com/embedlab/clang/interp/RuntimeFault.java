package com.embedlab.clang.interp;

/** A runtime error in the student's program (division by zero, bus fault, stack overflow, out-of-bounds index...). */
public final class RuntimeFault extends RuntimeException {
    public final String file;
    public final int line;
    public final String hint;

    public RuntimeFault(String file, int line, String message, String hint) {
        super(message);
        this.file = file;
        this.line = line;
        this.hint = hint == null ? "" : hint;
    }

    @Override public String toString() {
        return (file == null ? "" : file + ":") + line + ": runtime error: " + getMessage() + (hint.isBlank() ? "" : "  Hint: " + hint);
    }
}
