package com.embedlab.clang.interp;

import com.embedlab.clang.Program;
import com.embedlab.clang.ast.Ast.*;
import com.embedlab.clang.ast.CType;
import com.embedlab.clang.rt.Builtin;
import com.embedlab.clang.rt.Runtime;
import com.embedlab.clang.rt.Val;
import com.embedlab.mcu.Bus;
import com.embedlab.mcu.Irq;
import com.embedlab.mcu.McuCore;
import com.embedlab.mcu.RegisterDef;

import java.nio.charset.StandardCharsets;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;

/**
 * Tree-walking interpreter for the Embedded-C subset. All variables live in the board's simulated SRAM (globals in SRAM, locals
 * on a stack that grows down from the top of SRAM), so pointers, arrays and memory-mapped registers share one
 * code path. Execution time is charged in cycles according to {@link CostModel}.
 */
public final class Interpreter implements Runtime {

    /** Called before each statement; may service interrupts, pause for debugging or yield to the simulator. */
    public interface Hooks {
        void statement(Interpreter in, String file, int line);
        /** Idle time passes (delay): the hook decides how far the CPU may sleep before yielding. */
        long idleLimit(Interpreter in);
        void yieldNow(Interpreter in);
    }

    public static final class Frame {
        public final Function function;
        public final long fp;
        public volatile String file;
        public volatile int line;
        Frame(Function f, long fp) { this.function = f; this.fp = fp; this.file = f.file; this.line = f.line; }
    }

    private enum Flow { NORMAL, BREAK, CONTINUE, RETURN }

    private final Program prog;
    private final McuCore mcu;
    private final CostModel costs;
    private final Hooks hooks;
    private final Map<Class<?>, Object> states = new HashMap<>();
    private final Deque<Frame> frames = new ArrayDeque<>();
    private final Set<String> warnedOnce = new LinkedHashSet<>();
    private final List<String> warnings = new ArrayList<>();
    private long sp, fp;
    private final long stackFloor;
    private long minSp;
    private long pending;          // cycles not yet applied to the MCU
    private long retI;
    private double retF;
    private long statements;
    private List<String> trace;    // register writes made during the current builtin call
    /** "file:line" → (HAL call name → register writes it made the last time it ran). */
    private final Map<String, Map<String, List<String>>> halTraces = new HashMap<>();
    private int isrDepth;
    private String file;
    private int line;

    @SuppressWarnings("unchecked")
    public Interpreter(Program prog, McuCore mcu, Hooks hooks) {
        this.prog = prog;
        this.mcu = mcu;
        this.costs = prog.target().costs();
        this.hooks = hooks;
        this.sp = mcu.memory().sramEnd();
        this.minSp = sp;
        this.stackFloor = prog.globalsEnd() + 256;
        mcu.loadFlash(mcu.memory().flashBase(), prog.flash());
    }


    // ------------------------------------------------------------------ public state

    public Program program() { return prog; }
    public long statementsExecuted() { return statements; }
    /** Bytes of stack used at the deepest point so far. */
    public long maxStackBytes() { return mcu.memory().sramEnd() - minSp; }
    public CostModel costs() { return costs; }
    public List<Frame> callStack() { return List.copyOf(frames); }
    public String currentFile() { return file; }
    public int currentLine() { return line; }
    public int depth() { return frames.size(); }
    public boolean inIsr() { return isrDepth > 0; }
    public Map<String, Map<String, List<String>>> halTraces() { return halTraces; }

    public List<String> drainWarnings() {
        List<String> w = List.copyOf(warnings);
        warnings.clear();
        return w;
    }

    /** Address of a variable in a frame (or its global address). */
    public long addressOf(Var v, Frame f) { return v.global ? v.address : f.fp + v.offset; }

    // ------------------------------------------------------------------ Runtime (for builtins)

    @Override public McuCore mcu() { return mcu; }

    @Override @SuppressWarnings("unchecked")
    public <T> T state(Class<T> type) {
        return (T) states.computeIfAbsent(type, k -> {
            try {
                return k.getDeclaredConstructor().newInstance();
            } catch (ReflectiveOperationException e) {
                throw new IllegalStateException(e);
            }
        });
    }

    private String self;

    @Override public String self() { return self; }

    @Override public void work(long cycles) { pending += cycles; }

    private volatile long idleUntil = -1;

    /** Cycle until which the CPU only waits (delay(), empty loop()), or -1 while it executes code. */
    public long idleUntil() { return idleUntil; }

    @Override public void idle(long cycles) {
        sync();
        long end = mcu.cycles() + cycles;
        long outer = idleUntil;
        idleUntil = end;
        try {
            idleLoop(end);
        } finally {
            idleUntil = outer;
        }
    }

    private void idleLoop(long end) {
        while (mcu.cycles() < end) {
            serviceInterrupts();
            long cap = hooks.idleLimit(this);
            if (cap <= mcu.cycles()) { hooks.yieldNow(this); continue; }     // the circuit must catch up first
            long lim = Math.min(end, cap);
            long next = mcu.nextPeripheralEventCycle();
            if (next > mcu.cycles()) lim = Math.min(lim, next);
            mcu.advanceTo(Math.max(lim, mcu.cycles() + 1));
            hooks.yieldNow(this);
        }
    }

    @Override public void call(Function f) { callFunction(f, new long[0], new double[0]); }

    /** The guard band above the globals holds the library scratch buffer. */
    @Override public long scratch() { return prog.globalsEnd() + 64; }

    /** Calls f with byte[] arguments copied onto the stack (passed as pointers) and Number arguments as integers. */
    @Override public void callWith(Function f, Object... args) {
        long saved = sp;
        long[] ints = new long[args.length];
        try {
            for (int i = 0; i < args.length; i++) {
                if (args[i] instanceof byte[] b) {
                    sp -= (b.length + 4) & ~3L;
                    if (sp - f.frameSize - 8 < stackFloor) throw fault("Stack overflow while passing a message to " + f.name + "().", "");
                    for (int j = 0; j < b.length; j++) mcu.write(sp + j, 1, b[j] & 0xFF);
                    ints[i] = sp;
                } else ints[i] = ((Number) args[i]).longValue();
            }
            callFunction(f, ints, new double[args.length]);
        } finally {
            sp = saved;
        }
    }

    @Override public String readString(long address) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < 4096; i++) {
            int c = (int) busRead(address + i, 1);
            if (c == 0) break;
            sb.append((char) c);
        }
        return sb.toString();
    }

    @Override public long load(long address, int size) { return busRead(address, size); }

    @Override public void store(long address, int size, long value) { busWrite(address, size, value); }

    @Override public void warn(String message) {
        if (warnedOnce.add(message)) warnings.add(message);
    }


    /** Flush pending cycles to the MCU so peripherals see the right time. */
    private boolean syncing;

    /**
     * Apply the cycles of the statements executed so far. Peripheral events inside that span are processed one at a
     * time and the CPU yields to the circuit after each pin change, so fast buses (CAN, SPI) never sample stale
     * inputs while a statement's cost is being applied.
     */
    public void sync() {
        if (pending <= 0) return;
        long end = mcu.cycles() + pending;
        pending = 0;
        if (syncing) { mcu.advanceTo(end); return; }
        syncing = true;
        try {
            while (mcu.cycles() < end) {
                long cap = hooks.idleLimit(this);
                if (cap <= mcu.cycles()) { hooks.yieldNow(this); continue; }   // wait for the circuit
                long next = mcu.nextPeripheralEventCycle();
                long lim = Math.min(end, cap);                  // never process events past the time the circuit allows
                if (next > mcu.cycles()) lim = Math.min(lim, next);
                mcu.advanceTo(lim);
                if (mcu.cycles() < end) hooks.yieldNow(this);
            }
        } finally {
            syncing = false;
        }
    }

    // ------------------------------------------------------------------ program execution

    private volatile boolean mainReturned;

    /** True once main() has returned (the CPU then only waits for interrupts). */
    public boolean mainReturned() { return mainReturned; }

    /** Run the whole program: initialise globals and objects, then main() or setup()+loop() forever. */
    public void runProgram() {
        initGlobals();
        Function main = prog.main();
        if (main != null) {
            callFunction(main, new long[0], new double[0]);
            mainReturned = true;
            warn("main() returned. On a microcontroller there is nothing to return to, so the CPU now just waits for interrupts.");
            while (true) idle(1_000_000);
        }
        callFunction(prog.setup(), new long[0], new double[0]);
        Function loop = prog.loop();
        if (loop.body != null && loop.body.stmts.isEmpty()) {
            // void loop() {}: the CPU only waits for interrupts
            while (true) idle(mcu.clockHz());
        }
        while (true) {
            callFunction(loop, new long[0], new double[0]);
            pending += costs.loopOverhead();
            // an empty loop() has no statements, so check for interrupts and yield here
            checkpoint();
        }
    }

    /** Apply pending cycles, run due interrupts and give the simulator a chance to run. */
    public void checkpoint() {
        sync();
        serviceInterrupts();
        hooks.yieldNow(this);
    }

    private void initGlobals() {
        file = prog.mainFile();
        for (Var v : prog.globals()) {
            for (int i = 0; i < v.type.size(); i++) mcu.write(v.address + i, 1, 0);
        }
        for (Var v : prog.globals()) if (v.init != null) initialize(v.address, v.type, v.init);
        for (ObjectDecl o : prog.unit().objects) {
            Builtin ctor = prog.builtins().get(o.className(), "<init>");
            if (ctor == null) continue;
            self = o.name();
            Val[] args = new Val[o.args().size() + 1];
            args[0] = Val.ofObject(CType.VOID, o.name());
            for (int i = 0; i < o.args().size(); i++) {
                Expr a = o.args().get(i);
                boolean isObject = a instanceof Ident id && prog.unit().objects.stream().anyMatch(x -> x.name().equals(id.name));
                if (isObject) args[i + 1] = Val.ofObject(CType.VOID, ((Ident) a).name);
                else if (a instanceof StrLit) args[i + 1] = Val.ofInt(new CType.Ptr(CType.CHAR), evalI(a));
                else args[i + 1] = a.type != null && a.type.isFloat() ? Val.ofFloat(CType.DOUBLE, evalF(a)) : Val.ofInt(evalI(a));
            }
            ctor.impl().call(this, args);
            self = null;
        }
    }

    private void initialize(long addr, CType t, Expr init) {
        if (init instanceof InitList il) {
            if (t instanceof CType.Arr a) {
                for (int i = 0; i < il.items.size(); i++) initialize(addr + (long) i * a.elem.size(), a.elem, il.items.get(i));
            } else if (t instanceof CType.Struct st) {
                for (int i = 0; i < il.items.size(); i++) initialize(addr + st.fields.get(i).offset(), st.fields.get(i).type(), il.items.get(i));
            } else if (!il.items.isEmpty()) initialize(addr, t, il.items.get(0));
            return;
        }
        if (t instanceof CType.Arr a && init instanceof StrLit s) {
            byte[] b = s.value.getBytes(StandardCharsets.ISO_8859_1);
            for (int i = 0; i < a.length; i++) busWrite(addr + i, 1, i < b.length ? b[i] : 0);
            return;
        }
        if (t instanceof CType.Struct st) { copy(addr, evalAddr(init), st.size()); return; }
        if (t.isFloat()) storeF(addr, t, convF(init, t));
        else storeI(addr, t, convI(init, t));
        pending += costs.store();
    }

    /** Call a user function with already-converted arguments. */
    public void callFunction(Function f, long[] ints, double[] floats) {
        long newSp = sp - f.frameSize - 8;
        if (newSp < stackFloor)
            throw fault("Stack overflow: the stack ran into the global variables.",
                    "Recursion may be too deep, or local arrays too large. " + mcu.name() + " has " + mcu.memory().sramSize() / 1024 + " KB of SRAM for variables and stack.");
        long savedSp = sp, savedFp = fp;
        sp = newSp;
        fp = newSp;
        minSp = Math.min(minSp, sp);
        for (int i = 0; i < f.params.size(); i++) {
            Var p = f.params.get(i);
            long a = fp + p.offset;
            if (p.type.isFloat()) storeF(a, p.type, floats[i]);
            else storeI(a, p.type, ints[i]);
        }
        Frame fr = new Frame(f, fp);
        frames.push(fr);
        String savedFile = file;
        int savedLine = line;
        pending += costs.call() + f.params.size() * costs.perArg();
        try {
            exec(f.body);
        } finally {
            frames.pop();
            sp = savedSp;
            fp = savedFp;
            file = savedFile;
            line = savedLine;
            pending += costs.ret();
        }
    }

    // ------------------------------------------------------------------ interrupts

    /** Run any pending interrupt handlers that may preempt the current code. */
    public void serviceInterrupts() {
        Irq irq;
        int guard = 0;
        while ((irq = mcu.pendingInterrupt()) != null) {
            sync();
            mcu.enterInterrupt(irq);
            pending += mcu.irqEntryCycles();
            isrDepth++;
            long wasIdle = idleUntil;
            idleUntil = -1;                                   // the handler executes code: the CPU is not idle
            try {
                Function h = irq.handler() instanceof Function f ? f : irq.vector() != null ? prog.isrs().get(irq.vector()) : null;
                if (h == null && irq.vector() != null && prog.functions().get(irq.vector()) != null) {
                    h = prog.functions().get(irq.vector());
                    warn(h.name + "() runs as an IRQ handler but is not marked __attribute__((interrupt(\"IRQ\"))) — on a real ARM7 it would "
                            + "return with the wrong instruction and corrupt the interrupted code.");
                }
                if (h != null) {
                    long[] ints = new long[h.params.size()];
                    double[] floats = new double[h.params.size()];
                    if (ints.length > 0) { ints[0] = Math.max(0, irq.arg()); floats[0] = ints[0]; }
                    callFunction(h, ints, floats);
                } else if (!dispatchHal(irq)) {
                    warn("Interrupt " + irq.name() + " fired but no handler exists. EmbedLab switched it off so the program does not lock up.");
                    mcu.disableInterrupt(irq);
                }
            } finally {
                idleUntil = wasIdle;
                isrDepth--;
                pending += mcu.irqExitCycles();
                sync();
                mcu.exitInterrupt(irq);
            }
            if (++guard > 1000) { hooks.yieldNow(this); guard = 0; }
        }
    }

    private boolean dispatchHal(Irq irq) {
        InterruptDispatcher d = (InterruptDispatcher) states.get(InterruptDispatcher.class);
        return d != null && d.dispatch(this, irq);
    }

    /** Hook for interrupts handled by library code. */
    public interface InterruptDispatcher {
        boolean dispatch(Interpreter in, Irq irq);
    }

    public void registerDispatcher(InterruptDispatcher d) { states.put(InterruptDispatcher.class, d); }

    /** Executes GNU inline assembly on the target CPU (the ARM7 board installs one); returns the new output values. */
    public interface InlineAsmExecutor {
        long[] execute(Interpreter in, InlineAsm asm, long[] outputs, long[] inputs);
    }

    public void registerInlineAsm(InlineAsmExecutor e) { states.put(InlineAsmExecutor.class, e); }

    private Map<String, Long> functionAddresses;

    /** Code addresses of the program's functions (see {@link Program#functionAddresses()}). */
    public Map<String, Long> functionAddresses() {
        if (functionAddresses == null) functionAddresses = prog.functionAddresses();
        return functionAddresses;
    }

    /** Add CPU cycles (used by the inline-assembly executor). */
    public void addCycles(long c) { pending += c; }

    // ------------------------------------------------------------------ statements

    private void hook(Stmt s) {
        file = s.file;
        line = s.line;
        Frame f = frames.peek();
        if (f != null) { f.file = s.file; f.line = s.line; }
        statements++;
        hooks.statement(this, s.file, s.line);
    }

    private Flow exec(Stmt s) {
        switch (s) {
            case Block b -> {
                for (Stmt x : b.stmts) {
                    Flow fl = exec(x);
                    if (fl != Flow.NORMAL) return fl;
                }
                return Flow.NORMAL;
            }
            case ExprStmt es -> { hook(s); evalVoid(es.e); return Flow.NORMAL; }
            case DeclStmt d -> {
                hook(s);
                for (Var v : d.vars) if (!v.isStatic && v.init != null) initialize(fp + v.offset, v.type, v.init);
                return Flow.NORMAL;
            }
            case If i -> {
                hook(s);
                pending += costs.branch();
                if (truth(i.cond)) return exec(i.then);
                if (i.otherwise != null) return exec(i.otherwise);
                return Flow.NORMAL;
            }
            case While w -> {
                while (true) {
                    hook(s);
                    pending += costs.branch();
                    if (!truth(w.cond)) return Flow.NORMAL;
                    Flow fl = exec(w.body);
                    if (fl == Flow.BREAK) return Flow.NORMAL;
                    if (fl == Flow.RETURN) return fl;
                }
            }
            case DoWhile d -> {
                while (true) {
                    Flow fl = exec(d.body);
                    if (fl == Flow.BREAK) return Flow.NORMAL;
                    if (fl == Flow.RETURN) return fl;
                    hook(s);
                    pending += costs.branch();
                    if (!truth(d.cond)) return Flow.NORMAL;
                }
            }
            case For f -> {
                if (f.init != null) {
                    Flow fl = exec(f.init);
                    if (fl != Flow.NORMAL) return fl;
                }
                if (f.body instanceof Empty && fastForwardBusyLoop(f)) return Flow.NORMAL;
                while (true) {
                    hook(s);
                    pending += costs.branch();
                    if (f.cond != null && !truth(f.cond)) return Flow.NORMAL;
                    Flow fl = exec(f.body);
                    if (fl == Flow.BREAK) return Flow.NORMAL;
                    if (fl == Flow.RETURN) return fl;
                    if (f.step != null) evalVoid(f.step);
                }
            }
            case Switch sw -> {
                hook(s);
                long v = evalI(sw.expr);
                List<Stmt> body = sw.body.stmts;
                int start = -1, def = -1;
                for (int i = 0; i < body.size(); i++) {
                    if (body.get(i) instanceof Case c) {
                        if (c.value == null) def = i;
                        else if (c.value == v) { start = i; break; }
                    }
                }
                if (start < 0) start = def;
                pending += costs.branch() * 2L;
                if (start < 0) return Flow.NORMAL;
                for (int i = start; i < body.size(); i++) {
                    Flow fl = exec(body.get(i));
                    if (fl == Flow.BREAK) return Flow.NORMAL;
                    if (fl != Flow.NORMAL) return fl;
                }
                return Flow.NORMAL;
            }
            case Case c -> { return Flow.NORMAL; }
            case Break b -> { pending += costs.branch(); return Flow.BREAK; }
            case Continue c -> { pending += costs.branch(); return Flow.CONTINUE; }
            case Return r -> {
                hook(s);
                if (r.value != null) {
                    CType rt = frames.isEmpty() ? r.value.type : frames.peek().function.ret;
                    if (rt.isFloat()) retF = convF(r.value, rt);
                    else retI = convI(r.value, rt);
                }
                return Flow.RETURN;
            }
            case Empty e -> { return Flow.NORMAL; }
            case InlineAsm a -> {
                hook(s);
                InlineAsmExecutor ex = (InlineAsmExecutor) states.get(InlineAsmExecutor.class);
                if (ex == null) throw fault("Inline ARM assembly (" + a.template.trim() + ") runs only on the LPC2148 / ARM7TDMI board.",
                        "Move this code to an LPC2148 practical, or write it in C for this board.");
                long[] outs = new long[a.outputs.size()], ins = new long[a.inputs.size()];
                for (int k = 0; k < outs.length; k++) outs[k] = evalI(a.outputs.get(k).expr());
                for (int k = 0; k < ins.length; k++) ins[k] = evalI(a.inputs.get(k).expr());
                long[] res = ex.execute(this, a, outs, ins);
                for (int k = 0; k < outs.length; k++) {
                    Expr target = a.outputs.get(k).expr();
                    storeI(evalAddr(target), target.type, res[k]);
                }
                return Flow.NORMAL;
            }
        }
    }

    // ------------------------------------------------------------------ busy-wait loops

    private long busyLoopIterations;

    /** Iterations of empty counting loops that were fast-forwarded so far (shown with the timing assumptions). */
    public long busyLoopIterations() { return busyLoopIterations; }

    /**
     * {@code for (i = 0; i < n; i++);} spins without doing anything: instead of interpreting millions of iterations, set
     * the counter to its final value and spend n × (cycles per iteration) of CPU time (interrupts still run meanwhile).
     */
    private boolean fastForwardBusyLoop(For f) {
        if (!(f.cond instanceof Binary c) || !(c.op.equals("<") || c.op.equals("<=") || c.op.equals("!="))) return false;
        if (!(c.l instanceof Ident id) || id.var == null || id.var.isVolatile || !(id.var.type instanceof CType.Int it)) return false;
        if (!pure(c.r)) return false;
        boolean inc = (f.step instanceof Postfix pf && pf.op.equals("++") && pf.e instanceof Ident a && a.name.equals(id.name))
                || (f.step instanceof Unary u && u.op.equals("++") && u.e instanceof Ident b && b.name.equals(id.name))
                || (f.step instanceof Assign as && as.op.equals("+=") && as.target instanceof Ident t && t.name.equals(id.name)
                    && as.value instanceof IntLit one && one.value == 1);
        if (!inc) return false;
        hook(f);
        Frame fr = frames.peek();
        long addr = id.var.global || fr == null ? id.var.address : addressOf(id.var, fr);
        long cur = loadI(addr, it);
        long bound = evalI(c.r);
        boolean unsigned = !it.signed || (c.r.type instanceof CType.Int rt && !rt.signed && rt.bytes >= it.bytes);
        long n;
        if (unsigned) {
            long ub = bound & 0xFFFF_FFFFL, uc = cur & 0xFFFF_FFFFL;
            if (it.bytes == 8) { ub = bound; uc = cur; }
            n = c.op.equals("<=") ? ub - uc + 1 : ub - uc;
        } else n = c.op.equals("<=") ? bound - cur + 1 : bound - cur;
        if (n <= 0) return true;
        storeI(addr, it, cur + n);
        busyLoopIterations += n;
        warn("Busy-wait loop at " + f.file + ":" + f.line + " was fast-forwarded: " + costs.busyLoopCycles()
                + " CPU cycles per empty iteration assumed at " + mcu.clockHz() / 1_000_000.0 + " MHz (" + costs.name() + ").");
        idle(n * costs.busyLoopCycles());
        return true;
    }

    /** True if evaluating the expression has no side effects (only names, literals and operators). */
    private static boolean pure(Expr e) {
        return switch (e) {
            case IntLit i -> true;
            case Ident i -> true;
            case Binary b -> pure(b.l) && pure(b.r);
            case Unary u -> !u.op.equals("++") && !u.op.equals("--") && pure(u.e);
            case Cast c -> pure(c.e);
            case SizeofType st -> true;
            default -> false;
        };
    }

    // ------------------------------------------------------------------ memory

    private RuntimeFault fault(String msg, String hint) { return new RuntimeFault(file, line, msg, hint); }

    private boolean isPeripheral(long a) { return mcu.memory().isPeripheral(a); }

    private long busRead(long a, int size) {
        try {
            if (isPeripheral(a)) sync();
            return mcu.read(a, size);
        } catch (Bus.BusFault bf) {
            throw fault(bf.getMessage() + ".", "Check the pointer or register address. Uninitialised or NULL pointers often cause this.");
        }
    }

    private void busWrite(long a, int size, long v) {
        try {
            if (isPeripheral(a)) {
                sync();
                if (trace != null) {
                    long word = a & ~3L;
                    RegisterDef d = mcu.registerAt(word);
                    long before = d != null && d.access() != RegisterDef.Access.WO ? mcu.peek(word, 4) : 0;
                    mcu.write(a, size, v);
                    long after = d != null && d.access() != RegisterDef.Access.WO ? mcu.peek(word, 4) : v;
                    String name = d != null ? d.name() : String.format("0x%08X", word);
                    if (trace.size() < 24) trace.add(d != null && (d.access() == RegisterDef.Access.WO || d.access() == RegisterDef.Access.W1C)
                            ? String.format("%s ← 0x%08X", name, v & 0xFFFF_FFFFL)
                            : String.format("%s: 0x%08X → 0x%08X", name, before, after));
                    return;
                }
            }
            mcu.write(a, size, v);
        } catch (Bus.BusFault bf) {
            throw fault(bf.getMessage() + ".", "Check the pointer or register address.");
        }
    }

    private long loadI(long a, CType t) {
        pending += costs.load();
        if (t instanceof CType.Int it) return it.normalize(busRead(a, it.bytes));
        if (t instanceof CType.Ptr) return busRead(a, 4);
        throw fault("Cannot read a value of type " + t + ".", "");
    }

    private double loadF(long a, CType t) {
        pending += costs.load();
        if (t == CType.FLOAT) return Float.intBitsToFloat((int) busRead(a, 4));
        return Double.longBitsToDouble(busRead(a, 8));
    }

    private void storeI(long a, CType t, long v) {
        if (t instanceof CType.Int it) busWrite(a, it.bytes, it.normalize(v));
        else busWrite(a, 4, v & 0xFFFF_FFFFL);
    }

    private void storeF(long a, CType t, double v) {
        if (t == CType.FLOAT) busWrite(a, 4, Float.floatToRawIntBits((float) v) & 0xFFFF_FFFFL);
        else busWrite(a, 8, Double.doubleToRawLongBits(v));
    }

    private void copy(long dst, long src, int n) {
        for (int i = 0; i < n; i++) busWrite(dst + i, 1, busRead(src + i, 1));
        pending += 2L * n;
    }

    // ------------------------------------------------------------------ expression helpers

    private static long ptrStep(CType ptrType) {
        if (ptrType instanceof CType.Ptr p) return Math.max(1, p.target.isVoid() ? 1 : p.target.size());
        return 1;
    }

    private boolean truth(Expr e) {
        if (e.type.isFloat()) return evalF(e) != 0;
        return evalI(e) != 0;
    }

    private void evalVoid(Expr e) {
        if (e.type.isFloat()) evalF(e);
        else if (e.type instanceof CType.Struct) {
            if (e instanceof Assign) evalAddr(e);
            else if (e instanceof Call c) evalCall(c);
        } else evalI(e);
    }

    /** Value of e converted to an integer/pointer type. */
    long convI(Expr e, CType to) {
        long v;
        if (e.type.isFloat()) {
            double d = evalF(e);
            if (to instanceof CType.Int it && !it.signed && d < 0) {
                warn("A negative float was converted to an unsigned integer at line " + e.line + " — the result is undefined in C.");
            }
            v = (long) d;
        } else v = evalI(e);
        if (to instanceof CType.Int it) return it.normalize(v);
        return v & 0xFFFF_FFFFL;
    }

    /** Value of e converted to float or double. */
    double convF(Expr e, CType to) {
        double d;
        if (e.type.isFloat()) d = evalF(e);
        else {
            long v = evalI(e);
            if (e.type instanceof CType.Int it && !it.signed && it.bytes == 8 && v < 0) d = (double) (v >>> 1) * 2.0 + (v & 1);
            else d = v;
        }
        return to == CType.FLOAT ? (float) d : d;
    }

    private double floatCost(CType t, int base) { return t == CType.DOUBLE ? base * costs.doubleFactor() : base; }

    // ------------------------------------------------------------------ lvalues

    long evalAddr(Expr e) {
        switch (e) {
            case Ident id -> {
                Var v = id.var;
                if (v == null) throw fault("'" + id.name + "' has no storage.", "");
                return v.global ? v.address : fp + v.offset;
            }
            case Unary u when u.op.equals("*") -> { return evalI(u.e) & 0xFFFF_FFFFL; }
            case Index ix -> {
                long base = evalI(ix.base) & 0xFFFF_FFFFL;
                long idx = convI(ix.index, CType.LLONG);
                if (ix.base.type instanceof CType.Arr a && a.length >= 0 && (idx < 0 || idx >= a.length)) {
                    String name = ix.base instanceof Ident bi ? bi.name : "array";
                    throw fault("Index " + idx + " is outside " + name + "[0.." + (a.length - 1) + "].",
                            "In C this silently corrupts other variables; EmbedLab stops here instead. Check the loop limits.");
                }
                CType elem = ((CType.Ptr) CType.decay(ix.base.type)).target;
                pending += costs.alu() * 2;
                return base + idx * Math.max(1, elem.size());
            }
            case Member m -> {
                long base = m.arrow ? (evalI(m.base) & 0xFFFF_FFFFL) : evalAddr(m.base);
                return base + m.field.offset();
            }
            case StrLit s -> { return s.address; }
            case Assign a when a.type instanceof CType.Struct -> {
                long dst = evalAddr(a.target);
                copy(dst, evalAddr(a.value), a.type.size());
                return dst;
            }
            case Call c when c.type instanceof CType.Struct ->
                    throw fault("Functions returning structs are not supported.", "Return a pointer, or pass the struct by pointer.");
            case Cond c -> { return truth(c.c) ? evalAddr(c.a) : evalAddr(c.b); }
            case Comma c -> { evalVoid(c.l); return evalAddr(c.r); }
            default -> throw fault("This expression has no address.", "");
        }
    }

    // ------------------------------------------------------------------ integer / pointer expressions

    long evalI(Expr e) {
        if (e.type instanceof CType.Arr) return evalAddr(e);
        switch (e) {
            case IntLit i -> { pending += costs.literal(); return i.value; }
            case FloatLit f -> { return (long) f.value; }
            case StrLit s -> { pending += costs.literal(); return s.address; }
            case Ident id -> {
                if (id.enumValue != null) { pending += costs.literal(); return id.enumValue; }
                if (id.function != null && id.var == null) {               // a function's code address (register-level C)
                    pending += costs.literal();
                    Long a = functionAddresses().get(id.function.name);
                    return a == null ? 0 : a;
                }
                return loadI(evalAddr(id), id.type);
            }
            case Unary u -> { return unaryI(u); }
            case Postfix p -> {
                long a = evalAddr(p.e);
                long old = loadI(a, p.type);
                long step = p.type.isPointer() ? ptrStep(p.type) : 1;
                storeI(a, p.type, p.op.equals("++") ? old + step : old - step);
                pending += costs.alu() + costs.store();
                return old;
            }
            case Binary b -> { return binaryI(b); }
            case Assign a -> { return assignI(a); }
            case Cond c -> {
                pending += costs.branch();
                return truth(c.c) ? convI(c.a, c.type) : convI(c.b, c.type);
            }
            case Call c -> { return evalCall(c).i; }
            case Index ix -> { return loadI(evalAddr(ix), ix.type); }
            case Member m -> { return loadI(evalAddr(m), m.type); }
            case Cast c -> {
                if (c.to.isVoid()) { evalVoid(c.e); return 0; }
                pending += costs.alu();
                return convI(c.e, c.to);
            }
            case SizeofType s -> {
                pending += costs.literal();
                return s.of != null ? s.of.size() : s.expr.type.size();
            }
            case Comma c -> { evalVoid(c.l); return evalI(c.r); }
            case InitList il -> throw fault("Unexpected initializer list.", "");
        }
    }

    private long unaryI(Unary u) {
        switch (u.op) {
            case "&" -> { pending += costs.alu(); return evalAddr(u.e); }
            case "*" -> { return loadI(evalAddr(u), u.type); }
            case "!" -> { pending += costs.alu(); return truth(u.e) ? 0 : 1; }
            case "~" -> { pending += costs.alu(); return ((CType.Int) u.opType).normalize(~convI(u.e, u.opType)); }
            case "-" -> { pending += costs.alu(); return ((CType.Int) u.opType).normalize(-convI(u.e, u.opType)); }
            case "+" -> { return convI(u.e, u.opType); }
            case "++", "--" -> {
                long a = evalAddr(u.e);
                long v = loadI(a, u.type);
                long step = u.type.isPointer() ? ptrStep(u.type) : 1;
                long nv = u.op.equals("++") ? v + step : v - step;
                storeI(a, u.type, nv);
                pending += costs.alu() + costs.store();
                return u.type instanceof CType.Int it ? it.normalize(nv) : nv & 0xFFFF_FFFFL;
            }
            default -> throw fault("Unknown operator " + u.op, "");
        }
    }

    private long binaryI(Binary b) {
        switch (b.kind) {
            case LOGICAL -> {
                pending += costs.branch();
                if (b.op.equals("&&")) return truth(b.l) && truth(b.r) ? 1 : 0;
                return truth(b.l) || truth(b.r) ? 1 : 0;
            }
            case COMPARE -> {
                pending += costs.alu();
                if (b.opType.isFloat()) {
                    double x = convF(b.l, b.opType), y = convF(b.r, b.opType);
                    pending += (long) floatCost(b.opType, costs.floatAdd());
                    return cmp(b.op, Double.compare(x, y), x == y, Double.isNaN(x) || Double.isNaN(y)) ? 1 : 0;
                }
                long x = convI(b.l, b.opType), y = convI(b.r, b.opType);
                CType.Int it = (CType.Int) b.opType;
                int c = it.signed ? Long.compare(x, y) : Long.compareUnsigned(x, y);
                return cmp(b.op, c, x == y, false) ? 1 : 0;
            }
            case PTR_COMPARE -> {
                long x = evalI(b.l) & 0xFFFF_FFFFL, y = evalI(b.r) & 0xFFFF_FFFFL;
                pending += costs.alu();
                return cmp(b.op, Long.compare(x, y), x == y, false) ? 1 : 0;
            }
            case PTR_ADD -> {
                boolean ptrLeft = CType.decay(b.l.type).isPointer();
                Expr pe = ptrLeft ? b.l : b.r, ie = ptrLeft ? b.r : b.l;
                long p = evalI(pe) & 0xFFFF_FFFFL;
                long i = convI(ie, CType.LLONG);
                pending += costs.alu();
                return (p + i * ptrStep(CType.decay(pe.type))) & 0xFFFF_FFFFL;
            }
            case PTR_SUB -> {
                long p = evalI(b.l) & 0xFFFF_FFFFL;
                long i = convI(b.r, CType.LLONG);
                pending += costs.alu();
                return (p - i * ptrStep(CType.decay(b.l.type))) & 0xFFFF_FFFFL;
            }
            case PTR_DIFF -> {
                long p = evalI(b.l), q = evalI(b.r);
                pending += costs.alu();
                return (p - q) / ptrStep(CType.decay(b.l.type));
            }
            case SHIFT -> {
                CType.Int it = (CType.Int) b.opType;
                long x = convI(b.l, it);
                long n = convI(b.r, CType.promote(b.r.type));
                pending += costs.alu();
                return shift(it, b.op, x, n, b.line);
            }
            default -> { return arithI((CType.Int) b.opType, b.op, convI(b.l, b.opType), convI(b.r, b.opType), b.line); }
        }
    }

    private static boolean cmp(String op, int c, boolean eq, boolean nan) {
        if (nan) return op.equals("!=");
        return switch (op) {
            case "==" -> eq;
            case "!=" -> !eq;
            case "<" -> c < 0;
            case ">" -> c > 0;
            case "<=" -> c <= 0;
            default -> c >= 0;
        };
    }

    private long shift(CType.Int it, String op, long x, long n, int ln) {
        int bits = it.bytes * 8;
        if (n < 0 || n >= bits) {
            warn("Line " + ln + ": shift by " + n + " is outside 0.." + (bits - 1) + " for " + it.name + " (undefined in C); the result is 0.");
            return 0;
        }
        if (op.equals("<<")) return it.normalize(x << n);
        if (it.signed) return it.normalize(x >> n);
        long ux = it.bytes == 8 ? x : x & ((1L << bits) - 1);
        return it.normalize(ux >>> n);
    }

    private long arithI(CType.Int it, String op, long x, long y, int ln) {
        switch (op) {
            case "*" -> { pending += costs.mul(); return it.normalize(x * y); }
            case "/", "%" -> {
                pending += costs.div();
                if (y == 0) throw fault("Division by zero.", "Check the divisor before dividing, e.g. if (n != 0) avg = sum / n;");
                if (it.signed) return it.normalize(op.equals("/") ? x / y : x % y);
                if (it.bytes == 8) return op.equals("/") ? Long.divideUnsigned(x, y) : Long.remainderUnsigned(x, y);
                long ux = x & ((1L << (it.bytes * 8)) - 1), uy = y & ((1L << (it.bytes * 8)) - 1);
                return it.normalize(op.equals("/") ? ux / uy : ux % uy);
            }
            case "+" -> { pending += costs.alu(); return it.normalize(x + y); }
            case "-" -> { pending += costs.alu(); return it.normalize(x - y); }
            case "&" -> { pending += costs.alu(); return it.normalize(x & y); }
            case "|" -> { pending += costs.alu(); return it.normalize(x | y); }
            case "^" -> { pending += costs.alu(); return it.normalize(x ^ y); }
            default -> throw fault("Unknown operator " + op, "");
        }
    }

    private long assignI(Assign a) {
        long addr = evalAddr(a.target);
        CType t = a.type;
        long nv;
        if (a.op.equals("=")) {
            nv = convI(a.value, t);
        } else {
            String op = a.op.substring(0, a.op.length() - 1);
            long old = loadI(addr, t);
            if (a.kind == com.embedlab.clang.ast.Ast.Binary.Kind.PTR_ADD) nv = old + convI(a.value, CType.LLONG) * ptrStep(t);
            else if (a.kind == com.embedlab.clang.ast.Ast.Binary.Kind.PTR_SUB) nv = old - convI(a.value, CType.LLONG) * ptrStep(t);
            else if (a.kind == com.embedlab.clang.ast.Ast.Binary.Kind.SHIFT) {
                nv = shift((CType.Int) a.opType, op, convToOp(old, t, a.opType), convI(a.value, CType.promote(a.value.type)), a.line);
            } else if (a.opType.isFloat()) {
                double x = toDouble(old, t), y = convF(a.value, a.opType);
                double r = floatArith(a.opType, op, x, y);
                nv = (long) r;
            } else {
                nv = arithI((CType.Int) a.opType, op, convToOp(old, t, a.opType), convI(a.value, a.opType), a.line);
            }
        }
        storeI(addr, t, nv);
        pending += costs.store();
        return t instanceof CType.Int it ? it.normalize(nv) : nv & 0xFFFF_FFFFL;
    }

    private static long convToOp(long v, CType from, CType to) {
        if (to instanceof CType.Int it) return it.normalize(v);
        return v;
    }

    private static double toDouble(long v, CType t) {
        if (t instanceof CType.Int it && !it.signed && it.bytes == 8 && v < 0) return (double) (v >>> 1) * 2.0 + (v & 1);
        return v;
    }

    // ------------------------------------------------------------------ floating-point expressions

    double evalF(Expr e) {
        switch (e) {
            case FloatLit f -> { pending += costs.literal(); return f.type == CType.FLOAT ? (float) f.value : f.value; }
            case IntLit i -> { return i.value; }
            case Ident id -> { return loadF(evalAddr(id), id.type); }
            case Index ix -> { return loadF(evalAddr(ix), ix.type); }
            case Member m -> { return loadF(evalAddr(m), m.type); }
            case Unary u -> {
                if (u.op.equals("*")) return loadF(evalAddr(u), u.type);
                if (u.op.equals("-")) { pending += costs.alu(); double v = -convF(u.e, u.opType); return u.opType == CType.FLOAT ? (float) v : v; }
                if (u.op.equals("+")) return convF(u.e, u.opType);
                if (u.op.equals("++") || u.op.equals("--")) {
                    long a = evalAddr(u.e);
                    double v = loadF(a, u.type) + (u.op.equals("++") ? 1 : -1);
                    storeF(a, u.type, v);
                    return u.type == CType.FLOAT ? (float) v : v;
                }
                throw fault("Operator " + u.op + " is not valid for floating point.", "");
            }
            case Postfix p -> {
                long a = evalAddr(p.e);
                double old = loadF(a, p.type);
                storeF(a, p.type, old + (p.op.equals("++") ? 1 : -1));
                return old;
            }
            case Binary b -> {
                double x = convF(b.l, b.opType), y = convF(b.r, b.opType);
                return floatArith(b.opType, b.op, x, y);
            }
            case Assign a -> {
                long addr = evalAddr(a.target);
                double nv;
                if (a.op.equals("=")) nv = convF(a.value, a.type);
                else {
                    String op = a.op.substring(0, a.op.length() - 1);
                    double old = loadF(addr, a.type);
                    nv = floatArith(a.opType.isFloat() ? a.opType : a.type, op, old, convF(a.value, a.opType.isFloat() ? a.opType : a.type));
                }
                storeF(addr, a.type, nv);
                pending += costs.store();
                return a.type == CType.FLOAT ? (float) nv : nv;
            }
            case Cond c -> { pending += costs.branch(); return truth(c.c) ? convF(c.a, c.type) : convF(c.b, c.type); }
            case Call c -> { return evalCall(c).d; }
            case Cast c -> { pending += costs.floatAdd(); return convF(c.e, c.to); }
            case Comma c -> { evalVoid(c.l); return evalF(c.r); }
            default -> { return evalI(e); }
        }
    }

    private double floatArith(CType t, String op, double x, double y) {
        double r = switch (op) {
            case "+" -> { pending += (long) floatCost(t, costs.floatAdd()); yield x + y; }
            case "-" -> { pending += (long) floatCost(t, costs.floatAdd()); yield x - y; }
            case "*" -> { pending += (long) floatCost(t, costs.floatMul()); yield x * y; }
            case "/" -> { pending += (long) floatCost(t, costs.floatDiv()); yield x / y; }
            default -> throw fault("Operator " + op + " is not valid for floating point.", "");
        };
        return t == CType.FLOAT ? (float) r : r;
    }

    // ------------------------------------------------------------------ calls

    private static final class Ret {
        long i;
        double d;
    }

    private final Ret ret = new Ret();

    private Ret evalCall(Call c) {
        if (c.function != null) {
            Function f = c.function;
            long[] ints = new long[f.params.size()];
            double[] floats = new double[f.params.size()];
            for (int i = 0; i < f.params.size(); i++) {
                CType pt = f.params.get(i).type;
                if (pt.isFloat()) floats[i] = convF(c.args.get(i), pt);
                else ints[i] = convI(c.args.get(i), pt);
            }
            retI = 0;
            retF = 0;
            callFunction(f, ints, floats);
            ret.i = retI;
            ret.d = retF;
            return ret;
        }
        Builtin b = (Builtin) c.builtin;
        Val[] args = new Val[c.args.size()];
        for (int i = 0; i < args.length; i++) {
            Expr a = c.args.get(i);
            CType pt = i < b.params().size() ? b.params().get(i) : Builtin.ANY;
            if (pt == Builtin.FUNCTION) args[i] = Val.ofObject(pt, ((Ident) a).function);
            else if (pt == Builtin.ANY) {
                CType at = a instanceof IntLit il && il.isChar ? CType.CHAR : CType.decay(a.type);
                if (at.isFloat()) args[i] = Val.ofFloat(at, evalF(a));
                else args[i] = Val.ofInt(at, evalI(a));
            } else if (pt.isFloat()) args[i] = Val.ofFloat(pt, convF(a, pt));
            else args[i] = Val.ofInt(pt, convI(a, pt));
        }
        pending += b.cycles();
        sync();
        String key = c.file + ":" + c.line;
        List<String> prevTrace = trace;
        trace = new ArrayList<>();
        Val r;
        String prevSelf = self;
        self = c.object;
        try {
            r = b.impl().call(this, args);
        } finally {
            self = prevSelf;
            halTraces.computeIfAbsent(key, k -> new java.util.LinkedHashMap<>()).put(c.displayName(), trace);
            trace = prevTrace;
        }
        if (r == null) r = Val.VOID;
        ret.i = c.type instanceof CType.Int it ? it.normalize(r.i) : r.i;
        ret.d = r.type.isFloat() ? r.d : r.asDouble();
        return ret;
    }

    // ------------------------------------------------------------------ debugger support

    /** Read a variable's current value as text in the given base (10, 16 or 2). */
    public String formatVar(Var v, Frame f, int base) {
        long a = addressOf(v, f);
        try {
            CType t = v.type;
            if (t.isFloat()) return String.valueOf(t == CType.FLOAT ? Float.intBitsToFloat((int) mcu.read(a, 4)) : Double.longBitsToDouble(mcu.read(a, 8)));
            if (t instanceof CType.Int it) return formatInt(it.normalize(mcu.read(a, it.bytes)), it, base);
            if (t instanceof CType.Ptr) return String.format("0x%08X", mcu.read(a, 4));
            if (t instanceof CType.Arr arr && arr.elem instanceof CType.Int ei) {
                StringBuilder sb = new StringBuilder("{");
                int n = Math.min(arr.length, 16);
                for (int i = 0; i < n; i++) {
                    if (i > 0) sb.append(", ");
                    sb.append(formatInt(ei.normalize(mcu.read(a + (long) i * ei.bytes, ei.bytes)), ei, base));
                }
                if (arr.length > n) sb.append(", …");
                return sb.append('}').toString();
            }
            if (t instanceof CType.Struct st) {
                StringBuilder sb = new StringBuilder("{");
                for (CType.Struct.Field fl : st.fields) {
                    if (sb.length() > 1) sb.append(", ");
                    sb.append(fl.name()).append('=');
                    if (fl.type() instanceof CType.Int fi) sb.append(formatInt(fi.normalize(mcu.read(a + fl.offset(), fi.bytes)), fi, base));
                    else sb.append('…');
                }
                return sb.append('}').toString();
            }
            return "?";
        } catch (RuntimeException e) {
            return "?";
        }
    }

    public static String formatInt(long v, CType.Int it, int base) {
        int bits = it.bytes * 8;
        long u = bits == 64 ? v : v & ((1L << bits) - 1);
        return switch (base) {
            case 16 -> "0x" + String.format("%0" + (it.bytes * 2) + "X", u);
            case 2 -> {
                String s = Long.toBinaryString(u);
                StringBuilder sb = new StringBuilder("0b");
                for (int i = s.length(); i < Math.min(bits, 64); i++) sb.append('0');
                yield sb.append(s).toString();
            }
            default -> it.signed ? String.valueOf(v) : Long.toUnsignedString(u);
        };
    }
}
