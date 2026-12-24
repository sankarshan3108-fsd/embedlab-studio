package com.embedlab.app.ui.views;

import com.embedlab.app.AppContext;
import com.embedlab.app.ui.Dialogs;
import com.embedlab.app.ui.MainWindow;
import com.embedlab.app.ui.View;
import com.embedlab.core.Platform;
import com.embedlab.workspace.settings.AppSettings;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.CheckBox;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.Slider;
import javafx.scene.control.Spinner;
import javafx.scene.control.TextField;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.VBox;
import javafx.stage.FileChooser;

import java.io.File;

/** Settings: student details for the record header, theme, UI scale, autosave and progress export/import. */
public final class SettingsView implements View {
    private final ScrollPane scroll;
    private final AppSettings settings;

    public SettingsView(AppContext ctx, MainWindow window) {
        AppSettings s = ctx.settings();
        this.settings = s;
        VBox page = new VBox();
        page.getStyleClass().add("page");
        Label title = new Label("Settings");
        title.getStyleClass().add("page-title");

        TextField name = field(s.studentName, v -> s.studentName = v);
        TextField reg = field(s.registerNumber, v -> s.registerNumber = v);
        TextField dept = field(s.department, v -> s.department = v);
        TextField course = field(s.course, v -> s.course = v);
        TextField inst = field(s.institution, v -> s.institution = v);
        GridPane who = grid();
        who.addRow(0, new Label("Student name"), name);
        who.addRow(1, new Label("Register number"), reg);
        who.addRow(2, new Label("Department"), dept);
        who.addRow(3, new Label("Course"), course);
        who.addRow(4, new Label("Institution"), inst);

        ComboBox<String> theme = new ComboBox<>();
        theme.getItems().addAll("Follow the system", "Paper (light)", "Graphite (dark)");
        theme.setValue(switch (s.theme == null ? "system" : s.theme) {
            case "light" -> "Paper (light)";
            case "dark" -> "Graphite (dark)";
            default -> "Follow the system";
        });
        theme.valueProperty().addListener((o, a, b) -> {
            s.theme = b.startsWith("Paper") ? "light" : b.startsWith("Graphite") ? "dark" : "system";
            s.save();
            window.refreshTheme();
        });
        ComboBox<String> density = new ComboBox<>();
        density.getItems().addAll("Compact", "Comfortable");
        density.setValue("comfortable".equals(s.density) ? "Comfortable" : "Compact");
        density.valueProperty().addListener((o, a, b) -> { s.density = b.toLowerCase(java.util.Locale.ROOT); s.save(); window.refreshTheme(); });
        CheckBox motion = new CheckBox("Reduce motion (no panel or notification animations)");
        motion.setSelected(s.reduceMotion);
        motion.selectedProperty().addListener((o, a, b) -> { s.reduceMotion = b; s.save(); window.refreshTheme(); });
        Slider scale = new Slider(100, 200, s.uiScale);
        scale.setMajorTickUnit(25);
        scale.setMinorTickCount(0);
        scale.setSnapToTicks(true);
        scale.setShowTickLabels(true);
        scale.setPrefWidth(260);
        Label scaleVal = new Label(s.uiScale + " %");
        scale.valueProperty().addListener((o, a, b) -> scaleVal.setText(Math.round(b.doubleValue()) + " %"));
        scale.valueChangingProperty().addListener((o, a, changing) -> {
            if (!changing) { s.uiScale = (int) Math.round(scale.getValue()); s.save(); window.refreshTheme(); }
        });
        scale.setOnMouseReleased(e -> { s.uiScale = (int) Math.round(scale.getValue()); s.save(); window.refreshTheme(); });
        Spinner<Integer> autosave = new Spinner<>(10, 600, s.autosaveSeconds, 10);
        autosave.valueProperty().addListener((o, a, b) -> { s.autosaveSeconds = b; s.save(); });
        CheckBox tips = new CheckBox("Show tooltips and context hints");
        tips.setSelected(s.showTooltips);
        tips.selectedProperty().addListener((o, a, b) -> { s.showTooltips = b; s.save(); });
        GridPane look = grid();
        look.addRow(0, new Label("Theme"), theme);
        look.addRow(1, new Label("Density"), density);
        look.addRow(2, new Label("UI scale"), new HBox(10, scale, scaleVal));
        look.addRow(3, new Label(""), motion);
        look.addRow(4, new Label("Autosave (seconds)"), autosave);
        look.addRow(5, new Label(""), tips);

        Button export = new Button("Export progress…");
        export.setOnAction(e -> {
            FileChooser fc = new FileChooser();
            fc.setInitialFileName("embedlab-progress.json");
            fc.getExtensionFilters().add(new FileChooser.ExtensionFilter("JSON", "*.json"));
            File f = fc.showSaveDialog(window.stage());
            if (f != null) {
                try { ctx.progress().exportTo(f.toPath()); Dialogs.info("Progress exported", "Saved to " + f); }
                catch (Exception ex) { Dialogs.error("Export failed", ex.getMessage(), ex); }
            }
        });
        Button imp = new Button("Import progress…");
        imp.setOnAction(e -> {
            FileChooser fc = new FileChooser();
            fc.getExtensionFilters().add(new FileChooser.ExtensionFilter("JSON", "*.json"));
            File f = fc.showOpenDialog(window.stage());
            if (f != null && Dialogs.confirm("Import progress", "This replaces your current progress on this computer. Continue?")) {
                try { ctx.progress().importFrom(f.toPath()); Dialogs.info("Progress imported", "Progress loaded from " + f); }
                catch (Exception ex) { Dialogs.error("Import failed", "That file is not an EmbedLab progress file.", ex); }
            }
        });
        Button tour = new Button("Show onboarding tour again");
        tour.setOnAction(e -> { s.onboardingDone = false; s.save(); com.embedlab.app.ui.Extensions.startTour(ctx, window); });

        Label data = new Label("Settings and progress are stored in " + Platform.appDataDir()
                + ". Practicals are stored wherever you save them (default " + Platform.defaultPracticalsDir() + ").");
        data.getStyleClass().add("muted");
        data.setWrapText(true);

        page.getChildren().addAll(title,
                section("Your details (used in lab-record headers)"), who,
                section("Practicum record (OBCFC format)"), recordSettings(s),
                section("Appearance"), look,
                section("Progress"), new HBox(10, export, imp, tour), data);
        scroll = new ScrollPane(page);
        scroll.setFitToWidth(true);
    }

    private static GridPane grid() {
        GridPane g = new GridPane();
        g.setHgap(12);
        g.setVgap(8);
        return g;
    }

    /** Header/footer texts, watermark and file-name prefix of the exported practicum record. */
    private javafx.scene.Node recordSettings(com.embedlab.workspace.settings.AppSettings s) {
        javafx.scene.layout.GridPane g = new javafx.scene.layout.GridPane();
        g.setHgap(10);
        g.setVgap(8);
        g.addRow(0, new Label("Header (left)"), field(s.recordHeaderLeft, v -> s.recordHeaderLeft = v));
        g.addRow(1, new Label("Header (right)"), field(s.recordHeaderRight, v -> s.recordHeaderRight = v));
        g.addRow(2, new Label("Footer (left)"), field(s.recordFooterLeft, v -> s.recordFooterLeft = v));
        g.addRow(3, new Label("File name prefix"), field(s.recordFilePrefix, v -> s.recordFilePrefix = v));
        Label wm = new Label(watermarkText(s));
        wm.getStyleClass().add("muted");
        javafx.scene.control.Button choose = new javafx.scene.control.Button("Choose image…");
        javafx.scene.control.Button builtIn = new javafx.scene.control.Button("Use the Karunya watermark");
        javafx.scene.control.Button clear = new javafx.scene.control.Button("Remove");
        choose.setOnAction(e -> {
            javafx.stage.FileChooser fc = new javafx.stage.FileChooser();
            fc.getExtensionFilters().add(new javafx.stage.FileChooser.ExtensionFilter("Images (PNG, JPEG)", "*.png", "*.jpg", "*.jpeg"));
            java.io.File f = fc.showOpenDialog(scroll.getScene().getWindow());
            if (f == null) return;
            s.recordWatermark = f.getAbsolutePath();
            s.recordWatermarkOff = false;
            s.save();
            wm.setText(watermarkText(s));
        });
        builtIn.setOnAction(e -> { s.recordWatermark = ""; s.recordWatermarkOff = false; s.save(); wm.setText(watermarkText(s)); });
        clear.setOnAction(e -> { s.recordWatermarkOff = true; s.save(); wm.setText(watermarkText(s)); });
        g.addRow(4, new Label("Watermark"), new VBox(6, new HBox(8, choose, builtIn, clear), wm));
        Label note = new Label("The watermark is printed on every page of the PDF and Word record, behind the text, 15.50 × 14.95 cm, "
                + "2.89 cm from the left edge and centred vertically, as in the reference practicum manual. Files are named like "
                + "\"ES PR-01 <Register No>.pdf\"; the name and register number come from Your details above.");
        note.setWrapText(true);
        note.getStyleClass().add("muted");
        return new VBox(8, g, note);
    }

    private static String watermarkText(com.embedlab.workspace.settings.AppSettings s) {
        if (s.recordWatermarkOff) return "No watermark";
        return s.recordWatermark.isBlank() ? "Karunya watermark (built in)" : s.recordWatermark;
    }

    private TextField field(String value, java.util.function.Consumer<String> setter) {
        TextField tf = new TextField(value);
        tf.setPrefColumnCount(30);
        tf.textProperty().addListener((o, a, b) -> setter.accept(b));
        tf.focusedProperty().addListener((o, a, focused) -> {
            if (!focused) settings.save();
        });
        return tf;
    }

    private static Label section(String s) {
        Label l = new Label(s);
        l.getStyleClass().add("section-title");
        return l;
    }

    @Override public Node node() { return scroll; }
}
