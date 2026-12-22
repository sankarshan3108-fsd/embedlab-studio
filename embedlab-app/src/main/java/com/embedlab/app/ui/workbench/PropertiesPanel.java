package com.embedlab.app.ui.workbench;

import com.embedlab.app.ui.MainWindow;
import com.embedlab.app.ui.practical.PracticalContext;
import com.embedlab.app.ui.views.CourseView;
import com.embedlab.circuit.api.ComponentDefinition;
import com.embedlab.circuit.api.ComponentModel;
import com.embedlab.circuit.api.Datasheet;
import com.embedlab.circuit.api.PinDef;
import com.embedlab.circuit.api.PropertyDef;
import com.embedlab.circuit.model.Schematic;
import com.embedlab.circuit.model.Schematic.PlacedComponent;
import com.embedlab.circuit.render.SchematicRenderer;
import com.embedlab.core.Units;
import com.embedlab.core.calc.Formulas;
import com.embedlab.workspace.model.Practical;
import javafx.geometry.Insets;
import javafx.scene.Node;
import javafx.scene.control.CheckBox;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Hyperlink;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.Separator;
import javafx.scene.control.Slider;
import javafx.scene.control.TextField;
import javafx.scene.control.TitledPane;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.scene.shape.Rectangle;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/** Right-hand panel: properties, live readouts, datasheet card and context hints for the selection. */
final class PropertiesPanel extends ScrollPane {

    interface Callbacks {
        /** Before a property edit (for undo). */
        void beforeEdit();
        /** A property was changed in the document. */
        void propertyChanged(PlacedComponent c, PropertyDef def, String value);
        /** The reference designator was renamed. */
        void renamed();
        void labelChanged();
    }

    private final PracticalContext ctx;
    private final Callbacks cb;
    private final VBox box = new VBox(8);
    private final VBox readouts = new VBox(2);
    private PlacedComponent shown;

    PropertiesPanel(PracticalContext ctx, Callbacks cb) {
        this.ctx = ctx;
        this.cb = cb;
        box.getStyleClass().add("properties-pane");
        setContent(box);
        setFitToWidth(true);
        setPrefWidth(290);
        setMinWidth(240);
        show(Set.of());
    }

    void show(Set<String> selection) {
        box.getChildren().clear();
        shown = null;
        Schematic s = ctx.practical().schematic;
        if (selection.size() == 1) {
            String id = selection.iterator().next();
            var comp = s.component(id);
            if (comp.isPresent()) { showComponent(comp.get()); return; }
            var label = s.labels.stream().filter(l -> l.id.equals(id)).findFirst();
            if (label.isPresent()) { showLabel(label.get()); return; }
            var wire = s.wires.stream().filter(w -> w.id.equals(id)).findFirst();
            if (wire.isPresent()) { showWire(wire.get()); return; }
        }
        if (selection.size() > 1) {
            box.getChildren().addAll(title(selection.size() + " items selected"),
                    hint("R rotates, F flips, Delete removes, " + com.embedlab.core.Platform.shortcutKeyName()
                            + "+C / +V copies and pastes. Use Align in the toolbar to line parts up."));
            return;
        }
        box.getChildren().addAll(title("Workbench"),
                hint("Drag parts from the palette, or click a part then click the canvas. Drag from a pin to draw a wire."),
                hint("Select a part to edit its properties and read its datasheet card."),
                new Separator(), legend(), new Separator(),
                hint(com.embedlab.circuit.sim.CircuitEngine.MODEL_NOTE));
    }

    /** Refresh live readouts (called every frame while simulating). */
    void refreshLive() {
        if (shown == null) return;
        readouts.getChildren().clear();
        SchematicRenderer.Live live = ctx.sim().live();
        if (live == null) return;
        ComponentModel m = live.model(shown.id);
        if (m == null) return;
        Label h = new Label("Live readings");
        h.getStyleClass().add("section-title");
        readouts.getChildren().add(h);
        for (ComponentModel.Readout r : m.readouts(live.now())) {
            Label l = new Label((r.label().isBlank() ? "Value" : r.label()) + ": " + r.value());
            l.getStyleClass().add("mono");
            readouts.getChildren().add(l);
        }
        ComponentDefinition d = ctx.registry().find(shown.type).orElse(null);
        if (d != null) {
            for (PinDef p : d.pins(shown)) {
                Label l = new Label(p.name() + ": " + Units.format(live.pinVoltage(shown.id, p.name()), "V"));
                l.getStyleClass().addAll("mono", "muted");
                readouts.getChildren().add(l);
            }
        }
    }

    private void showComponent(PlacedComponent c) {
        shown = c;
        ComponentDefinition d = ctx.registry().find(c.type).orElse(null);
        if (d == null) {
            box.getChildren().addAll(title(c.id), hint("Unknown component type " + c.type + "."));
            return;
        }
        box.getChildren().add(title(c.id + " — " + d.displayName()));
        Label sum = new Label(d.summary());
        sum.setWrapText(true);
        sum.getStyleClass().add("muted");
        box.getChildren().add(sum);

        // Each property: label on its own line, editor at full panel width, so values are never clipped.
        VBox fields = new VBox(8);
        TextField idField = new TextField(c.id);
        idField.setTooltip(new Tooltip("Reference designator (unique name), e.g. R1, D2, U1."));
        Label idErr = new Label();
        idErr.getStyleClass().add("erc-warning");
        idField.setOnAction(e -> rename(c, idField, idErr));
        idField.focusedProperty().addListener((o, a, f) -> { if (!f) rename(c, idField, idErr); });
        fields.getChildren().add(field("Name", null, idField, idErr));
        for (PropertyDef p : d.properties()) {
            String label = p.label() + (p.unit().isBlank() ? "" : " (" + p.unit() + ")");
            fields.getChildren().add(field(label, p.help(), editor(c, p)));
        }
        box.getChildren().add(fields);

        // context hint: LED resistor calculator
        if (c.type.equals("LED")) box.getChildren().add(ledCalculator(c));

        box.getChildren().add(readouts);
        refreshLive();

        Hyperlink learn = new Hyperlink("Learn more about " + d.displayName() + " →");
        learn.setOnAction(e -> {
            var topic = ctx.app().content().topicForTag(d.learnMoreTag());
            if (topic.isPresent()) {
                ctx.window().navigate(MainWindow.Nav.COURSE);
                ((CourseView) ctx.window().view(MainWindow.Nav.COURSE)).openTopic(topic.get().id);
            } else {
                ctx.window().navigate(MainWindow.Nav.COURSE);
            }
        });
        box.getChildren().add(learn);
        box.getChildren().add(datasheet(d.datasheet()));
    }

    /** A labelled property row: caption above, editor stretched to the full width. */
    private static Node field(String caption, String help, Node... editors) {
        Label l = new Label(caption);
        l.setWrapText(true);
        l.setStyle("-fx-font-weight: bold; -fx-font-size: 0.92em;");
        if (help != null && !help.isBlank()) {
            Tooltip tip = new Tooltip(help);
            tip.setWrapText(true);
            tip.setMaxWidth(340);
            l.setTooltip(tip);
        }
        VBox v = new VBox(3, l);
        for (Node e : editors) {
            if (e instanceof Region r) r.setMaxWidth(Double.MAX_VALUE);
            v.getChildren().add(e);
        }
        return v;
    }

    private void rename(PlacedComponent c, TextField f, Label err) {
        String n = f.getText().trim();
        if (n.equals(c.id)) { err.setText(""); return; }
        if (!n.matches("[A-Za-z][A-Za-z0-9_]{0,15}")) {
            err.setText("Use letters/digits, starting with a letter.");
            return;
        }
        if (ctx.practical().schematic.component(n).isPresent()) {
            err.setText(n + " is already used.");
            return;
        }
        err.setText("");
        cb.beforeEdit();
        c.id = n;
        cb.renamed();
    }

    private Node editor(PlacedComponent c, PropertyDef p) {
        String value = c.props.getOrDefault(p.key(), p.defaultValue());
        switch (p.type()) {
            case CHOICE -> {
                ComboBox<String> cb2 = new ComboBox<>();
                cb2.getItems().addAll(p.choices());
                cb2.setValue(value);
                cb2.setMaxWidth(Double.MAX_VALUE);
                cb2.valueProperty().addListener((o, a, b) -> { if (b != null) commit(c, p, b); });
                return cb2;
            }
            case BOOL -> {
                CheckBox ch = new CheckBox();
                ch.setSelected(Boolean.parseBoolean(value));
                ch.selectedProperty().addListener((o, a, b) -> commit(c, p, Boolean.toString(b)));
                return ch;
            }
            case PROGRAM -> {
                ComboBox<String> files = new ComboBox<>();
                for (Practical.SourceFile f : ctx.practical().sources) files.getItems().add(f.name);
                files.setValue(value);
                files.setMaxWidth(Double.MAX_VALUE);
                files.setPromptText("(no program)");
                files.valueProperty().addListener((o, a, b) -> { if (b != null) commit(c, p, b); });
                return files;
            }
            case TEXT -> {
                TextField tf = new TextField(value);
                tf.setOnAction(e -> commit(c, p, tf.getText()));
                tf.focusedProperty().addListener((o, a, f) -> { if (!f && !tf.getText().equals(c.props.getOrDefault(p.key(), ""))) commit(c, p, tf.getText()); });
                return tf;
            }
            default -> {
                TextField tf = new TextField(value);
                Label err = new Label();
                err.getStyleClass().add("erc-warning");
                err.setWrapText(true);
                Runnable apply = () -> {
                    String t = tf.getText().trim();
                    if (t.equals(c.props.getOrDefault(p.key(), ""))) { err.setText(""); return; }
                    if (t.isEmpty() && p.defaultValue().isEmpty()) { err.setText(""); commit(c, p, ""); return; }
                    try {
                        double v = Units.parse(t);
                        if (!Double.isNaN(p.min()) && (v < p.min() || v > p.max())) {
                            err.setText("Must be between " + fmt(p.min()) + " and " + fmt(p.max()) + ".");
                            return;
                        }
                        err.setText("");
                        commit(c, p, t);
                    } catch (NumberFormatException ex) {
                        err.setText(ex.getMessage());
                    }
                };
                tf.setOnAction(e -> apply.run());
                tf.focusedProperty().addListener((o, a, f) -> { if (!f) apply.run(); });
                if (p.live() && !Double.isNaN(p.min())) {
                    Slider sl = new Slider(p.min(), p.max(), Units.parseOr(value, p.min()));
                    sl.setTooltip(new Tooltip("Adjustable while the simulation runs"));
                    sl.valueProperty().addListener((o, a, b) -> {
                        String v = fmt(Math.round(b.doubleValue() * 100) / 100.0);
                        tf.setText(v);
                        if (!sl.isValueChanging()) commit(c, p, v);
                        else liveOnly(c, p, v);
                    });
                    sl.valueChangingProperty().addListener((o, a, changing) -> {
                        if (!changing) commit(c, p, tf.getText());
                    });
                    return new VBox(3, tf, sl, err);
                }
                return new VBox(3, tf, err);
            }
        }
    }

    private static String fmt(double v) {
        return v == Math.rint(v) ? String.valueOf((long) v) : String.valueOf(v);
    }

    private void commit(PlacedComponent c, PropertyDef p, String value) {
        if (value.equals(c.props.get(p.key()))) return;
        cb.beforeEdit();
        c.props.put(p.key(), value);
        cb.propertyChanged(c, p, value);
    }

    /** While dragging a slider: update the running simulation without creating undo steps. */
    private void liveOnly(PlacedComponent c, PropertyDef p, String value) {
        c.props.put(p.key(), value);
        if (ctx.sim().active()) {
            String id = c.id;
            ctx.sim().post(e -> e.setProperty(id, p.key(), value));
        }
    }

    private Node ledCalculator(PlacedComponent c) {
        VBox v = new VBox(4);
        v.setPadding(new Insets(6));
        v.setStyle("-fx-border-color: -el-panel-border; -fx-border-radius: 6;");
        Label t = new Label("LED resistor calculator  R = (Vs − Vf) / If");
        t.setStyle("-fx-font-weight: bold;");
        TextField vs = new TextField("5"), vf = new TextField(), iF = new TextField("10m");
        String color = c.prop("color", "red");
        vf.setText(switch (color) { case "yellow" -> "2.1"; case "green" -> "2.2"; case "blue", "white" -> "3.1"; default -> "2.0"; });
        Label out = new Label();
        out.getStyleClass().add("mono");
        Runnable calc = () -> {
            try {
                double r = Formulas.ledResistor(Units.parse(vs.getText()), Units.parse(vf.getText()), Units.parse(iF.getText()));
                double std = nearestE12Above(r);
                out.setText("R = " + Units.format(r, "Ω") + " → use " + Units.format(std, "Ω"));
            } catch (RuntimeException e) {
                out.setText(e.getMessage());
            }
        };
        vs.textProperty().addListener(o -> calc.run());
        vf.textProperty().addListener(o -> calc.run());
        iF.textProperty().addListener(o -> calc.run());
        calc.run();
        GridPane g = new GridPane();
        g.setHgap(6);
        g.setVgap(4);
        g.addRow(0, new Label("Vs (V)"), vs);
        g.addRow(1, new Label("Vf (V)"), vf);
        g.addRow(2, new Label("If (A)"), iF);
        v.getChildren().addAll(t, g, out);
        return v;
    }

    static double nearestE12Above(double r) {
        double[] e12 = {1.0, 1.2, 1.5, 1.8, 2.2, 2.7, 3.3, 3.9, 4.7, 5.6, 6.8, 8.2};
        double decade = Math.pow(10, Math.floor(Math.log10(r)));
        for (int k = 0; k < 2; k++) {
            for (double e : e12) if (e * decade >= r * 0.999) return e * decade;
            decade *= 10;
        }
        return r;
    }

    private void showWire(Schematic.Wire w) {
        var nl = com.embedlab.circuit.netlist.NetlistBuilder.build(ctx.practical().schematic, ctx.registry());
        int net = nl.netOfWire(w.id);
        box.getChildren().addAll(title("Wire"), new Label("Net: " + nl.netName(net)));
        List<String> pins = new ArrayList<>();
        if (net >= 0) nl.net(net).pins().forEach(pr -> pins.add(pr.toString()));
        Label conn = new Label("Connects: " + (pins.isEmpty() ? "(nothing)" : String.join(", ", pins)));
        conn.setWrapText(true);
        box.getChildren().addAll(conn, hint("Use the Label tool (L) to give this net a name such as SDA or LED_PIN."));
    }

    private void showLabel(Schematic.NetLabel l) {
        TextField name = new TextField(l.name);
        Runnable apply = () -> {
            String n = name.getText().trim();
            if (n.isEmpty() || n.equals(l.name)) return;
            cb.beforeEdit();
            l.name = n;
            cb.labelChanged();
        };
        name.setOnAction(e -> apply.run());
        name.focusedProperty().addListener((o, a, f) -> { if (!f) apply.run(); });
        box.getChildren().addAll(title("Net label"), new Label("Name"), name,
                hint("All labels with the same name are one net, even without a wire between them."));
    }

    private static Node datasheet(Datasheet ds) {
        VBox v = new VBox(4);
        v.getStyleClass().add("datasheet");
        if (ds == null) return v;
        Label part = new Label(ds.partNumber());
        part.setStyle("-fx-font-weight: bold;");
        Label desc = new Label(ds.description());
        desc.setWrapText(true);
        v.getChildren().addAll(part, desc, sub("Pin-out"));
        for (String p : ds.pinout()) v.getChildren().add(bullet(p));
        v.getChildren().add(sub("Key specs"));
        for (String p : ds.specs()) v.getChildren().add(bullet(p));
        v.getChildren().addAll(sub("Typical application"), wrap(ds.application()));
        TitledPane tp = new TitledPane("Datasheet card", v);
        tp.setExpanded(true);
        return tp;
    }

    private static Label sub(String s) {
        Label l = new Label(s);
        l.setStyle("-fx-font-weight: bold; -fx-padding: 4 0 0 0;");
        return l;
    }

    private static Label bullet(String s) { return wrap("• " + s); }

    private static Label wrap(String s) {
        Label l = new Label(s);
        l.setWrapText(true);
        return l;
    }

    private static Label title(String s) {
        Label l = new Label(s);
        l.getStyleClass().add("section-title");
        l.setWrapText(true);
        return l;
    }

    private static Label hint(String s) {
        Label l = new Label(s);
        l.setWrapText(true);
        l.getStyleClass().add("hint");
        return l;
    }

    private static Node legend() {
        VBox v = new VBox(4, sub("Wire colours while running"));
        v.getChildren().addAll(swatch(SchematicRenderer.HIGH, "HIGH (≥ 2.0 V)"), swatch(SchematicRenderer.LOW, "LOW (≤ 0.8 V)"),
                swatch(SchematicRenderer.ANALOG, "Analog / in between"), swatch(SchematicRenderer.HIGHZ, "Hi-Z (floating)"),
                swatch(SchematicRenderer.CONFLICT, "X — outputs in conflict"));
        return v;
    }

    private static Node swatch(String token, String text) {
        javafx.scene.shape.Line r = new javafx.scene.shape.Line(0, 0, 24, 0);
        r.setStroke(javafx.scene.paint.Color.web(com.embedlab.app.ui.Theme.c(token)));
        com.embedlab.circuit.sim.NetState.Kind k = switch (token) {
            case "wire-high" -> com.embedlab.circuit.sim.NetState.Kind.HIGH;
            case "wire-low" -> com.embedlab.circuit.sim.NetState.Kind.LOW;
            case "wire-hiz" -> com.embedlab.circuit.sim.NetState.Kind.HIGH_Z;
            case "wire-conflict" -> com.embedlab.circuit.sim.NetState.Kind.CONFLICT;
            default -> com.embedlab.circuit.sim.NetState.Kind.ANALOG;
        };
        for (double d : SchematicRenderer.wireDash(k)) r.getStrokeDashArray().add(d);
        r.setStrokeWidth(SchematicRenderer.wireWidth(k));
        HBox h = new HBox(8, r, new Label(text));
        h.setStyle("-fx-alignment: center-left;");
        return h;
    }
}
