package com.embedlab.workspace.boards;

import com.embedlab.clang.ast.Ast;
import com.embedlab.clang.interp.Interpreter;
import com.embedlab.clang.interp.RuntimeFault;
import com.embedlab.isa.arm.ArmAssembler;
import com.embedlab.isa.arm.ArmCore;
import com.embedlab.mcu.Bus;
import com.embedlab.mcu.McuCore;

import java.util.IdentityHashMap;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * GCC extended inline assembly on the LPC2148: {@code __asm__ volatile ("MLA %0, %1, %2, %0" : "+r"(acc) : "r"(s), "r"(w));}.
 * Operands are bound to R0, R1, … in order (outputs first, like GCC's numbering), the template is assembled with the
 * real ARM assembler and executed on an ARM7TDMI core over the board's memory; its cycles are added to the C program.
 */
final class ArmInlineAsm implements Interpreter.InlineAsmExecutor {

    private static final long CODE_BASE = 0x7FFF_0000L;
    private final Map<Ast.InlineAsm, int[]> cache = new IdentityHashMap<>();
    private final McuCore mcu;

    ArmInlineAsm(McuCore mcu) { this.mcu = mcu; }

    @Override public long[] execute(Interpreter in, Ast.InlineAsm a, long[] outputs, long[] inputs) {
        int[] code = cache.computeIfAbsent(a, k -> assemble(k, outputs.length, inputs));
        int[] words = code;
        Bus bus = new Bus() {
            @Override public long read(long address, int size) {
                if (address >= CODE_BASE && address < CODE_BASE + 4L * words.length) return words[(int) (address - CODE_BASE) / 4] & 0xFFFFFFFFL;
                return mcu.read(address, size);
            }
            @Override public void write(long address, int size, long value) { mcu.write(address, size, value); }
        };
        ArmCore core = new ArmCore(bus);
        core.setCpsr(ArmCore.SVC | ArmCore.I_BIT | ArmCore.F_BIT);
        int n = 0;
        for (long o : outputs) core.setReg(n++, (int) o);
        for (long i : inputs) core.setReg(n++, (int) i);
        core.setReg(14, ArmCore.RETURN_SENTINEL);
        core.setPc((int) CODE_BASE);
        long end = CODE_BASE + 4L * words.length;
        for (int steps = 0; steps < 10_000 && (core.pc() & 0xFFFFFFFFL) != end; steps++) {
            ArmCore.Stop s = core.step();
            if (s == ArmCore.Stop.FAULT) throw new RuntimeFault(a.file, a.line, "Inline assembly fault: " + core.fault(), "");
            if (s == ArmCore.Stop.RETURNED || s == ArmCore.Stop.IDLE) break;
        }
        in.addCycles(core.cycles());
        long[] res = new long[outputs.length];
        for (int k = 0; k < outputs.length; k++) res[k] = core.reg(k);
        return res;
    }

    private static final Pattern OPERAND = Pattern.compile("%(\\d+)|%\\[(\\w+)]");

    private int[] assemble(Ast.InlineAsm a, int nOut, long[] inputs) {
        StringBuilder src = new StringBuilder();
        String t = a.template.replace("\\n", "\n").replace("\\t", " ");
        Matcher m = OPERAND.matcher(t);
        StringBuilder sb = new StringBuilder();
        while (m.find()) {
            if (m.group(1) == null) throw new RuntimeFault(a.file, a.line, "Named asm operands (%[name]) are not supported; use %0, %1, …", "");
            int idx = Integer.parseInt(m.group(1));
            Ast.InlineAsm.Operand op = idx < nOut ? a.outputs.get(idx) : idx - nOut < a.inputs.size() ? a.inputs.get(idx - nOut) : null;
            if (op == null) throw new RuntimeFault(a.file, a.line, "Inline assembly refers to %" + idx + " but has only " + (nOut + a.inputs.size()) + " operands.", "");
            String c = op.constraint().replace("=", "").replace("+", "").replace("&", "");
            String rep = c.contains("r") ? "R" + idx : c.contains("I") || c.contains("i") || c.contains("n") ? "#" + (idx >= nOut ? inputs[idx - nOut] : 0) : "R" + idx;
            m.appendReplacement(sb, Matcher.quoteReplacement(rep));
        }
        m.appendTail(sb);
        for (String line : sb.toString().split("[\n;]")) if (!line.isBlank()) src.append(line.trim()).append('\n');
        if (nOut + a.inputs.size() > 12) throw new RuntimeFault(a.file, a.line, "Too many asm operands (at most 12).", "");
        ArmAssembler.Result r = ArmAssembler.assemble("inline asm", src.toString(), new ArmAssembler.Options(false));
        if (!r.ok()) throw new RuntimeFault(a.file, a.line, "Inline assembly: " + r.asm.errors().get(0).message() + "  (" + src.toString().trim() + ")",
                r.asm.errors().get(0).hint());
        byte[] img = r.asm.image;
        int[] w = new int[img.length / 4];
        for (int i = 0; i < w.length; i++) w[i] = (img[4 * i] & 0xFF) | (img[4 * i + 1] & 0xFF) << 8 | (img[4 * i + 2] & 0xFF) << 16 | (img[4 * i + 3] & 0xFF) << 24;
        return w;
    }
}
