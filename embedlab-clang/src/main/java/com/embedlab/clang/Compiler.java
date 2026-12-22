package com.embedlab.clang;

import com.embedlab.clang.ast.Ast;
import com.embedlab.clang.ast.Ast.*;
import com.embedlab.clang.lex.Preprocessor;
import com.embedlab.clang.lex.Token;
import com.embedlab.clang.parse.Parser;
import com.embedlab.clang.rt.Builtins;
import com.embedlab.clang.sema.Sema;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;

/** Build pipeline: preprocess → parse → semantic check → {@link Program}, for one {@link Target}. */
public final class Compiler {
    private Compiler() {}

    public static Program compile(String mainFile, Function<String, String> files, Target target) throws CompileException {
        String src = files.apply(mainFile);
        if (src == null) throw new CompileException(Diagnostic.error(mainFile, 1, 1, "Source file '" + mainFile + "' was not found.",
                "Choose an existing file in the board's Program property."));
        Builtins builtins = target.builtins().get();
        Map<String, String> predefined = new HashMap<>(target.predefined());
        Preprocessor pp = new Preprocessor(Preprocessor.of(target.headers(), name -> name.equals(mainFile) ? null : files.apply(name)), predefined);
        List<Token> tokens = pp.process(src, mainFile, target.cpp() && target.headers().containsKey("Arduino.h") ? List.of("Arduino.h") : List.of());
        Parser parser = new Parser(tokens, builtins.classes(), builtins.objects()).cpp(target.cpp());
        Unit unit = parser.parse();
        Sema sema = new Sema(target, unit, builtins, parser.enumConstants(), parser.objectNames());
        sema.run();
        List<Diagnostic> warnings = new ArrayList<>(pp.warnings());
        warnings.addAll(sema.warnings());
        Map<String, Set<Integer>> lines = new HashMap<>();
        for (Ast.Function f : sema.functions().values()) if (f.body != null) collectLines(f.body, lines);
        for (Ast.Function f : sema.isrs().values()) collectLines(f.body, lines);
        List<Var> globals = new ArrayList<>(sema.globals().values());
        for (Var v : unit.globals) if (v.isStatic && !globals.contains(v)) globals.add(v);
        return new Program(target, mainFile, unit, sema.functions(), sema.isrs(), globals, sema.globalsEnd(), sema.flashBytes(),
                sema.codeSizeEstimate(), warnings, builtins, lines);
    }

    private static void collectLines(Stmt s, Map<String, Set<Integer>> out) {
        if (s == null) return;
        switch (s) {
            case Block b -> b.stmts.forEach(x -> collectLines(x, out));
            case If i -> { add(out, s); collectLines(i.then, out); collectLines(i.otherwise, out); }
            case While w -> { add(out, s); collectLines(w.body, out); }
            case DoWhile d -> { add(out, s); collectLines(d.body, out); }
            case For f -> { add(out, s); collectLines(f.init, out); collectLines(f.body, out); }
            case Switch sw -> { add(out, s); collectLines(sw.body, out); }
            case ExprStmt e -> add(out, s);
            case DeclStmt d -> add(out, s);
            case Return r -> add(out, s);
            case InlineAsm a -> add(out, s);
            default -> { }
        }
    }

    private static void add(Map<String, Set<Integer>> out, Stmt s) {
        out.computeIfAbsent(s.file, k -> new HashSet<>()).add(s.line);
    }
}
