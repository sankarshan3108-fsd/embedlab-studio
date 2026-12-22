package com.embedlab.clang.lex;

import com.embedlab.clang.CompileException;
import com.embedlab.clang.Diagnostic;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;

/**
 * Mini C preprocessor: {@code #include}, {@code #define} (object-like and function-like, with {@code #} and
 * {@code ##}), {@code #undef}, {@code #if/#ifdef/#ifndef/#elif/#else/#endif}, {@code #error}, {@code #pragma}
 * (ignored). Expanded tokens keep the position of the place they were used so errors point at the student's line.
 */
public final class Preprocessor {

    private record Macro(String name, List<String> params, boolean variadic, List<Token> body, boolean function) {}

    /** Resolves {@code #include} names to source text (null if not found). */
    public interface IncludeResolver {
        String resolve(String name, boolean angleBrackets);
        /** Names offered in the "header not found" hint. */
        default List<String> available() { return List.of(); }
    }

    private final IncludeResolver resolver;
    private final Map<String, Macro> macros = new HashMap<>();
    private final List<Diagnostic> warnings = new ArrayList<>();
    private final Set<String> included = new HashSet<>();
    private int includeDepth;

    public Preprocessor(IncludeResolver resolver, Map<String, String> predefined) {
        this.resolver = resolver;
        for (Map.Entry<String, String> e : predefined.entrySet()) {
            try {
                List<Token> body = new ArrayList<>(Lexer.lex(e.getValue(), "<predefined>"));
                body.remove(body.size() - 1);
                macros.put(e.getKey(), new Macro(e.getKey(), List.of(), false, body, false));
            } catch (CompileException ignored) { /* predefined values are trusted */ }
        }
    }

    public List<Diagnostic> warnings() { return warnings; }

    public boolean isDefined(String name) { return macros.containsKey(name); }

    /** Preprocess a source file into a token stream ending with EOF. */
    public List<Token> process(String source, String file) throws CompileException {
        return process(source, file, List.of());
    }

    /** Like {@link #process(String, String)} with headers included first (the Arduino IDE adds Arduino.h to every sketch). */
    public List<Token> process(String source, String file, List<String> forcedIncludes) throws CompileException {
        List<Token> out = new ArrayList<>();
        for (String h : forcedIncludes) processInto(Lexer.lex("#include <" + h + ">" + System.lineSeparator(), "<built-in>"), out);
        processInto(Lexer.lex(source, file), out);
        Token last = out.isEmpty() ? Token.of(Token.Kind.EOF, "", file, 1, 1) : out.get(out.size() - 1);
        out.add(Token.of(Token.Kind.EOF, "", file, last.line(), last.col()));
        return out;
    }

    private static CompileException err(Token t, String msg, String hint) {
        return new CompileException(Diagnostic.error(t.file(), t.line(), t.col(), msg, hint));
    }

    private void processInto(List<Token> tokens, List<Token> out) throws CompileException {
        // conditional stack: each entry {active, anyBranchTaken}
        Deque<boolean[]> cond = new ArrayDeque<>();
        Deque<Token> stream = new ArrayDeque<>(tokens);
        while (!stream.isEmpty()) {
            Token t = stream.poll();
            if (t.kind() == Token.Kind.EOF) break;
            boolean active = cond.stream().allMatch(c -> c[0]);
            if (t.kind() == Token.Kind.HASH_DIRECTIVE) {
                directive(t, cond, active, out);
                continue;
            }
            if (!active) continue;
            expandToken(t, stream, out, new HashSet<>());
        }
        if (!cond.isEmpty()) {
            Token last = tokens.get(tokens.size() - 1);
            throw err(last, "#if/#ifdef is missing its #endif.", "Add #endif at the end of the conditional block.");
        }
    }

    // ------------------------------------------------------------------ directives

    private void directive(Token t, Deque<boolean[]> cond, boolean active, List<Token> out) throws CompileException {
        String text = t.text().substring(1).trim();
        String name = text.split("[\\s(<\"]", 2)[0];
        String rest = text.substring(name.length()).trim();
        switch (name) {
            case "ifdef", "ifndef" -> {
                String id = rest.split("\\s+")[0];
                boolean def = macros.containsKey(id);
                boolean take = name.equals("ifdef") == def;
                cond.push(new boolean[]{active && take, take});
            }
            case "if" -> {
                boolean take = active && evalCondition(rest, t);
                cond.push(new boolean[]{take, take});
            }
            case "elif" -> {
                if (cond.isEmpty()) throw err(t, "#elif without #if.", "Remove it or add a matching #if.");
                boolean[] c = cond.pop();
                boolean parentActive = cond.stream().allMatch(x -> x[0]);
                boolean take = !c[1] && parentActive && evalCondition(rest, t);
                cond.push(new boolean[]{take, c[1] || take});
            }
            case "else" -> {
                if (cond.isEmpty()) throw err(t, "#else without #if.", "Remove it or add a matching #if.");
                boolean[] c = cond.pop();
                boolean parentActive = cond.stream().allMatch(x -> x[0]);
                cond.push(new boolean[]{!c[1] && parentActive, true});
            }
            case "endif" -> {
                if (cond.isEmpty()) throw err(t, "#endif without #if.", "Remove the extra #endif.");
                cond.pop();
            }
            default -> {
                if (!active) return;
                switch (name) {
                    case "include" -> include(t, rest, out);
                    case "define" -> define(t, rest);
                    case "undef" -> macros.remove(rest.split("\\s+")[0]);
                    case "error" -> throw err(t, "#error " + rest, "");
                    case "warning" -> warnings.add(Diagnostic.warning(t.file(), t.line(), t.col(), "#warning " + rest, ""));
                    case "pragma", "line", "" -> { }
                    default -> throw err(t, "Unknown preprocessor directive #" + name + ".",
                            "Supported: #include, #define, #undef, #if, #ifdef, #ifndef, #elif, #else, #endif, #error, #pragma.");
                }
            }
        }
    }

    private void include(Token t, String rest, List<Token> out) throws CompileException {
        boolean angle;
        String name;
        if (rest.startsWith("<") && rest.indexOf('>') > 0) { angle = true; name = rest.substring(1, rest.indexOf('>')); }
        else if (rest.startsWith("\"") && rest.indexOf('"', 1) > 0) { angle = false; name = rest.substring(1, rest.indexOf('"', 1)); }
        else throw err(t, "Malformed #include.", "Write #include \"file.h\" or #include <stdint.h>.");
        String src = resolver.resolve(name, angle);
        if (src == null) {
            throw err(t, "Header '" + name + "' is not available in EmbedLab's C subset.",
                    "Available headers: " + String.join(", ", resolver.available())
                            + ". To include your own file, add it on the Code tab and use #include \"name\".");
        }
        if (!included.add(name) && src.contains("#ifndef")) return;   // guarded headers only once
        if (++includeDepth > 16) throw err(t, "#include nesting is too deep (recursive include?).", "Check that headers do not include each other.");
        try {
            processInto(Lexer.lex(src, name), out);
        } finally {
            includeDepth--;
        }
    }

    private void define(Token t, String rest) throws CompileException {
        if (rest.isEmpty()) throw err(t, "#define needs a name.", "e.g. #define LED_PIN 5");
        int i = 0;
        while (i < rest.length() && (Character.isLetterOrDigit(rest.charAt(i)) || rest.charAt(i) == '_')) i++;
        String name = rest.substring(0, i);
        if (name.isEmpty() || Character.isDigit(name.charAt(0))) throw err(t, "Invalid macro name in #define.", "Macro names start with a letter or _.");
        boolean function = i < rest.length() && rest.charAt(i) == '(';
        List<String> params = new ArrayList<>();
        boolean variadic = false;
        String bodyText;
        if (function) {
            int close = rest.indexOf(')', i);
            if (close < 0) throw err(t, "Missing ')' in macro parameter list.", "e.g. #define SQUARE(x) ((x) * (x))");
            for (String p : rest.substring(i + 1, close).split(",")) {
                String pp = p.trim();
                if (pp.isEmpty()) continue;
                if (pp.equals("...")) { variadic = true; continue; }
                params.add(pp);
            }
            bodyText = rest.substring(close + 1);
        } else bodyText = rest.substring(i);
        List<Token> body = new ArrayList<>(Lexer.lex(bodyText, t.file()));
        body.remove(body.size() - 1);
        List<Token> located = new ArrayList<>();
        for (Token b : body) located.add(b.at(t.file(), t.line(), t.col()));
        macros.put(name, new Macro(name, params, variadic, located, function));
    }

    // ------------------------------------------------------------------ expansion

    private void expandToken(Token t, Deque<Token> stream, List<Token> out, Set<String> disabled) throws CompileException {
        if (t.kind() == Token.Kind.IDENT) {
            if (t.text().equals("__LINE__")) {
                out.add(new Token(Token.Kind.INT, String.valueOf(t.line()), t.file(), t.line(), t.col(), t.line(), 0, false, false, false));
                return;
            }
            if (t.text().equals("__FILE__")) { out.add(Token.of(Token.Kind.STRING, t.file(), t.file(), t.line(), t.col())); return; }
            Macro m = macros.get(t.text());
            if (m != null && !disabled.contains(m.name())) {
                List<Token> replacement;
                if (m.function()) {
                    Token next = stream.peek();
                    if (next == null || !next.is("(")) { out.add(t); return; }
                    stream.poll();
                    List<List<Token>> args = collectArgs(t, stream);
                    replacement = substitute(m, args, t);
                } else {
                    replacement = new ArrayList<>();
                    for (Token b : m.body()) replacement.add(b.at(t.file(), t.line(), t.col()));
                }
                Set<String> dis = new HashSet<>(disabled);
                dis.add(m.name());
                Deque<Token> rs = new ArrayDeque<>(replacement);
                // allow a function-like macro result to take arguments from the rest of the stream
                while (!rs.isEmpty()) {
                    Token r = rs.poll();
                    if (rs.isEmpty() && r.kind() == Token.Kind.IDENT && macros.containsKey(r.text())
                            && macros.get(r.text()).function() && !dis.contains(r.text())) {
                        expandToken(r, stream, out, dis);
                    } else expandToken(r, rs, out, dis);
                }
                return;
            }
        }
        out.add(t);
    }

    private List<List<Token>> collectArgs(Token at, Deque<Token> stream) throws CompileException {
        List<List<Token>> args = new ArrayList<>();
        List<Token> cur = new ArrayList<>();
        int depth = 0;
        while (true) {
            Token x = stream.poll();
            if (x == null || x.kind() == Token.Kind.EOF) throw err(at, "Unterminated call to macro " + at.text() + ".", "Add the closing ')'.");
            if (x.kind() == Token.Kind.HASH_DIRECTIVE) continue;
            if (x.is("(")) depth++;
            if (x.is(")")) {
                if (depth == 0) { args.add(cur); break; }
                depth--;
            }
            if (x.is(",") && depth == 0) { args.add(cur); cur = new ArrayList<>(); continue; }
            cur.add(x);
        }
        if (args.size() == 1 && args.get(0).isEmpty()) args.clear();
        return args;
    }

    private List<Token> substitute(Macro m, List<List<Token>> args, Token use) throws CompileException {
        if (!m.variadic() && args.size() != m.params().size())
            throw err(use, "Macro " + m.name() + " expects " + m.params().size() + " argument(s) but got " + args.size() + ".",
                    "Check the #define of " + m.name() + ".");
        Map<String, List<Token>> map = new HashMap<>();
        for (int i = 0; i < m.params().size(); i++) map.put(m.params().get(i), args.get(i));
        if (m.variadic()) {
            List<Token> va = new ArrayList<>();
            for (int i = m.params().size(); i < args.size(); i++) {
                if (i > m.params().size()) va.add(Token.of(Token.Kind.PUNCT, ",", use.file(), use.line(), use.col()));
                va.addAll(args.get(i));
            }
            map.put("__VA_ARGS__", va);
        }
        List<Token> out = new ArrayList<>();
        List<Token> body = m.body();
        for (int i = 0; i < body.size(); i++) {
            Token b = body.get(i);
            if (b.is("#") && i + 1 < body.size() && map.containsKey(body.get(i + 1).text())) {
                StringBuilder sb = new StringBuilder();
                for (Token a : map.get(body.get(i + 1).text())) { if (sb.length() > 0) sb.append(' '); sb.append(a.kind() == Token.Kind.STRING ? "\"" + a.text() + "\"" : a.text()); }
                out.add(Token.of(Token.Kind.STRING, sb.toString(), use.file(), use.line(), use.col()));
                i++;
                continue;
            }
            if (b.is("##") && !out.isEmpty() && i + 1 < body.size()) {
                Token left = out.remove(out.size() - 1);
                Token rightTok = body.get(i + 1);
                String right = map.containsKey(rightTok.text()) ? join(map.get(rightTok.text())) : rightTok.text();
                List<Token> pasted = new ArrayList<>(Lexer.lex(left.text() + right, use.file()));
                pasted.remove(pasted.size() - 1);
                for (Token p : pasted) out.add(p.at(use.file(), use.line(), use.col()));
                i++;
                continue;
            }
            if (b.kind() == Token.Kind.IDENT && map.containsKey(b.text())) {
                // arguments are fully macro-expanded before substitution
                List<Token> expanded = new ArrayList<>();
                Deque<Token> as = new ArrayDeque<>(map.get(b.text()));
                while (!as.isEmpty()) expandToken(as.poll(), as, expanded, new HashSet<>(Set.of(m.name())));
                for (Token a : expanded) out.add(a.at(use.file(), use.line(), use.col()));
            } else {
                out.add(b.at(use.file(), use.line(), use.col()));
            }
        }
        return out;
    }

    private static String join(List<Token> ts) {
        StringBuilder sb = new StringBuilder();
        for (Token t : ts) sb.append(t.text());
        return sb.toString();
    }

    // ------------------------------------------------------------------ #if expressions

    private boolean evalCondition(String text, Token at) throws CompileException {
        List<Token> raw = new ArrayList<>(Lexer.lex(text, at.file()));
        raw.remove(raw.size() - 1);
        List<Token> withDefined = new ArrayList<>();
        for (int i = 0; i < raw.size(); i++) {
            Token t = raw.get(i);
            if (t.is("defined")) {
                String name;
                if (i + 1 < raw.size() && raw.get(i + 1).is("(")) { name = raw.get(i + 2).text(); i += 3; }
                else { name = raw.get(i + 1).text(); i++; }
                long v = macros.containsKey(name) ? 1 : 0;
                withDefined.add(new Token(Token.Kind.INT, String.valueOf(v), at.file(), at.line(), at.col(), v, 0, false, false, false));
            } else withDefined.add(t);
        }
        List<Token> expanded = new ArrayList<>();
        Deque<Token> st = new ArrayDeque<>(withDefined);
        while (!st.isEmpty()) expandToken(st.poll(), st, expanded, new HashSet<>());
        CondParser p = new CondParser(expanded, at);
        long v = p.ternary();
        return v != 0;
    }

    /** Integer constant-expression evaluator for #if. Unknown identifiers evaluate to 0 (standard C rule). */
    private static final class CondParser {
        private final List<Token> t;
        private final Token at;
        private int i;

        CondParser(List<Token> t, Token at) { this.t = t; this.at = at; }

        private Token peek() { return i < t.size() ? t.get(i) : Token.of(Token.Kind.EOF, "", at.file(), at.line(), at.col()); }
        private boolean accept(String s) { if (peek().is(s)) { i++; return true; } return false; }

        long ternary() throws CompileException {
            long c = binary(0);
            if (accept("?")) {
                long a = ternary();
                if (!accept(":")) throw err(at, "Missing ':' in #if expression.", "");
                long b = ternary();
                return c != 0 ? a : b;
            }
            return c;
        }

        private static final List<List<String>> LEVELS = List.of(List.of("||"), List.of("&&"), List.of("|"), List.of("^"), List.of("&"),
                List.of("==", "!="), List.of("<", ">", "<=", ">="), List.of("<<", ">>"), List.of("+", "-"), List.of("*", "/", "%"));

        long binary(int level) throws CompileException {
            if (level == LEVELS.size()) return unary();
            long l = binary(level + 1);
            while (true) {
                String op = null;
                for (String o : LEVELS.get(level)) if (peek().is(o)) { op = o; break; }
                if (op == null) return l;
                i++;
                long r = binary(level + 1);
                l = switch (op) {
                    case "||" -> (l != 0 || r != 0) ? 1 : 0;
                    case "&&" -> (l != 0 && r != 0) ? 1 : 0;
                    case "|" -> l | r;
                    case "^" -> l ^ r;
                    case "&" -> l & r;
                    case "==" -> l == r ? 1 : 0;
                    case "!=" -> l != r ? 1 : 0;
                    case "<" -> l < r ? 1 : 0;
                    case ">" -> l > r ? 1 : 0;
                    case "<=" -> l <= r ? 1 : 0;
                    case ">=" -> l >= r ? 1 : 0;
                    case "<<" -> l << r;
                    case ">>" -> l >> r;
                    case "+" -> l + r;
                    case "-" -> l - r;
                    case "*" -> l * r;
                    case "/" -> { if (r == 0) throw err(at, "Division by zero in #if.", ""); yield l / r; }
                    default -> { if (r == 0) throw err(at, "Division by zero in #if.", ""); yield l % r; }
                };
            }
        }

        long unary() throws CompileException {
            if (accept("!")) return unary() == 0 ? 1 : 0;
            if (accept("-")) return -unary();
            if (accept("+")) return unary();
            if (accept("~")) return ~unary();
            if (accept("(")) {
                long v = ternary();
                if (!accept(")")) throw err(at, "Missing ')' in #if expression.", "");
                return v;
            }
            Token x = peek();
            i++;
            return switch (x.kind()) {
                case INT, CHAR -> x.intValue();
                case IDENT -> 0;
                default -> throw err(at, "Invalid #if expression near " + x + ".", "Use integer constants, macros and defined(NAME).");
            };
        }
    }

    /** Resolver over a fixed map plus a fallback (used by tests and the board toolchains). */
    public static IncludeResolver of(Map<String, String> headers, Function<String, String> userFiles) {
        return new IncludeResolver() {
            @Override public String resolve(String name, boolean angle) {
                String h = headers.get(name);
                if (h != null) return h;
                return userFiles == null ? null : userFiles.apply(name);
            }

            @Override public List<String> available() { return List.copyOf(headers.keySet()); }
        };
    }
}
