package com.embedlab.clang;

import com.embedlab.clang.ast.Ast;
import com.embedlab.clang.rt.Builtins;

import java.util.List;
import java.util.Map;
import java.util.Set;

/** A successfully compiled program, ready to load onto its board. */
public record Program(Target target, String mainFile, Ast.Unit unit, Map<String, Ast.Function> functions, Map<String, Ast.Function> isrs,
                      List<Ast.Var> globals, long globalsEnd, byte[] flash, int codeSizeBytes, List<Diagnostic> warnings,
                      Builtins builtins, Map<String, Set<Integer>> statementLines) {

    public Ast.Function main() { return functions.get("main"); }
    public Ast.Function setup() { return functions.get("setup"); }
    public Ast.Function loop() { return functions.get("loop"); }

    /** Bytes of SRAM used by global and static variables. */
    public long globalsBytes() { return globalsEnd - target.memory().sramBase(); }

    /**
     * Code addresses of the functions (register-level targets: VICVectAddr0 = (unsigned)handler). Functions are placed
     * in flash 0x40 bytes apart from 0x1000 in declaration order, ISR handlers included.
     */
    public Map<String, Long> functionAddresses() {
        Map<String, Long> m = new java.util.LinkedHashMap<>();
        long a = target.memory().flashBase() + 0x1000;
        for (Ast.Function f : unit.functions) {
            if (f.body == null || m.containsKey(f.name)) continue;
            m.put(f.name, a);
            a += 0x40;
        }
        return m;
    }

    /** True if a breakpoint on this line would ever be hit. */
    public boolean isStatementLine(String file, int line) {
        Set<Integer> s = statementLines.get(file);
        return s != null && s.contains(line);
    }
}
