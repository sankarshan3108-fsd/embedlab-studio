package com.embedlab.hdl;

import java.util.List;

/** Syntax tree of a VHDL design file (the supported subset). */
public final class VhdlAst {
    private VhdlAst() {}

    /** Source position for error messages. */
    public record Pos(int line, int col) {}

    // ------------------------------------------------------------------ type marks
    public record TypeMark(String name, Expr left, Expr right, boolean downto, Expr rangeLow, Expr rangeHigh, Pos pos) {}

    // ------------------------------------------------------------------ design units
    public record Port(String name, String mode, TypeMark type, Expr init, Pos pos) {}
    public record Entity(String name, List<Port> ports, Pos pos) {}
    public record SignalDecl(List<String> names, TypeMark type, Expr init, boolean constant, Pos pos) {}
    public record TypeDecl(String name, List<String> literals, Pos pos) {}
    public record Architecture(String name, String entity, List<TypeDecl> types, List<SignalDecl> signals, List<Concurrent> body, Pos pos) {}
    public record DesignFile(List<Entity> entities, List<Architecture> architectures, List<String> uses) {}

    // ------------------------------------------------------------------ concurrent statements
    public sealed interface Concurrent permits ProcessStmt, CondAssign, SelAssign {}
    public record ProcessStmt(String label, List<String> sensitivity, List<SignalDecl> variables, List<Seq> body, Pos pos) implements Concurrent {}
    /** target <= a when c1 else b when c2 else d;  (a plain assignment has one branch with a null condition) */
    public record CondAssign(Expr target, List<Expr> values, List<Expr> conditions, Pos pos) implements Concurrent {}
    /** with sel select target <= v1 when c1, v2 when c2 | c3, v3 when others; */
    public record SelAssign(Expr selector, Expr target, List<Expr> values, List<List<Expr>> choices, Pos pos) implements Concurrent {}

    // ------------------------------------------------------------------ sequential statements
    public sealed interface Seq permits SigAssign, VarAssign, If, Case, Null, For {}
    public record SigAssign(Expr target, Expr value, Pos pos) implements Seq {}
    public record VarAssign(Expr target, Expr value, Pos pos) implements Seq {}
    public record If(List<Expr> conditions, List<List<Seq>> branches, List<Seq> elseBranch, Pos pos) implements Seq {}
    /** choices null = "when others" */
    public record Case(Expr selector, List<List<Expr>> choices, List<List<Seq>> branches, Pos pos) implements Seq {}
    public record Null(Pos pos) implements Seq {}
    public record For(String var, Expr from, Expr to, boolean downto, List<Seq> body, Pos pos) implements Seq {}

    // ------------------------------------------------------------------ expressions
    public sealed interface Expr permits Name, Call, Attr, CharLit, StrLit, NumLit, Unary, Binary, Others, Paren {
        Pos pos();
    }
    public record Name(String id, Pos pos) implements Expr {}
    /** f(args) — function call, type conversion, indexed name or slice (args.size()==1 and arg is a Range-binary). */
    public record Call(String id, List<Expr> args, Pos pos) implements Expr {}
    public record Attr(String id, String attribute, Pos pos) implements Expr {}
    public record CharLit(char c, Pos pos) implements Expr {}
    /** "0101" or a bit string already expanded to binary digits */
    public record StrLit(String bits, Pos pos) implements Expr {}
    public record NumLit(long v, Pos pos) implements Expr {}
    public record Unary(String op, Expr e, Pos pos) implements Expr {}
    /** op is lower-case: and, or, +, =, "downto", "to" (ranges) … */
    public record Binary(String op, Expr a, Expr b, Pos pos) implements Expr {}
    /** (others => value) */
    public record Others(Expr value, Pos pos) implements Expr {}
    public record Paren(Expr e, Pos pos) implements Expr {}
}
