package com.embedlab.clang.parse;

import com.embedlab.clang.ast.Ast.*;
import com.embedlab.clang.ast.CType;

import java.util.Map;

/** Evaluates integer constant expressions (array sizes, case labels, enum values). Returns null if not constant. */
public final class ConstEval {
    private ConstEval() {}

    public static Long eval(Expr e, Map<String, Long> enums) {
        if (e instanceof IntLit i) return i.value;
        if (e instanceof Ident id) {
            if (id.enumValue != null) return id.enumValue;
            return enums.get(id.name);
        }
        if (e instanceof Cast c && c.to instanceof CType.Int it) {
            Long v = eval(c.e, enums);
            return v == null ? null : it.normalize(v);
        }
        if (e instanceof SizeofType s && s.of != null) return (long) s.of.size();
        if (e instanceof Unary u) {
            Long v = eval(u.e, enums);
            if (v == null) return null;
            return switch (u.op) {
                case "-" -> -v;
                case "+" -> v;
                case "~" -> ~v;
                case "!" -> v == 0 ? 1L : 0L;
                default -> null;
            };
        }
        if (e instanceof Cond c) {
            Long cv = eval(c.c, enums);
            if (cv == null) return null;
            return eval(cv != 0 ? c.a : c.b, enums);
        }
        if (e instanceof Binary b) {
            Long l = eval(b.l, enums), r = eval(b.r, enums);
            if (l == null || r == null) return null;
            return switch (b.op) {
                case "+" -> l + r;
                case "-" -> l - r;
                case "*" -> l * r;
                case "/" -> r == 0 ? null : l / r;
                case "%" -> r == 0 ? null : l % r;
                case "<<" -> l << r;
                case ">>" -> l >> r;
                case "&" -> l & r;
                case "|" -> l | r;
                case "^" -> l ^ r;
                case "==" -> l.equals(r) ? 1L : 0L;
                case "!=" -> !l.equals(r) ? 1L : 0L;
                case "<" -> l < r ? 1L : 0L;
                case ">" -> l > r ? 1L : 0L;
                case "<=" -> l <= r ? 1L : 0L;
                case ">=" -> l >= r ? 1L : 0L;
                case "&&" -> (l != 0 && r != 0) ? 1L : 0L;
                case "||" -> (l != 0 || r != 0) ? 1L : 0L;
                default -> null;
            };
        }
        return null;
    }
}
