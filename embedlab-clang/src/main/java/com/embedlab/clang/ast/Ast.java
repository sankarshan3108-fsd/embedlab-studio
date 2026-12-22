package com.embedlab.clang.ast;

import java.util.ArrayList;
import java.util.List;

/** Abstract syntax tree. Nodes are mutable so semantic analysis can annotate types and resolved symbols. */
public final class Ast {
    private Ast() {}

    // ================================================================== symbols

    /** A variable: global (absolute address) or local (offset from the frame pointer). */
    public static final class Var {
        public final String name;
        public CType type;
        public boolean global, isStatic, isVolatile, isConst, isParam;
        public long address;     // globals / statics
        public int offset;       // locals: fp + offset
        public final String file;
        public final int line;
        public Expr init;
        /** Line range in which a local is in scope (for the debugger's Locals view). */
        public int scopeEndLine = Integer.MAX_VALUE;
        // ISR-sharing analysis
        public boolean readInIsr, writtenInIsr, readInMain, writtenInMain;

        public Var(String name, CType type, String file, int line) { this.name = name; this.type = type; this.file = file; this.line = line; }
    }

    public static final class Function {
        public final String name;
        public CType ret;
        public final List<Var> params = new ArrayList<>();
        public boolean variadic;
        public Block body;          // null = prototype only
        public final String file;
        public final int line;
        public int frameSize;
        public final List<Var> locals = new ArrayList<>();
        /** Non-null for interrupt service routines. */
        public String isrVector;
        public boolean calledFromIsr;
        public final List<Function> callees = new ArrayList<>();
        public int endLine;

        public Function(String name, CType ret, String file, int line) { this.name = name; this.ret = ret; this.file = file; this.line = line; }
    }

    // ================================================================== expressions

    public abstract static sealed class Expr permits IntLit, FloatLit, StrLit, Ident, Unary, Postfix, Binary, Assign, Cond,
            Call, Index, Member, Cast, SizeofType, Comma, InitList {
        public final String file;
        public final int line, col;
        /** Type after semantic analysis (arrays NOT decayed). */
        public CType type;

        Expr(String file, int line, int col) { this.file = file; this.line = line; this.col = col; }
    }

    public static final class IntLit extends Expr {
        public final long value;
        /** True for character literals like 'A' (type int in C, but print() shows them as characters). */
        public boolean isChar;
        public IntLit(String f, int l, int c, long value, CType t) { super(f, l, c); this.value = value; this.type = t; }
    }

    public static final class FloatLit extends Expr {
        public final double value;
        public FloatLit(String f, int l, int c, double value, CType t) { super(f, l, c); this.value = value; this.type = t; }
    }

    public static final class StrLit extends Expr {
        public final String value;
        public long address;     // assigned in Flash by the loader
        public StrLit(String f, int l, int c, String value) { super(f, l, c); this.value = value; }
    }

    public static final class Ident extends Expr {
        public final String name;
        public Var var;
        public Function function;
        public Long enumValue;
        public Ident(String f, int l, int c, String name) { super(f, l, c); this.name = name; }
    }

    public static final class Unary extends Expr {
        public final String op;   // - + ! ~ * & ++ -- (prefix)
        public final Expr e;
        public CType opType;
        public Unary(String f, int l, int c, String op, Expr e) { super(f, l, c); this.op = op; this.e = e; }
    }

    public static final class Postfix extends Expr {
        public final String op;   // ++ --
        public final Expr e;
        public Postfix(String f, int l, int c, String op, Expr e) { super(f, l, c); this.op = op; this.e = e; }
    }

    public static final class Binary extends Expr {
        public enum Kind { ARITH, SHIFT, COMPARE, LOGICAL, PTR_ADD, PTR_SUB, PTR_DIFF, PTR_COMPARE }
        public final String op;
        public final Expr l, r;
        public CType opType;
        public Kind kind;
        public Binary(String f, int line, int c, String op, Expr l, Expr r) { super(f, line, c); this.op = op; this.l = l; this.r = r; }
    }

    public static final class Assign extends Expr {
        public final String op;   // = += -= ...
        public final Expr target, value;
        public CType opType;      // for compound assignment
        public Binary.Kind kind;
        public Assign(String f, int l, int c, String op, Expr target, Expr value) { super(f, l, c); this.op = op; this.target = target; this.value = value; }
    }

    public static final class Cond extends Expr {
        public final Expr c, a, b;
        public Cond(String f, int l, int col, Expr c, Expr a, Expr b) { super(f, l, col); this.c = c; this.a = a; this.b = b; }
    }

    public static final class Call extends Expr {
        /** For obj.method(...) calls: the object name (e.g. "Serial"), otherwise null. */
        public final String object;
        public final String name;
        public final List<Expr> args;
        public Function function;
        public Object builtin;    // resolved builtin (interpreter-specific)
        public Call(String f, int l, int c, String object, String name, List<Expr> args) {
            super(f, l, c); this.object = object; this.name = name; this.args = args;
        }
        public String displayName() { return object == null ? name : object + "." + name; }
    }

    public static final class Index extends Expr {
        public final Expr base, index;
        public Index(String f, int l, int c, Expr base, Expr index) { super(f, l, c); this.base = base; this.index = index; }
    }

    public static final class Member extends Expr {
        public final Expr base;
        public final String name;
        public final boolean arrow;
        public CType.Struct.Field field;
        public Member(String f, int l, int c, Expr base, String name, boolean arrow) { super(f, l, c); this.base = base; this.name = name; this.arrow = arrow; }
    }

    public static final class Cast extends Expr {
        public final CType to;
        public final Expr e;
        public Cast(String f, int l, int c, CType to, Expr e) { super(f, l, c); this.to = to; this.e = e; }
    }

    public static final class SizeofType extends Expr {
        public final CType of;
        public final Expr expr;   // sizeof expr (null for sizeof(type))
        public SizeofType(String f, int l, int c, CType of, Expr expr) { super(f, l, c); this.of = of; this.expr = expr; }
    }

    public static final class Comma extends Expr {
        public final Expr l, r;
        public Comma(String f, int line, int c, Expr l, Expr r) { super(f, line, c); this.l = l; this.r = r; }
    }

    public static final class InitList extends Expr {
        public final List<Expr> items;
        public InitList(String f, int l, int c, List<Expr> items) { super(f, l, c); this.items = items; }
    }

    // ================================================================== statements

    public abstract static sealed class Stmt permits Block, ExprStmt, DeclStmt, If, While, DoWhile, For, Switch, Case, Break,
            Continue, Return, Empty, InlineAsm {
        public final String file;
        public final int line;
        Stmt(String file, int line) { this.file = file; this.line = line; }
    }

    public static final class Block extends Stmt {
        public final List<Stmt> stmts;
        public int endLine;
        public Block(String f, int l, List<Stmt> stmts) { super(f, l); this.stmts = stmts; }
    }

    public static final class ExprStmt extends Stmt {
        public final Expr e;
        public ExprStmt(String f, int l, Expr e) { super(f, l); this.e = e; }
    }

    public static final class DeclStmt extends Stmt {
        public final List<Var> vars;
        public DeclStmt(String f, int l, List<Var> vars) { super(f, l); this.vars = vars; }
    }

    public static final class If extends Stmt {
        public final Expr cond;
        public final Stmt then, otherwise;
        public If(String f, int l, Expr cond, Stmt then, Stmt otherwise) { super(f, l); this.cond = cond; this.then = then; this.otherwise = otherwise; }
    }

    public static final class While extends Stmt {
        public final Expr cond;
        public final Stmt body;
        public While(String f, int l, Expr cond, Stmt body) { super(f, l); this.cond = cond; this.body = body; }
    }

    public static final class DoWhile extends Stmt {
        public final Stmt body;
        public final Expr cond;
        public DoWhile(String f, int l, Stmt body, Expr cond) { super(f, l); this.body = body; this.cond = cond; }
    }

    public static final class For extends Stmt {
        public final Stmt init;
        public final Expr cond, step;
        public final Stmt body;
        public For(String f, int l, Stmt init, Expr cond, Expr step, Stmt body) { super(f, l); this.init = init; this.cond = cond; this.step = step; this.body = body; }
    }

    public static final class Switch extends Stmt {
        public final Expr expr;
        public final Block body;
        public Switch(String f, int l, Expr expr, Block body) { super(f, l); this.expr = expr; this.body = body; }
    }

    /** A case or default label inside a switch body (value null = default). */
    public static final class Case extends Stmt {
        public final Expr valueExpr;
        public Long value;
        public Case(String f, int l, Expr valueExpr) { super(f, l); this.valueExpr = valueExpr; }
    }

    public static final class Break extends Stmt { public Break(String f, int l) { super(f, l); } }
    public static final class Continue extends Stmt { public Continue(String f, int l) { super(f, l); } }

    public static final class Return extends Stmt {
        public final Expr value;
        public Return(String f, int l, Expr value) { super(f, l); this.value = value; }
    }

    public static final class Empty extends Stmt { public Empty(String f, int l) { super(f, l); } }

    /** GNU inline assembly: {@code __asm__ volatile ("MLA %0, %1, %2, %0" : "+r" (acc) : "r" (s), "r" (w));} */
    public static final class InlineAsm extends Stmt {
        public record Operand(String constraint, Expr expr) {}
        public final String template;
        public final List<Operand> outputs, inputs;
        public final List<String> clobbers;
        public InlineAsm(String f, int l, String template, List<Operand> outputs, List<Operand> inputs, List<String> clobbers) {
            super(f, l); this.template = template; this.outputs = outputs; this.inputs = inputs; this.clobbers = clobbers;
        }
    }

    // ================================================================== translation unit

    public static final class Unit {
        public final List<Var> globals = new ArrayList<>();
        public final List<Function> functions = new ArrayList<>();
        public final List<StrLit> strings = new ArrayList<>();
        /** Object declarations like {@code Servo s;} or {@code LiquidCrystal lcd(12, 11, 5, 4, 3, 2);}. */
        public final List<ObjectDecl> objects = new ArrayList<>();
    }

    public record ObjectDecl(String className, String name, List<Expr> args, String file, int line) {}
}
