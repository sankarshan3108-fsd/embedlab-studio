package com.embedlab.clang;

import java.util.List;

/** Thrown when a program cannot be built; carries every diagnostic found. */
public final class CompileException extends Exception {
    private final List<Diagnostic> diagnostics;

    public CompileException(List<Diagnostic> diagnostics) {
        super(diagnostics.isEmpty() ? "Build failed" : diagnostics.get(0).toString());
        this.diagnostics = List.copyOf(diagnostics);
    }

    public CompileException(Diagnostic d) { this(List.of(d)); }

    public List<Diagnostic> diagnostics() { return diagnostics; }
}
