package com.embedlab.app.ui.code;

import com.embedlab.app.ui.Dialogs;
import com.embedlab.app.ui.Theme;
import com.embedlab.app.ui.practical.PracticalContext;
import com.embedlab.circuit.model.Schematic.PlacedComponent;
import com.embedlab.isa.arm.ArmAssembler;
import com.embedlab.isa.arm.ArmCore;
import com.embedlab.isa.arm.ArmHarness;
import com.embedlab.isa.asm.AsmResult;
import javafx.beans.property.SimpleStringProperty;
import javafx.geometry.Insets;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.ListView;
import javafx.scene.control.SplitPane;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableRow;
import javafx.scene.control.TableView;
import javafx.scene.control.TextArea;
import javafx.scene.control.TextField;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;
import javafx.stage.FileChooser;
import javafx.stage.Stage;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Function;

/** Assembly tools of the Code tab: the listing, the call harness and the export for arm-none-eabi-as / QEMU. */
final class ArmTools {
    private ArmTools() {}

    static boolean isAssembly(String file) {
        String l = file == null ? "" : file.toLowerCase(Locale.ROOT);
        return l.endsWith(".s") || l.endsWith(".asm");
    }

    /** The board that runs this file (for its Auto vector table / call settings), or null. */
    private static PlacedComponent boardFor(PracticalContext ctx, String file) {
        for (PlacedComponent c : ctx.practical().schematic.components)
            if (file.equals(c.props.get("program")) || file.equals(c.props.get("programDynamic"))) return c;
        return null;
    }

    private static boolean autoVectors(PracticalContext ctx, String file) {
        PlacedComponent b = boardFor(ctx, file);
        return b == null || !"false".equals(b.props.get("autoVectors"));
    }

    private static ArmAssembler.Result assemble(PracticalContext ctx, String file, String source) {
        return ArmHarness.assemble(file, source, autoVectors(ctx, file));
    }

    private static Stage window(PracticalContext ctx, String title, javafx.scene.Parent root, double w, double h) {
        Stage st = new Stage();
        st.initOwner(ctx.window().stage());
        st.setTitle(title);
        Scene sc = new Scene(root, w, h);
        Theme.style(sc);
        st.setScene(sc);
        st.show();
        return st;
    }

    private static <R> TableColumn<R, String> col(String t, Function<R, String> f, double w) {
        TableColumn<R, String> c = new TableColumn<>(t);
        c.setCellValueFactory(cd -> new SimpleStringProperty(f.apply(cd.getValue())));
        c.setPrefWidth(w);
        c.setSortable(false);
        return c;
    }

    // ================================================================== listing

    static void listing(PracticalContext ctx, String file, String source) {
        ArmAssembler.Result r = assemble(ctx, file, source);
        TableView<AsmResult.ListingLine> t = new TableView<>();
        t.getColumns().add(col("Line", l -> l.line() == 0 ? "" : String.valueOf(l.line()), 50));
        t.getColumns().add(col("Address", l -> l.address() < 0 ? "" : String.format("%08X", l.address()), 90));
        t.getColumns().add(col("Machine code", l -> {
            StringBuilder sb = new StringBuilder();
            byte[] b = l.bytes();
            if (b.length == 4) return String.format("%02X%02X%02X%02X", b[3], b[2], b[1], b[0]);
            for (int i = 0; i < b.length && i < 8; i++) sb.append(String.format("%02X ", b[i]));
            return sb.toString().trim() + (b.length > 8 ? " …" : "");
        }, 120));
        t.getColumns().add(col("Source", AsmResult.ListingLine::source, 520));
        t.getItems().setAll(r.asm.listing);
        t.getStyleClass().add("mono");
        Label head = new Label(r.ok() ? String.format("%s · %d bytes of code · entry 0x%08X", file, r.asm.codeSize, r.asm.entry)
                : r.asm.errors().size() + " error(s): " + r.asm.errors().get(0));
        head.setWrapText(true);
        Label vec = new Label(r.vectorNote.isEmpty() ? "Auto vector table is off: the program's own code starts at 0x00000000." : r.vectorNote);
        vec.setWrapText(true);
        vec.getStyleClass().add("muted");
        VBox top = new VBox(4, head, vec);
        for (String n : r.notes) { Label l = new Label(n); l.getStyleClass().add("muted"); l.setWrapText(true); top.getChildren().add(l); }
        top.setPadding(new Insets(8));
        BorderPane root = new BorderPane(t);
        root.setTop(top);
        window(ctx, "Listing — " + file, root, 900, 600);
    }

    // ================================================================== call harness

    record RegRow(String name, String before, String after, boolean changed) {}

    static void callHarness(PracticalContext ctx, String file, String source) {
        ArmAssembler.Result asm = assemble(ctx, file, source);
        if (!asm.ok()) { Dialogs.info("Call routine", "Fix the assembly errors first: " + asm.asm.errors().get(0)); return; }
        PlacedComponent board = boardFor(ctx, file);
        ComboBox<String> label = new ComboBox<>();
        for (String s : asm.asm.symbols.keySet()) if (!s.startsWith(".")) label.getItems().add(s);
        String pre = board == null ? "" : board.props.getOrDefault("entry", "");
        label.setValue(!pre.isBlank() ? pre : label.getItems().isEmpty() ? null : label.getItems().get(0));
        String[] args = (board == null ? "" : board.props.getOrDefault("args", "")).split("[,\\s]+");
        TextField[] r = new TextField[4];
        for (int i = 0; i < 4; i++) { r[i] = new TextField(i < args.length && !args[i].isBlank() ? args[i] : "0"); r[i].setPrefColumnCount(11); }
        TextArea mem = new TextArea(board == null ? "" : board.props.getOrDefault("memInit", "").replace("; ", "\n").replace(";", "\n"));
        mem.setPromptText("0x40000100: 10 20 30 40");
        mem.setPrefRowCount(3);
        TextField watch = new TextField("0x40000100 8; 0x40000200 8");
        TextField max = new TextField("1000000");
        GridPane g = new GridPane();
        g.setHgap(8);
        g.setVgap(6);
        g.addRow(0, new Label("Call label"), label);
        for (int i = 0; i < 4; i++) g.addRow(i + 1, new Label("R" + i), r[i]);
        g.addRow(5, new Label("Input memory"), mem);
        g.addRow(6, new Label("Show memory"), watch);
        g.addRow(7, new Label("Max instructions"), max);
        Button run = new Button("Run until BX LR");
        run.setDefaultButton(true);
        Label summary = new Label("LR is set to a return address: the run ends when the routine returns (BX LR / MOV PC, LR).");
        summary.setWrapText(true);
        TableView<RegRow> regs = new TableView<>();
        regs.getColumns().add(col("Register", RegRow::name, 90));
        regs.getColumns().add(col("Before", RegRow::before, 110));
        regs.getColumns().add(col("After", RegRow::after, 110));
        regs.getStyleClass().add("mono");
        regs.setRowFactory(tv -> new TableRow<>() {
            @Override protected void updateItem(RegRow x, boolean empty) {
                super.updateItem(x, empty);
                getStyleClass().remove("changed-row");
                if (!empty && x != null && x.changed()) getStyleClass().add("changed-row");
            }
        });
        TableView<RegRow> memTable = new TableView<>();
        memTable.getColumns().add(col("Address", RegRow::name, 100));
        memTable.getColumns().add(col("Before", RegRow::before, 110));
        memTable.getColumns().add(col("After", RegRow::after, 110));
        memTable.getStyleClass().add("mono");
        memTable.setRowFactory(regs.getRowFactory());
        ListView<String> trace = new ListView<>();
        trace.getStyleClass().add("mono");
        run.setOnAction(e -> {
            try {
                int[] a = new int[4];
                for (int i = 0; i < 4; i++) a[i] = (int) num(r[i].getText());
                List<ArmHarness.MemInit> init = new ArrayList<>();
                for (String line : mem.getText().split("[\\n;]")) {
                    int c = line.indexOf(':');
                    if (c < 0) continue;
                    String[] vs = line.substring(c + 1).trim().split("[,\\s]+");
                    int[] w = new int[vs.length];
                    for (int i = 0; i < vs.length; i++) w[i] = (int) num(vs[i]);
                    init.add(new ArmHarness.MemInit(num(line.substring(0, c)), w));
                }
                List<long[]> ws = new ArrayList<>();
                for (String part : watch.getText().split(";")) {
                    String[] p = part.trim().split("\\s+");
                    if (p.length >= 1 && !p[0].isBlank()) ws.add(new long[]{num(p[0]), p.length > 1 ? num(p[1]) : 4});
                }
                ArmHarness.Outcome o = ArmHarness.call(asm, label.getValue(), a, init, ws, num(max.getText()));
                String[] names = {"R0", "R1", "R2", "R3", "R4", "R5", "R6", "R7", "R8", "R9", "R10", "R11", "R12", "SP", "LR", "PC", "CPSR", "SPSR"};
                List<RegRow> rows = new ArrayList<>();
                for (int i = 0; i < 18; i++) {
                    String bf = String.format("0x%08X", o.before()[i]), af = String.format("0x%08X", o.after()[i]);
                    if (i == 16) { bf += "  " + ArmCore.flags(o.before()[i]).substring(0, 11); af += "  " + ArmCore.flags(o.after()[i]).substring(0, 11); }
                    rows.add(new RegRow(names[i], bf, af, o.before()[i] != o.after()[i]));
                }
                regs.getItems().setAll(rows);
                List<RegRow> mrows = new ArrayList<>();
                for (Map.Entry<Long, int[]> m : o.memoryBefore().entrySet()) {
                    int[] after = o.memoryAfter().get(m.getKey());
                    for (int i = 0; i < m.getValue().length; i++)
                        mrows.add(new RegRow(String.format("0x%08X", m.getKey() + 4L * i), Integer.toString(m.getValue()[i]), Integer.toString(after[i]),
                                m.getValue()[i] != after[i]));
                }
                memTable.getItems().setAll(mrows);
                trace.getItems().setAll(o.trace());
                String how = switch (o.stop()) {
                    case RETURNED -> "Returned";
                    case IDLE -> "Reached a B . loop";
                    case FAULT -> "FAULT: " + o.fault();
                    default -> "Stopped after the instruction limit";
                };
                summary.setText(String.format("%s · %,d instructions · %,d cycles (%.3f µs at 60 MHz)", how, o.instructions(), o.cycles(), o.cycles() / 60.0));
            } catch (RuntimeException ex) {
                summary.setText("Cannot run: " + ex.getMessage());
            }
        });
        VBox left = new VBox(8, g, run, summary);
        left.setPadding(new Insets(10));
        left.setPrefWidth(360);
        VBox results = new VBox(6, new Label("Registers (changed rows highlighted)"), regs, new Label("Memory"), memTable);
        VBox.setVgrow(regs, Priority.ALWAYS);
        VBox.setVgrow(memTable, Priority.ALWAYS);
        VBox tr = new VBox(6, new Label("Executed instructions"), trace);
        VBox.setVgrow(trace, Priority.ALWAYS);
        SplitPane split = new SplitPane(left, results, tr);
        split.setDividerPositions(0.32, 0.68);
        window(ctx, "Call routine — " + file, new BorderPane(split), 1150, 640);
    }

    private static long num(String t) {
        t = t.trim().replace("#", "");
        if (t.isEmpty()) return 0;
        return t.toLowerCase(Locale.ROOT).startsWith("0x") ? Long.parseUnsignedLong(t.substring(2), 16) : Long.parseLong(t);
    }

    // ================================================================== export

    /** The source as a stand-alone file for arm-none-eabi-as: with the vector table written out when the aid is on. */
    public static String exportSource(String file, String source, ArmAssembler.Result asm, boolean autoVectors) {
        StringBuilder sb = new StringBuilder();
        sb.append("@ ").append(file).append(" — exported from EmbedLab Studio for the GNU ARM toolchain\n");
        sb.append("@ Build: arm-none-eabi-as -mcpu=arm7tdmi -g -o prog.o ").append(file).append("\n");
        sb.append("@        arm-none-eabi-ld -Ttext=0x0 -Tdata=0x40000000 -o prog.elf prog.o\n");
        sb.append("@ Run:   qemu-system-arm -M versatilepb -cpu arm926 -nographic -s -S -kernel prog.elf  (then: arm-none-eabi-gdb prog.elf)\n");
        sb.append("@ Note:  QEMU has no LPC2148; peripheral addresses (0xE00xxxxx, VIC 0xFFFFF000) only work on the real chip.\n\n");
        if (autoVectors && asm != null && asm.ok()) {
            Map<String, Long> s = asm.asm.symbols;
            String entry = s.containsKey("_start") ? "_start" : s.containsKey("main") ? "main" : null;
            String swi = first(s, "swi_handler", "SWI_Handler", "SVC_Handler", "svc_handler", "SWI_handler");
            String irq = first(s, "irq_handler", "IRQ_Handler", "IRQHandler", "irq_isr", "EINT0_IRQHandler", "eint0_handler");
            String fiq = first(s, "fiq_handler", "FIQ_Handler");
            sb.append("@ ---- vector table (EmbedLab's Auto vector table, written out) ----\n");
            sb.append("    .text\n    .arm\n    .global _vectors\n_vectors:\n");
            sb.append("    B     ").append(entry == null ? String.format("0x%X", asm.asm.entry) : entry).append("        @ 0x00 Reset\n");
            sb.append("    B     .             @ 0x04 Undefined instruction\n");
            sb.append("    B     ").append(swi == null ? "." : swi).append("        @ 0x08 SWI\n");
            sb.append("    B     .             @ 0x0C Prefetch abort\n");
            sb.append("    B     .             @ 0x10 Data abort\n");
            sb.append("    NOP                 @ 0x14 (reserved)\n");
            sb.append(irq == null ? "    LDR   PC, [PC, #-0xFF0]   @ 0x18 IRQ → address in VICVectAddr\n" : "    B     " + irq + "        @ 0x18 IRQ\n");
            sb.append("    B     ").append(fiq == null ? "." : fiq).append("        @ 0x1C FIQ\n");
            sb.append("    .space 0x20       @ code starts at 0x40, as in the simulator\n\n");
        }
        sb.append(source);
        if (!source.endsWith("\n")) sb.append('\n');
        return sb.toString();
    }

    private static String first(Map<String, Long> s, String... names) {
        for (String n : names) if (s.containsKey(n)) return n;
        return null;
    }

    static void export(PracticalContext ctx, String file, String source) {
        boolean auto = autoVectors(ctx, file);
        ArmAssembler.Result asm = assemble(ctx, file, source);
        FileChooser fc = new FileChooser();
        fc.setTitle("Export " + file + " for arm-none-eabi-as");
        fc.setInitialFileName(file.replaceAll("(?i)\\.asm$", ".s"));
        fc.getExtensionFilters().add(new FileChooser.ExtensionFilter("ARM assembly (*.s)", "*.s"));
        File f = fc.showSaveDialog(ctx.window().stage());
        if (f == null) return;
        try {
            Files.writeString(f.toPath(), exportSource(file, source, asm, auto), StandardCharsets.UTF_8);
            com.embedlab.app.ui.Toasts.ok("Exported " + f.getName());
        } catch (java.io.IOException e) {
            Dialogs.error("Export failed", e.getMessage());
        }
    }

    static HBox spacer() { HBox h = new HBox(); HBox.setHgrow(h, Priority.ALWAYS); return h; }
}
