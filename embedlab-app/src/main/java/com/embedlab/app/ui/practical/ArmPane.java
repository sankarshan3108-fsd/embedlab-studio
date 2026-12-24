package com.embedlab.app.ui.practical;

import com.embedlab.isa.arm.ArmCore;
import com.embedlab.mcu.lpc.Lpc2148Mcu;
import com.embedlab.workspace.boards.Lpc2148BoardModel;
import javafx.beans.property.SimpleStringProperty;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.Label;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableRow;
import javafx.scene.control.TableView;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;

/**
 * ARM7TDMI / LPC2148 inspector: R0–R15 with the registers the last step (or run) changed highlighted, CPSR as bits
 * and decoded mode, the banked registers of every mode, cycle and instruction counters, and the LPC2148 peripheral
 * registers (PINSEL, GPIO, EXTINT, VIC).
 */
final class ArmPane extends HBox {

    record Row(String name, String hex, String detail, boolean changed) {}

    private final TableView<Row> regs = table("Register", 90, "Value", 100, "Decimal / meaning", 260);
    private final TableView<Row> banked = table("Mode", 70, "R13 (SP)", 100, "R14 (LR) · SPSR", 230);
    private final TableView<Row> periph = table("Peripheral register", 130, "Value", 100, "Meaning", 230);
    private final HBox psrBits = new HBox(2);
    private final Label mode = new Label(), counters = new Label();
    private int[] previous;

    ArmPane() {
        super(10);
        setPadding(new Insets(4));
        mode.getStyleClass().add("h3");
        counters.getStyleClass().add("muted");
        VBox left = new VBox(6, mode, psrBits, regs, counters);
        VBox.setVgrow(regs, Priority.ALWAYS);
        VBox right = new VBox(6, new Label("Banked registers"), banked, new Label("LPC2148 registers"), periph);
        VBox.setVgrow(periph, Priority.ALWAYS);
        HBox.setHgrow(left, Priority.ALWAYS);
        HBox.setHgrow(right, Priority.ALWAYS);
        getChildren().addAll(left, right);
        regs.setPlaceholder(new Label("A C program runs on this board: the core registers are shown for assembly (.s) programs."));
    }

    private static TableView<Row> table(String a, double wa, String b, double wb, String c, double wc) {
        TableView<Row> t = new TableView<>();
        t.getColumns().add(col(a, Row::name, wa));
        t.getColumns().add(col(b, Row::hex, wb));
        t.getColumns().add(col(c, Row::detail, wc));
        t.getStyleClass().add("mono");
        t.setRowFactory(tv -> new TableRow<>() {
            @Override protected void updateItem(Row r, boolean empty) {
                super.updateItem(r, empty);
                getStyleClass().remove("changed-row");
                if (!empty && r != null && r.changed()) getStyleClass().add("changed-row");
            }
        });
        return t;
    }

    private static TableColumn<Row, String> col(String title, Function<Row, String> f, double w) {
        TableColumn<Row, String> c = new TableColumn<>(title);
        c.setCellValueFactory(cd -> new SimpleStringProperty(f.apply(cd.getValue())));
        c.setPrefWidth(w);
        c.setSortable(false);
        return c;
    }

    /** Data captured on the simulation thread. */
    record Snapshot(int[] regs, int[] before, boolean paused, int cpsr, int spsr, List<Row> banked, List<Row> periph, String counters, boolean asm) {}

    static Snapshot capture(Lpc2148BoardModel m) {
        Lpc2148Mcu mcu = m.lpc();
        ArmCore c = m.core();
        List<Row> bank = new ArrayList<>(), per = new ArrayList<>();
        if (c != null) {
            int[][] modes = {{ArmCore.USR}, {ArmCore.FIQ}, {ArmCore.IRQ}, {ArmCore.SVC}, {ArmCore.ABT}, {ArmCore.UND}};
            for (int[] md : modes) {
                int mo = md[0];
                String spsr = mo == ArmCore.USR ? "—" : String.format("SPSR 0x%08X", c.spsr(mo));
                bank.add(new Row(mo == ArmCore.USR ? "usr/sys" : ArmCore.shortModeName(mo), String.format("0x%08X", c.banked(mo, 13)),
                        String.format("0x%08X · %s", c.banked(mo, 14), spsr), (c.mode() == mo) || (mo == ArmCore.USR && c.mode() == ArmCore.SYS)));
            }
        }
        long[][] show = {{Lpc2148Mcu.PINSEL0}, {Lpc2148Mcu.PINSEL1}, {Lpc2148Mcu.IODIR0}, {Lpc2148Mcu.IOPIN0}, {Lpc2148Mcu.IOSET0},
                {Lpc2148Mcu.EXTINT}, {Lpc2148Mcu.EXTMODE}, {Lpc2148Mcu.VICIntEnable}, {Lpc2148Mcu.VICIRQStatus}, {Lpc2148Mcu.VICVectAddr0},
                {Lpc2148Mcu.VICVectCntl0}};
        for (long[] a : show) {
            var d = mcu.registerAt(a[0]);
            per.add(new Row(d == null ? String.format("0x%08X", a[0]) : d.name(), String.format("0x%08X", mcu.peek(a[0], 4)),
                    d == null ? "" : d.description(), false));
        }
        String cnt = c != null
                ? String.format("Cycles %,d · instructions %,d · t = %.6f s · IRQs %d · CPI %.2f", c.cycles(), c.stats().instructions,
                c.cycles() / 60e6, mcu.interruptCount(), c.stats().instructions == 0 ? 0 : c.cycles() / (double) c.stats().instructions)
                : String.format("Cycles %,d · t = %.6f s · IRQs %d (register-level C)", mcu.cycles(), mcu.timeNs() / 1e9, mcu.interruptCount());
        return new Snapshot(c == null ? null : c.snapshot(), c == null ? null : c.before(), m.asmPaused(), c == null ? 0 : c.cpsr(),
                c == null ? 0 : c.spsr(), bank, per, cnt, c != null);
    }

    void show(Snapshot s) {
        periph.getItems().setAll(s.periph());
        banked.getItems().setAll(s.banked());
        counters.setText(s.counters());
        if (!s.asm()) {
            regs.getItems().clear();
            mode.setText("LPC2148 — register-level C");
            psrBits.getChildren().clear();
            return;
        }
        int[] ref = s.paused() && s.before() != null ? s.before() : previous;
        String[] names = {"R0", "R1", "R2", "R3", "R4", "R5", "R6", "R7", "R8", "R9", "R10", "R11", "R12", "SP (R13)", "LR (R14)", "PC (R15)", "CPSR", "SPSR"};
        List<Row> rows = new ArrayList<>();
        for (int i = 0; i < 18; i++) {
            int v = s.regs()[i];
            String detail = i < 13 ? Integer.toString(v) : i == 16 ? ArmCore.flags(v) : i == 17 ? (ArmCore.validMode(s.cpsr() & 0x1F)
                    && (s.cpsr() & 0x1F) != ArmCore.USR && (s.cpsr() & 0x1F) != ArmCore.SYS ? ArmCore.describePsr(v) : "none in this mode") : "";
            if (i == 15) detail = "next instruction";
            rows.add(new Row(names[i], String.format("0x%08X", v), detail, ref != null && ref[i] != v));
        }
        regs.getItems().setAll(rows);
        previous = s.regs();
        int m = s.cpsr() & 0x1F;
        mode.setText(String.format("Mode %s (0x%02X) · CPSR 0x%08X", ArmCore.modeName(m), m, s.cpsr()));
        psrBits.getChildren().clear();
        String[] bitNames = {"N", "Z", "C", "V", "I", "F", "T", "M4", "M3", "M2", "M1", "M0"};
        int[] bitPos = {31, 30, 29, 28, 7, 6, 5, 4, 3, 2, 1, 0};
        for (int i = 0; i < bitNames.length; i++) {
            int bit = (s.cpsr() >>> bitPos[i]) & 1;
            Label l = new Label(bitNames[i] + "\n" + bit);
            l.setAlignment(Pos.CENTER);
            l.setMinWidth(30);
            l.getStyleClass().addAll("psr-bit", bit == 1 ? "psr-bit-set" : "psr-bit-clear");
            psrBits.getChildren().add(l);
        }
    }
}
