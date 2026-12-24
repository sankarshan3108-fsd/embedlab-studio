package com.embedlab.app.ui.practical;

import com.embedlab.mcu.ArduinoMcu;
import com.embedlab.mcu.BoardProfile;
import com.embedlab.workspace.boards.ArduinoBoardModel;
import com.embedlab.workspace.sim.SimulationRunner;
import javafx.animation.AnimationTimer;
import javafx.beans.property.SimpleStringProperty;
import javafx.geometry.Insets;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableView;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.HBox;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.Function;

/**
 * Dock view of a board's pins while the simulation runs: mode, level, PWM duty, measured voltage and ADC code,
 * attached interrupt. (Register-level boards show their registers here.)
 */
final class PinsPane extends BorderPane {

    record Row(String pin, String function, String mode, String level, String volts, String extra) {}

    private final PracticalContext ctx;
    private final ComboBox<String> board = new ComboBox<>();
    private final TableView<Row> table = new TableView<>();
    private final Label info = new Label();
    private long lastRefresh;
    private final ArmPane arm = new ArmPane();

    PinsPane(PracticalContext ctx) {
        this.ctx = ctx;
        HBox top = new HBox(8, new Label("Board"), board, info);
        top.setPadding(new Insets(4));
        info.getStyleClass().add("muted");
        table.getColumns().add(col("Pin", Row::pin, 90));
        table.getColumns().add(col("Function", Row::function, 220));
        table.getColumns().add(col("Mode", Row::mode, 120));
        table.getColumns().add(col("Level", Row::level, 70));
        table.getColumns().add(col("Voltage", Row::volts, 90));
        table.getColumns().add(col("PWM / ADC / interrupt", Row::extra, 260));
        table.setPlaceholder(new Label("Run the simulation to see the pins of a board."));
        table.getStyleClass().add("mono");
        setTop(top);
        setCenter(table);
        board.setOnShowing(e -> refreshBoards());
        refreshBoards();
        new AnimationTimer() {
            @Override public void handle(long t) { refresh(); }
        }.start();
    }

    private static TableColumn<Row, String> col(String title, Function<Row, String> f, double w) {
        TableColumn<Row, String> c = new TableColumn<>(title);
        c.setCellValueFactory(cd -> new SimpleStringProperty(f.apply(cd.getValue())));
        c.setPrefWidth(w);
        c.setSortable(false);
        return c;
    }

    private void refreshBoards() {
        List<String> ids = ctx.practical().schematic.components.stream().filter(c -> c.props.containsKey("program")).map(c -> c.id).toList();
        String keep = board.getValue();
        board.getItems().setAll(ids);
        board.setValue(keep != null && ids.contains(keep) ? keep : ids.isEmpty() ? null : ids.get(0));
    }

    private void refresh() {
        long now = System.currentTimeMillis();
        if (now - lastRefresh < 250 || getScene() == null || !isVisible()) return;
        lastRefresh = now;
        SimulationRunner r = ctx.sim().runner();
        if (r != null && board.getValue() != null && r.engine().model(board.getValue()) instanceof com.embedlab.workspace.boards.Lpc2148BoardModel lm) {
            if (getCenter() != arm) setCenter(arm);
            r.post(e -> {
                ArmPane.Snapshot s = ArmPane.capture(lm);
                String head = (lm.coreBoard() ? "ARM7TDMI core" : "LPC2148") + " · " + lm.activeProgramLabel() + " program · " + lm.statusText();
                javafx.application.Platform.runLater(() -> { arm.show(s); info.setText(head); });
            });
            return;
        }
        if (getCenter() != table) setCenter(table);
        if (r == null || board.getValue() == null || !(r.engine().model(board.getValue()) instanceof ArduinoBoardModel m)) {
            if (!table.getItems().isEmpty()) table.getItems().clear();
            info.setText("");
            return;
        }
        r.post(e -> {
            ArduinoMcu mcu = m.arduino();
            BoardProfile p = m.profile();
            List<Row> rows = new ArrayList<>();
            for (BoardProfile.Pin pin : p.pins()) {
                int n = pin.number();
                int mode = mcu.pinModeOf(n);
                String ms = switch (mode) {
                    case ArduinoMcu.OUTPUT -> "OUTPUT";
                    case ArduinoMcu.INPUT_PULLUP -> "INPUT_PULLUP";
                    case ArduinoMcu.INPUT_PULLDOWN -> "INPUT_PULLDOWN";
                    case ArduinoMcu.INPUT -> "INPUT";
                    case ArduinoMcu.OUTPUT_OPEN_DRAIN -> "OPEN_DRAIN";
                    default -> "—";
                };
                double v = mcu.pinVolts(n);
                String extra = "";
                double duty = mcu.pwmDuty(n);
                if (duty >= 0) extra = String.format(Locale.ROOT, "PWM %d (%.1f %%) at %d Hz", mcu.pwmValue(n), duty * 100, mcu.pwmFrequency(n));
                else if (pin.adc() && !Double.isNaN(v))
                    extra = String.format(Locale.ROOT, "ADC ≈ %d", (int) Math.max(0, Math.min((1 << mcu.analogReadResolution()) - 1,
                            Math.floor(v / p.adcFullScale * (1 << mcu.analogReadResolution())))));
                boolean lvl = (mode & 0x02) != 0 && duty < 0 ? mcu.outputLevel(n) : mcu.inputLevel(n);
                rows.add(new Row(p.isEsp32() ? "GPIO" + n : pin.netName(), pin.function(), ms, lvl ? "HIGH" : "LOW",
                        Double.isNaN(v) ? "float" : String.format(Locale.ROOT, "%.3f V", v), extra));
            }
            // pins the program uses first, then the rest in board order
            rows.sort(java.util.Comparator.comparing((Row x) -> x.mode().equals("—") && x.extra().isEmpty() && x.volts().equals("float")));
            String head = p.displayName + " · " + m.activeProgramLabel() + " program · t = " + String.format(Locale.ROOT, "%.3f s", mcu.timeNs() / 1e9);
            javafx.application.Platform.runLater(() -> {
                table.getItems().setAll(rows);
                info.setText(head);
            });
        });
    }
}
