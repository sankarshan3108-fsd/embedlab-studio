package com.embedlab.core.tinyml;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/**
 * Reader for TensorFlow Lite model files (.tflite): a FlatBuffer with file identifier "TFL3". The table layouts follow
 * the official schema.fbs (TFLite schema v3): Model, OperatorCode, SubGraph, Tensor, QuantizationParameters, Operator
 * and Buffer, accessed by their field ids. Read-only, no generated code and no dependencies.
 */
public final class TfliteModel {

    public static final String[] TENSOR_TYPES = {"FLOAT32", "FLOAT16", "INT32", "UINT8", "INT64", "STRING", "BOOL", "INT16",
            "COMPLEX64", "INT8", "FLOAT64", "COMPLEX128", "UINT64", "RESOURCE", "VARIANT", "UINT32", "UINT16", "INT4"};

    /** Bytes per element of a tensor type (0 for variable-size types). */
    public static int typeSize(int t) {
        return switch (t) {
            case 0, 2, 15 -> 4;
            case 1, 7, 16 -> 2;
            case 3, 6, 9 -> 1;
            case 4, 8, 10, 12 -> 8;
            case 11 -> 16;
            default -> 0;
        };
    }

    public record Quantization(float[] scale, long[] zeroPoint, int dimension) {
        public boolean present() { return scale.length > 0; }
    }

    public record Tensor(int index, String name, int[] shape, int type, int buffer, Quantization quant, int dataBytes) {
        public String typeName() { return type >= 0 && type < TENSOR_TYPES.length ? TENSOR_TYPES[type] : "type " + type; }
        public long elements() { long n = 1; for (int d : shape) n *= Math.max(d, 1); return n; }
        public String shapeText() {
            StringBuilder sb = new StringBuilder("[");
            for (int i = 0; i < shape.length; i++) sb.append(i > 0 ? ", " : "").append(shape[i]);
            return sb.append(']').toString();
        }
    }

    public record Operator(int opcodeIndex, String opName, int[] inputs, int[] outputs) {}

    public record SubGraph(String name, List<Tensor> tensors, int[] inputs, int[] outputs, List<Operator> operators) {}

    private final ByteBuffer bb;
    public final int fileSize;
    public final long version;
    public final String description;
    public final List<String> opNames = new ArrayList<>();
    public final List<SubGraph> subgraphs = new ArrayList<>();
    public final List<Integer> bufferSizes = new ArrayList<>();

    /** Parse a model; throws IllegalArgumentException with a plain-English reason for anything that is not a TFLite file. */
    public static TfliteModel read(byte[] data) {
        if (data.length < 16) throw new IllegalArgumentException("The file is too small to be a TensorFlow Lite model (" + data.length + " bytes).");
        String id = new String(data, 4, 4, StandardCharsets.US_ASCII);
        if (!id.equals("TFL3"))
            throw new IllegalArgumentException("This is not a TensorFlow Lite model: the FlatBuffer identifier is '" + printable(id) + "', expected 'TFL3'.");
        try {
            return new TfliteModel(data);
        } catch (IndexOutOfBoundsException | java.nio.BufferUnderflowException e) {
            throw new IllegalArgumentException("The model file is damaged (a FlatBuffer offset points outside the file).");
        }
    }

    private static String printable(String s) { return s.replaceAll("[^\\x20-\\x7E]", "?"); }

    private TfliteModel(byte[] data) {
        bb = ByteBuffer.wrap(data).order(ByteOrder.LITTLE_ENDIAN);
        fileSize = data.length;
        int model = bb.getInt(0);
        version = u32(field(model, 0), 0);
        description = string(model, 3);
        int codes = vector(model, 1);
        for (int i = 0; codes >= 0 && i < len(codes); i++) {
            int oc = table(codes, i);
            int dep = field(oc, 0) < 0 ? 0 : bb.get(field(oc, 0));
            int code = field(oc, 3) < 0 ? 0 : bb.getInt(field(oc, 3));
            int eff = Math.max(dep, code);
            String custom = string(oc, 1);
            opNames.add(eff == 32 && custom != null ? "CUSTOM(" + custom + ")" : BuiltinOps.name(eff));
        }
        int bufs = vector(model, 4);
        for (int i = 0; bufs >= 0 && i < len(bufs); i++) {
            int b = table(bufs, i);
            int d = vector(b, 0);
            bufferSizes.add(d < 0 ? 0 : len(d));
        }
        int sgs = vector(model, 2);
        for (int i = 0; sgs >= 0 && i < len(sgs); i++) subgraphs.add(subgraph(table(sgs, i)));
    }

    private SubGraph subgraph(int sg) {
        List<Tensor> tensors = new ArrayList<>();
        int tv = vector(sg, 0);
        for (int i = 0; tv >= 0 && i < len(tv); i++) {
            int t = table(tv, i);
            int[] shape = ints(t, 0);
            int type = field(t, 1) < 0 ? 0 : bb.get(field(t, 1));
            int buffer = (int) u32(field(t, 2), 0);
            String name = string(t, 3);
            Quantization q = new Quantization(new float[0], new long[0], 0);
            int qf = field(t, 4);
            if (qf >= 0) {
                int qt = qf + bb.getInt(qf);
                int sv = vector(qt, 2), zv = vector(qt, 3);
                float[] sc = new float[sv < 0 ? 0 : len(sv)];
                for (int k = 0; k < sc.length; k++) sc[k] = bb.getFloat(sv + 4 + 4 * k);
                long[] zp = new long[zv < 0 ? 0 : len(zv)];
                for (int k = 0; k < zp.length; k++) zp[k] = bb.getLong(zv + 4 + 8 * k);
                int dim = field(qt, 6) < 0 ? 0 : bb.getInt(field(qt, 6));
                q = new Quantization(sc, zp, dim);
            }
            int bytes = buffer > 0 && buffer < bufferSizes.size() ? bufferSizes.get(buffer) : 0;
            tensors.add(new Tensor(i, name == null ? "tensor_" + i : name, shape, type, buffer, q, bytes));
        }
        List<Operator> ops = new ArrayList<>();
        int ov = vector(sg, 3);
        for (int i = 0; ov >= 0 && i < len(ov); i++) {
            int o = table(ov, i);
            int idx = (int) u32(field(o, 0), 0);
            ops.add(new Operator(idx, idx < opNames.size() ? opNames.get(idx) : "?", ints(o, 1), ints(o, 2)));
        }
        String name = string(sg, 4);
        return new SubGraph(name == null ? "main" : name, tensors, ints(sg, 1), ints(sg, 2), ops);
    }

    // ------------------------------------------------------------------ FlatBuffer access

    /** Absolute position of field {@code id} of the table at {@code table}, or -1 if absent. */
    private int field(int table, int id) {
        int vt = table - bb.getInt(table);
        int vtSize = Short.toUnsignedInt(bb.getShort(vt));
        int slot = 4 + 2 * id;
        if (slot >= vtSize) return -1;
        int off = Short.toUnsignedInt(bb.getShort(vt + slot));
        return off == 0 ? -1 : table + off;
    }

    private long u32(int pos, long def) { return pos < 0 ? def : Integer.toUnsignedLong(bb.getInt(pos)); }

    /** Position of the vector referenced by a field (its length word), or -1. */
    private int vector(int table, int id) {
        int f = field(table, id);
        return f < 0 ? -1 : f + bb.getInt(f);
    }

    private int len(int vec) { return bb.getInt(vec); }

    private int table(int vec, int i) {
        int p = vec + 4 + 4 * i;
        return p + bb.getInt(p);
    }

    private int[] ints(int table, int id) {
        int v = vector(table, id);
        if (v < 0) return new int[0];
        int[] r = new int[len(v)];
        for (int i = 0; i < r.length; i++) r[i] = bb.getInt(v + 4 + 4 * i);
        return r;
    }

    private String string(int table, int id) {
        int v = vector(table, id);
        if (v < 0) return null;
        byte[] b = new byte[len(v)];
        bb.get(v + 4, b);
        return new String(b, StandardCharsets.UTF_8);
    }

    // ------------------------------------------------------------------ summary

    /** Bytes of all constant tensor data (weights, biases) in the buffers. */
    public long weightBytes() {
        long n = 0;
        for (int s : bufferSizes) n += s;
        return n;
    }

    /** Bytes that are not tensor data: FlatBuffer tables, names, shapes, quantization parameters, operator codes. */
    public long overheadBytes() { return fileSize - weightBytes(); }

    /** Bytes of the activation tensors (no buffer data): a lower bound of the tensor arena TFLite Micro needs. */
    public long activationBytes() {
        long n = 0;
        for (SubGraph sg : subgraphs) for (Tensor t : sg.tensors()) if (t.dataBytes() == 0) n += t.elements() * Math.max(1, typeSize(t.type()));
        return n;
    }

    /** True when every tensor of the main subgraph is int8 (fully integer-quantized, as TFLITE_BUILTINS_INT8 produces). */
    public boolean fullyInt8() {
        if (subgraphs.isEmpty()) return false;
        for (Tensor t : subgraphs.get(0).tensors()) if (t.type() != 9 && t.type() != 2) return false;
        return true;
    }
}
