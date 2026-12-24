package com.embedlab.core.tinyml;

import java.util.Locale;

/** Exports a model file as a C array header (like {@code xxd -i}), aligned for TensorFlow Lite Micro. */
public final class ModelDataExport {
    private ModelDataExport() {}

    /** A valid C identifier from a file name: "model_quant.tflite" → "model_quant_tflite". */
    public static String identifier(String fileName) {
        String s = fileName.replaceAll("[^A-Za-z0-9_]", "_");
        if (s.isEmpty() || Character.isDigit(s.charAt(0))) s = "_" + s;
        return s;
    }

    /**
     * @param array the C name of the array (TFLM examples use g_model)
     */
    public static String header(byte[] data, String sourceName, String array) {
        StringBuilder sb = new StringBuilder();
        String guard = identifier(array).toUpperCase(Locale.ROOT) + "_H";
        sb.append("// model_data.h — ").append(sourceName).append(" as a C array (").append(data.length).append(" bytes), exported by EmbedLab Studio.\n");
        sb.append("// Same layout as `xxd -i`. The array is 16-byte aligned: TensorFlow Lite Micro reads the FlatBuffer in place from flash.\n");
        sb.append("// Use: const tflite::Model* model = tflite::GetModel(").append(array).append(");\n");
        sb.append("#ifndef ").append(guard).append("\n#define ").append(guard).append("\n\n#include <stdint.h>\n\n");
        sb.append("#ifdef __cplusplus\nalignas(16) const unsigned char ").append(array).append("[] = {\n#else\n");
        sb.append("const unsigned char ").append(array).append("[] __attribute__((aligned(16))) = {\n#endif\n");
        for (int i = 0; i < data.length; i += 12) {
            sb.append("  ");
            for (int k = i; k < Math.min(i + 12, data.length); k++) {
                sb.append(String.format("0x%02x", data[k] & 0xFF));
                if (k < data.length - 1) sb.append(", ");
            }
            sb.append('\n');
        }
        sb.append("};\nconst unsigned int ").append(array).append("_len = ").append(data.length).append(";\n\n#endif  // ").append(guard).append('\n');
        return sb.toString();
    }
}
