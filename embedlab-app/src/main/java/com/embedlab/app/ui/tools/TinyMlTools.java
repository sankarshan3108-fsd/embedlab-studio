package com.embedlab.app.ui.tools;

import com.embedlab.app.AppContext;
import com.embedlab.app.ui.Dialogs;
import com.embedlab.app.ui.Theme;
import com.embedlab.app.ui.Toasts;
import com.embedlab.core.tinyml.MiniQuantizer;
import com.embedlab.core.tinyml.ModelDataExport;
import com.embedlab.core.tinyml.TfliteModel;
import javafx.beans.property.SimpleStringProperty;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.Spinner;
import javafx.scene.control.Tab;
import javafx.scene.control.TabPane;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableView;
import javafx.scene.control.TextArea;
import javafx.scene.input.Clipboard;
import javafx.scene.input.ClipboardContent;
import javafx.scene.layout.BorderPane;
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
import java.util.function.Function;

/**
 * Exp 14 tools. Java cannot honestly run TensorFlow, so: (a) a TFLite model inspector for a .tflite file made in Google
 * Colab, with model_data.h export; (b) the Mini quantizer, a teaching tool that is clearly NOT TensorFlow; (c) the
 * manual's Python script with a button to open Google Colab.
 */
public final class TinyMlTools {
    private TinyMlTools() {}

    public static final String COLAB_URL = "https://colab.research.google.com/#create=true";

    public static final String MANUAL_SCRIPT = """
            import numpy as np
            import tensorflow as tf
            X_train = np.random.uniform(-1.0, 1.0, (200, 2)).astype(np.float32)
            y_train = ((X_train[:, 0]**2 + X_train[:, 1]**2) > 0.5).astype(np.int32)
            model = tf.keras.Sequential([
                tf.keras.layers.Input(shape=(2,)),
                tf.keras.layers.Dense(8, activation='relu'),
                tf.keras.layers.Dense(2, activation='softmax')
            ])
            model.compile(optimizer='adam', loss='sparse_categorical_crossentropy')
            model.fit(X_train, y_train, epochs=15, verbose=0)
            def rep_dataset():
                for i in range(50):
                    yield [X_train[i:i+1]]
            converter = tf.lite.TFLiteConverter.from_keras_model(model)
            converter.optimizations = [tf.lite.Optimize.DEFAULT]
            converter.representative_dataset = rep_dataset
            converter.target_spec.supported_ops = [tf.lite.OpsSet.TFLITE_BUILTINS_INT8]
            converter.inference_input_type = tf.int8
            converter.inference_output_type = tf.int8
            tflite_quant = converter.convert()
            print(f"Quantized TFLite Model Size: {len(tflite_quant)} bytes")
            """;

    /** Two extra lines to save the model from Colab (shown under the manual's script). */
    public static final String SAVE_LINES = """
            # --- add these lines to download the model and open it in EmbedLab's inspector ---
            open("model_quant.tflite", "wb").write(tflite_quant)
            from google.colab import files; files.download("model_quant.tflite")
            """;

    public static void show(AppContext ctx, Stage owner) {
        TabPane tabs = new TabPane(inspectorTab(ctx, owner), quantizerTab(), colabTab(ctx));
        tabs.setTabClosingPolicy(TabPane.TabClosingPolicy.UNAVAILABLE);
        Stage st = new Stage();
        st.initOwner(owner);
        st.setTitle("TinyML tools (Exp 14)");
        Scene sc = new Scene(new BorderPane(tabs), 1000, 680);
        Theme.style(sc);
        st.setScene(sc);
        st.show();
    }

    private static <R> TableColumn<R, String> col(String t, Function<R, String> f, double w) {
        TableColumn<R, String> c = new TableColumn<>(t);
        c.setCellValueFactory(cd -> new SimpleStringProperty(f.apply(cd.getValue())));
        c.setPrefWidth(w);
        c.setSortable(false);
        return c;
    }

    // ================================================================== (a) inspector

    private static Tab inspectorTab(AppContext ctx, Stage owner) {
        Label summary = new Label("Open a .tflite file — e.g. model_quant.tflite downloaded from Google Colab (see the third tab).");
        summary.setWrapText(true);
        TableView<TfliteModel.Tensor> tensors = new TableView<>();
        tensors.getColumns().add(col("#", t -> String.valueOf(t.index()), 40));
        tensors.getColumns().add(col("Name", TfliteModel.Tensor::name, 250));
        tensors.getColumns().add(col("Shape", TfliteModel.Tensor::shapeText, 90));
        tensors.getColumns().add(col("Type", TfliteModel.Tensor::typeName, 70));
        tensors.getColumns().add(col("Scale", t -> t.quant().present() ? fmt(t.quant().scale()) : "—", 140));
        tensors.getColumns().add(col("Zero point", t -> t.quant().present() ? longs(t.quant().zeroPoint()) : "—", 90));
        tensors.getColumns().add(col("Data", t -> t.dataBytes() == 0 ? "activation" : t.dataBytes() + " B", 90));
        tensors.getStyleClass().add("mono");
        tensors.setPlaceholder(new Label("No model loaded."));
        TableView<TfliteModel.Operator> ops = new TableView<>();
        ops.getColumns().add(col("Operator", TfliteModel.Operator::opName, 180));
        ops.getColumns().add(col("Inputs", o -> java.util.Arrays.toString(o.inputs()), 150));
        ops.getColumns().add(col("Outputs", o -> java.util.Arrays.toString(o.outputs()), 150));
        ops.getStyleClass().add("mono");
        ops.setPrefHeight(150);
        ops.setPlaceholder(new Label("The operators of the model appear here."));
        byte[][] loaded = {null};
        String[] name = {"model.tflite"};
        Button open = new Button("Open .tflite…");
        Button export = new Button("Export model_data.h…");
        export.setMnemonicParsing(false);                       // keep the underscore in "model_data.h"
        export.setDisable(true);
        open.setOnAction(e -> {
            FileChooser fc = new FileChooser();
            fc.setTitle("Open a TensorFlow Lite model");
            fc.getExtensionFilters().add(new FileChooser.ExtensionFilter("TensorFlow Lite model (*.tflite)", "*.tflite"));
            File f = fc.showOpenDialog(owner);
            if (f == null) return;
            try {
                byte[] data = Files.readAllBytes(f.toPath());
                TfliteModel m = TfliteModel.read(data);
                loaded[0] = data;
                name[0] = f.getName();
                List<TfliteModel.Tensor> all = new ArrayList<>();
                List<TfliteModel.Operator> allOps = new ArrayList<>();
                for (TfliteModel.SubGraph sg : m.subgraphs) { all.addAll(sg.tensors()); allOps.addAll(sg.operators()); }
                tensors.getItems().setAll(all);
                ops.getItems().setAll(allOps);
                summary.setText(String.format(Locale.ROOT,
                        "%s · %,d bytes · schema v%d · %d subgraph(s), %d tensors, %d operators (%s)%n"
                                + "Tensor data (weights, biases): %,d B · FlatBuffer structure (names, shapes, quantization, op codes): %,d B · "
                                + "activations ≥ %,d B of tensor arena · %s",
                        f.getName(), m.fileSize, m.version, m.subgraphs.size(), all.size(), allOps.size(), String.join(", ", m.opNames),
                        m.weightBytes(), m.overheadBytes(), m.activationBytes(),
                        m.fullyInt8() ? "fully int8 (TFLITE_BUILTINS_INT8)" : "not fully int8 — the input/output may still be float"));
                export.setDisable(false);
            } catch (IllegalArgumentException | java.io.IOException ex) {
                Dialogs.info("Cannot open " + f.getName(), ex.getMessage());
            }
        });
        export.setOnAction(e -> {
            FileChooser fc = new FileChooser();
            fc.setTitle("Export model_data.h");
            fc.setInitialFileName("model_data.h");
            fc.getExtensionFilters().add(new FileChooser.ExtensionFilter("C header (*.h)", "*.h"));
            File f = fc.showSaveDialog(owner);
            if (f == null) return;
            try {
                Files.writeString(f.toPath(), ModelDataExport.header(loaded[0], name[0], "g_model"), StandardCharsets.UTF_8);
                Toasts.ok("Saved " + f.getName() + " (" + loaded[0].length + " bytes as a C array)");
            } catch (java.io.IOException ex) {
                Dialogs.error("Export failed", ex.getMessage());
            }
        });
        HBox bar = new HBox(8, open, export);
        VBox box = new VBox(8, bar, summary, tensors, new Label("Operators"), ops);
        VBox.setVgrow(tensors, Priority.ALWAYS);
        box.setPadding(new Insets(10));
        return new Tab("Model inspector (.tflite)", box);
    }

    private static String fmt(float[] v) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < v.length && i < 3; i++) sb.append(i > 0 ? ", " : "").append(String.format(Locale.ROOT, "%.6g", v[i]));
        return sb + (v.length > 3 ? ", … (" + v.length + " channels)" : "");
    }

    private static String longs(long[] v) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < v.length && i < 3; i++) sb.append(i > 0 ? ", " : "").append(v[i]);
        return sb + (v.length > 3 ? ", …" : "");
    }

    // ================================================================== (b) Mini quantizer

    private static Tab quantizerTab() {
        Label banner = new Label("TEACHING TOOL — NOT TensorFlow. The Mini quantizer re-implements, in a few hundred lines of Java, what the manual's "
                + "Colab script does: train a 2 → 8 (ReLU) → 2 (softmax) network on 200 random points (class 1 when x₀² + x₁² > 0.5) and convert it "
                + "to int8. Numbers will differ from TensorFlow's run; use Colab for the real model.");
        banner.setWrapText(true);
        banner.getStyleClass().add("note-box");
        Spinner<Integer> epochs = new Spinner<>(1, 2000, 15);
        epochs.setEditable(true);
        Spinner<Integer> seed = new Spinner<>(0, 9999, 42);
        seed.setEditable(true);
        Button run = new Button("Train and quantize");
        run.setDefaultButton(true);
        TextArea out = new TextArea();
        out.setEditable(false);
        out.getStyleClass().add("mono");
        run.setOnAction(e -> out.setText(report(new MiniQuantizer(seed.getValue()).run(epochs.getValue()))));
        HBox bar = new HBox(8, new Label("Epochs"), epochs, new Label("Random seed"), seed, run);
        bar.setAlignment(Pos.CENTER_LEFT);
        VBox box = new VBox(8, banner, bar, out);
        VBox.setVgrow(out, Priority.ALWAYS);
        box.setPadding(new Insets(10));
        out.setText(report(new MiniQuantizer(42).run(15)));
        return new Tab("Mini quantizer (teaching tool)", box);
    }

    static String report(MiniQuantizer.Result r) {
        StringBuilder sb = new StringBuilder();
        sb.append(String.format(Locale.ROOT, "Training: %d epochs, Adam lr 0.001, batch 32 → final loss %.4f%n", r.epochs(), r.finalLoss()));
        sb.append(String.format(Locale.ROOT, "Accuracy on the 200 training points: float %.1f %%, int8 %.1f %% (int8 agrees with float on %.1f %%)%n",
                100 * r.floatAccuracy(), 100 * r.int8Accuracy(), 100 * r.agreement()));
        if (r.epochs() <= 20) sb.append("  (15 epochs of 7 small batches is very little training — the manual's model is not accurate either; try 300.)\n");
        sb.append("\nInt8 post-training quantization (as with TFLITE_BUILTINS_INT8):\n");
        sb.append(String.format(Locale.ROOT, "  input   scale %.6f  zero point %4d   (the sketch assumes 1/127.5 = 0.007843, zero point 0)%n", r.input().scale(), r.input().zeroPoint()));
        sb.append(String.format(Locale.ROOT, "  dense 1 weights: symmetric int8, scale %.6f;  biases int32, scale = s_in × s_w%n", r.w1Scale()));
        sb.append(String.format(Locale.ROOT, "  hidden  scale %.6f  zero point %4d   (ReLU: the range starts at 0 → zero point −128)%n", r.hidden().scale(), r.hidden().zeroPoint()));
        sb.append(String.format(Locale.ROOT, "  dense 2 weights: symmetric int8, scale %.6f%n", r.w2Scale()));
        sb.append(String.format(Locale.ROOT, "  logits  scale %.6f  zero point %4d%n", r.logits().scale(), r.logits().zeroPoint()));
        sb.append(String.format(Locale.ROOT, "  softmax scale 1/256 = %.6f  zero point %d (fixed by TFLite)%n", r.output().scale(), r.output().zeroPoint()));
        sb.append("\nRaw weight bytes:\n");
        sb.append(String.format("  weights  %3d B  (2×8 + 8×2 int8)%n  biases   %3d B  (8 + 2 int32)%n  total    %3d B%n", r.weightBytes(), r.biasBytes(), r.rawBytes()));
        sb.append("\nA real .tflite file of this network is much larger (the manual expects about 1.5–2.5 KB): the FlatBuffer also stores\n"
                + "tensor names, shapes, quantization parameters, operator codes and metadata. Open the Colab model in the inspector to\n"
                + "see the split between tensor data and structure.\n");
        sb.append("\nDense 1 int8 weights: ").append(bytes(r.w1())).append("\nDense 2 int8 weights: ").append(bytes(r.w2()));
        sb.append("\nBiases (int32): ").append(java.util.Arrays.toString(r.b1())).append(' ').append(java.util.Arrays.toString(r.b2())).append('\n');
        return sb.toString();
    }

    private static String bytes(byte[] b) {
        StringBuilder sb = new StringBuilder("[");
        for (int i = 0; i < b.length; i++) sb.append(i > 0 ? ", " : "").append(b[i]);
        return sb.append(']').toString();
    }

    // ================================================================== (c) Colab reference

    private static Tab colabTab(AppContext ctx) {
        Label intro = new Label("The manual's Exp 14 static code is Python with TensorFlow. Run it in Google Colab (free, in the browser), download "
                + "model_quant.tflite, then open it in the Model inspector and export model_data.h for the ESP32.");
        intro.setWrapText(true);
        TextArea code = new TextArea(MANUAL_SCRIPT + "\n" + SAVE_LINES);
        code.setEditable(false);
        code.getStyleClass().add("mono");
        Button colab = new Button("Open Google Colab");
        colab.setDefaultButton(true);
        colab.setOnAction(e -> ctx.hostServices().showDocument(COLAB_URL));
        Button copy = new Button("Copy script");
        copy.setOnAction(e -> {
            ClipboardContent c = new ClipboardContent();
            c.putString(MANUAL_SCRIPT + "\n" + SAVE_LINES);
            Clipboard.getSystemClipboard().setContent(c);
            Toasts.ok("Script copied — paste it into a Colab cell");
        });
        VBox box = new VBox(8, intro, new HBox(8, colab, copy), code);
        VBox.setVgrow(code, Priority.ALWAYS);
        box.setPadding(new Insets(10));
        return new Tab("Colab reference (Python)", box);
    }
}
