package com.embedlab.hdl;

import com.embedlab.hdl.VhdlAst.*;
import com.embedlab.hdl.VhdlLexer.Kind;
import com.embedlab.hdl.VhdlLexer.Token;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** Recursive-descent parser for the VHDL subset of 25CS211 (Exp 10 and 12): entity, architecture, processes, assignments. */
public final class VhdlParser {

    private final List<Token> t;
    private int p;

    private VhdlParser(List<Token> tokens) { this.t = tokens; }

    public static DesignFile parse(String source) {
        return new VhdlParser(VhdlLexer.lex(source)).designFile();
    }

    // ================================================================== helpers

    private Token peek() { return t.get(p); }
    private Token peek(int k) { return t.get(Math.min(p + k, t.size() - 1)); }
    private Token next() { return t.get(p++); }
    private boolean at(String s) { return peek().is(s); }
    private boolean accept(String s) { if (at(s)) { p++; return true; } return false; }
    private Pos pos() { return new Pos(peek().line(), peek().col()); }

    private VhdlException err(String msg, String hint) {
        Token k = peek();
        return new VhdlException(k.line(), k.col(), msg + (k.kind() == Kind.EOF ? " (reached the end of the file)" : " (found '" + k.text() + "')"), hint);
    }

    private Token expect(String s, String context) {
        if (!at(s)) throw err("Expected '" + s + "' " + context + ".", s.equals(";") ? "Every statement and declaration ends with ';'." : "");
        return next();
    }

    private String ident(String what) {
        Token k = peek();
        if (k.kind() != Kind.IDENT || VhdlLexer.isKeyword(k.lower())) throw err("Expected " + what + ".", "");
        p++;
        return k.lower();
    }

    // ================================================================== design file

    private DesignFile designFile() {
        List<Entity> ents = new ArrayList<>();
        List<Architecture> archs = new ArrayList<>();
        List<String> uses = new ArrayList<>();
        while (peek().kind() != Kind.EOF) {
            if (accept("library")) { ident("a library name"); while (accept(",")) ident("a library name"); expect(";", "after the library clause"); }
            else if (accept("use")) {
                StringBuilder sb = new StringBuilder(ident("a library name"));
                while (accept(".")) sb.append('.').append(at("all") ? next().lower() : ident("a package name"));
                uses.add(sb.toString());
                expect(";", "after the use clause");
            }
            else if (at("entity")) ents.add(entity());
            else if (at("architecture")) archs.add(architecture());
            else if (at("package") || at("component") || at("configuration"))
                throw err("'" + peek().text() + "' is not supported by EmbedLab's VHDL subset.", "Put one entity and its architecture in the file.");
            else throw err("Expected entity or architecture.", "A VHDL file has library/use clauses, an entity and an architecture.");
        }
        return new DesignFile(ents, archs, uses);
    }

    private Entity entity() {
        Pos at = pos();
        expect("entity", "");
        String name = ident("the entity name");
        expect("is", "after the entity name");
        List<Port> ports = new ArrayList<>();
        if (accept("generic")) throw err("Generics are not supported.", "Use constants inside the architecture instead.");
        if (accept("port")) {
            expect("(", "after 'port'");
            do {
                Pos pp = pos();
                List<String> names = new ArrayList<>();
                names.add(ident("a port name"));
                while (accept(",")) names.add(ident("a port name"));
                expect(":", "after the port name(s)");
                String mode = "in";
                if (at("in") || at("out") || at("inout") || at("buffer")) mode = next().lower();
                TypeMark tm = typeMark();
                Expr init = accept(":=") ? expr() : null;
                for (String n : names) ports.add(new Port(n, mode, tm, init, pp));
            } while (accept(";"));
            expect(")", "to close the port list");
            expect(";", "after the port list");
        }
        expect("end", "to finish the entity");
        accept("entity");
        if (peek().kind() == Kind.IDENT && !at(";")) {
            String endName = ident("the entity name");
            if (!endName.equals(name)) throw new VhdlException(peek().line(), peek().col(), "'end " + endName + "' does not match entity " + name + ".", "");
        }
        expect(";", "after 'end'");
        return new Entity(name, ports, at);
    }

    private TypeMark typeMark() {
        Pos at = pos();
        String n = ident("a type (std_logic, std_logic_vector(...), unsigned(...), integer …)");
        if (accept("(")) {
            Expr l = simpleExpr();
            boolean down;
            if (accept("downto")) down = true;
            else if (accept("to")) down = false;
            else throw err("Expected 'downto' or 'to' in the range.", "e.g. std_logic_vector(3 downto 0)");
            Expr r = simpleExpr();
            expect(")", "to close the range");
            return new TypeMark(n, l, r, down, null, null, at);
        }
        if (accept("range")) {
            Expr lo = simpleExpr();
            if (!accept("to")) { expect("downto", "in the range"); }
            Expr hi = simpleExpr();
            return new TypeMark(n, null, null, true, lo, hi, at);
        }
        return new TypeMark(n, null, null, true, null, null, at);
    }

    private Architecture architecture() {
        Pos at = pos();
        expect("architecture", "");
        String name = ident("the architecture name");
        expect("of", "after the architecture name");
        String ent = ident("the entity name");
        expect("is", "after the entity name");
        List<TypeDecl> types = new ArrayList<>();
        List<SignalDecl> sigs = new ArrayList<>();
        while (!at("begin")) {
            if (at("type")) types.add(typeDecl());
            else if (at("signal") || at("constant")) sigs.add(signalDecl());
            else if (at("component")) throw err("Components are not supported.", "Write the whole design in one architecture.");
            else if (at("function") || at("procedure")) throw err("Functions and procedures are not supported.", "Write the logic inside a process.");
            else throw err("Expected a signal, constant or type declaration, or 'begin'.", "");
        }
        expect("begin", "");
        List<Concurrent> body = new ArrayList<>();
        while (!at("end")) body.add(concurrent());
        expect("end", "");
        accept("architecture");
        if (peek().kind() == Kind.IDENT) ident("the architecture name");
        expect(";", "after 'end'");
        return new Architecture(name, ent, types, sigs, body, at);
    }

    private TypeDecl typeDecl() {
        Pos at = pos();
        expect("type", "");
        String n = ident("the type name");
        expect("is", "after the type name");
        expect("(", "— only enumeration types are supported, e.g. type state_type is (S_RED, S_GREEN)");
        List<String> lits = new ArrayList<>();
        do lits.add(ident("an enumeration literal")); while (accept(","));
        expect(")", "to close the enumeration");
        expect(";", "after the type declaration");
        return new TypeDecl(n, lits, at);
    }

    private SignalDecl signalDecl() {
        Pos at = pos();
        boolean constant = next().is("constant");
        List<String> names = new ArrayList<>();
        names.add(ident("a name"));
        while (accept(",")) names.add(ident("a name"));
        expect(":", "after the name(s)");
        TypeMark tm = typeMark();
        Expr init = accept(":=") ? expr() : null;
        if (constant && init == null) throw err("A constant needs a value (:= …).", "");
        expect(";", "after the declaration");
        return new SignalDecl(names, tm, init, constant, at);
    }

    private SignalDecl variableDecl() {
        Pos at = pos();
        expect("variable", "");
        List<String> names = new ArrayList<>();
        names.add(ident("a variable name"));
        while (accept(",")) names.add(ident("a variable name"));
        expect(":", "after the variable name");
        TypeMark tm = typeMark();
        Expr init = accept(":=") ? expr() : null;
        expect(";", "after the variable declaration");
        return new SignalDecl(names, tm, init, false, at);
    }

    // ================================================================== concurrent statements

    private Concurrent concurrent() {
        Pos at = pos();
        String label = null;
        if (peek().kind() == Kind.IDENT && peek(1).is(":") && !VhdlLexer.isKeyword(peek().lower())) { label = ident("a label"); next(); }
        if (at("process")) return process(label, at);
        if (accept("with")) {
            Expr sel = expr();
            expect("select", "after the selector");
            Expr target = name();
            expect("<=", "in the selected assignment");
            List<Expr> vals = new ArrayList<>();
            List<List<Expr>> choices = new ArrayList<>();
            do {
                vals.add(expr());
                expect("when", "after the value");
                choices.add(choices());
            } while (accept(","));
            expect(";", "after the selected assignment");
            return new SelAssign(sel, target, vals, choices, at);
        }
        if (at("assert")) throw err("Concurrent assert is not supported.", "");
        Expr target = name();
        if (!at("<=")) throw err("Expected '<=' (signal assignment) or a process.", "Concurrent statements: target <= value; with … select; process.");
        next();
        List<Expr> vals = new ArrayList<>(), conds = new ArrayList<>();
        while (true) {
            vals.add(expr());
            skipAfter();
            if (accept("when")) {
                conds.add(expr());
                if (accept("else")) continue;
                break;                                             // "x <= a when c;" (VHDL-2008 style without else)
            }
            conds.add(null);
            break;
        }
        expect(";", "after the assignment");
        return new CondAssign(target, vals, conds, at);
    }

    /** "after 10 ns" delays are accepted and ignored in the delta-cycle model. */
    private void skipAfter() {
        if (accept("after")) { simpleExpr(); if (peek().kind() == Kind.IDENT && !VhdlLexer.isKeyword(peek().lower())) next(); }
    }

    private List<Expr> choices() {
        List<Expr> ch = new ArrayList<>();
        if (accept("others")) return null;
        do ch.add(simpleExpr()); while (accept("|"));
        return ch;
    }

    private ProcessStmt process(String label, Pos at) {
        expect("process", "");
        List<String> sens = new ArrayList<>();
        if (accept("(")) {
            if (at("all")) { next(); sens = null; }
            else { do sens.add(ident("a signal in the sensitivity list")); while (accept(",")); }
            expect(")", "to close the sensitivity list");
        }
        accept("is");
        List<SignalDecl> vars = new ArrayList<>();
        while (!at("begin")) {
            if (at("variable")) vars.add(variableDecl());
            else if (at("constant")) vars.add(signalDecl());
            else throw err("Expected a variable declaration or 'begin' in the process.", "");
        }
        expect("begin", "");
        List<Seq> body = seqList("end");
        expect("end", "");
        expect("process", "after 'end'");
        if (peek().kind() == Kind.IDENT && !at(";")) ident("the process label");
        expect(";", "after 'end process'");
        if (sens != null && sens.isEmpty())
            throw new VhdlException(at.line(), at.col(), "This process has no sensitivity list.", "Write process(clk, rst) — EmbedLab does not support wait statements.");
        return new ProcessStmt(label, sens, vars, body, at);
    }

    // ================================================================== sequential statements

    private List<Seq> seqList(String... stops) {
        List<Seq> out = new ArrayList<>();
        while (true) {
            for (String s : stops) if (at(s)) return out;
            if (peek().kind() == Kind.EOF) throw err("Unexpected end of file inside a process.", "Check that every if/case ends with 'end if;' / 'end case;'.");
            out.add(seq());
        }
    }

    private Seq seq() {
        Pos at = pos();
        if (accept("null")) { expect(";", "after null"); return new Null(at); }
        if (accept("if")) {
            List<Expr> conds = new ArrayList<>();
            List<List<Seq>> branches = new ArrayList<>();
            conds.add(expr());
            expect("then", "after the if condition");
            branches.add(seqList("elsif", "else", "end"));
            List<Seq> els = null;
            while (true) {
                if (accept("elsif")) {
                    conds.add(expr());
                    expect("then", "after the elsif condition");
                    branches.add(seqList("elsif", "else", "end"));
                } else if (accept("else")) {
                    els = seqList("end");
                } else break;
            }
            expect("end", "to close the if");
            expect("if", "after 'end' (write 'end if;')");
            expect(";", "after 'end if'");
            return new If(conds, branches, els, at);
        }
        if (accept("case")) {
            Expr sel = expr();
            expect("is", "after the case selector");
            List<List<Expr>> choices = new ArrayList<>();
            List<List<Seq>> branches = new ArrayList<>();
            while (accept("when")) {
                choices.add(choices());
                expect("=>", "after the case choice");
                branches.add(seqList("when", "end"));
            }
            expect("end", "to close the case");
            expect("case", "after 'end' (write 'end case;')");
            expect(";", "after 'end case'");
            return new Case(sel, choices, branches, at);
        }
        if (accept("for")) {
            String v = ident("the loop variable");
            expect("in", "after the loop variable");
            Expr from = simpleExpr();
            boolean down = accept("downto");
            if (!down) expect("to", "in the loop range");
            Expr to = simpleExpr();
            expect("loop", "after the loop range");
            List<Seq> body = seqList("end");
            expect("end", "");
            expect("loop", "after 'end' (write 'end loop;')");
            expect(";", "after 'end loop'");
            return new For(v, from, to, down, body, at);
        }
        if (at("wait")) throw err("wait statements are not supported.", "Use a process with a sensitivity list: process(clk, rst).");
        if (at("report") || at("assert")) { while (!at(";")) next(); next(); return new Null(at); }
        Expr target = name();
        if (accept("<=")) {
            Expr v = expr();
            skipAfter();
            if (at("when")) throw err("Conditional assignment (when … else) inside a process is VHDL-2008.", "Use if … then … else … end if; inside a process.");
            expect(";", "after the signal assignment");
            return new SigAssign(target, v, at);
        }
        if (accept(":=")) {
            Expr v = expr();
            expect(";", "after the variable assignment");
            return new VarAssign(target, v, at);
        }
        throw err("Expected '<=' or ':=' after " + describe(target) + ".", "");
    }

    private static String describe(Expr e) {
        return e instanceof Name n ? "'" + n.id() + "'" : e instanceof Call c ? "'" + c.id() + "(…)'" : "the target";
    }

    // ================================================================== expressions

    private Expr expr() {
        Expr a = relation();
        String op = null;
        while (at("and") || at("or") || at("xor") || at("nand") || at("nor") || at("xnor")) {
            Pos at = pos();
            String o = next().lower();
            if (op != null && !op.equals(o))
                throw new VhdlException(at.line(), at.col(), "Mixing '" + op + "' and '" + o + "' needs parentheses in VHDL.", "e.g. (a and b) or c");
            if (op != null && (o.equals("nand") || o.equals("nor")))
                throw new VhdlException(at.line(), at.col(), "'" + o + "' cannot be chained without parentheses.", "");
            op = o;
            a = new Binary(o, a, relation(), at);
        }
        return a;
    }

    private Expr relation() {
        Expr a = shift();
        if (at("=") || at("/=") || at("<") || at("<=") || at(">") || at(">=")) {
            Pos at = pos();
            String o = next().text();
            a = new Binary(o, a, shift(), at);
        }
        return a;
    }

    private Expr shift() {
        Expr a = simpleExpr();
        if (at("sll") || at("srl")) { Pos at = pos(); String o = next().lower(); a = new Binary(o, a, simpleExpr(), at); }
        return a;
    }

    private Expr simpleExpr() {
        Pos at0 = pos();
        Expr a;
        if (at("-") || at("+")) { String s = next().text(); a = term(); if (s.equals("-")) a = new Unary("-", a, at0); }
        else a = term();
        while (at("+") || at("-") || at("&")) {
            Pos at = pos();
            String o = next().text();
            a = new Binary(o, a, term(), at);
        }
        return a;
    }

    private Expr term() {
        Expr a = factor();
        while (at("*") || at("/") || at("mod") || at("rem")) {
            Pos at = pos();
            String o = next().lower();
            a = new Binary(o, a, factor(), at);
        }
        return a;
    }

    private Expr factor() {
        Pos at = pos();
        if (accept("not")) return new Unary("not", primary(), at);
        if (accept("abs")) return new Unary("abs", primary(), at);
        Expr a = primary();
        if (accept("**")) return new Binary("**", a, primary(), at);
        return a;
    }

    private Expr primary() {
        Pos at = pos();
        Token k = peek();
        switch (k.kind()) {
            case CHAR -> { next(); return new CharLit(k.text().charAt(0), at); }
            case STRING -> { next(); return new StrLit(k.text(), at); }
            case BITSTRING -> { next(); return new StrLit(expandBits(k.text(), at), at); }
            case NUMBER -> { next(); return new NumLit(number(k.text(), at), at); }
            default -> { }
        }
        if (accept("(")) {
            if (accept("others")) {
                expect("=>", "after 'others'");
                Expr v = expr();
                expect(")", "to close the aggregate");
                return new Others(v, at);
            }
            Expr e = expr();
            expect(")", "to close the parenthesis");
            return new Paren(e, at);
        }
        if (k.kind() == Kind.IDENT && !VhdlLexer.isKeyword(k.lower())) return name();
        throw err("Expected a value or a signal name.", "");
    }

    /** name, name(args), name(a downto b), name'attribute */
    private Expr name() {
        Pos at = pos();
        String id = ident("a name");
        if (accept("'")) {
            String attr = ident("an attribute (event, length, high, low)");
            return new Attr(id, attr, at);
        }
        if (at("(")) {
            next();
            List<Expr> args = new ArrayList<>();
            do {
                Expr a = expr();
                if (at("downto") || at("to")) { Pos rp = pos(); String o = next().lower(); a = new Binary(o, a, expr(), rp); }
                args.add(a);
            } while (accept(","));
            expect(")", "to close '" + id + "('");
            return new Call(id, args, at);
        }
        return new Name(id, at);
    }

    private static long number(String s, Pos at) {
        try {
            int h = s.indexOf('#');
            if (h > 0) {
                int base = Integer.parseInt(s.substring(0, h));
                return Long.parseLong(s.substring(h + 1, s.lastIndexOf('#')), base);
            }
            if (s.contains(".") || s.toLowerCase(Locale.ROOT).contains("e")) throw new NumberFormatException();
            return Long.parseLong(s);
        } catch (RuntimeException e) {
            throw new VhdlException(at.line(), at.col(), "'" + s + "' is not a supported number (integers only).", "Real numbers are not supported.");
        }
    }

    private static String expandBits(String tok, Pos at) {
        char base = tok.charAt(0);
        String digits = tok.substring(1);
        StringBuilder sb = new StringBuilder();
        int w = base == 'x' ? 4 : base == 'o' ? 3 : 1;
        for (char c : digits.toCharArray()) {
            int v = Character.digit(c, base == 'x' ? 16 : base == 'o' ? 8 : 2);
            if (v < 0) throw new VhdlException(at.line(), at.col(), "'" + c + "' is not a valid digit in " + tok.charAt(0) + "\"" + digits + "\".", "");
            String bin = Integer.toBinaryString(v);
            sb.append("0".repeat(w - bin.length())).append(bin);
        }
        return sb.toString();
    }
}
