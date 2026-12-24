package com.embedlab.app.ui.code;

import com.embedlab.app.AppContext;
import com.embedlab.app.ui.Dialogs;
import com.embedlab.app.ui.MainWindow;
import com.embedlab.app.ui.Toasts;
import com.embedlab.circuit.model.Schematic.PlacedComponent;
import com.embedlab.hdl.VhdlException;
import com.embedlab.hdl.VhdlSim;
import com.embedlab.hdl.VhdlTestbench;
import com.embedlab.isa.arm.ArmAssembler;
import com.embedlab.isa.arm.ArmHarness;
import com.embedlab.workspace.export.WokwiExport;
import com.embedlab.workspace.model.Practical;
import javafx.stage.DirectoryChooser;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * "Export for real tools": writes the practical in the formats of the tools the 25CS211 manual recommends — a Wokwi
 * project (ESP32/Uno), .s files for arm-none-eabi-as / QEMU, .vhd files with a GHDL testbench and a VCD for GHDL /
 * GTKWave / EDA Playground. (model_data.h comes from Tools → TinyML Tools.)
 */
public final class RealToolExport {
    private RealToolExport() {}

    /** All files for a practical (relative path → content) plus notes for the summary. */
    public record Bundle(Map<String, String> files, List<String> notes) {}

    public static Bundle bundle(Practical p, com.embedlab.circuit.registry.ComponentRegistry reg) {
        Map<String, String> files = new LinkedHashMap<>();
        List<String> notes = new ArrayList<>();
        if (WokwiExport.supports(p)) {
            WokwiExport.Result w = WokwiExport.export(p, reg);
            w.files().forEach((n, t) -> files.put("wokwi/" + n, t));
            notes.add("Wokwi project: " + w.mapped().size() + " part(s) mapped" + (w.substituted().isEmpty() ? "" : ", " + w.substituted().size() + " substituted")
                    + (w.unsupported().isEmpty() ? "" : ", " + w.unsupported().size() + " not available in Wokwi (see wokwi/README.txt)") + ".");
        }
        for (PlacedComponent c : p.schematic.components) {
            boolean arm = c.type.equals("ARM7_CORE") || c.type.equals("LPC2148"), fpga = c.type.equals("FPGA_BOARD");
            if (!arm && !fpga) continue;
            boolean auto = !"false".equals(c.props.get("autoVectors"));
            for (String key : new String[]{"program", "programDynamic"}) {
                String name = c.props.getOrDefault(key, "");
                var src = p.source(name);
                if (name.isBlank() || src.isEmpty() || src.get().text.isBlank()) continue;
                String text = src.get().text;
                String lower = name.toLowerCase(Locale.ROOT);
                if (arm && (lower.endsWith(".s") || lower.endsWith(".asm"))) {
                    ArmAssembler.Result a = ArmHarness.assemble(name, text, auto);
                    files.put("arm/" + name.replaceAll("(?i)\\.asm$", ".s"), ArmTools.exportSource(name, text, a, auto));
                    if (!a.ok()) notes.add(name + " has assembly errors — fix them before using arm-none-eabi-as.");
                } else if (arm && lower.endsWith(".c")) {
                    files.put("arm/" + name, "/* " + name + " — register-level C for the LPC2148 (arm-none-eabi-gcc -mcpu=arm7tdmi, Keil µVision or LPCXpresso). */\n" + text);
                } else if (fpga && (lower.endsWith(".vhd") || lower.endsWith(".vhdl"))) {
                    try {
                        VhdlSim sim = VhdlSim.elaborate(text);
                        String ent = sim.entity();
                        files.put("vhdl/" + ent + ".vhd", "-- " + name + " exported from EmbedLab Studio\n" + text);
                        VhdlTestbench tb = defaultTestbench(sim);
                        tb.runUntil(400);
                        files.put("vhdl/tb_" + ent + ".vhd", tb.toVhdl(400));
                        files.put("vhdl/" + ent + ".vcd", tb.waveform().toVcd(ent));
                    } catch (VhdlException ex) {
                        files.put("vhdl/" + name, text);
                        notes.add(name + ": VHDL error on line " + ex.line + " (" + ex.getMessage() + ") — exported without testbench.");
                    }
                }
            }
        }
        if (files.keySet().stream().anyMatch(f -> f.startsWith("vhdl/")))
            notes.add("GHDL: ghdl -a <entity>.vhd tb_<entity>.vhd && ghdl -r tb_<entity> --vcd=wave.vcd; open the VCD in GTKWave (or paste both files into EDA Playground).");
        if (files.keySet().stream().anyMatch(f -> f.startsWith("arm/")))
            notes.add("ARM: arm-none-eabi-as -mcpu=arm7tdmi -o prog.o file.s && arm-none-eabi-ld -Ttext=0 -o prog.elf prog.o (build steps are in each file's header).");
        notes.add("TinyML: model_data.h is exported from Tools → TinyML Tools → Model inspector.");
        return new Bundle(files, notes);
    }

    /** A testbench a student can start from: clocks on clk/pulse inputs, reset pulse, other inputs to '1' after 50 ns. */
    static VhdlTestbench defaultTestbench(VhdlSim sim) {
        VhdlTestbench tb = new VhdlTestbench(sim);
        StringBuilder table = new StringBuilder();
        for (VhdlSim.PortInfo p : sim.ports()) {
            if (!p.input()) continue;
            String n = p.name();
            if (p.width() == 1 && (n.contains("clk") || n.contains("clock") || n.contains("pulse"))) tb.clock(n, 20);
            else if (n.equals("rst") || n.equals("reset")) table.append("0 ").append(n).append("=1\n25 ").append(n).append("=0\n");
            else if (p.width() == 1) table.append("0 ").append(n).append("=0\n50 ").append(n).append("=1\n");
            else table.append("0 ").append(n).append("=").append("0".repeat(p.width())).append('\n');
        }
        tb.table(table.toString());
        return tb;
    }

    public static void show(AppContext ctx, MainWindow window) {
        if (ctx.session() == null) { Dialogs.info("Export for real tools", "Open a practical first."); return; }
        window.fileActions().flush();
        Practical p = ctx.session().practical();
        Bundle b = bundle(p, ctx.registry());
        if (b.files().isEmpty()) {
            Dialogs.info("Export for real tools", "Nothing to export: this practical has no ESP32/Uno, ARM or FPGA board with a program.\n\n" + String.join("\n", b.notes()));
            return;
        }
        DirectoryChooser dc = new DirectoryChooser();
        dc.setTitle("Folder for the exported files");
        File dir = dc.showDialog(window.stage());
        if (dir == null) return;
        Path root = dir.toPath().resolve(safe(p.title.isBlank() ? "embedlab-export" : p.title));
        try {
            for (Map.Entry<String, String> e : b.files().entrySet()) {
                Path f = root.resolve(e.getKey());
                Files.createDirectories(f.getParent());
                Files.writeString(f, e.getValue(), StandardCharsets.UTF_8);
            }
        } catch (IOException ex) {
            Dialogs.error("Export failed", ex.getMessage());
            return;
        }
        Toasts.ok("Exported " + b.files().size() + " file(s) to " + root.getFileName());
        Dialogs.info("Export for real tools", "Written to " + root + ":\n\n  " + String.join("\n  ", b.files().keySet()) + "\n\n" + String.join("\n\n", b.notes()));
    }

    private static String safe(String s) { return s.replaceAll("[\\\\/:*?\"<>|]", "_").replace('—', '-').strip(); }
}
