package com.embedlab.app.ui.practical;

import com.embedlab.clang.ast.Ast;
import com.embedlab.mcu.McuCore;
import com.embedlab.workspace.boards.ProgrammableModel;
import com.embedlab.workspace.sim.SimulationRunner;
import javafx.geometry.Insets;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.ListView;
import javafx.scene.control.SplitPane;
import javafx.scene.control.TextArea;
import javafx.scene.control.TextField;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.VBox;

import java.util.List;

/** Bottom-dock Memory view: hex dump of the selected board's memory plus the addresses of global variables. */
final class MemoryPane extends BorderPane {

    private final PracticalContext ctx;
    private final ComboBox<String> board = new ComboBox<>();
    private final TextField addr = new TextField("0x3FFB0000");
    private final TextArea dump = new TextArea();
    private final ListView<String> globals = new ListView<>();
    private final ComboBox<String> space = new ComboBox<>();
    private final Label mapHint = new Label("Run the simulation to see the board's memory map.");
    private String lastType = "";
    private long lastRefresh;

    MemoryPane(PracticalContext ctx) {
        this.ctx = ctx;
        dump.setEditable(false);
        dump.getStyleClass().add("mono");
        addr.setPrefColumnCount(11);
        addr.setOnAction(e -> { lastRefresh = 0; refresh(); });
        space.setOnAction(e -> { lastRefresh = 0; refresh(); });
        board.setOnAction(e -> { lastRefresh = 0; refresh(); });
        HBox top = new HBox(8, new Label("Board"), board, space, new Label("Address"), addr, mapHint);
        top.setPadding(new Insets(4));
        globals.setPlaceholder(new Label("Global variables appear after Run."));
        globals.setOnMouseClicked(e -> {
            String s = globals.getSelectionModel().getSelectedItem();
            if (s != null && s.contains("@ ")) { addr.setText(s.substring(s.indexOf("@ ") + 2).split(" ")[0]); lastRefresh = 0; refresh(); }
        });
        VBox side = new VBox(4, new Label("Globals (click to view)"), globals);
        side.setPadding(new Insets(4));
        SplitPane sp = new SplitPane(dump, side);
        sp.setDividerPositions(0.7);
        setTop(top);
        setCenter(sp);
        ctx.sim().onFrame(this::refresh);
        ctx.sim().onActiveChanged(a -> refreshBoards());
        refreshBoards();
    }

    private void refreshBoards() {
        List<String> ids = ctx.practical().schematic.components.stream().filter(c -> c.props.containsKey("program")).map(c -> c.id).toList();
        String keep = board.getValue();
        board.getItems().setAll(ids);
        board.setValue(keep != null && ids.contains(keep) ? keep : ids.isEmpty() ? null : ids.get(0));
        lastRefresh = 0;
        refresh();
    }

    private void refresh() {
        long now = System.currentTimeMillis();
        if (now - lastRefresh < 300 || getScene() == null) return;
        lastRefresh = now;
        SimulationRunner r = ctx.sim().runner();
        space.setVisible(false);
        space.setManaged(false);
        if (r == null || board.getValue() == null || !(r.engine().model(board.getValue()) instanceof ProgrammableModel m)) {
            dump.setText("Run the simulation to inspect a board's memory.");
            globals.getItems().clear();
            return;
        }
        McuCore mcu = m.mcu();
        var mm = mcu.memory();
        String type = mcu.name() + mm.sramBase();
        if (!lastType.equals(type)) {
            lastType = type;
            mapHint.setText(String.format("SRAM 0x%08X–0x%08X (globals from the bottom, stack from the top) · constants 0x%08X", mm.sramBase(), mm.sramEnd() - 1, mm.flashBase()));
            addr.setText(String.format("0x%08X", mm.sramBase()));
            if (m instanceof com.embedlab.workspace.boards.Lpc2148BoardModel lm && lm.core() != null) {
                // assembly: the Exp 8 buffers (input 0x40000100, output 0x40000200); code is in flash from 0x00000000
                addr.setText("0x40000100");
                mapHint.setText("Flash (code) 0x00000000–0x0007FFFF · SRAM 0x40000000–0x40007FFF (Exp 8 buffers 0x40000100 / 0x40000200; "
                        + "stacks at the top) · peripherals 0xE0000000 · VIC 0xFFFFF000");
            }
        }
        long base;
        try {
            base = Long.decode(addr.getText().trim()) & ~0xFL;
        } catch (NumberFormatException e) {
            dump.setText("Address must be a number like 0x3FFB0000.");
            return;
        }
        StringBuilder sb = new StringBuilder();
        for (int row = 0; row < 16; row++) {
            long a = base + row * 16L;
            StringBuilder ascii = new StringBuilder();
            sb.append(String.format("%08X  ", a));
            for (int i = 0; i < 16; i++) {
                try {
                    int b = (int) mcu.peek(a + i, 1);
                    sb.append(String.format("%02X ", b));
                    ascii.append(b >= 32 && b < 127 ? (char) b : '.');
                } catch (RuntimeException ex) {
                    sb.append("-- ");
                    ascii.append(' ');
                }
                if (i == 7) sb.append(' ');
            }
            sb.append(' ').append(ascii).append('\n');
        }
        dump.setText(sb.toString());
        if (m.program() != null) {
            List<String> g = m.program().globals().stream()
                    .map((Ast.Var v) -> v.name + "  @ " + String.format("0x%08X", v.address) + "  (" + v.type.name() + ", " + v.type.size() + " B)")
                    .toList();
            if (!g.equals(globals.getItems())) globals.getItems().setAll(g);
        }
    }
}
