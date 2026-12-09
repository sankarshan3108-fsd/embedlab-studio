package com.embedlab.isa.asm;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/** Output of an assembler: memory image, symbols, line ↔ address maps, a listing and diagnostics. */
public final class AsmResult {

    public enum Severity { ERROR, WARNING }

    public record Diagnostic(String file, int line, Severity severity, String message, String hint) {
        @Override public String toString() { return file + ":" + line + ": " + severity.name().toLowerCase() + ": " + message; }
    }

    /** One listing line: source line number, address, the bytes produced and the source text. */
    public record ListingLine(int line, long address, byte[] bytes, String source) {}

    public final String file;
    /** Byte image; index = address − {@link #base}. */
    public byte[] image = new byte[0];
    public long base;
    public final Map<String, Long> symbols = new LinkedHashMap<>();
    public final Map<Integer, Long> lineToAddress = new TreeMap<>();
    public final Map<Long, Integer> addressToLine = new TreeMap<>();
    public final List<ListingLine> listing = new ArrayList<>();
    public final List<Diagnostic> diagnostics = new ArrayList<>();
    /** Bytes of code (instructions and data placed in program memory). */
    public int codeSize;
    /** Address where execution starts. */
    public long entry;

    public AsmResult(String file) { this.file = file; }

    public boolean ok() { return diagnostics.stream().noneMatch(d -> d.severity == Severity.ERROR); }

    public List<Diagnostic> errors() { return diagnostics.stream().filter(d -> d.severity == Severity.ERROR).toList(); }

    public void error(int line, String msg, String hint) { diagnostics.add(new Diagnostic(file, line, Severity.ERROR, msg, hint)); }

    public void warning(int line, String msg, String hint) { diagnostics.add(new Diagnostic(file, line, Severity.WARNING, msg, hint)); }

    /** Source line of the instruction at an address, or -1. */
    public int lineAt(long address) {
        Integer l = addressToLine.get(address);
        return l == null ? -1 : l;
    }

    /** Text listing (address, bytes, source) as printed in lab records. */
    public String listingText() {
        StringBuilder sb = new StringBuilder();
        for (ListingLine l : listing) {
            StringBuilder hex = new StringBuilder();
            for (int i = 0; i < l.bytes().length && i < 8; i++) hex.append(String.format("%02X ", l.bytes()[i] & 0xFF));
            if (l.bytes().length > 8) hex.append("…");
            sb.append(l.bytes().length == 0 ? "         " : String.format("%08X ", l.address()));
            sb.append(String.format("%-25s", hex)).append(l.source()).append('\n');
        }
        return sb.toString();
    }
}
