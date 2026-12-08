package com.embedlab.clang.rt;

import com.embedlab.clang.ast.CType;

import java.util.List;

/**
 * A function provided by the runtime (HAL, math, string helpers). {@code params} use these markers:
 * {@link #FUNCTION} for a function-name argument; for variadic builtins the extra arguments are passed as-is.
 *
 * @param object  object name for method calls ("Serial") or null for plain functions
 * @param cycles  approximate cost in CPU cycles (in addition to any time the call itself waits)
 * @param doc     one-line description, shown in the editor and "What does this HAL call do?"
 */
public record Builtin(String object, String name, CType ret, List<CType> params, boolean variadic, int cycles, String doc,
                      Impl impl) {

    /** Marker parameter type: the argument must be the name of a user function (e.g. attachInterrupt). */
    public static final CType FUNCTION = new CType.Func(CType.VOID, List.of(), false);
    /** Marker parameter type: any scalar or string (used by print-style functions). */
    public static final CType ANY = new CType.Ptr(CType.VOID);

    @FunctionalInterface
    public interface Impl {
        Val call(Runtime rt, Val[] args);
    }

    public String key() { return object == null ? name : object + "." + name; }

    public String signature() {
        StringBuilder sb = new StringBuilder(ret.name()).append(' ').append(key()).append('(');
        for (int i = 0; i < params.size(); i++) {
            if (i > 0) sb.append(", ");
            CType p = params.get(i);
            sb.append(p == FUNCTION ? "function" : p == ANY ? "value" : p.name());
        }
        if (variadic) sb.append(params.isEmpty() ? "..." : ", ...");
        return sb.append(')').toString();
    }
}
