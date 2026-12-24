package com.embedlab.clang.sema;

import com.embedlab.clang.CompileException;
import com.embedlab.clang.Diagnostic;
import com.embedlab.clang.ast.Ast.*;
import com.embedlab.clang.ast.CType;
import com.embedlab.clang.parse.ConstEval;
import com.embedlab.clang.rt.Builtin;
import com.embedlab.clang.rt.Builtins;
import com.embedlab.clang.Target;

import java.nio.charset.StandardCharsets;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Semantic analysis: resolves names, computes types (C integer promotion and usual arithmetic conversions), lays out
 * memory, checks calls, and produces warnings such as "variable shared with an ISR is not volatile".
 */
public final class Sema {

    private final Unit unit;
    private final Builtins builtins;
    /** Declared library objects: instance name → class (lcd → LiquidCrystal). */
    private final Map<String, String> instanceClass = new HashMap<>();
    private final Map<String, Long> enums;
    private final List<Diagnostic> warnings = new ArrayList<>();
    private final Map<String, Var> globals = new LinkedHashMap<>();
    private final Map<String, Function> functions = new LinkedHashMap<>();
    private final Map<String, Function> isrs = new LinkedHashMap<>();
    private final Set<String> objectNames;
    private final Deque<Map<String, Var>> scopes = new ArrayDeque<>();
    private final Map<Function, Set<Var>> reads = new HashMap<>(), writes = new HashMap<>();
    private final Set<Function> attachTargets = new HashSet<>();
    private Function current;
    private int frameOffset, loopDepth, switchDepth;
    private final Target target;
    private long nextGlobal;
    private long nextString;
    private final List<byte[]> flashImage = new ArrayList<>();
    private int codeSize;
    private boolean inAssignTarget;

    public Sema(Target target, Unit unit, Builtins builtins, Map<String, Long> enums, Set<String> objectNames) {
        this.target = target;
        this.nextGlobal = target.memory().sramBase();
        this.nextString = target.memory().flashBase();
        this.unit = unit;
        this.builtins = builtins;
        this.enums = enums;
        this.objectNames = objectNames;
    }

    public List<Diagnostic> warnings() { return warnings; }
    public Map<String, Function> functions() { return functions; }
    public Map<String, Function> isrs() { return isrs; }
    public Map<String, Var> globals() { return globals; }
    public long globalsEnd() { return nextGlobal; }
    public long flashEnd() { return nextString; }
    public int codeSizeEstimate() { return codeSize; }

    private static CompileException err(String file, int line, int col, String msg, String hint) {
        return new CompileException(Diagnostic.error(file, line, col, msg, hint));
    }

    private static CompileException err(Expr e, String msg, String hint) { return err(e.file, e.line, e.col, msg, hint); }

    private void warn(String file, int line, int col, String msg, String hint) {
        warnings.add(Diagnostic.warning(file, line, col, msg, hint));
    }

    // ------------------------------------------------------------------ driver

    public void run() throws CompileException {
        // 1. functions (prototypes merge with definitions)
        for (Function f : unit.functions) {
            if (f.isrVector != null) {
                if (f.body == null) continue;                                   // prototype of a handler
                if (target.isrVectors() != null && !target.isrVectors().contains(f.isrVector))
                    throw err(f.file, f.line, 1, "Unknown interrupt vector '" + f.isrVector + "' on " + target.displayName() + ".",
                            target.isrVectors().isEmpty() ? "On " + target.displayName() + " interrupts are attached with attachInterrupt() or timerAttachInterrupt()."
                                    : "Valid vectors: " + String.join(", ", target.isrVectors()));
                String key = f.isrVector;
                if (isrs.containsKey(key)) throw err(f.file, f.line, 1, "Two interrupt handlers for " + key + ".", "Keep only one ISR per vector.");
                isrs.put(key, f);
                continue;
            }
            Function prev = functions.get(f.name);
            if (prev != null) {
                if (prev.body != null && f.body != null)
                    throw err(f.file, f.line, 1, "Function '" + f.name + "' is defined twice (first on line " + prev.line + ").", "Rename or remove one of them.");
                if (f.body != null) functions.put(f.name, f);
            } else {
                if (builtins.get(null, f.name) != null && f.body != null)
                    throw err(f.file, f.line, 1, "'" + f.name + "' is a built-in function and cannot be redefined.", "Choose a different name.");
                functions.put(f.name, f);
            }
        }
        for (ObjectDecl o : unit.objects) {
            if (builtins.get(o.className(), "<init>") == null && builtins.all().stream().noneMatch(x -> o.className().equals(x.object())))
                throw err(o.file(), o.line(), 1, o.className() + " is not a library class in EmbedLab.", "Available classes: " + String.join(", ", builtins.classes()));
            if (instanceClass.put(o.name(), o.className()) != null)
                throw err(o.file(), o.line(), 1, "'" + o.name() + "' is declared twice.", "Use a different name for the second object.");
        }
        // 2. strings and globals
        for (StrLit s : unit.strings) allocString(s);
        for (Var v : unit.globals) declareGlobal(v);
        // 3. bodies
        for (Function f : functions.values()) if (f.body != null) analyzeFunction(f);
        for (Function f : isrs.values()) analyzeFunction(f);
        // 4. object constructor arguments
        for (ObjectDecl o : unit.objects) {
            scopes.push(new HashMap<>());
            for (Expr a : o.args()) {
                if (a instanceof Ident id && instanceClass.containsKey(id.name)) continue;    // PubSubClient mqtt(espClient);
                value(a);
            }
            scopes.pop();
        }
        // 5. entry point
        boolean hasMain = functions.containsKey("main") && functions.get("main").body != null;
        boolean arduino = functions.containsKey("setup") && functions.containsKey("loop");
        if (!hasMain && !arduino) {
            throw err(unit.functions.isEmpty() ? "main.c" : unit.functions.get(0).file, 1, 1, "No main() function found.",
                    "Write int main(void) { ... } — or, Arduino-style, both void setup() and void loop().");
        }
        isrSharingAnalysis();
    }

    private void allocString(StrLit s) {
        byte[] b = s.value.getBytes(StandardCharsets.ISO_8859_1);
        byte[] z = new byte[b.length + 1];
        System.arraycopy(b, 0, z, 0, b.length);
        s.address = nextString;
        s.type = new CType.Arr(CType.CHAR, z.length);
        nextString += z.length;
        flashImage.add(z);
    }

    /** Bytes to load at FLASH_BASE (string literals, in order). */
    public byte[] flashBytes() {
        int n = 0;
        for (byte[] b : flashImage) n += b.length;
        byte[] out = new byte[n];
        int o = 0;
        for (byte[] b : flashImage) { System.arraycopy(b, 0, out, o, b.length); o += b.length; }
        return out;
    }

    private long allocGlobal(CType t) throws CompileException {
        int a = Math.max(1, t.align());
        nextGlobal = (nextGlobal + a - 1) / a * a;
        long addr = nextGlobal;
        nextGlobal += Math.max(1, t.size());
        return addr;
    }

    private void declareGlobal(Var v) throws CompileException {
        if (v.type.isVoid()) throw err(v.file, v.line, 1, "Variable '" + v.name + "' cannot have type void.", "");
        if (v.type instanceof CType.Struct st && !st.complete)
            throw err(v.file, v.line, 1, "struct " + st.tag + " is used before it is defined.", "Define the struct above this line.");
        if (globals.containsKey(v.name)) throw err(v.file, v.line, 1, "Global variable '" + v.name + "' is declared twice.", "Remove one declaration.");
        if (functions.containsKey(v.name)) throw err(v.file, v.line, 1, "'" + v.name + "' is already a function name.", "Rename the variable.");
        v.global = true;
        v.address = allocGlobal(v.type);
        globals.put(v.name, v);
        if (v.init != null) {
            scopes.push(new HashMap<>());
            checkInitializer(v.type, v.init, v);
            scopes.pop();
        }
    }

    // ------------------------------------------------------------------ functions

    private void analyzeFunction(Function f) throws CompileException {
        current = f;
        frameOffset = 0;
        reads.putIfAbsent(f, new HashSet<>());
        writes.putIfAbsent(f, new HashSet<>());
        Map<String, Var> ps = new HashMap<>();
        for (Var p : f.params) {
            if (p.type.isVoid()) throw err(p.file, p.line, 1, "Parameter '" + p.name + "' cannot be void.", "");
            if (ps.containsKey(p.name)) throw err(p.file, p.line, 1, "Two parameters named '" + p.name + "'.", "");
            p.offset = allocLocal(p.type);
            p.scopeEndLine = f.endLine;
            ps.put(p.name, p);
            f.locals.add(p);
        }
        scopes.clear();
        scopes.push(ps);
        block(f.body, false);
        scopes.pop();
        f.frameSize = (frameOffset + 7) / 8 * 8;
        if (f.isrVector != null && (!f.params.isEmpty() || !f.ret.isVoid()))
            throw err(f.file, f.line, 1, "An interrupt handler must take no parameters and return void.", "Use void " + f.name + "(void).");
        codeSize += 8;   // prologue/epilogue
        current = null;
    }

    private int allocLocal(CType t) {
        int a = Math.max(1, Math.min(8, t.align()));
        frameOffset = (frameOffset + a - 1) / a * a;
        int off = frameOffset;
        frameOffset += Math.max(1, t.size());
        return off;
    }

    // ------------------------------------------------------------------ statements

    private void block(Block b, boolean newScope) throws CompileException {
        if (newScope) scopes.push(new HashMap<>());
        for (Stmt s : b.stmts) stmt(s, b.endLine);
        if (newScope) scopes.pop();
    }

    private void stmt(Stmt s, int scopeEnd) throws CompileException {
        codeSize += 2;
        switch (s) {
            case Block b -> block(b, true);
            case ExprStmt es -> {
                value(es.e);
                if (es.e instanceof Binary bin && bin.op.equals("==") ) {
                    warn(es.file, es.line, es.e.col, "This comparison has no effect.", "Did you mean '=' (assignment)?");
                }
            }
            case DeclStmt d -> {
                for (Var v : d.vars) {
                    if (v.type.isVoid()) throw err(v.file, v.line, 1, "Variable '" + v.name + "' cannot have type void.", "");
                    if (v.type instanceof CType.Struct st && !st.complete)
                        throw err(v.file, v.line, 1, "struct " + st.tag + " is used before it is defined.", "");
                    Map<String, Var> scope = scopes.peek();
                    if (scope.containsKey(v.name)) throw err(v.file, v.line, 1, "'" + v.name + "' is already declared in this block.", "Use a different name.");
                    if (v.isStatic) {
                        v.global = true;
                        v.address = allocGlobal(v.type);
                    } else {
                        v.offset = allocLocal(v.type);
                    }
                    v.scopeEndLine = scopeEnd;
                    current.locals.add(v);
                    if (v.init != null) checkInitializer(v.type, v.init, v);
                    scope.put(v.name, v);
                    if (v.isStatic) unit.globals.add(v);   // initialised once at start-up
                }
            }
            case If i -> { condition(i.cond); stmt(i.then, scopeEnd); if (i.otherwise != null) stmt(i.otherwise, scopeEnd); }
            case While w -> { condition(w.cond); loopDepth++; stmt(w.body, scopeEnd); loopDepth--; }
            case DoWhile d -> { loopDepth++; stmt(d.body, scopeEnd); loopDepth--; condition(d.cond); }
            case For f -> {
                scopes.push(new HashMap<>());
                if (f.init != null) stmt(f.init, scopeEnd);
                if (f.cond != null) condition(f.cond);
                if (f.step != null) value(f.step);
                loopDepth++;
                stmt(f.body, scopeEnd);
                loopDepth--;
                scopes.pop();
            }
            case Switch sw -> {
                CType t = value(sw.expr);
                if (!t.isInteger()) throw err(sw.expr, "switch needs an integer value (got " + t + ").", "Use if/else for other types.");
                switchDepth++;
                Set<Long> seen = new HashSet<>();
                boolean hasDefault = false;
                scopes.push(new HashMap<>());
                for (Stmt x : sw.body.stmts) {
                    if (x instanceof Case c) {
                        if (c.valueExpr == null) {
                            if (hasDefault) throw err(c.file, c.line, 1, "Two 'default' labels in one switch.", "");
                            hasDefault = true;
                        } else {
                            value(c.valueExpr);
                            Long v = ConstEval.eval(c.valueExpr, enums);
                            if (v == null) throw err(c.valueExpr, "case value must be a constant.", "Use a number, character, #define or enum constant.");
                            if (!seen.add(v)) throw err(c.file, c.line, 1, "Duplicate case value " + v + ".", "Each case must be different.");
                            c.value = v;
                        }
                    } else stmt(x, sw.body.endLine);
                }
                scopes.pop();
                switchDepth--;
            }
            case Case c -> throw err(c.file, c.line, 1, "'case' is only allowed directly inside a switch { }.", "");
            case Break b -> { if (loopDepth == 0 && switchDepth == 0) throw err(b.file, b.line, 1, "'break' is outside a loop or switch.", ""); }
            case Continue c -> { if (loopDepth == 0) throw err(c.file, c.line, 1, "'continue' is outside a loop.", ""); }
            case Return r -> {
                if (r.value != null) {
                    if (current.ret.isVoid()) throw err(r.value, "Function '" + current.name + "' returns void, so it cannot return a value.", "Remove the value or change the return type.");
                    CType t = value(r.value);
                    assignable(current.ret, t, r.value, "return value");
                } else if (!current.ret.isVoid() && !current.name.equals("main")) {
                    warn(r.file, r.line, 1, "Function '" + current.name + "' should return a " + current.ret + " value.", "");
                }
            }
            case Empty e -> { }
            case InlineAsm a -> {
                for (InlineAsm.Operand o : a.outputs) {
                    CType t = value(o.expr());
                    if (!(o.expr() instanceof Ident || o.expr() instanceof Index || o.expr() instanceof Member))
                        throw err(o.expr(), "An inline-assembly output must be a variable.", "e.g. : \"+r\" (acc)");
                    if (!(t instanceof CType.Int || t.isPointer())) throw err(o.expr(), "Inline-assembly operands must be integers or pointers.", "");
                }
                for (InlineAsm.Operand o : a.inputs) value(o.expr());
                codeSize += 4;
            }
        }
    }

    private void condition(Expr e) throws CompileException {
        CType t = value(e);
        if (!t.isScalar() && !(t instanceof CType.Arr)) throw err(e, "A condition must be a number or pointer (got " + t + ").", "");
        if (e instanceof Assign a && a.op.equals("="))
            warn(e.file, e.line, e.col, "Assignment used as a condition.", "Did you mean '==' (comparison)? If intended, wrap it in extra parentheses.");
    }

    private void checkInitializer(CType target, Expr init, Var v) throws CompileException {
        if (init instanceof InitList il) {
            if (target instanceof CType.Arr a) {
                if (il.items.size() > a.length) throw err(il, "Too many values for '" + v.name + "' (array of " + a.length + ").", "");
                for (Expr x : il.items) checkInitializer(a.elem, x, v);
            } else if (target instanceof CType.Struct st) {
                if (il.items.size() > st.fields.size()) throw err(il, "Too many values for struct '" + v.name + "'.", "");
                for (int i = 0; i < il.items.size(); i++) checkInitializer(st.fields.get(i).type(), il.items.get(i), v);
            } else if (il.items.size() == 1) {
                checkInitializer(target, il.items.get(0), v);
            } else throw err(il, "A { } list can only initialise an array or struct.", "");
            il.type = target;
            return;
        }
        if (target instanceof CType.Arr a && init instanceof StrLit s && a.elem instanceof CType.Int) {
            s.type = new CType.Arr(CType.CHAR, s.value.length() + 1);
            if (s.value.length() + 1 > a.length && a.length >= 0)
                throw err(init, "String \"" + s.value + "\" needs " + (s.value.length() + 1) + " bytes but '" + v.name + "' has " + a.length + ".", "Make the array larger.");
            return;
        }
        CType t = value(init);
        assignable(target, t, init, "initial value of '" + v.name + "'");
    }

    // ------------------------------------------------------------------ expressions

    /** Type-check an expression used as a value (arrays decay to pointers). */
    private CType value(Expr e) throws CompileException {
        CType t = expr(e);
        if (t instanceof CType.Struct || t.isVoid() || t instanceof CType.Arr) return t;
        return t;
    }

    private Var lookup(String name) {
        for (Map<String, Var> s : scopes) {
            Var v = s.get(name);
            if (v != null) return v;
        }
        return globals.get(name);
    }

    private void noteAccess(Var v, boolean write) {
        if (!v.global || current == null) return;
        (write ? writes : reads).computeIfAbsent(current, k -> new HashSet<>()).add(v);
    }

    private CType expr(Expr e) throws CompileException {
        codeSize += 2;
        CType t = switch (e) {
            case IntLit i -> i.type;
            case FloatLit f -> f.type;
            case StrLit s -> s.type;
            case Ident id -> ident(id);
            case Unary u -> unary(u);
            case Postfix p -> {
                CType x = lvalue(p.e, "use " + p.op + " on");
                if (!x.isScalar()) throw err(p, "'" + p.op + "' needs a number or pointer.", "");
                yield x;
            }
            case Binary b -> binary(b);
            case Assign a -> assign(a);
            case Cond c -> {
                condition(c.c);
                CType x = CType.decay(value(c.a)), y = CType.decay(value(c.b));
                if (x.isArithmetic() && y.isArithmetic()) yield CType.common(x, y);
                if (x.isPointer()) yield x;
                if (y.isPointer()) yield y;
                if (x instanceof CType.Struct && CType.sameType(x, y)) yield x;
                if (x.isVoid() && y.isVoid()) yield CType.VOID;
                throw err(c, "Both sides of ?: must have compatible types (" + x + " and " + y + ").", "");
            }
            case Call c -> call(c);
            case Index ix -> {
                CType b = CType.decay(value(ix.base));
                CType i = value(ix.index);
                if (!(b instanceof CType.Ptr p)) throw err(ix, "Only arrays and pointers can be indexed with [ ].", "");
                if (!i.isInteger()) throw err(ix.index, "Array index must be an integer (got " + i + ").", "");
                codeSize += 2;
                yield p.target;
            }
            case Member m -> member(m);
            case Cast c -> {
                Expr inner = c.e instanceof Unary u && u.op.equals("&") && u.e instanceof Ident fi && functions.containsKey(fi.name) ? u.e : c.e;
                CType from = CType.decay(value(inner));
                if (from == Builtin.FUNCTION && (c.to.isInteger() || c.to.isPointer())) {   // VICVectAddr0 = (unsigned long)EINT0_IRQHandler;
                    c.e = inner;
                    yield c.to;
                }
                if (c.to.isVoid()) yield CType.VOID;
                if (!(c.to.isScalar() && from.isScalar()))
                    throw err(c, "Cannot cast " + from + " to " + c.to + ".", "Only numbers and pointers can be cast.");
                yield c.to;
            }
            case SizeofType s -> {
                if (s.expr != null) {
                    CType x = expr(s.expr);
                    if (x.isVoid()) throw err(s, "sizeof cannot be applied to void.", "");
                }
                yield CType.UINT;
            }
            case Comma c -> { value(c.l); yield value(c.r); }
            case InitList il -> throw err(il, "A { } list is only allowed when declaring a variable.", "e.g. int a[3] = {1, 2, 3};");
        };
        e.type = t;
        return t;
    }

    private CType ident(Ident id) throws CompileException {
        Var v = lookup(id.name);
        if (v != null) {
            id.var = v;
            noteAccess(v, inAssignTarget);
            return v.type;
        }
        Long ev = enums.get(id.name);
        if (ev != null) { id.enumValue = ev; return CType.INT; }
        Function f = functions.get(id.name);
        if (f != null) {
            id.function = f;
            return Builtin.FUNCTION;
        }
        if (objectNames.contains(id.name))
            throw err(id, "'" + id.name + "' is an object; call one of its methods, e.g. " + id.name + ".begin(...).", "");
        if (builtins.get(null, id.name) != null)
            throw err(id, "'" + id.name + "' is a function; call it with parentheses: " + id.name + "(...).", "");
        throw err(id, "'" + id.name + "' was not declared.", suggestion(id.name));
    }

    private String suggestion(String name) {
        List<String> cands = new ArrayList<>();
        for (Map<String, Var> s : scopes) cands.addAll(s.keySet());
        cands.addAll(globals.keySet());
        cands.addAll(functions.keySet());
        cands.addAll(enums.keySet());
        for (Builtin b : builtins.all()) if (b.object() == null) cands.add(b.name());
        String best = null;
        int bd = Integer.MAX_VALUE;
        for (String c : cands) {
            int d = distance(name.toLowerCase(), c.toLowerCase());
            if (d < bd) { bd = d; best = c; }
        }
        if (best != null && bd <= Math.max(2, name.length() / 3)) return "Did you mean '" + best + "'?";
        if (name.matches("[A-Z][A-Z0-9_]+")) return "Register and constant names come from a header (e.g. #include <lpc214x.h>). Is it included and spelled correctly?";
        return "Declare it before using it, e.g. int " + name + " = 0;";
    }

    static int distance(String a, String b) {
        int[] prev = new int[b.length() + 1], cur = new int[b.length() + 1];
        for (int j = 0; j <= b.length(); j++) prev[j] = j;
        for (int i = 1; i <= a.length(); i++) {
            cur[0] = i;
            for (int j = 1; j <= b.length(); j++) {
                int c = a.charAt(i - 1) == b.charAt(j - 1) ? 0 : 1;
                cur[j] = Math.min(Math.min(cur[j - 1] + 1, prev[j] + 1), prev[j - 1] + c);
            }
            int[] t = prev; prev = cur; cur = t;
        }
        return prev[b.length()];
    }

    private CType lvalue(Expr e, String what) throws CompileException {
        boolean prev = inAssignTarget;
        inAssignTarget = true;
        CType t;
        try {
            t = expr(e);
        } finally {
            inAssignTarget = prev;
        }
        if (e instanceof Ident id && id.var != null) {
            if (id.var.isConst) throw err(e, "'" + id.name + "' is const, so you cannot " + what + " it.", "Remove 'const' if it must change.");
            noteAccess(id.var, false);
            if (t instanceof CType.Arr) throw err(e, "You cannot " + what + " a whole array.", "Assign elements one by one, e.g. in a for loop.");
            return t;
        }
        if (e instanceof Unary u && u.op.equals("*")) return t;
        if (e instanceof Index || e instanceof Member) {
            if (t instanceof CType.Arr) throw err(e, "You cannot " + what + " a whole array.", "");
            return t;
        }
        throw err(e, "You can only " + what + " a variable, array element, struct member or *pointer.", "");
    }

    private CType unary(Unary u) throws CompileException {
        switch (u.op) {
            case "&" -> {
                CType t = expr(u.e);
                if (!(u.e instanceof Ident || u.e instanceof Index || u.e instanceof Member || (u.e instanceof Unary x && x.op.equals("*"))))
                    throw err(u, "'&' needs a variable, array element or struct member.", "");
                if (u.e instanceof Ident id && id.function != null)
                    throw err(u, "Function pointers are not supported.", "Pass the function name directly to attachInterrupt().");
                return new CType.Ptr(t instanceof CType.Arr a ? a.elem : t);
            }
            case "*" -> {
                CType t = CType.decay(value(u.e));
                if (!(t instanceof CType.Ptr p)) throw err(u, "Cannot use * on a " + t + ": it is not a pointer.", "Only pointers can be dereferenced.");
                if (p.target.isVoid()) throw err(u, "Cannot dereference a void pointer.", "Cast it first, e.g. *(uint8_t *)p.");
                return p.target;
            }
            case "++", "--" -> {
                CType t = lvalue(u.e, "use " + u.op + " on");
                if (!t.isScalar()) throw err(u, "'" + u.op + "' needs a number or pointer.", "");
                return t;
            }
            case "!" -> {
                CType t = CType.decay(value(u.e));
                if (!t.isScalar()) throw err(u, "'!' needs a number or pointer.", "");
                return CType.INT;
            }
            case "~" -> {
                CType t = value(u.e);
                if (!t.isInteger()) throw err(u, "'~' needs an integer (got " + t + ").", "");
                u.opType = CType.promote(t);
                return u.opType;
            }
            default -> {   // - +
                CType t = value(u.e);
                if (!t.isArithmetic()) throw err(u, "'" + u.op + "' needs a number (got " + t + ").", "");
                u.opType = CType.promote(t);
                return u.opType;
            }
        }
    }

    private CType binary(Binary b) throws CompileException {
        CType l = CType.decay(value(b.l)), r = CType.decay(value(b.r));
        switch (b.op) {
            case "&&", "||" -> {
                if (!l.isScalar() || !r.isScalar()) throw err(b, "'" + b.op + "' needs numbers or pointers.", "");
                b.kind = Binary.Kind.LOGICAL;
                return CType.INT;
            }
            case "<<", ">>" -> {
                if (!l.isInteger() || !r.isInteger()) throw err(b, "Shifts need integer operands.", "");
                b.kind = Binary.Kind.SHIFT;
                b.opType = CType.promote(l);
                if (b.r instanceof IntLit lit && (lit.value < 0 || lit.value >= b.opType.size() * 8))
                    warn(b.file, b.line, b.col, "Shift by " + lit.value + " is outside 0.." + (b.opType.size() * 8 - 1)
                            + " for a " + b.opType + " — the result is undefined in C.", "Use a wider type (e.g. 1ULL << n) or a smaller shift.");
                if (b.op.equals("<<") && b.l instanceof IntLit lit2 && lit2.type == CType.INT && b.r instanceof IntLit sh && sh.value == 31)
                    warn(b.file, b.line, b.col, "1 << 31 shifts into the sign bit of a signed int (undefined behaviour).", "Write 1u << 31.");
                return b.opType;
            }
            case "==", "!=", "<", ">", "<=", ">=" -> {
                if (l.isArithmetic() && r.isArithmetic()) {
                    b.kind = Binary.Kind.COMPARE;
                    b.opType = CType.common(l, r);
                    if (b.opType instanceof CType.Int it && !it.signed) signWarning(b, l, r);
                } else if (l.isScalar() && r.isScalar()) {
                    b.kind = Binary.Kind.PTR_COMPARE;
                    b.opType = CType.UINT;
                } else throw err(b, "Cannot compare " + l + " and " + r + ".", "");
                return CType.INT;
            }
            case "+", "-" -> {
                if (l.isArithmetic() && r.isArithmetic()) {
                    b.kind = Binary.Kind.ARITH;
                    b.opType = CType.common(l, r);
                    return b.opType;
                }
                if (l.isPointer() && r.isInteger()) { b.kind = b.op.equals("+") ? Binary.Kind.PTR_ADD : Binary.Kind.PTR_SUB; return l; }
                if (b.op.equals("+") && l.isInteger() && r.isPointer()) { b.kind = Binary.Kind.PTR_ADD; return r; }
                if (b.op.equals("-") && l.isPointer() && r.isPointer()) { b.kind = Binary.Kind.PTR_DIFF; return CType.INT; }
                throw err(b, "Cannot apply '" + b.op + "' to " + l + " and " + r + ".", "");
            }
            case "%", "&", "|", "^" -> {
                if (!l.isInteger() || !r.isInteger())
                    throw err(b, "'" + b.op + "' needs integer operands (got " + l + " and " + r + ").",
                            b.op.equals("%") ? "For floats use fmod()." : "Bitwise operators work on integers only.");
                b.kind = Binary.Kind.ARITH;
                b.opType = CType.common(l, r);
                if (b.op.equals("%")) codeSize += 2;
                return b.opType;
            }
            default -> {   // * /
                if (!l.isArithmetic() || !r.isArithmetic()) throw err(b, "'" + b.op + "' needs numbers (got " + l + " and " + r + ").", "");
                b.kind = Binary.Kind.ARITH;
                b.opType = CType.common(l, r);
                if (b.op.equals("/") && b.r instanceof IntLit z && z.value == 0) warn(b.file, b.line, b.col, "Division by zero.", "");
                return b.opType;
            }
        }
    }

    private void signWarning(Binary b, CType l, CType r) {
        boolean lNeg = b.l instanceof Unary u && u.op.equals("-") || (b.l instanceof IntLit li && li.value < 0);
        boolean rNeg = b.r instanceof Unary u2 && u2.op.equals("-") || (b.r instanceof IntLit ri && ri.value < 0);
        if ((lNeg && l instanceof CType.Int li2 && li2.signed) || (rNeg && r instanceof CType.Int ri2 && ri2.signed))
            warn(b.file, b.line, b.col, "Comparing a negative number with an unsigned value: the negative number becomes a huge unsigned number.",
                    "Cast to a signed type, e.g. (int)x.");
    }

    private CType assign(Assign a) throws CompileException {
        CType t = lvalue(a.target, "assign to");
        CType v = CType.decay(value(a.value));
        if (a.op.equals("=")) {
            if (t instanceof CType.Struct) {
                if (!CType.sameType(t, v)) throw err(a, "Cannot assign " + v + " to " + t + ".", "");
                return t;
            }
            assignable(t, v, a.value, "assignment");
            return t;
        }
        String op = a.op.substring(0, a.op.length() - 1);
        if ((op.equals("+") || op.equals("-")) && t.isPointer() && v.isInteger()) {
            a.kind = op.equals("+") ? Binary.Kind.PTR_ADD : Binary.Kind.PTR_SUB;
            return t;
        }
        if (op.equals("<<") || op.equals(">>")) {
            if (!t.isInteger() || !v.isInteger()) throw err(a, "Shifts need integer operands.", "");
            a.kind = Binary.Kind.SHIFT;
            a.opType = CType.promote(t);
            return t;
        }
        if (!t.isArithmetic() || !v.isArithmetic()) throw err(a, "'" + a.op + "' needs numbers.", "");
        if ((op.equals("%") || op.equals("&") || op.equals("|") || op.equals("^")) && (!t.isInteger() || !v.isInteger()))
            throw err(a, "'" + a.op + "' needs integer operands.", "");
        a.kind = Binary.Kind.ARITH;
        a.opType = CType.common(t, v);
        return t;
    }

    private void assignable(CType to, CType from, Expr at, String what) throws CompileException {
        from = CType.decay(from);
        if (to.isArithmetic() && from.isArithmetic()) {
            if (at instanceof IntLit lit && to instanceof CType.Int it && !it.isBool && (lit.value < it.min() || lit.value > it.max())
                    && !(lit.value < 0 && !it.signed && lit.value >= -it.max()))
                warn(at.file, at.line, at.col, "Value " + lit.value + " does not fit in " + to + " (" + it.min() + ".." + it.max() + "); it will wrap around.", "");
            return;
        }
        if (to.isPointer() && from.isPointer()) return;
        if (to.isPointer() && from.isInteger()) {
            if (!(at instanceof IntLit z && z.value == 0))
                warn(at.file, at.line, at.col, "Converting an integer to a pointer in " + what + ".", "Use an explicit cast, e.g. (uint32_t *)0x40010000.");
            return;
        }
        if (to.isInteger() && from.isPointer()) {
            warn(at.file, at.line, at.col, "Converting a pointer to an integer in " + what + ".", "Use an explicit cast.");
            return;
        }
        if (to instanceof CType.Struct && CType.sameType(to, from)) return;
        if (from == Builtin.FUNCTION) throw err(at, "A function name can only be passed to attachInterrupt().", "");
        throw err(at, "Cannot use a " + from + " as the " + what + " (expected " + to + ").", "");
    }

    private CType member(Member m) throws CompileException {
        CType b = value(m.base);
        CType.Struct st;
        if (m.arrow) {
            if (!(CType.decay(b) instanceof CType.Ptr p && p.target instanceof CType.Struct s))
                throw err(m, "'->' needs a pointer to a struct.", "Use '.' for a struct variable.");
            st = s;
        } else {
            if (!(b instanceof CType.Struct s)) {
                if (CType.decay(b) instanceof CType.Ptr p && p.target instanceof CType.Struct)
                    throw err(m, "Use '->' to access a member through a pointer.", "e.g. ptr->" + m.name);
                throw err(m, "'.' needs a struct (got " + b + ").", "");
            }
            st = s;
        }
        CType.Struct.Field f = st.field(m.name);
        if (f == null) throw err(m, st.name() + " has no member '" + m.name + "'.", "");
        m.field = f;
        return f.type();
    }

    private CType call(Call c) throws CompileException {
        codeSize += 4;
        if (c.object == null) {
            Function f = functions.get(c.name);
            if (f != null && lookup(c.name) == null) {
                if (f.body == null)
                    throw err(c, "Function '" + c.name + "' is declared (line " + f.line + ") but never defined.",
                            "Write its body { ... } or remove the call.");
                c.function = f;
                if (current != null) current.callees.add(f);
                if (!f.variadic && c.args.size() != f.params.size())
                    throw err(c, "'" + c.name + "' takes " + f.params.size() + " argument(s) but " + c.args.size() + " were given.",
                            "Check the definition on line " + f.line + ".");
                for (int i = 0; i < c.args.size(); i++) {
                    CType at = CType.decay(value(c.args.get(i)));
                    if (i < f.params.size()) assignable(f.params.get(i).type, at, c.args.get(i), "argument " + (i + 1) + " of " + c.name);
                }
                return f.ret;
            }
        }
        String cls = c.object == null ? null : instanceClass.getOrDefault(c.object, c.object);
        Builtin b = builtins.get(cls, c.name);
        if (b == null) {
            String why = builtins.unsupportedReason(c.name);
            if (why != null) throw err(c, "'" + c.name + "' is not supported in EmbedLab's C subset.", why);
            if (c.object != null) throw err(c, c.object + " has no method '" + c.name + "'.", methodSuggestion(cls, c.name));
            throw err(c, "Function '" + c.name + "' is not defined.", suggestion(c.name));
        }
        c.builtin = b;
        int n = b.params().size();
        if (b.variadic() ? c.args.size() < n : c.args.size() != n)
            throw err(c, c.displayName() + " takes " + (b.variadic() ? "at least " : "") + n + " argument(s) but " + c.args.size()
                    + " were given.", "Signature: " + b.signature());
        for (int i = 0; i < c.args.size(); i++) {
            Expr a = c.args.get(i);
            CType pt = i < n ? b.params().get(i) : Builtin.ANY;
            if (pt == Builtin.FUNCTION) {
                if (a instanceof Unary u && u.op.equals("&") && u.e instanceof Ident inner) { a = inner; c.args.set(i, inner); }   // &onTimer
                if (!(a instanceof Ident id) || functions.get(id.name) == null)
                    throw err(a, "Argument " + (i + 1) + " of " + c.displayName() + " must be the name of one of your functions.",
                            "e.g. attachInterrupt(digitalPinToInterrupt(4), onPress, FALLING);");
                Function target = functions.get(id.name);
                id.function = target;
                id.type = Builtin.FUNCTION;
                attachTargets.add(target);
                List<Var> ps = target.params;
                boolean mqttCallback = ps.size() == 3 && CType.decay(ps.get(0).type) instanceof CType.Ptr
                        && CType.decay(ps.get(1).type) instanceof CType.Ptr && ps.get(2).type instanceof CType.Int;
                if ("setCallback".equals(b.name())) {
                    if (!mqttCallback) throw err(a, "The MQTT callback must be void " + id.name + "(char* topic, byte* payload, unsigned int length).",
                            "PubSubClient calls it from mqtt.loop() for every message on a subscribed topic.");
                } else if (ps.size() > 1 || (ps.size() == 1 && !(ps.get(0).type instanceof CType.Int)))
                    throw err(a, "This callback must take no parameters (or one int, e.g. Wire.onReceive(void handler(int howMany))).",
                            "Use void " + id.name + "(void).");
                continue;
            }
            CType at = CType.decay(value(a));
            if (pt == Builtin.ANY) {
                if (!(at.isScalar())) throw err(a, "Cannot print a " + at + ".", "Print its members one at a time.");
                continue;
            }
            assignable(pt, at, a, "argument " + (i + 1) + " of " + c.displayName());
        }
        return b.ret();
    }

    private String methodSuggestion(String obj, String name) {
        List<String> m = new ArrayList<>();
        for (Builtin b : builtins.all()) if (obj.equals(b.object())) m.add(b.name());
        String best = null;
        int bd = Integer.MAX_VALUE;
        for (String c : m) { int d = distance(name.toLowerCase(), c.toLowerCase()); if (d < bd) { bd = d; best = c; } }
        if (best != null && bd <= 3) return "Did you mean " + obj + "." + best + "(...)?";
        return m.isEmpty() ? "" : "Available: " + String.join(", ", m);
    }

    // ------------------------------------------------------------------ ISR sharing analysis

    private void isrSharingAnalysis() {
        Set<Function> isrCtx = new HashSet<>(), mainCtx = new HashSet<>();
        Deque<Function> work = new ArrayDeque<>();
        for (Function f : isrs.values()) { isrCtx.add(f); work.add(f); }
        for (Function f : attachTargets) if (isrCtx.add(f)) work.add(f);
        while (!work.isEmpty()) for (Function g : work.poll().callees) if (isrCtx.add(g)) work.add(g);
        for (String entry : List.of("main", "setup", "loop")) {
            Function f = functions.get(entry);
            if (f != null && mainCtx.add(f)) work.add(f);
        }
        while (!work.isEmpty()) for (Function g : work.poll().callees) if (mainCtx.add(g)) work.add(g);
        for (Function f : isrCtx) f.calledFromIsr = true;
        for (Var v : globals.values()) {
            boolean isrR = false, isrW = false, mainR = false, mainW = false;
            for (Function f : isrCtx) {
                isrR |= reads.getOrDefault(f, Set.of()).contains(v);
                isrW |= writes.getOrDefault(f, Set.of()).contains(v);
            }
            for (Function f : mainCtx) {
                mainR |= reads.getOrDefault(f, Set.of()).contains(v);
                mainW |= writes.getOrDefault(f, Set.of()).contains(v);
            }
            v.readInIsr = isrR; v.writtenInIsr = isrW; v.readInMain = mainR; v.writtenInMain = mainW;
            boolean shared = (isrR || isrW) && (mainR || mainW) && (isrW || mainW);
            if (shared && !v.isVolatile && !v.isConst) {
                warn(v.file, v.line, 1, "'" + v.name + "' is shared between an interrupt handler and the main code but is not volatile.",
                        "Declare it 'volatile' so the compiler always re-reads it from memory: volatile " + v.type.name() + " " + v.name + ";");
            }
        }
    }
}
