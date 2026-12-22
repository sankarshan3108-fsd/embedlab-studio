package com.embedlab.clang.parse;

import com.embedlab.clang.CompileException;
import com.embedlab.clang.Diagnostic;
import com.embedlab.clang.ast.Ast;
import com.embedlab.clang.ast.Ast.*;
import com.embedlab.clang.ast.CType;
import com.embedlab.clang.lex.Token;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Recursive-descent parser for EmbedLab's Embedded-C subset. Stops at the first error with a precise message. */
public final class Parser {

    private static final Set<String> TYPE_KEYWORDS = Set.of("void", "char", "short", "int", "long", "signed", "unsigned",
            "float", "double", "bool", "_Bool", "struct", "enum", "union", "const", "volatile", "static", "extern", "register",
            "inline", "typedef", "auto");
    private static final Set<String> UNSUPPORTED_KEYWORDS = Set.of("goto", "union");
    private static final Set<String> ASM_KEYWORDS = Set.of("asm", "__asm", "__asm__");

    private final List<Token> t;
    private int p;
    private final Unit unit = new Unit();
    private final Map<String, CType> typedefs = new HashMap<>();
    private final Map<String, CType.Struct> structs = new HashMap<>();
    private final Map<String, Long> enumConsts = new HashMap<>();
    private final Set<String> classNames;
    private final Set<String> objectNames = new HashSet<>();
    /** const integer variables with constant initialisers: allowed as array sizes in C++ (Arduino sketches). */
    private final Map<String, Long> constInts = new HashMap<>();
    private boolean cpp = true;
    private int hiddenVars;

    public Parser(List<Token> tokens, Set<String> classNames, Set<String> builtinObjects) {
        this.t = tokens;
        this.classNames = classNames;
        this.objectNames.addAll(builtinObjects);
    }

    public Map<String, Long> enumConstants() { return enumConsts; }

    /** C++ rules (Arduino sketches) or C rules (LPC2148 programs). */
    public Parser cpp(boolean on) { cpp = on; return this; }

    // ------------------------------------------------------------------ token helpers

    private Token peek() { return t.get(p); }
    private Token peek(int k) { return t.get(Math.min(p + k, t.size() - 1)); }
    private Token next() { return t.get(p++); }
    private boolean at(String s) { return peek().is(s) && peek().kind() != Token.Kind.STRING; }
    private boolean accept(String s) { if (at(s)) { p++; return true; } return false; }

    private CompileException err(Token at, String msg, String hint) {
        return new CompileException(Diagnostic.error(at.file(), at.line(), at.col(), msg, hint));
    }

    private Token expect(String s, String context) throws CompileException {
        if (at(s)) return next();
        Token got = peek();
        Token prev = p > 0 ? t.get(p - 1) : got;
        if (s.equals(";")) {
            // report at the end of the previous token: that is where the ';' is missing
            throw new CompileException(Diagnostic.error(prev.file(), prev.line(), prev.col() + prev.text().length(),
                    "Missing ';' " + context + ".", "Add a semicolon at the end of line " + prev.line() + "."));
        }
        if (s.equals(")") || s.equals("]") || s.equals("}")) {
            throw err(got, "Expected '" + s + "' " + context + " but found " + got + ".", "Check that every bracket is closed.");
        }
        throw err(got, "Expected '" + s + "' " + context + " but found " + got + ".", "");
    }

    private String ident(String what) throws CompileException {
        Token x = peek();
        if (x.kind() != Token.Kind.IDENT || TYPE_KEYWORDS.contains(x.text()))
            throw err(x, "Expected " + what + " but found " + x + ".", "");
        p++;
        return x.text();
    }

    // ------------------------------------------------------------------ top level

    public Unit parse() throws CompileException {
        while (peek().kind() != Token.Kind.EOF) externalDecl();
        return unit;
    }

    private boolean startsType() {
        Token x = peek();
        if (x.kind() != Token.Kind.IDENT) return false;
        return TYPE_KEYWORDS.contains(x.text()) || typedefs.containsKey(x.text());
    }

    private void externalDecl() throws CompileException {
        Token start = peek();
        if (accept(";")) return;
        if (start.is("ISR") && peek(1).is("(")) { isrDefinition(); return; }
        if (start.kind() == Token.Kind.IDENT && classNames.contains(start.text())) { objectDecl(true); return; }
        unsupportedCheck(start);
        if (!startsType()) {
            if (start.kind() == Token.Kind.IDENT && peek(1).kind() == Token.Kind.IDENT)
                throw err(start, "Unknown type '" + start.text() + "'.", hintForType(start.text()));
            if (start.kind() == Token.Kind.IDENT && peek(1).is("("))
                throw err(start, "Function '" + start.text() + "' needs a return type, or this call is outside a function.",
                        "Write e.g. 'void " + start.text() + "(void) { ... }', or move the call into main()/setup().");
            throw err(start, "Unexpected " + start + " outside of a function.", "Statements must be inside a function such as main() or loop().");
        }
        Spec spec = specifiers();
        if (spec.typedef) { typedefDecl(spec); return; }
        if (accept(";")) return;   // struct/enum definition only
        while (true) {
            Declarator d = declarator(spec.type);
            if (d.funcParams != null) {
                Function f = new Function(d.name, d.type, d.tok.file(), d.tok.line());
                f.params.addAll(d.funcParams);
                f.variadic = d.variadic;
                String attr = spec.interrupt;
                while (at("__attribute__")) { next(); String k = attribute(); if (k != null) attr = k; }
                if (attr != null) f.isrVector = d.name;          // handler registered by name (VIC / CMSIS naming)
                if (accept("__interrupt")) {
                    if (accept("(")) { f.isrVector = ident("interrupt vector"); expect(")", "after the vector name"); }
                    else f.isrVector = d.name.startsWith("ISR_") ? d.name.substring(4) + "_vect" : d.name;
                }
                if (at("{")) {
                    f.body = block();
                    f.endLine = f.body.endLine;
                    unit.functions.add(f);
                    return;
                }
                unit.functions.add(f);   // prototype
            } else {
                Var v = new Var(d.name, d.type, d.tok.file(), d.tok.line());
                v.global = true;
                v.isStatic = spec.isStatic;
                v.isVolatile = spec.isVolatile;
                v.isConst = spec.isConst;
                if (accept("=")) v.init = initializer();
                fixArrayLength(v);
                rememberConst(v);
                if (!spec.isExtern || v.init != null) unit.globals.add(v);
            }
            if (accept(",")) continue;
            expect(";", "after the declaration");
            return;
        }
    }

    private String hintForType(String name) {
        if (name.matches("u?int(8|16|32|64)_t") || name.equals("size_t")) return "Add #include <stdint.h> (or #include <Arduino.h>) at the top.";
        if (name.equals("bool")) return "bool is built in; check the spelling.";
        if (classNames.stream().anyMatch(c -> c.equalsIgnoreCase(name))) return "Class names are case-sensitive.";
        return "Check the spelling, or declare it with typedef/struct before using it.";
    }

    private void unsupportedCheck(Token x) throws CompileException {
        if (x.kind() != Token.Kind.IDENT) return;
        if (UNSUPPORTED_KEYWORDS.contains(x.text()))
            throw err(x, "'" + x.text() + "' is not supported in EmbedLab's C subset.",
                    x.text().equals("goto") ? "Use loops with break/continue instead." : "Use a struct or separate variables instead.");
    }

    private void isrDefinition() throws CompileException {
        Token start = next();   // ISR
        expect("(", "after ISR");
        String vector = ident("interrupt vector such as TIM0_vect");
        expect(")", "after the vector name");
        Function f = new Function("ISR(" + vector + ")", CType.VOID, start.file(), start.line());
        f.isrVector = vector;
        if (!at("{")) throw err(peek(), "ISR(" + vector + ") must be followed by a { body }.", "");
        f.body = block();
        f.endLine = f.body.endLine;
        unit.functions.add(f);
    }

    private void objectDecl(boolean global) throws CompileException {
        Token cls = next();
        while (true) {
            Token nameTok = peek();
            String name = ident("object name");
            List<Expr> args = new ArrayList<>();
            if (accept("(")) {
                if (!at(")")) {
                    do args.add(assignment()); while (accept(","));
                }
                expect(")", "after the constructor arguments");
            }
            objectNames.add(name);
            unit.objects.add(new ObjectDecl(cls.text(), name, args, nameTok.file(), nameTok.line()));
            if (accept(",")) continue;
            expect(";", "after the object declaration");
            if (!global) { /* local objects behave like globals in EmbedLab */ }
            return;
        }
    }

    private void typedefDecl(Spec spec) throws CompileException {
        while (true) {
            Declarator d = declarator(spec.type);
            typedefs.put(d.name, d.type);
            if (accept(",")) continue;
            expect(";", "after the typedef");
            return;
        }
    }

    // ------------------------------------------------------------------ declarations

    private static final class Spec {
        CType type;
        boolean isStatic, isVolatile, isConst, typedef, isExtern;
        /** "IRQ" / "FIQ" from __attribute__((interrupt("IRQ"))), else null. */
        String interrupt;
    }

    /** Skips __attribute__((...)); returns the interrupt kind if it is an interrupt attribute. */
    private String attribute() throws CompileException {
        expect("(", "after __attribute__");
        int depth = 1;
        String kind = null;
        boolean sawInterrupt = false;
        while (depth > 0) {
            Token x = next();
            if (x.kind() == Token.Kind.EOF) throw err(x, "Unclosed __attribute__((...)).", "");
            if (x.kind() == Token.Kind.PUNCT && x.is("(")) depth++;
            else if (x.kind() == Token.Kind.PUNCT && x.is(")")) depth--;
            else if (x.kind() == Token.Kind.IDENT && (x.is("interrupt") || x.is("isr") || x.is("__interrupt__"))) { sawInterrupt = true; kind = "IRQ"; }
            else if (sawInterrupt && x.kind() == Token.Kind.STRING) kind = x.text().toUpperCase();
        }
        return kind;
    }

    private Spec specifiers() throws CompileException {
        Spec s = new Spec();
        int signedness = 0;   // 1 signed, 2 unsigned
        int longs = 0;
        String base = null;
        Token first = peek();
        while (true) {
            Token x = peek();
            if (x.kind() != Token.Kind.IDENT) break;
            String w = x.text();
            switch (w) {
                case "static" -> s.isStatic = true;
                case "extern" -> s.isExtern = true;
                case "register", "inline", "auto" -> { }
                case "__attribute__" -> { p++; String k = attribute(); if (k != null) s.interrupt = k; continue; }
                case "volatile" -> s.isVolatile = true;
                case "const" -> s.isConst = true;
                case "typedef" -> s.typedef = true;
                case "signed" -> signedness = 1;
                case "unsigned" -> signedness = 2;
                case "long" -> longs++;
                case "short", "char", "int", "void", "float", "double", "bool", "_Bool" -> {
                    if (base != null && !(base.equals("int") || w.equals("int")))
                        throw err(x, "Two types in one declaration ('" + base + "' and '" + w + "').", "Remove one of them.");
                    if (base == null || !w.equals("int")) base = w;
                }
                case "struct" -> { p++; s.type = structSpec(); continue; }
                case "union" -> throw err(x, "'union' is not supported in EmbedLab's C subset.", "Use a struct or separate variables.");
                case "enum" -> { p++; s.type = enumSpec(); continue; }
                default -> {
                    if (base == null && s.type == null && signedness == 0 && longs == 0 && typedefs.containsKey(w)) {
                        s.type = typedefs.get(w);
                        p++;
                        continue;
                    }
                    return finish(s, base, signedness, longs, first);
                }
            }
            p++;
        }
        return finish(s, base, signedness, longs, first);
    }

    private Spec finish(Spec s, String base, int signedness, int longs, Token at) throws CompileException {
        if (s.type != null) return s;
        if (base == null && signedness == 0 && longs == 0) {
            if (s.isConst || s.isVolatile || s.isStatic) { s.type = CType.INT; return s; }
            throw err(at, "Missing type.", "e.g. int x;  uint8_t y;");
        }
        boolean u = signedness == 2;
        String b = base == null ? "int" : base;
        s.type = switch (b) {
            case "void" -> CType.VOID;
            case "bool", "_Bool" -> CType.BOOL;
            case "char" -> signedness == 0 ? CType.CHAR : u ? CType.UCHAR : CType.SCHAR;
            case "short" -> u ? CType.USHORT : CType.SHORT;
            case "float" -> CType.FLOAT;
            case "double" -> CType.DOUBLE;
            default -> longs >= 2 ? (u ? CType.ULLONG : CType.LLONG) : longs == 1 ? (u ? CType.ULONG : CType.LONG) : (u ? CType.UINT : CType.INT);
        };
        return s;
    }

    private CType structSpec() throws CompileException {
        String tag = peek().kind() == Token.Kind.IDENT && !at("{") ? next().text() : null;
        CType.Struct st = tag != null ? structs.computeIfAbsent(tag, CType.Struct::new) : new CType.Struct(null);
        if (accept("{")) {
            if (st.complete) throw err(peek(), "struct " + tag + " is defined twice.", "Give the second struct a different name.");
            List<String> names = new ArrayList<>();
            List<CType> types = new ArrayList<>();
            while (!accept("}")) {
                Spec fs = specifiers();
                do {
                    Declarator d = declarator(fs.type);
                    if (accept(":")) throw err(peek(), "Bit-fields are not supported.", "Use masks and shifts on an integer field instead.");
                    names.add(d.name);
                    types.add(d.type);
                } while (accept(","));
                expect(";", "after the struct member");
            }
            st.layout(names, types);
        }
        return st;
    }

    private CType enumSpec() throws CompileException {
        if (peek().kind() == Token.Kind.IDENT && !at("{")) next();
        if (accept("{")) {
            long v = 0;
            while (!accept("}")) {
                String n = ident("enumerator name");
                if (accept("=")) v = constInt(conditional(), "enum value");
                enumConsts.put(n, v);
                v++;
                if (!accept(",")) { expect("}", "at the end of the enum"); break; }
            }
        }
        return CType.INT;
    }

    private static final class Declarator {
        String name;
        CType type;
        Token tok;
        List<Var> funcParams;
        boolean variadic;
    }

    private Declarator declarator(CType base) throws CompileException {
        CType type = base;
        while (accept("*")) {
            while (accept("const") || accept("volatile")) { /* qualifiers on the pointer */ }
            type = new CType.Ptr(type);
        }
        Declarator d = new Declarator();
        if (at("(") && peek(1).is("*")) throw err(peek(), "Function pointers are not supported in EmbedLab's C subset.",
                "Pass the function name directly to attachInterrupt(), or use a switch to choose what to call.");
        d.tok = peek();
        d.name = (peek().kind() == Token.Kind.IDENT && !TYPE_KEYWORDS.contains(peek().text())) ? next().text() : null;
        if (d.name == null) throw err(peek(), "Expected a name in the declaration but found " + peek() + ".", "");
        if (accept("(")) {
            d.funcParams = new ArrayList<>();
            if (!(at("void") && peek(1).is(")")) && !at(")")) {
                do {
                    if (accept("...")) { d.variadic = true; break; }
                    Spec ps = specifiers();
                    Declarator pd = declaratorOptionalName(ps.type);
                    CType pt = pd.type instanceof CType.Arr a ? new CType.Ptr(a.elem) : pd.type;
                    Var pv = new Var(pd.name == null ? "_" + d.funcParams.size() : pd.name, pt, pd.tok.file(), pd.tok.line());
                    pv.isParam = true;
                    pv.isVolatile = ps.isVolatile;
                    pv.isConst = ps.isConst;
                    d.funcParams.add(pv);
                } while (accept(","));
            } else if (at("void")) next();
            expect(")", "after the parameter list");
            d.type = type;
            return d;
        }
        d.type = arraySuffix(type);
        return d;
    }

    private Declarator declaratorOptionalName(CType base) throws CompileException {
        CType type = base;
        while (accept("*")) {
            while (accept("const") || accept("volatile")) { }
            type = new CType.Ptr(type);
        }
        Declarator d = new Declarator();
        d.tok = peek();
        if (peek().kind() == Token.Kind.IDENT && !TYPE_KEYWORDS.contains(peek().text())) d.name = next().text();
        d.type = arraySuffix(type);
        return d;
    }

    private CType arraySuffix(CType type) throws CompileException {
        List<Integer> dims = new ArrayList<>();
        while (accept("[")) {
            if (accept("]")) { dims.add(-1); continue; }
            Token at = peek();
            long n = constInt(conditional(), "array size");
            if (n <= 0 || n > 65536) throw err(at, "Array size must be between 1 and 65536 (got " + n + ").", "Large arrays do not fit in the SRAM of a microcontroller.");
            dims.add((int) n);
            expect("]", "after the array size");
        }
        for (int i = dims.size() - 1; i >= 0; i--) type = new CType.Arr(type, dims.get(i));
        return type;
    }

    private void fixArrayLength(Var v) throws CompileException {
        if (v.type instanceof CType.Arr a && a.length < 0) {
            if (v.init instanceof InitList il) a.length = il.items.size();
            else if (v.init instanceof StrLit s) a.length = s.value.length() + 1;
            else throw new CompileException(Diagnostic.error(v.file, v.line, 1, "Array '" + v.name + "' needs a size or an initializer.",
                    "e.g. int values[10];  or  int values[] = {1, 2, 3};"));
        }
    }

    private Expr initializer() throws CompileException {
        if (at("{")) {
            Token open = next();
            List<Expr> items = new ArrayList<>();
            while (!accept("}")) {
                items.add(initializer());
                if (!accept(",")) { expect("}", "at the end of the initializer list"); break; }
            }
            return new InitList(open.file(), open.line(), open.col(), items);
        }
        return assignment();
    }

    // ------------------------------------------------------------------ constant expressions

    private void rememberConst(Var v) {
        if (!v.isConst || !(v.type instanceof CType.Int) || v.init == null || v.init instanceof InitList) return;
        Long c = ConstEval.eval(v.init, merged());
        if (c != null) constInts.put(v.name, ((CType.Int) v.type).normalize(c));
    }

    private Map<String, Long> merged() {
        if (!cpp || constInts.isEmpty()) return enumConsts;
        Map<String, Long> m = new HashMap<>(constInts);
        m.putAll(enumConsts);
        return m;
    }

    private long constInt(Expr e, String what) throws CompileException {
        Long v = ConstEval.eval(e, merged());
        if (v == null) throw new CompileException(Diagnostic.error(e.file, e.line, e.col,
                "The " + what + " must be a constant number.", cpp ? "Use a literal, a #define, an enum constant or a const int with a constant value."
                : "Use a literal, a #define or an enum constant (in C a const variable is not a constant expression)."));
        return v;
    }

    // ------------------------------------------------------------------ statements

    private Block block() throws CompileException {
        Token open = expect("{", "to start the block");
        List<Stmt> list = new ArrayList<>();
        while (!at("}")) {
            if (peek().kind() == Token.Kind.EOF)
                throw err(open, "The block opened with '{' on line " + open.line() + " is never closed.", "Add a matching '}'.");
            list.add(statement());
        }
        Token close = next();
        Block b = new Block(open.file(), open.line(), list);
        b.endLine = close.line();
        return b;
    }

    private Stmt statement() throws CompileException {
        Token x = peek();
        unsupportedCheck(x);
        if (x.kind() == Token.Kind.IDENT && ASM_KEYWORDS.contains(x.text())) return inlineAsm();
        if (at("{")) return block();
        if (accept(";")) return new Empty(x.file(), x.line());
        if (x.kind() == Token.Kind.IDENT) {
            switch (x.text()) {
                case "if" -> {
                    next();
                    expect("(", "after 'if'");
                    Expr c = expression();
                    expect(")", "after the if condition");
                    Stmt then = statement();
                    Stmt other = accept("else") ? statement() : null;
                    return new If(x.file(), x.line(), c, then, other);
                }
                case "while" -> {
                    next();
                    expect("(", "after 'while'");
                    Expr c = expression();
                    expect(")", "after the while condition");
                    return new While(x.file(), x.line(), c, statement());
                }
                case "do" -> {
                    next();
                    Stmt body = statement();
                    if (!accept("while")) throw err(peek(), "Expected 'while' after the do { } body.", "do { ... } while (condition);");
                    expect("(", "after 'while'");
                    Expr c = expression();
                    expect(")", "after the condition");
                    expect(";", "after do-while");
                    return new DoWhile(x.file(), x.line(), body, c);
                }
                case "for" -> {
                    next();
                    expect("(", "after 'for'");
                    Stmt range = rangeFor(x);
                    if (range != null) return range;
                    Stmt init;
                    if (accept(";")) init = null;
                    else if (startsType()) init = localDecl();
                    else { init = new ExprStmt(x.file(), x.line(), expression()); expect(";", "after the for-loop initialisation"); }
                    Expr c = at(";") ? null : expression();
                    expect(";", "after the for-loop condition");
                    Expr step = at(")") ? null : expression();
                    expect(")", "to close the for(...)");
                    return new For(x.file(), x.line(), init, c, step, statement());
                }
                case "switch" -> {
                    next();
                    expect("(", "after 'switch'");
                    Expr e = expression();
                    expect(")", "after the switch value");
                    if (!at("{")) throw err(peek(), "switch needs a { } body with case labels.", "");
                    return new Switch(x.file(), x.line(), e, block());
                }
                case "case" -> {
                    next();
                    Expr v = conditional();
                    expect(":", "after the case value");
                    return new Case(x.file(), x.line(), v);
                }
                case "default" -> {
                    next();
                    expect(":", "after 'default'");
                    return new Case(x.file(), x.line(), null);
                }
                case "break" -> { next(); expect(";", "after 'break'"); return new Break(x.file(), x.line()); }
                case "continue" -> { next(); expect(";", "after 'continue'"); return new Continue(x.file(), x.line()); }
                case "return" -> {
                    next();
                    Expr v = at(";") ? null : expression();
                    expect(";", "after the return statement");
                    return new Return(x.file(), x.line(), v);
                }
                default -> { }
            }
            if (classNames.contains(x.text()) && peek(1).kind() == Token.Kind.IDENT) {
                objectDecl(false);
                return new Empty(x.file(), x.line());
            }
            if (startsType()) return localDecl();
            if (peek(1).kind() == Token.Kind.IDENT && !peek(1).is("=") && Character.isLetter(x.text().charAt(0))
                    && !objectNames.contains(x.text()) && (peek(2).is(";") || peek(2).is("=") || peek(2).is("[")))
                throw err(x, "Unknown type '" + x.text() + "'.", hintForType(x.text()));
        }
        Expr e = expression();
        expect(";", "after the statement");
        return new ExprStmt(x.file(), x.line(), e);
    }

    /**
     * C++ range-based for over an array: {@code for (T v : arr) body} becomes
     * {@code for (int i = 0; i < sizeof(arr) / sizeof(arr[0]); i++) { T v = arr[i]; body }}.
     */
    private Stmt rangeFor(Token forTok) throws CompileException {
        int save = p;
        if (!startsType()) return null;
        Spec spec = specifiers();
        Declarator d;
        try {
            d = declaratorOptionalName(spec.type);
        } catch (CompileException e) { p = save; return null; }
        if (d.name == null || !at(":")) { p = save; return null; }
        next();
        Token arrTok = peek();
        String arr = ident("the array to loop over");
        expect(")", "to close the for(... : ...)");
        Stmt body = statement();
        String f = forTok.file();
        int l = forTok.line(), c = forTok.col();
        String idx = "__range_i" + (hiddenVars++);
        Var iv = new Var(idx, CType.INT, f, l);
        iv.init = new IntLit(f, l, c, 0, CType.INT);
        Stmt init = new DeclStmt(f, l, new ArrayList<>(List.of(iv)));
        Expr count = new Binary(f, l, c, "/", new SizeofType(f, l, c, null, new Ident(f, l, c, arr)),
                new SizeofType(f, l, c, null, new Index(f, l, c, new Ident(f, l, c, arr), new IntLit(f, l, c, 0, CType.INT))));
        Expr cond = new Binary(f, l, c, "<", new Ident(f, l, c, idx), count);
        Expr step = new Postfix(f, l, c, "++", new Ident(f, l, c, idx));
        Var ev = new Var(d.name, d.type, d.tok.file(), d.tok.line());
        ev.isConst = spec.isConst;
        ev.init = new Index(arrTok.file(), arrTok.line(), arrTok.col(), new Ident(f, l, c, arr), new Ident(f, l, c, idx));
        Block b = new Block(f, l, new ArrayList<>(List.of(new DeclStmt(f, l, new ArrayList<>(List.of(ev))), body)));
        b.endLine = body instanceof Block bb ? bb.endLine : l;
        return new For(f, l, init, cond, step, b);
    }

    /** {@code __asm__ [volatile] ("template" [: outputs [: inputs [: clobbers]]]);} */
    private Stmt inlineAsm() throws CompileException {
        Token start = next();
        while (accept("volatile") || accept("__volatile__")) { }
        expect("(", "after " + start.text());
        StringBuilder tmpl = new StringBuilder();
        if (peek().kind() != Token.Kind.STRING) throw err(peek(), "Inline assembly needs a string with the instruction(s).",
                "e.g. __asm__ volatile (\"MLA %0, %1, %2, %0\" : \"+r\" (acc) : \"r\" (s), \"r\" (w));");
        while (peek().kind() == Token.Kind.STRING) tmpl.append(next().text());
        List<InlineAsm.Operand> outs = new ArrayList<>(), ins = new ArrayList<>();
        List<String> clob = new ArrayList<>();
        if (accept(":")) {
            asmOperands(outs);
            if (accept(":")) {
                asmOperands(ins);
                if (accept(":")) {
                    while (peek().kind() == Token.Kind.STRING) { clob.add(next().text()); if (!accept(",")) break; }
                }
            }
        }
        expect(")", "to close the inline assembly");
        expect(";", "after the inline assembly");
        return new InlineAsm(start.file(), start.line(), tmpl.toString(), outs, ins, clob);
    }

    private void asmOperands(List<InlineAsm.Operand> list) throws CompileException {
        if (at(":") || at(")")) return;
        do {
            if (peek().kind() != Token.Kind.STRING) throw err(peek(), "Expected an operand constraint such as \"r\" or \"+r\".", "");
            String cons = next().text();
            expect("(", "after the operand constraint");
            Expr e = expression();
            expect(")", "after the operand");
            list.add(new InlineAsm.Operand(cons, e));
        } while (accept(","));
    }

    private Stmt localDecl() throws CompileException {
        Token start = peek();
        Spec spec = specifiers();
        if (spec.typedef) { typedefDecl(spec); return new Empty(start.file(), start.line()); }
        List<Var> vars = new ArrayList<>();
        if (accept(";")) return new Empty(start.file(), start.line());
        do {
            Declarator d = declarator(spec.type);
            if (d.funcParams != null) throw err(d.tok, "Functions cannot be declared inside another function.", "Move it outside, above main().");
            Var v = new Var(d.name, d.type, d.tok.file(), d.tok.line());
            v.isStatic = spec.isStatic;
            v.isVolatile = spec.isVolatile;
            v.isConst = spec.isConst;
            if (accept("=")) v.init = initializer();
            fixArrayLength(v);
            rememberConst(v);
            vars.add(v);
        } while (accept(","));
        expect(";", "after the declaration");
        return new DeclStmt(start.file(), start.line(), vars);
    }

    // ------------------------------------------------------------------ expressions

    public Expr expression() throws CompileException {
        Expr e = assignment();
        while (at(",")) {
            Token c = next();
            e = new Comma(c.file(), c.line(), c.col(), e, assignment());
        }
        return e;
    }

    private static final Set<String> ASSIGN_OPS = Set.of("=", "+=", "-=", "*=", "/=", "%=", "&=", "|=", "^=", "<<=", ">>=");

    private Expr assignment() throws CompileException {
        Expr l = conditional();
        if (peek().kind() == Token.Kind.PUNCT && ASSIGN_OPS.contains(peek().text())) {
            Token op = next();
            Expr r = assignment();
            return new Assign(op.file(), op.line(), op.col(), op.text(), l, r);
        }
        return l;
    }

    private Expr conditional() throws CompileException {
        Expr c = binary(0);
        if (at("?")) {
            Token q = next();
            Expr a = expression();
            expect(":", "in the ?: expression");
            Expr b = conditional();
            return new Cond(q.file(), q.line(), q.col(), c, a, b);
        }
        return c;
    }

    private static final List<List<String>> LEVELS = List.of(List.of("||"), List.of("&&"), List.of("|"), List.of("^"), List.of("&"),
            List.of("==", "!="), List.of("<", ">", "<=", ">="), List.of("<<", ">>"), List.of("+", "-"), List.of("*", "/", "%"));

    private Expr binary(int level) throws CompileException {
        if (level == LEVELS.size()) return unary();
        Expr l = binary(level + 1);
        while (true) {
            Token op = peek();
            if (op.kind() != Token.Kind.PUNCT || !LEVELS.get(level).contains(op.text())) return l;
            next();
            Expr r = binary(level + 1);
            l = new Binary(op.file(), op.line(), op.col(), op.text(), l, r);
        }
    }

    private boolean castAhead() {
        if (!at("(")) return false;
        Token n = peek(1);
        return n.kind() == Token.Kind.IDENT && (TYPE_KEYWORDS.contains(n.text()) || typedefs.containsKey(n.text()))
                && !n.is("static") && !n.is("typedef");
    }

    private CType typeName() throws CompileException {
        Spec s = specifiers();
        Declarator d = declaratorOptionalName(s.type);
        return d.type;
    }

    private Expr unary() throws CompileException {
        Token x = peek();
        if (x.kind() == Token.Kind.PUNCT) {
            switch (x.text()) {
                case "-", "+", "!", "~", "*", "&" -> { next(); return new Unary(x.file(), x.line(), x.col(), x.text(), castOrUnary()); }
                case "++", "--" -> { next(); return new Unary(x.file(), x.line(), x.col(), x.text(), unary()); }
                default -> { }
            }
        }
        if (x.is("sizeof")) {
            next();
            if (castAhead()) {
                next();
                CType ty = typeName();
                expect(")", "after the type in sizeof");
                return new SizeofType(x.file(), x.line(), x.col(), ty, null);
            }
            Expr e = unary();
            return new SizeofType(x.file(), x.line(), x.col(), null, e);
        }
        return castOrPostfix();
    }

    private Expr castOrUnary() throws CompileException {
        return castAhead() ? castOrPostfix() : unary();
    }

    private Expr castOrPostfix() throws CompileException {
        if (castAhead()) {
            Token open = next();
            CType ty = typeName();
            expect(")", "after the cast type");
            if (at("{")) throw err(peek(), "Compound literals are not supported.", "Declare a variable first.");
            return new Cast(open.file(), open.line(), open.col(), ty, unary());
        }
        return postfix(primary());
    }

    private Expr postfix(Expr e) throws CompileException {
        while (true) {
            Token x = peek();
            if (accept("[")) {
                Expr idx = expression();
                expect("]", "after the array index");
                e = new Index(x.file(), x.line(), x.col(), e, idx);
            } else if (at("(")) {
                if (!(e instanceof Ident id)) throw err(x, "Only named functions can be called.", "Function pointers are not supported.");
                next();
                e = new Call(id.file, id.line, id.col, null, id.name, args());
            } else if (at(".") || at("->")) {
                boolean arrow = next().is("->");
                Token nm = peek();
                String name = ident("member name");
                if (!arrow && e instanceof Ident obj && objectNames.contains(obj.name) && at("(")) {
                    next();
                    e = new Call(obj.file, obj.line, obj.col, obj.name, name, args());
                } else {
                    e = new Member(nm.file(), nm.line(), nm.col(), e, name, arrow);
                }
            } else if (at("++") || at("--")) {
                next();
                e = new Postfix(x.file(), x.line(), x.col(), x.text(), e);
            } else return e;
        }
    }

    private List<Expr> args() throws CompileException {
        List<Expr> a = new ArrayList<>();
        if (!at(")")) {
            do a.add(assignment()); while (accept(","));
        }
        expect(")", "after the function arguments");
        return a;
    }

    private Expr primary() throws CompileException {
        Token x = next();
        switch (x.kind()) {
            case INT -> {
                CType ty = literalType(x);
                return new IntLit(x.file(), x.line(), x.col(), ((CType.Int) ty).normalize(x.intValue()), ty);
            }
            case CHAR -> {
                IntLit lit = new IntLit(x.file(), x.line(), x.col(), (byte) x.intValue(), CType.INT);
                lit.isChar = true;
                return lit;
            }
            case FLOAT -> { return new FloatLit(x.file(), x.line(), x.col(), x.floatValue(), x.floatSuffix() ? CType.FLOAT : CType.DOUBLE); }
            case STRING -> {
                StringBuilder sb = new StringBuilder(x.text());
                while (peek().kind() == Token.Kind.STRING) sb.append(next().text());   // adjacent literals concatenate
                StrLit s = new StrLit(x.file(), x.line(), x.col(), sb.toString());
                unit.strings.add(s);
                return s;
            }
            case IDENT -> {
                if (x.is("true")) return new IntLit(x.file(), x.line(), x.col(), 1, CType.BOOL);
                if (x.is("false")) return new IntLit(x.file(), x.line(), x.col(), 0, CType.BOOL);
                if (x.is("NULL")) return new Cast(x.file(), x.line(), x.col(), new CType.Ptr(CType.VOID), new IntLit(x.file(), x.line(), x.col(), 0, CType.INT));
                if (TYPE_KEYWORDS.contains(x.text()))
                    throw err(x, "Unexpected type keyword '" + x.text() + "' in an expression.", "Declarations go at the start of a statement.");
                return new Ident(x.file(), x.line(), x.col(), x.text());
            }
            case PUNCT -> {
                if (x.is("(")) {
                    Expr e = expression();
                    expect(")", "to close the parenthesis");
                    return e;
                }
                throw err(x, "Unexpected " + x + ".", x.is(")") ? "There may be an extra ')' or a missing value." : "");
            }
            case EOF -> throw err(x, "Unexpected end of file.", "A '}' or ';' may be missing.");
            default -> throw err(x, "Unexpected " + x + ".", "");
        }
    }

    /** C rules: an unsuffixed decimal is int if it fits, else long long; hex may become unsigned. */
    private static CType literalType(Token x) {
        long v = x.intValue();
        boolean hex = x.text().startsWith("0x") || x.text().startsWith("0X") || x.text().startsWith("0b") || x.text().startsWith("0B")
                || (x.text().length() > 1 && x.text().startsWith("0"));
        boolean u = x.unsignedSuffix();
        boolean ll = x.text().toLowerCase().contains("ll");
        if (ll) return u ? CType.ULLONG : CType.LLONG;
        if (u) return (v >= 0 && v <= 0xFFFF_FFFFL) ? CType.UINT : CType.ULLONG;
        if (v >= 0 && v <= Integer.MAX_VALUE) return CType.INT;
        if (hex && v >= 0 && v <= 0xFFFF_FFFFL) return CType.UINT;
        return v >= 0 ? CType.LLONG : CType.ULLONG;
    }

    public Unit unit() { return unit; }

    public Map<String, CType> typedefs() { return typedefs; }

    public Set<String> objectNames() { return objectNames; }
}
