package com.embedlab.app.ui.practical;

import com.embedlab.app.ui.views.CourseView;
import com.embedlab.app.ui.MainWindow;
import com.embedlab.vmcu.RegisterDef;
import com.embedlab.vmcu.Vmcu;
import com.embedlab.vmcu.VmcuRegisters;
import com.embedlab.workspace.boards.VmcuBoardModel;
import com.embedlab.workspace.sim.SimulationRunner;
import javafx.beans.property.SimpleStringProperty;
import javafx.collections.FXCollections;
import javafx.collections.transformation.FilteredList;
import javafx.geometry.Insets;
import javafx.scene.control.Button;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Hyperlink;
import javafx.scene.control.Label;
import javafx.scene.control.SplitPane;
import javafx.scene.control.TableCell;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableView;
import javafx.scene.control.TextField;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.VBox;

import java.util.List;
import java.util.Locale;

/** Bottom-dock Registers view: every VMCU register, live, decoded bit by bit; single-bit fields editable while paused. */
final class RegistersPane extends BorderPane {

    private final PracticalContext ctx;
    private final ComboBox<String> board = new ComboBox<>();
    private final FilteredList<RegisterDef> regs = new FilteredList<>(FXCollections.observableArrayList(VmcuRegisters.all()));
    private final TableView<RegisterDef> table = new TableView<>(regs);
    private final TableView<RegisterDef.Field> fields = new TableView<>();
    private final Label info = new Label();
    private long lastRefresh;

    RegistersPane(PracticalContext ctx) {
        this.ctx = ctx;
        TextField filter = new TextField();
        filter.setPromptText("Filter: GPIOA, TIM0, NVIC…");
        filter.textProperty().addListener((o, a, b) -> {
            String q = b.toUpperCase(Locale.ROOT).trim();
            regs.setPredicate(r -> q.isEmpty() || r.name().contains(q) || r.peripheral().contains(q));
        });
        HBox top = new HBox(8, new Label("Board"), board, filter, info);
        top.setPadding(new Insets(4));
        info.getStyleClass().add("muted");

        TableColumn<RegisterDef, String> name = col("Register", r -> r.name(), 140);
        TableColumn<RegisterDef, String> addr = col("Address", RegisterDef::addressHex, 100);
        TableColumn<RegisterDef, String> val = col("Value", this::valueOf, 110);
        TableColumn<RegisterDef, String> acc = col("Access", r -> r.access().label, 110);
        TableColumn<RegisterDef, String> desc = col("Description", RegisterDef::description, 420);
        val.setCellFactory(c -> new TableCell<>() {
            @Override protected void updateItem(String s, boolean empty) {
                super.updateItem(s, empty);
                setText(empty ? null : s);
                getStyleClass().add("mono");
            }
        });
        table.getColumns().setAll(List.of(name, addr, val, acc, desc));
        table.getSelectionModel().selectedItemProperty().addListener((o, a, b) -> showFields(b));
        table.setPlaceholder(new Label("Add a VMCU board and press Run to see its registers."));

        TableColumn<RegisterDef.Field, String> fname = new TableColumn<>("Field");
        fname.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().name()));
        TableColumn<RegisterDef.Field, String> bits = new TableColumn<>("Bits");
        bits.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().bits()));
        TableColumn<RegisterDef.Field, String> fval = new TableColumn<>("Value");
        fval.setCellValueFactory(c -> new SimpleStringProperty(fieldValue(c.getValue())));
        fval.setCellFactory(c -> new TableCell<>() {
            @Override protected void updateItem(String s, boolean empty) {
                super.updateItem(s, empty);
                setGraphic(null);
                setText(null);
                if (empty || s == null) return;
                RegisterDef.Field f = getTableView().getItems().get(getIndex());
                RegisterDef r = table.getSelectionModel().getSelectedItem();
                boolean editable = f.width() == 1 && r != null && r.access() != RegisterDef.Access.RO && paused();
                if (editable) {
                    Button b = new Button(s);
                    b.setTooltip(new Tooltip("Click to toggle this bit (only while paused)"));
                    b.getStyleClass().add(s.equals("1") ? "bit-on" : "bit-off");
                    b.setOnAction(e -> toggle(r, f));
                    setGraphic(b);
                } else setText(s);
            }
        });
        TableColumn<RegisterDef.Field, String> fdesc = new TableColumn<>("Meaning");
        fdesc.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().description()));
        fdesc.setPrefWidth(320);
        fields.getColumns().setAll(List.of(fname, bits, fval, fdesc));
        fields.setPlaceholder(new Label("Select a register to see its bit fields."));
        fields.getStyleClass().add("register-table");

        Hyperlink learn = new Hyperlink("Learn more about this peripheral →");
        learn.setOnAction(e -> {
            RegisterDef r = table.getSelectionModel().getSelectedItem();
            String tag = r == null ? "peripheral:GPIO" : "register:" + r.name();
            var t = ctx.app().content().topicForTag(tag).or(() -> ctx.app().content().topicForTag("peripheral:"
                    + (r == null ? "GPIO" : r.peripheral().replaceAll("[0-9]", "").replace("GPIOA", "GPIO").replace("GPIOB", "GPIO").replace("GPIOC", "GPIO"))));
            ctx.window().navigate(MainWindow.Nav.COURSE);
            t.ifPresent(topic -> ((CourseView) ctx.window().view(MainWindow.Nav.COURSE)).openTopic(topic.id));
        });
        VBox right = new VBox(4, fields, learn);
        SplitPane sp = new SplitPane(table, right);
        sp.setDividerPositions(0.6);
        setTop(top);
        setCenter(sp);
        ctx.sim().onFrame(this::refresh);
        ctx.sim().onPaused(() -> { lastRefresh = 0; refresh(); });
        ctx.sim().onActiveChanged(a -> refreshBoards());
        refreshBoards();
    }

    private static <T> TableColumn<RegisterDef, String> col(String title, java.util.function.Function<RegisterDef, String> f, double w) {
        TableColumn<RegisterDef, String> c = new TableColumn<>(title);
        c.setCellValueFactory(x -> new SimpleStringProperty(f.apply(x.getValue())));
        c.setPrefWidth(w);
        return c;
    }

    private void refreshBoards() {
        String keep = board.getValue();
        List<String> ids = ctx.practical().schematic.components.stream().filter(c -> c.type.equals("VMCU_BOARD")).map(c -> c.id).toList();
        board.getItems().setAll(ids);
        board.setValue(keep != null && ids.contains(keep) ? keep : ids.isEmpty() ? null : ids.get(0));
        refresh();
    }

    private Vmcu mcu() {
        SimulationRunner r = ctx.sim().runner();
        if (r == null || board.getValue() == null) return null;
        return r.engine().model(board.getValue()) instanceof VmcuBoardModel m ? m.mcu() : null;
    }

    private boolean paused() {
        SimulationRunner r = ctx.sim().runner();
        return r != null && r.state() != SimulationRunner.State.RUNNING;
    }

    private String valueOf(RegisterDef r) {
        Vmcu m = mcu();
        if (m == null) return "—";
        if (r.access() == RegisterDef.Access.WO) return "(write-only)";
        return String.format("0x%08X", m.peekRegister(r.address()) & 0xFFFF_FFFFL);
    }

    private String fieldValue(RegisterDef.Field f) {
        Vmcu m = mcu();
        RegisterDef r = table.getSelectionModel().getSelectedItem();
        if (m == null || r == null || r.access() == RegisterDef.Access.WO) return "—";
        int v = f.extract(m.peekRegister(r.address()));
        return f.width() == 1 ? String.valueOf(v) : f.width() <= 4 ? String.valueOf(v) : String.format("0x%X (%d)", v, v);
    }

    private void toggle(RegisterDef r, RegisterDef.Field f) {
        Vmcu m = mcu();
        SimulationRunner run = ctx.sim().runner();
        if (m == null || run == null) return;
        run.post(e -> {
            int v = m.peekRegister(r.address());
            int nv = r.access() == RegisterDef.Access.W1C ? f.mask() : v ^ f.mask();
            m.writeRegister(r.address(), nv, -1);
            e.markDirty();
            e.solve();
        });
        javafx.application.Platform.runLater(() -> { lastRefresh = 0; refresh(); });
    }

    private void showFields(RegisterDef r) {
        fields.getItems().setAll(r == null ? List.of() : r.fields());
    }

    private void refresh() {
        long now = System.currentTimeMillis();
        if (now - lastRefresh < 200 || !isVisible() || getScene() == null) return;
        lastRefresh = now;
        Vmcu m = mcu();
        info.setText(m == null ? "Not running" : (paused() ? "Paused — click 1-bit fields to change them" : "Live"));
        table.refresh();
        fields.refresh();
    }
}
