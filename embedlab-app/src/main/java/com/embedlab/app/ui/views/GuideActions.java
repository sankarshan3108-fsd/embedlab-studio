package com.embedlab.app.ui.views;

import com.embedlab.app.AppContext;
import com.embedlab.app.session.NewPracticals;
import com.embedlab.app.session.PracticalSession;
import com.embedlab.app.ui.Dialogs;
import com.embedlab.app.ui.MainWindow;
import com.embedlab.app.ui.Theme;
import com.embedlab.app.ui.Toasts;
import com.embedlab.assess.progress.ProgressStore;
import com.embedlab.circuit.model.Schematic.PlacedComponent;
import com.embedlab.content.labmanual.Experiment;
import com.embedlab.workspace.check.CircuitChecker;
import com.embedlab.workspace.model.Practical;
import javafx.geometry.Insets;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.VBox;
import javafx.stage.Stage;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** What the guide's buttons do: create the practical, copy programs into it, and check the circuit. */
public final class GuideActions {
    private GuideActions() {}

    static final Map<String, String> TYPES = Map.of("ESP32", "ESP32_DEVKIT", "UNO", "ARDUINO_UNO", "LPC2148", "LPC2148", "FPGA", "FPGA_BOARD", "ARM7", "ARM7_CORE");

    /** A blank practical titled after the experiment, with only its board(s) placed. */
    public static Practical blankFor(Experiment e) {
        List<NewPracticals.Board> boards = new ArrayList<>();
        for (String b : e.boards) { NewPracticals.Board nb = NewPracticals.Board.fromManualId(b); if (nb != null) boards.add(nb); }
        Practical p = NewPracticals.blank("Exp " + e.number + " — " + e.shortTitle, boards);
        p.experimentId = e.id;
        p.record.practicalTitle = e.title;
        com.embedlab.app.record.RecordDrafts.fill(p.practicum, e);      // record sections I–X, XVII–XIX start as drafts
        return p;
    }

    static void newPractical(AppContext ctx, MainWindow window, Experiment e) {
        Practical p = blankFor(e);
        window.fileActions().openUnsaved(p);
        ctx.progress().experimentStep(e.id, ProgressStore.Step.PRACTICAL_BUILT, "Started a practical for Exp " + e.number);
        Toasts.info("New practical for Exp " + e.number + ": build the circuit, then press 'Check my circuit' in the guide.");
    }

    /** The open practical if it belongs to this experiment (or has the right boards); otherwise null. */
    private static PracticalSession sessionFor(AppContext ctx, Experiment e) {
        PracticalSession s = ctx.session();
        if (s == null) return null;
        Practical p = s.practical();
        if (e.id.equals(p.experimentId)) return s;
        for (String b : e.boards) if (p.schematic.components.stream().noneMatch(c -> c.type.equals(TYPES.get(b)))) return null;
        return s;
    }

    static void copyIntoPractical(AppContext ctx, MainWindow window, Experiment e, Experiment.Code code, String which) {
        PracticalSession s = sessionFor(ctx, e);
        if (s == null) {
            if (!Dialogs.confirm("Copy into my practical", "No practical for Exp " + e.number + " is open. Create one now (with only the board"
                    + (e.boards.size() > 1 ? "s" : "") + " placed) and copy the program into it?")) return;
            newPractical(ctx, window, e);
            s = ctx.session();
            if (s == null) return;
        }
        window.fileActions().flush();                          // keep what the student typed in the editors
        Practical p = s.practical();
        String board = code.board == null || code.board.isBlank() ? e.boards.get(0) : code.board;
        String msg = put(p, board, which, code.fileName, code.text, code.language);
        if (code.secondaryText != null) msg += "; " + put(p, code.secondaryBoard, which, code.secondaryFileName, code.secondaryText, "cpp");
        s.markDirty();
        window.refreshPractical();
        Toasts.ok(msg);
    }

    /** Write a program into the board's Static or Dynamic file (renaming the file when the language changes). */
    static String put(Practical p, String board, String which, String fileName, String text, String language) {
        PlacedComponent comp = p.schematic.components.stream().filter(c -> c.type.equals(TYPES.get(board))).findFirst().orElse(null);
        if (comp == null) return "the practical has no " + GuidePage.boardName(board) + " — add one to copy " + fileName;
        String key = which.equals("dynamic") ? "programDynamic" : "program";
        String current = comp.props.getOrDefault(key, "");
        String ext = fileName.substring(fileName.lastIndexOf('.'));
        String name = current;
        if (current.isBlank() || !current.toLowerCase(Locale.ROOT).endsWith(ext)) {
            String base = current.isBlank() ? comp.id.toLowerCase(Locale.ROOT) + "_" + which : current.substring(0, current.lastIndexOf('.') < 0 ? current.length() : current.lastIndexOf('.'));
            name = NewPracticals.uniqueName(p, base + ext);
            if (!current.isBlank()) p.sources.removeIf(f -> f.name.equals(current) && f.text.contains("program —"));     // replace the untouched template
        }
        String lang = switch (language) { case "asm" -> "arm-asm"; default -> language; };
        String n = name;
        Practical.SourceFile f = p.source(n).orElse(null);
        if (f == null) { f = new Practical.SourceFile(n, lang, text); p.sources.add(f); }
        else { f.text = text; f.language = lang; }
        comp.props.put(key, n);
        comp.props.put("active", which);
        return (which.equals("dynamic") ? "Dynamic" : "Static") + " program copied to " + comp.id + " (" + n + ")";
    }

    // ------------------------------------------------------------------ Check my circuit

    static List<CircuitChecker.Part> parts(Experiment e) {
        Map<String, Integer> count = new LinkedHashMap<>();
        Map<String, String> names = new LinkedHashMap<>();
        for (Experiment.Component c : e.components) {
            if (c.type == null || c.type.equals("GROUND")) continue;
            if (c.spec != null && c.spec.toLowerCase(Locale.ROOT).contains("optional")) continue;
            int q;
            try { q = Integer.parseInt(c.quantity.trim()); } catch (NumberFormatException ex) { q = 1; }
            count.merge(c.type, q, Integer::sum);
            names.putIfAbsent(c.type, c.name);
        }
        List<CircuitChecker.Part> out = new ArrayList<>();
        count.forEach((t, n) -> out.add(new CircuitChecker.Part(t, n, names.get(t))));
        return out;
    }

    static List<CircuitChecker.Connection> connections(Experiment e) {
        List<CircuitChecker.Connection> out = new ArrayList<>();
        for (Experiment.Connection c : e.connections) out.add(new CircuitChecker.Connection(c.from, c.to, c.via, c.note));
        return out;
    }

    static void checkCircuit(AppContext ctx, MainWindow window, Experiment e) {
        PracticalSession s = ctx.session();
        if (s == null) {
            Dialogs.info("Check my circuit", "Open your practical for Exp " + e.number + " first (or press 'New practical for this experiment').");
            return;
        }
        CircuitChecker.Report r = new CircuitChecker(s.practical().schematic, ctx.registry()).check(parts(e), connections(e));
        boolean partsOk = r.findings().stream().filter(f -> f.text().endsWith("placed.") || f.text().startsWith("Missing") || f.text().startsWith("Only"))
                .allMatch(CircuitChecker.Finding::ok);
        if (partsOk) ctx.progress().experimentStep(e.id, ProgressStore.Step.PRACTICAL_BUILT, "Built the circuit of Exp " + e.number);
        if (r.passed()) ctx.progress().experimentStep(e.id, ProgressStore.Step.CIRCUIT_CHECKED, "Circuit of Exp " + e.number + " matches the reference");
        VBox list = new VBox(6);
        list.setPadding(new Insets(12));
        Label head = new Label(r.passed() ? "Your circuit matches the reference connections."
                : r.problems() + " thing" + (r.problems() == 1 ? "" : "s") + " to fix — layout, part names and wire routes do not matter, only the connections.");
        head.setWrapText(true);
        head.getStyleClass().add("h3");
        list.getChildren().add(head);
        if (e.connections.isEmpty()) list.getChildren().add(new Label("This experiment has no external wiring: the board alone is enough."));
        for (CircuitChecker.Finding f : r.findings()) {
            Label l = new Label((f.ok() ? "✓  " : "✗  ") + f.text());
            l.setWrapText(true);
            l.getStyleClass().add(f.ok() ? "check-ok" : "check-bad");
            list.getChildren().add(l);
        }
        Button close = new Button("Close");
        Stage st = new Stage();
        close.setOnAction(x -> st.close());
        BorderPane root = new BorderPane(new ScrollPane(list));
        HBox bar = new HBox(close);
        bar.setPadding(new Insets(8, 12, 12, 12));
        root.setBottom(bar);
        st.initOwner(window.stage());
        st.setTitle("Check my circuit — Exp " + e.number);
        Scene sc = new Scene(root, 640, 520);
        Theme.style(sc);
        st.setScene(sc);
        st.show();
    }
}
