package com.embedlab.hdl;

import com.embedlab.hdl.VhdlAst.*;

import java.math.BigInteger;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Elaborates one entity/architecture and simulates it with VHDL delta-cycle semantics: signal assignments take effect
 * one delta later, processes wake on events of their sensitivity list, concurrent assignments are processes sensitive
 * to the signals they read. Inputs are driven from outside (testbench, FPGA board switches/pins) and the design settles.
 */
public final class VhdlSim {

    /** A port of the top entity. */
    public record PortInfo(String name, String mode, VType type) {
        public boolean input() { return mode.equals("in"); }
        public int width() { return type instanceof VType.Vec v ? v.length() : 1; }
    }

    /** Called for every signal change (waveform recording). */
    public interface Listener { void changed(String signal, long timeNs, Value value); }

    public static final class Signal {
        public final String name;
        public final VType type;
        public final String mode;                                  // "in"/"out"/"inout"/"buffer" for ports, "" for internal signals
        Value value, last, pending;
        boolean event;
        Signal(String name, VType type, String mode, Value init) { this.name = name; this.type = type; this.mode = mode; this.value = init; this.last = init; }
        public Value value() { return value; }
        public boolean port() { return !mode.isEmpty(); }
    }

    private static final class Proc {
        final String label;
        final Set<Signal> sensitivity = new LinkedHashSet<>();
        final List<Seq> body;
        final Map<String, Value> vars = new LinkedHashMap<>();
        final Map<String, VType> varTypes = new HashMap<>();
        Proc(String label, List<Seq> body) { this.label = label; this.body = body; }
    }

    private final String entityName, archName;
    private final List<PortInfo> ports = new ArrayList<>();
    private final Map<String, Signal> signals = new LinkedHashMap<>();
    private final Map<String, Value> constants = new HashMap<>();
    private final Map<String, VType.Enum> enumTypes = new HashMap<>();
    private final Map<String, VType.Enum> enumLiterals = new HashMap<>();
    private final List<Proc> procs = new ArrayList<>();
    private final List<Listener> listeners = new ArrayList<>();
    private final List<String> warnings = new ArrayList<>();
    private Proc current;
    private final Map<String, Long> loopVars = new HashMap<>();
    private long now;
    private long deltas;

    public static VhdlSim elaborate(String source) { return elaborate(source, null); }

    /** Parse and elaborate; {@code top} chooses the entity when the file has several (null = the last one with an architecture). */
    public static VhdlSim elaborate(String source, String top) {
        DesignFile f = VhdlParser.parse(source);
        if (f.entities().isEmpty()) throw new VhdlException(1, 1, "No entity in this file.", "A design needs entity … is port (…); end; and an architecture.");
        Entity ent = null;
        Architecture arch = null;
        for (int i = f.entities().size() - 1; i >= 0 && ent == null; i--) {
            Entity e = f.entities().get(i);
            if (top != null && !e.name().equalsIgnoreCase(top)) continue;
            for (Architecture a : f.architectures()) if (a.entity().equals(e.name())) { ent = e; arch = a; }
        }
        if (ent == null) {
            Entity e = f.entities().get(f.entities().size() - 1);
            throw new VhdlException(e.pos().line(), e.pos().col(), "Entity " + e.name() + " has no architecture.", "Add: architecture RTL of " + e.name() + " is begin … end RTL;");
        }
        for (String u : f.uses()) {
            String l = u.toLowerCase(Locale.ROOT);
            if (!l.startsWith("ieee.std_logic_1164") && !l.startsWith("ieee.numeric_std") && !l.startsWith("work."))
                throw new VhdlException(1, 1, "use " + u + " is not supported.", l.contains("std_logic_unsigned") || l.contains("std_logic_arith")
                        ? "std_logic_unsigned/std_logic_arith are non-standard: use IEEE.NUMERIC_STD.ALL and the unsigned type." : "Supported: IEEE.STD_LOGIC_1164 and IEEE.NUMERIC_STD.");
        }
        VhdlSim s = new VhdlSim(ent, arch, f.uses());
        s.initialise();
        return s;
    }

    private VhdlSim(Entity ent, Architecture arch, List<String> uses) {
        this.entityName = ent.name();
        this.archName = arch.name();
        boolean numericStd = uses.stream().anyMatch(u -> u.toLowerCase(Locale.ROOT).startsWith("ieee.numeric_std"));
        this.numericStd = numericStd;
        for (TypeDecl t : arch.types()) {
            List<String> lits = t.literals().stream().map(x -> x.toLowerCase(Locale.ROOT)).toList();
            VType.Enum e = new VType.Enum(t.name(), lits);
            enumTypes.put(t.name(), e);
            for (String l : lits) enumLiterals.put(l, e);
        }
        for (Port p : ent.ports()) {
            VType ty = type(p.type());
            ports.add(new PortInfo(p.name(), p.mode(), ty));
            Value init = p.init() != null ? convert(eval(p.init(), ty), ty, p.pos(), p.name()) : Value.initial(ty);
            signals.put(p.name(), new Signal(p.name(), ty, p.mode(), init));
        }
        for (SignalDecl d : arch.signals()) {
            VType ty = type(d.type());
            for (String n : d.names()) {
                if (signals.containsKey(n) || constants.containsKey(n)) throw new VhdlException(d.pos().line(), d.pos().col(), "'" + n + "' is declared twice.", "");
                Value init = d.init() != null ? convert(eval(d.init(), ty), ty, d.pos(), n) : Value.initial(ty);
                if (d.constant()) constants.put(n, init);
                else signals.put(n, new Signal(n, ty, "", init));
            }
        }
        Map<Signal, String> drivers = new HashMap<>();
        int n = 0;
        for (Concurrent c : arch.body()) {
            Proc pr = switch (c) {
                case ProcessStmt p -> process(p);
                case CondAssign a -> condAssign(a);
                case SelAssign a -> selAssign(a);
            };
            String who = pr.label == null ? "statement " + (++n) : pr.label;
            for (Signal t : targets(pr.body, new LinkedHashSet<>())) {
                if (t.mode.equals("in")) {
                    Pos ps = posOf(c);
                    throw new VhdlException(ps.line(), ps.col(), "'" + t.name + "' is an input port and cannot be assigned.", "Only out/inout ports and signals can be driven.");
                }
                String prev = drivers.put(t, who);
                if (prev != null) {
                    Pos ps = posOf(c);
                    throw new VhdlException(ps.line(), ps.col(), "Signal '" + t.name + "' is driven by two processes (" + prev + " and " + who + ").",
                            "A signal may be assigned in one process (or one concurrent statement) only — merge the logic.");
                }
            }
            procs.add(pr);
        }
    }

    private final boolean numericStd;

    private static Pos posOf(Concurrent c) {
        return switch (c) { case ProcessStmt p -> p.pos(); case CondAssign a -> a.pos(); case SelAssign a -> a.pos(); };
    }

    // ================================================================== elaboration

    private VType type(TypeMark t) {
        String n = t.name().toLowerCase(Locale.ROOT);
        Pos ps = t.pos();
        switch (n) {
            case "std_logic", "std_ulogic", "bit" -> { return VType.STD_LOGIC; }
            case "boolean" -> { return VType.BOOLEAN; }
            case "integer", "natural", "positive" -> {
                if (t.rangeLow() != null) return new VType.Int(constInt(t.rangeLow()), constInt(t.rangeHigh()));
                return n.equals("integer") ? VType.INTEGER : n.equals("natural") ? VType.NATURAL : new VType.Int(1, Integer.MAX_VALUE);
            }
            case "std_logic_vector", "std_ulogic_vector", "bit_vector", "unsigned", "signed" -> {
                if (t.left() == null) throw new VhdlException(ps.line(), ps.col(), n + " needs a range, e.g. " + n + "(3 downto 0).", "");
                if ((n.equals("unsigned") || n.equals("signed")) && !numericStd)
                    throw new VhdlException(ps.line(), ps.col(), n + " needs the numeric_std package.", "Add: use IEEE.NUMERIC_STD.ALL;");
                VType.VecKind k = n.equals("unsigned") ? VType.VecKind.UNSIGNED : n.equals("signed") ? VType.VecKind.SIGNED : VType.VecKind.SLV;
                return new VType.Vec(k, (int) constInt(t.left()), (int) constInt(t.right()), t.downto());
            }
            default -> {
                VType.Enum e = enumTypes.get(n);
                if (e != null) return e;
                throw new VhdlException(ps.line(), ps.col(), "Unknown type '" + t.name() + "'.",
                        "Supported: std_logic, std_logic_vector(n downto 0), unsigned/signed (numeric_std), integer, natural, boolean and enumeration types.");
            }
        }
    }

    private long constInt(Expr e) {
        Value v = eval(e, VType.INTEGER);
        if (!(v instanceof Value.Int i)) throw new VhdlException(e.pos().line(), e.pos().col(), "Expected an integer constant.", "");
        return i.v();
    }

    private Proc process(ProcessStmt p) {
        Proc pr = new Proc(p.label(), p.body());
        current = pr;
        for (SignalDecl d : p.variables()) {
            VType ty = type(d.type());
            for (String v : d.names()) {
                pr.varTypes.put(v, ty);
                pr.vars.put(v, d.init() != null ? convert(eval(d.init(), ty), ty, d.pos(), v) : Value.initial(ty));
            }
        }
        Set<String> reads = new LinkedHashSet<>();
        readsOf(p.body(), reads, pr);
        if (p.sensitivity() == null) {
            for (String r : reads) if (signals.containsKey(r)) pr.sensitivity.add(signals.get(r));
        } else {
            for (String s : p.sensitivity()) {
                Signal sg = signals.get(s);
                if (sg == null) throw new VhdlException(p.pos().line(), p.pos().col(), "'" + s + "' in the sensitivity list is not a signal or port.", "");
                pr.sensitivity.add(sg);
            }
            for (String r : reads) {
                Signal sg = signals.get(r);
                if (sg != null && !pr.sensitivity.contains(sg) && !clockedOnly(p.body(), r))
                    warnings.add("line " + p.pos().line() + ": '" + r + "' is read in the process but missing from its sensitivity list — "
                            + "simulation and synthesis may differ.");
            }
        }
        current = null;
        return pr;
    }

    /** Signals read only inside an "elsif rising_edge(clk)" branch need not be in the sensitivity list. */
    private boolean clockedOnly(List<Seq> body, String name) {
        for (Seq s : body) {
            if (!(s instanceof If i)) continue;
            for (int k = 0; k < i.conditions().size(); k++) {
                Expr c = i.conditions().get(k);
                if (c instanceof Call call && (call.id().equals("rising_edge") || call.id().equals("falling_edge"))) {
                    Set<String> outside = new LinkedHashSet<>();
                    for (int j = 0; j < i.conditions().size(); j++) {
                        if (j == k) continue;
                        readsExpr(i.conditions().get(j), outside);
                        readsOf(i.branches().get(j), outside, null);
                    }
                    if (i.elseBranch() != null) readsOf(i.elseBranch(), outside, null);
                    if (!outside.contains(name)) return true;
                }
            }
        }
        return false;
    }

    private Proc condAssign(CondAssign a) {
        List<Seq> body;
        if (a.conditions().size() == 1 && a.conditions().get(0) == null) body = List.of(new SigAssign(a.target(), a.values().get(0), a.pos()));
        else {
            List<Expr> conds = new ArrayList<>();
            List<List<Seq>> branches = new ArrayList<>();
            List<Seq> els = null;
            for (int i = 0; i < a.values().size(); i++) {
                Seq asg = new SigAssign(a.target(), a.values().get(i), a.pos());
                if (a.conditions().get(i) == null) els = List.of(asg);
                else { conds.add(a.conditions().get(i)); branches.add(List.of(asg)); }
            }
            body = List.of(new If(conds, branches, els, a.pos()));
        }
        Proc pr = new Proc(null, body);
        Set<String> reads = new LinkedHashSet<>();
        readsOf(body, reads, pr);
        for (String r : reads) if (signals.containsKey(r)) pr.sensitivity.add(signals.get(r));
        return pr;
    }

    private Proc selAssign(SelAssign a) {
        List<List<Expr>> ch = new ArrayList<>(a.choices());
        List<List<Seq>> br = new ArrayList<>();
        for (Expr v : a.values()) br.add(List.of(new SigAssign(a.target(), v, a.pos())));
        if (!ch.contains(null)) warnings.add("line " + a.pos().line() + ": 'with … select' without 'when others' — every value of the selector must be covered.");
        List<Seq> body = List.of(new Case(a.selector(), ch, br, a.pos()));
        Proc pr = new Proc(null, body);
        Set<String> reads = new LinkedHashSet<>();
        readsOf(body, reads, pr);
        for (String r : reads) if (signals.containsKey(r)) pr.sensitivity.add(signals.get(r));
        return pr;
    }

    private Set<Signal> targets(List<Seq> body, Set<Signal> out) {
        for (Seq s : body) {
            switch (s) {
                case SigAssign a -> {
                    String n = a.target() instanceof Name nm ? nm.id() : a.target() instanceof Call c ? c.id() : null;
                    Signal sg = n == null ? null : signals.get(n);
                    if (sg == null) {
                        Pos ps = a.pos();
                        if (n != null && constants.containsKey(n)) throw new VhdlException(ps.line(), ps.col(), "'" + n + "' is a constant and cannot be assigned.", "");
                        throw new VhdlException(ps.line(), ps.col(), "'" + n + "' is not a signal" + (n != null && current != null ? "" : "") + ".",
                                "Declare it in the architecture: signal " + n + " : std_logic;  (variables are assigned with :=)");
                    }
                    out.add(sg);
                }
                case If i -> { for (List<Seq> b : i.branches()) targets(b, out); if (i.elseBranch() != null) targets(i.elseBranch(), out); }
                case Case c -> { for (List<Seq> b : c.branches()) targets(b, out); }
                case For f -> targets(f.body(), out);
                default -> { }
            }
        }
        return out;
    }

    private void readsOf(List<Seq> body, Set<String> out, Proc pr) {
        for (Seq s : body) {
            switch (s) {
                case SigAssign a -> { readsExpr(a.value(), out); readsIndex(a.target(), out); }
                case VarAssign a -> { readsExpr(a.value(), out); readsIndex(a.target(), out); }
                case If i -> {
                    for (Expr c : i.conditions()) readsExpr(c, out);
                    for (List<Seq> b : i.branches()) readsOf(b, out, pr);
                    if (i.elseBranch() != null) readsOf(i.elseBranch(), out, pr);
                }
                case Case c -> { readsExpr(c.selector(), out); for (List<Seq> b : c.branches()) readsOf(b, out, pr); }
                case For f -> readsOf(f.body(), out, pr);
                default -> { }
            }
        }
        if (pr != null) for (String r : out) {
            Signal sg = signals.get(r);
            if (sg != null && sg.mode.equals("out"))
                throw new VhdlException(firstReadLine(body, r), 1, "Output port '" + r + "' cannot be read inside the architecture (VHDL-93).",
                        "Keep the value in an internal signal and assign the port from it, or declare the port as 'buffer'.");
        }
    }

    private int firstReadLine(List<Seq> body, String name) {
        for (Seq s : body) {
            Set<String> r = new LinkedHashSet<>();
            readsOf(List.of(s), r, null);
            if (r.contains(name)) return switch (s) {
                case SigAssign a -> a.pos().line();
                case VarAssign a -> a.pos().line();
                case If i -> i.pos().line();
                case Case c -> c.pos().line();
                case For f -> f.pos().line();
                case Null x -> x.pos().line();
            };
        }
        return 1;
    }

    private void readsIndex(Expr target, Set<String> out) {
        if (target instanceof Call c) for (Expr a : c.args()) readsExpr(a, out);
    }

    private void readsExpr(Expr e, Set<String> out) {
        switch (e) {
            case Name n -> out.add(n.id());
            case Call c -> {
                if (signals.containsKey(c.id())) out.add(c.id());
                for (Expr a : c.args()) readsExpr(a, out);
            }
            case Attr a -> out.add(a.id());
            case Unary u -> readsExpr(u.e(), out);
            case Binary b -> { readsExpr(b.a(), out); readsExpr(b.b(), out); }
            case Others o -> readsExpr(o.value(), out);
            case Paren p -> readsExpr(p.e(), out);
            default -> { }
        }
    }

    // ================================================================== simulation kernel

    private void initialise() {
        for (Proc p : procs) run(p);                                // every process runs once at time 0
        settle();
    }

    public void addListener(Listener l) { listeners.add(l); }

    /** Current simulation time (for waveform time stamps), set by the caller. */
    public void setTime(long timeNs) { now = timeNs; }
    public long time() { return now; }

    /** Drive an input port (or any signal, e.g. from a testbench) and let the design settle. */
    public void drive(String name, Value v) {
        Signal s = signals.get(name.toLowerCase(Locale.ROOT));
        if (s == null) throw new IllegalArgumentException("No port or signal '" + name + "' in " + entityName + ".");
        s.pending = convert(v, s.type, new Pos(0, 0), name);
        settle();
    }

    public void driveBit(String name, boolean high) { drive(name, new Value.Bit(Logic.fromBool(high))); }

    /** One bit of a vector port. */
    public void driveBit(String name, int index, byte v) {
        Signal s = signals.get(name.toLowerCase(Locale.ROOT));
        if (s == null || !(s.type instanceof VType.Vec vt)) throw new IllegalArgumentException(name + " is not a vector");
        Value.Vec cur = (Value.Vec) (s.pending != null ? s.pending : s.value);
        byte[] b = cur.bits().clone();
        b[vt.pos(index)] = v;
        s.pending = new Value.Vec(vt, b);
        settle();
    }

    /** Apply scheduled updates and run woken processes until nothing changes (one delta per round). */
    public int settle() {
        int rounds = 0;
        while (true) {
            List<Signal> changed = new ArrayList<>();
            for (Signal s : signals.values()) {
                if (s.pending == null) continue;
                Value nv = s.pending;
                s.pending = null;
                if (!nv.equals(s.value)) {
                    s.last = s.value;
                    s.value = nv;
                    s.event = true;
                    changed.add(s);
                }
            }
            if (changed.isEmpty()) return rounds;
            for (Signal s : changed) for (Listener l : listeners) l.changed(s.name, now, s.value);
            if (++rounds > 1000) throw new VhdlException(1, 1, "The design does not settle after 1000 delta cycles (combinational loop?).",
                    "A signal feeds back into itself without a clock edge, e.g. x <= not x; outside a clocked process.");
            deltas++;
            for (Proc p : procs) {
                for (Signal s : changed) if (p.sensitivity.contains(s)) { run(p); break; }
            }
            for (Signal s : changed) s.event = false;
        }
    }

    private void run(Proc p) {
        current = p;
        try {
            exec(p.body);
        } finally {
            current = null;
        }
    }

    // ================================================================== sequential execution

    private void exec(List<Seq> body) {
        for (Seq s : body) {
            switch (s) {
                case SigAssign a -> assignSignal(a.target(), a.value(), a.pos());
                case VarAssign a -> assignVariable(a.target(), a.value(), a.pos());
                case If i -> {
                    boolean done = false;
                    for (int k = 0; k < i.conditions().size() && !done; k++) {
                        if (truth(eval(i.conditions().get(k), VType.BOOLEAN), i.conditions().get(k).pos())) { exec(i.branches().get(k)); done = true; }
                    }
                    if (!done && i.elseBranch() != null) exec(i.elseBranch());
                }
                case Case c -> {
                    Value sel = eval(c.selector(), null);
                    int chosen = -1;
                    for (int k = 0; k < c.choices().size() && chosen < 0; k++) {
                        List<Expr> ch = c.choices().get(k);
                        if (ch == null) { chosen = k; break; }
                        for (Expr e : ch) if (equal(sel, eval(e, sel.type()))) { chosen = k; break; }
                    }
                    if (chosen < 0) {
                        if (sel instanceof Value.Enum || sel instanceof Value.Bool) {
                            throw new VhdlException(c.pos().line(), c.pos().col(), "case: no choice for " + sel.text() + ".", "Cover every value or add 'when others =>'.");
                        }
                    } else exec(c.branches().get(chosen));
                }
                case For f -> {
                    long a = constIntRuntime(f.from()), b = constIntRuntime(f.to());
                    if (f.downto()) for (long i = a; i >= b; i--) { loopVars.put(f.var(), i); exec(f.body()); }
                    else for (long i = a; i <= b; i++) { loopVars.put(f.var(), i); exec(f.body()); }
                    loopVars.remove(f.var());
                }
                case Null n -> { }
            }
        }
    }

    private long constIntRuntime(Expr e) {
        Value v = eval(e, VType.INTEGER);
        if (v instanceof Value.Int i) return i.v();
        throw new VhdlException(e.pos().line(), e.pos().col(), "Loop bounds must be integers.", "");
    }

    private void assignSignal(Expr target, Expr valueExpr, Pos ps) {
        String n = target instanceof Name nm ? nm.id() : ((Call) target).id();
        Signal s = signals.get(n);
        if (target instanceof Name) {
            s.pending = convert(eval(valueExpr, s.type), s.type, ps, n);
            return;
        }
        Call c = (Call) target;
        if (!(s.type instanceof VType.Vec vt)) throw new VhdlException(ps.line(), ps.col(), "'" + n + "' is not a vector and cannot be indexed.", "");
        Value.Vec base = (Value.Vec) (s.pending != null ? s.pending : s.value);
        s.pending = new Value.Vec(vt, writeElement(base, c, valueExpr, ps));
    }

    private byte[] writeElement(Value.Vec base, Call c, Expr valueExpr, Pos ps) {
        VType.Vec vt = base.type();
        byte[] b = base.bits().clone();
        Expr arg = c.args().get(0);
        if (arg instanceof Binary r && (r.op().equals("downto") || r.op().equals("to"))) {
            long hi = constIntRuntime(r.a()), lo = constIntRuntime(r.b());
            VType.Vec st = new VType.Vec(vt.kind(), (int) hi, (int) lo, r.op().equals("downto"));
            Value.Vec v = (Value.Vec) convert(eval(valueExpr, st), st, ps, c.id() + "(" + hi + " " + r.op() + " " + lo + ")");
            for (int i = 0; i < st.length(); i++) {
                int p = vt.pos(st.indexAt(i));
                if (p < 0) throw new VhdlException(ps.line(), ps.col(), "Slice " + hi + " " + r.op() + " " + lo + " is outside " + vt.name() + ".", "");
                b[p] = v.bits()[i];
            }
            return b;
        }
        long idx = constIntRuntime(arg);
        int p = vt.pos(idx);
        if (p < 0) throw new VhdlException(ps.line(), ps.col(), "Index " + idx + " is outside " + c.id() + " (" + vt.name() + ").", "");
        b[p] = ((Value.Bit) convert(eval(valueExpr, VType.STD_LOGIC), VType.STD_LOGIC, ps, c.id() + "(" + idx + ")")).v();
        return b;
    }

    private void assignVariable(Expr target, Expr valueExpr, Pos ps) {
        String n = target instanceof Name nm ? nm.id() : target instanceof Call c ? c.id() : "?";
        if (current == null || !current.varTypes.containsKey(n)) {
            if (signals.containsKey(n)) throw new VhdlException(ps.line(), ps.col(), "'" + n + "' is a signal: assign it with <=, not :=.", "");
            throw new VhdlException(ps.line(), ps.col(), "'" + n + "' is not a variable of this process.", "Declare it before 'begin': variable " + n + " : integer;");
        }
        VType ty = current.varTypes.get(n);
        if (target instanceof Call c) {
            current.vars.put(n, new Value.Vec((VType.Vec) ty, writeElement((Value.Vec) current.vars.get(n), c, valueExpr, ps)));
            return;
        }
        current.vars.put(n, convert(eval(valueExpr, ty), ty, ps, n));
    }

    private static boolean truth(Value v, Pos ps) {
        if (v instanceof Value.Bool b) return b.v();
        throw new VhdlException(ps.line(), ps.col(), "A condition must be boolean, but this is " + v.type().name() + ".",
                v instanceof Value.Bit ? "Compare it: if en = '1' then" : "");
    }

    /** Check/convert a value for a target of type t (integer range, vector width, strict VHDL typing). */
    private Value convert(Value v, VType t, Pos ps, String what) {
        switch (t) {
            case VType.StdLogic s -> { if (v instanceof Value.Bit) return v; }
            case VType.Bool b -> { if (v instanceof Value.Bool) return v; }
            case VType.Enum e -> { if (v instanceof Value.Enum en && en.type().equals(e)) return v; }
            case VType.Int it -> {
                if (v instanceof Value.Int i) {
                    if (i.v() < it.low() || i.v() > it.high())
                        throw new VhdlException(ps.line(), ps.col(), what + " = " + i.v() + " is outside its range " + it.low() + " to " + it.high() + ".", "");
                    return new Value.Int(it, i.v());
                }
            }
            case VType.Vec vt -> {
                if (v instanceof Value.Vec vv) {
                    if (vv.bits().length != vt.length())
                        throw new VhdlException(ps.line(), ps.col(), "Width mismatch: " + what + " is " + vt.length() + " bits but the value is " + vv.bits().length + " bits.",
                                "Make both sides the same width (resize(), a slice, or a literal with " + vt.length() + " digits).");
                    if (vv.type().kind() != vt.kind() && !untyped.containsKey(vv))
                        throw new VhdlException(ps.line(), ps.col(), "Type mismatch: " + what + " is " + kindName(vt.kind()) + " but the value is " + kindName(vv.type().kind()) + ".",
                                "Convert it: " + (vt.kind() == VType.VecKind.SLV ? "std_logic_vector(…)" : kindName(vt.kind()) + "(…)") + ".");
                    return new Value.Vec(vt, vv.bits());
                }
            }
        }
        throw new VhdlException(ps.line(), ps.col(), "Type mismatch: " + what + " is " + t.name() + " but the value is " + v.type().name() + ".",
                t instanceof VType.Vec && v instanceof Value.Int ? "Convert the integer: to_unsigned(value, width)." : "");
    }

    private static String kindName(VType.VecKind k) {
        return switch (k) { case SLV -> "std_logic_vector"; case UNSIGNED -> "unsigned"; case SIGNED -> "signed"; };
    }

    /** Vectors made from literals/aggregates adapt to the target's kind (VHDL overload resolution). */
    private final Map<Value, Boolean> untyped = new java.util.IdentityHashMap<>();

    private Value.Vec literalVec(VType.Vec t, byte[] bits) {
        Value.Vec v = new Value.Vec(t, bits);
        untyped.put(v, true);
        if (untyped.size() > 10_000) untyped.clear();
        return v;
    }

    // ================================================================== expressions

    private VhdlException err(Expr e, String msg, String hint) { return new VhdlException(e.pos().line(), e.pos().col(), msg, hint); }

    private Value eval(Expr e, VType expected) {
        switch (e) {
            case Paren p -> { return eval(p.e(), expected); }
            case CharLit c -> {
                try { return new Value.Bit(Logic.of(c.c())); }
                catch (IllegalArgumentException x) { throw err(e, x.getMessage(), ""); }
            }
            case StrLit s -> {
                byte[] b = new byte[s.bits().length()];
                try { for (int i = 0; i < b.length; i++) b[i] = Logic.of(s.bits().charAt(i)); }
                catch (IllegalArgumentException x) { throw err(e, x.getMessage(), ""); }
                VType.Vec t = expected instanceof VType.Vec v && v.length() == b.length ? v
                        : new VType.Vec(expected instanceof VType.Vec v ? v.kind() : VType.VecKind.SLV, b.length - 1, 0, true);
                return literalVec(t, b);
            }
            case NumLit n -> { return new Value.Int(VType.INTEGER, n.v()); }
            case Others o -> {
                if (!(expected instanceof VType.Vec vt)) throw err(e, "(others => …) needs a vector target.", "");
                Value el = eval(o.value(), VType.STD_LOGIC);
                if (!(el instanceof Value.Bit bit)) throw err(e, "(others => …) needs a std_logic value such as '0'.", "");
                byte[] b = new byte[vt.length()];
                Arrays.fill(b, bit.v());
                return literalVec(vt, b);
            }
            case Name n -> { return name(n); }
            case Attr a -> { return attribute(a); }
            case Call c -> { return call(c, expected); }
            case Unary u -> { return unary(u, expected); }
            case Binary b -> { return binary(b, expected); }
        }
    }

    private Value name(Name n) {
        String id = n.id();
        if (loopVars.containsKey(id)) return new Value.Int(VType.INTEGER, loopVars.get(id));
        if (current != null && current.vars.containsKey(id)) return current.vars.get(id);
        Signal s = signals.get(id);
        if (s != null) return s.value;
        Value c = constants.get(id);
        if (c != null) return c;
        VType.Enum e = enumLiterals.get(id);
        if (e != null) return new Value.Enum(e, e.indexOf(id));
        if (id.equals("true") || id.equals("false")) return new Value.Bool(id.equals("true"));
        throw err(n, "'" + id + "' is not declared.", "Declare it as a signal (architecture), a variable (process) or a constant.");
    }

    private Value attribute(Attr a) {
        Signal s = signals.get(a.id());
        VType t = s != null ? s.type : current != null && current.varTypes.containsKey(a.id()) ? current.varTypes.get(a.id()) : null;
        if (t == null) throw err(a, "'" + a.id() + "' is not a signal.", "");
        switch (a.attribute()) {
            case "event" -> {
                if (s == null) throw err(a, "'event applies to signals only.", "");
                return new Value.Bool(s.event);
            }
            case "last_value" -> { if (s != null) return s.last; }
            case "length" -> { if (t instanceof VType.Vec v) return new Value.Int(VType.INTEGER, v.length()); }
            case "high" -> { if (t instanceof VType.Vec v) return new Value.Int(VType.INTEGER, Math.max(v.left(), v.right())); }
            case "low" -> { if (t instanceof VType.Vec v) return new Value.Int(VType.INTEGER, Math.min(v.left(), v.right())); }
            case "left" -> { if (t instanceof VType.Vec v) return new Value.Int(VType.INTEGER, v.left()); }
            case "right" -> { if (t instanceof VType.Vec v) return new Value.Int(VType.INTEGER, v.right()); }
            default -> { }
        }
        throw err(a, "Attribute '" + a.attribute() + " is not supported here.", "Supported: 'event, 'last_value, 'length, 'high, 'low, 'left, 'right.");
    }

    private Value call(Call c, VType expected) {
        String f = c.id();
        List<Expr> args = c.args();
        switch (f) {
            case "rising_edge", "falling_edge" -> {
                if (args.size() != 1 || !(args.get(0) instanceof Name n) || !signals.containsKey(n.id())) throw err(c, f + "() takes one signal, e.g. " + f + "(clk).", "");
                Signal s = signals.get(n.id());
                if (!(s.value instanceof Value.Bit now) || !(s.last instanceof Value.Bit was)) throw err(c, f + "() needs a std_logic signal.", "");
                boolean r = f.equals("rising_edge") ? s.event && Logic.isOne(now.v()) && Logic.isZero(was.v()) : s.event && Logic.isZero(now.v()) && Logic.isOne(was.v());
                return new Value.Bool(r);
            }
            case "std_logic_vector", "unsigned", "signed" -> {
                if (signals.containsKey(f)) break;
                need(c, 1);
                VType.VecKind k = f.equals("unsigned") ? VType.VecKind.UNSIGNED : f.equals("signed") ? VType.VecKind.SIGNED : VType.VecKind.SLV;
                VType want = expected instanceof VType.Vec ev ? ev.withKind(VType.VecKind.SLV) : null;
                Value v = eval(args.get(0), want);
                if (!(v instanceof Value.Vec vv)) throw err(c, f + "() converts a vector; use to_unsigned(i, width) for integers.", "");
                return new Value.Vec(vv.type().withKind(k), vv.bits());
            }
            case "to_unsigned", "to_signed" -> {
                need(c, 2);
                long v = intArg(args.get(0)), w = intArg(args.get(1));
                VType.Vec t = new VType.Vec(f.equals("to_unsigned") ? VType.VecKind.UNSIGNED : VType.VecKind.SIGNED, (int) w - 1, 0, true);
                if (f.equals("to_unsigned") && (v < 0 || (w < 63 && v >= (1L << w))))
                    warnings.add("line " + c.pos().line() + ": to_unsigned(" + v + ", " + w + ") does not fit — the value is truncated.");
                return Value.Vec.of(t, BigInteger.valueOf(v));
            }
            case "to_integer", "conv_integer" -> {
                need(c, 1);
                Value v = eval(args.get(0), null);
                if (!(v instanceof Value.Vec vv) || !vv.type().numeric()) throw err(c, "to_integer() takes an unsigned or signed value.", "Convert first: to_integer(unsigned(slv)).");
                if (!vv.known()) { warnings.add("line " + c.pos().line() + ": to_integer() of a value with 'U'/'X' bits gives 0."); return new Value.Int(VType.INTEGER, 0); }
                return new Value.Int(VType.INTEGER, vv.number().longValue());
            }
            case "resize" -> {
                need(c, 2);
                Value v = eval(args.get(0), null);
                long w = intArg(args.get(1));
                if (!(v instanceof Value.Vec vv) || !vv.type().numeric()) throw err(c, "resize() takes an unsigned or signed value.", "");
                return Value.Vec.of(vv.type().withLength((int) w), vv.number());
            }
            case "shift_left", "shift_right" -> {
                need(c, 2);
                Value v = eval(args.get(0), null);
                long n = intArg(args.get(1));
                if (!(v instanceof Value.Vec vv) || !vv.type().numeric()) throw err(c, f + "() takes an unsigned or signed value.", "");
                BigInteger x = vv.number();
                x = f.equals("shift_left") ? x.shiftLeft((int) n) : x.shiftRight((int) n);
                return Value.Vec.of(vv.type(), x);
            }
            default -> { }
        }
        // indexed name or slice
        Value base;
        if (current != null && current.vars.containsKey(f)) base = current.vars.get(f);
        else if (signals.containsKey(f)) base = signals.get(f).value;
        else if (constants.containsKey(f)) base = constants.get(f);
        else throw err(c, "'" + f + "' is not a signal, variable or supported function.",
                    "Supported functions: rising_edge, falling_edge, std_logic_vector, unsigned, signed, to_unsigned, to_signed, to_integer, resize, shift_left, shift_right.");
        if (!(base instanceof Value.Vec vv)) throw err(c, "'" + f + "' is not a vector and cannot be indexed.", "");
        VType.Vec vt = vv.type();
        need(c, 1);
        Expr a = args.get(0);
        if (a instanceof Binary r && (r.op().equals("downto") || r.op().equals("to"))) {
            long hi = intArg(r.a()), lo = intArg(r.b());
            VType.Vec st = new VType.Vec(vt.kind(), (int) hi, (int) lo, r.op().equals("downto"));
            byte[] b = new byte[st.length()];
            for (int i = 0; i < b.length; i++) {
                int p = vt.pos(st.indexAt(i));
                if (p < 0) throw err(c, "Slice " + hi + " " + r.op() + " " + lo + " is outside " + f + " (" + vt.name() + ").", "");
                b[i] = vv.bits()[p];
            }
            return new Value.Vec(st, b);
        }
        long idx = intArg(a);
        int p = vt.pos(idx);
        if (p < 0) throw err(c, "Index " + idx + " is outside " + f + " (" + vt.name() + ").", "");
        return new Value.Bit(vv.bits()[p]);
    }

    private void need(Call c, int n) {
        if (c.args().size() != n) throw err(c, c.id() + "() takes " + n + " argument(s).", "");
    }

    private long intArg(Expr e) {
        Value v = eval(e, VType.INTEGER);
        if (v instanceof Value.Int i) return i.v();
        throw err(e, "Expected an integer here.", "");
    }

    private Value unary(Unary u, VType expected) {
        Value v = eval(u.e(), expected);
        switch (u.op()) {
            case "not" -> {
                if (v instanceof Value.Bit b) return new Value.Bit(Logic.not(b.v()));
                if (v instanceof Value.Bool b) return new Value.Bool(!b.v());
                if (v instanceof Value.Vec vv) {
                    byte[] r = new byte[vv.bits().length];
                    for (int i = 0; i < r.length; i++) r[i] = Logic.not(vv.bits()[i]);
                    return keepUntyped(vv, new Value.Vec(vv.type(), r));
                }
            }
            case "-" -> {
                if (v instanceof Value.Int i) return new Value.Int(VType.INTEGER, -i.v());
                if (v instanceof Value.Vec vv && vv.type().kind() == VType.VecKind.SIGNED) return Value.Vec.of(vv.type(), vv.number().negate());
            }
            case "abs" -> {
                if (v instanceof Value.Int i) return new Value.Int(VType.INTEGER, Math.abs(i.v()));
            }
            default -> { }
        }
        throw err(u, "'" + u.op() + "' cannot be applied to " + v.type().name() + ".", "");
    }

    private Value keepUntyped(Value src, Value.Vec res) {
        if (untyped.containsKey(src)) untyped.put(res, true);
        return res;
    }

    private Value binary(Binary b, VType expected) {
        String op = b.op();
        switch (op) {
            case "and", "or", "xor", "nand", "nor", "xnor" -> {
                Value x = eval(b.a(), expected), y = eval(b.b(), x.type());
                if (x instanceof Value.Bool p && y instanceof Value.Bool q) {
                    boolean r = switch (op) { case "and" -> p.v() && q.v(); case "or" -> p.v() || q.v(); case "xor" -> p.v() ^ q.v();
                        case "nand" -> !(p.v() && q.v()); case "nor" -> !(p.v() || q.v()); default -> p.v() == q.v(); };
                    return new Value.Bool(r);
                }
                if (x instanceof Value.Bit p && y instanceof Value.Bit q) return new Value.Bit(logic(op, p.v(), q.v()));
                if (x instanceof Value.Vec p && y instanceof Value.Vec q) {
                    if (p.bits().length != q.bits().length) throw err(b, "'" + op + "' on vectors of different widths (" + p.bits().length + " and " + q.bits().length + ").", "");
                    byte[] r = new byte[p.bits().length];
                    for (int i = 0; i < r.length; i++) r[i] = logic(op, p.bits()[i], q.bits()[i]);
                    return new Value.Vec(p.type(), r);
                }
                throw err(b, "'" + op + "' needs two operands of the same type (" + x.type().name() + " and " + y.type().name() + ").",
                        x instanceof Value.Bool || y instanceof Value.Bool ? "Compare std_logic signals first: (a = '1') and (b = '1')." : "");
            }
            case "=", "/=", "<", "<=", ">", ">=" -> {
                Value x, y;
                if (b.a() instanceof StrLit || b.a() instanceof CharLit || b.a() instanceof Others) { y = eval(b.b(), null); x = eval(b.a(), y.type()); }
                else { x = eval(b.a(), null); y = eval(b.b(), x.type()); }
                int cmp = compare(x, y, b);
                boolean r = switch (op) { case "=" -> cmp == 0; case "/=" -> cmp != 0; case "<" -> cmp < 0; case "<=" -> cmp <= 0; case ">" -> cmp > 0; default -> cmp >= 0; };
                return new Value.Bool(r);
            }
            case "&" -> {
                Value x = eval(b.a(), null), y = eval(b.b(), null);
                byte[] xb = x instanceof Value.Vec v ? v.bits() : x instanceof Value.Bit bit ? new byte[]{bit.v()} : null;
                byte[] yb = y instanceof Value.Vec v ? v.bits() : y instanceof Value.Bit bit ? new byte[]{bit.v()} : null;
                if (xb == null || yb == null) throw err(b, "'&' joins std_logic values and vectors.", "");
                byte[] r = new byte[xb.length + yb.length];
                System.arraycopy(xb, 0, r, 0, xb.length);
                System.arraycopy(yb, 0, r, xb.length, yb.length);
                VType.VecKind k = x instanceof Value.Vec v ? v.type().kind() : y instanceof Value.Vec v ? v.type().kind() : VType.VecKind.SLV;
                return new Value.Vec(new VType.Vec(k, r.length - 1, 0, true), r);
            }
            case "+", "-", "*", "/", "mod", "rem", "**" -> { return arithmetic(b, expected); }
            case "sll", "srl" -> {
                Value x = eval(b.a(), expected);
                long n = intArg(b.b());
                if (!(x instanceof Value.Vec v)) throw err(b, op + " shifts a vector.", "");
                byte[] r = new byte[v.bits().length];
                Arrays.fill(r, Logic.L0);
                for (int i = 0; i < r.length; i++) {
                    int src = op.equals("sll") ? i + (int) n : i - (int) n;
                    if (src >= 0 && src < r.length) r[i] = v.bits()[src];
                }
                return new Value.Vec(v.type(), r);
            }
            case "downto", "to" -> throw err(b, "A range is only allowed in a slice, e.g. v(3 downto 0).", "");
            default -> throw err(b, "Operator '" + op + "' is not supported.", "");
        }
    }

    private static byte logic(String op, byte a, byte b) {
        return switch (op) {
            case "and" -> Logic.and(a, b);
            case "or" -> Logic.or(a, b);
            case "xor" -> Logic.xor(a, b);
            case "nand" -> Logic.not(Logic.and(a, b));
            case "nor" -> Logic.not(Logic.or(a, b));
            default -> Logic.not(Logic.xor(a, b));
        };
    }

    private Value arithmetic(Binary b, VType expected) {
        String op = b.op();
        Value x = eval(b.a(), expected instanceof VType.Vec ? expected : null);
        Value y = eval(b.b(), x instanceof Value.Vec ? x.type() : null);
        if (x instanceof Value.Int i && y instanceof Value.Int j) {
            long r = switch (op) {
                case "+" -> i.v() + j.v();
                case "-" -> i.v() - j.v();
                case "*" -> i.v() * j.v();
                case "/" -> { if (j.v() == 0) throw err(b, "Division by zero.", ""); yield i.v() / j.v(); }
                case "mod" -> { if (j.v() == 0) throw err(b, "mod by zero.", ""); yield Math.floorMod(i.v(), j.v()); }
                case "rem" -> { if (j.v() == 0) throw err(b, "rem by zero.", ""); yield i.v() % j.v(); }
                default -> (long) Math.pow(i.v(), j.v());
            };
            return new Value.Int(VType.INTEGER, r);
        }
        Value.Vec vx = x instanceof Value.Vec v ? v : null, vy = y instanceof Value.Vec v ? v : null;
        if ((vx != null && !vx.type().numeric() && !untyped.containsKey(vx)) || (vy != null && !vy.type().numeric() && !untyped.containsKey(vy)))
            throw err(b, "'" + op + "' is not defined for std_logic_vector.", "Use numeric_std: convert with unsigned(…), compute, then std_logic_vector(…).");
        if (vx == null && vy == null) throw err(b, "'" + op + "' needs numbers.", "");
        VType.Vec rt;
        if (vx != null && vy != null) {
            int w = op.equals("*") ? vx.bits().length + vy.bits().length : Math.max(vx.bits().length, vy.bits().length);
            rt = vx.type().withLength(w);
            if (!vx.type().numeric()) rt = vy.type().withLength(w);
        } else rt = (vx != null ? vx : vy).type();
        if ((vx != null && !vx.known()) || (vy != null && !vy.known())) return Value.Vec.filled(rt, Logic.X);   // 'U'/'X' operands → all X
        BigInteger a = vx != null ? vx.number() : BigInteger.valueOf(((Value.Int) x).v());
        BigInteger c = vy != null ? vy.number() : BigInteger.valueOf(((Value.Int) y).v());
        BigInteger r = switch (op) {
            case "+" -> a.add(c);
            case "-" -> a.subtract(c);
            case "*" -> a.multiply(c);
            case "/" -> { if (c.signum() == 0) throw err(b, "Division by zero.", ""); yield a.divide(c); }
            case "mod" -> a.mod(c.abs());
            case "rem" -> a.remainder(c);
            default -> throw err(b, "'**' is only supported on integers.", "");
        };
        return Value.Vec.of(rt, r);                                  // wraps modulo 2^width, like numeric_std
    }

    private int compare(Value x, Value y, Binary at) {
        if (x instanceof Value.Bit p && y instanceof Value.Bit q) return Integer.compare(p.v(), q.v());
        if (x instanceof Value.Bool p && y instanceof Value.Bool q) return Boolean.compare(p.v(), q.v());
        if (x instanceof Value.Int p && y instanceof Value.Int q) return Long.compare(p.v(), q.v());
        if (x instanceof Value.Enum p && y instanceof Value.Enum q && p.type().equals(q.type())) return Integer.compare(p.index(), q.index());
        if (x instanceof Value.Vec p && y instanceof Value.Int q && p.type().numeric()) return p.known() ? p.number().compareTo(BigInteger.valueOf(q.v())) : -1;
        if (x instanceof Value.Int p && y instanceof Value.Vec q && q.type().numeric()) return q.known() ? BigInteger.valueOf(p.v()).compareTo(q.number()) : 1;
        if (x instanceof Value.Vec p && y instanceof Value.Vec q) {
            boolean numeric = (p.type().numeric() || untyped.containsKey(p)) && (q.type().numeric() || untyped.containsKey(q)) && (p.type().numeric() || q.type().numeric());
            if (numeric) {
                if (!p.known() || !q.known()) return Arrays.equals(p.bits(), q.bits()) ? 0 : -1;
                return p.number().compareTo(q.number());
            }
            if (p.bits().length != q.bits().length) {
                warnings.add("line " + at.pos().line() + ": comparing vectors of different widths (" + p.bits().length + " and " + q.bits().length + ") is always false.");
                return -1;
            }
            return Arrays.compare(p.bits(), q.bits());
        }
        throw err(at, "Cannot compare " + x.type().name() + " with " + y.type().name() + ".",
                x instanceof Value.Bit || y instanceof Value.Bit ? "std_logic literals use single quotes: '1'." : "");
    }

    private boolean equal(Value a, Value b) {
        try {
            return compare(a, b, new Binary("=", new NumLit(0, new Pos(0, 0)), new NumLit(0, new Pos(0, 0)), new Pos(0, 0))) == 0;
        } catch (VhdlException e) {
            return false;
        }
    }

    // ================================================================== inspection

    public String entity() { return entityName; }
    public String architecture() { return archName; }
    public List<PortInfo> ports() { return ports; }
    public Map<String, Signal> signals() { return signals; }
    public long deltaCycles() { return deltas; }

    public Value value(String name) {
        Signal s = signals.get(name.toLowerCase(Locale.ROOT));
        if (s == null) throw new IllegalArgumentException("No signal '" + name + "'.");
        return s.value;
    }

    /** Value as text: "1", "0101", or the enumeration literal. */
    public String text(String name) { return value(name).text(); }

    public List<String> drainWarnings() {
        List<String> w = List.copyOf(warnings);
        warnings.clear();
        return w;
    }
}
