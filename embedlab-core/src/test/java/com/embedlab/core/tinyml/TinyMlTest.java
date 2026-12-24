package com.embedlab.core.tinyml;

import org.junit.jupiter.api.Test;

import java.io.ByteArrayOutputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** TFLite reader on a FlatBuffer laid out per schema.fbs, model_data.h export, and the Mini quantizer. */
class TinyMlTest {

    @Test void builtinCodesMatchSchema() {
        assertEquals("FULLY_CONNECTED", BuiltinOps.name(9));
        assertEquals("SOFTMAX", BuiltinOps.name(25));
        assertEquals("RELU", BuiltinOps.name(19));
        assertEquals(114, BuiltinOps.code("QUANTIZE"));
        assertEquals(6, BuiltinOps.code("DEQUANTIZE"));
        assertEquals(126, BuiltinOps.code("BATCH_MATMUL"));
    }

    /**
     * Minimal FlatBuffer writer used to build a TFLite-shaped file in the test: tables are written bottom-up with a
     * vtable just before each table (every offset is relative to where it is stored, as in the FlatBuffers format).
     */
    static final class Fb {
        final ByteArrayOutputStream out = new ByteArrayOutputStream();
        // we write forward: header first (root offset + "TFL3"), then objects; offsets point forward, which FlatBuffers allows
        final List<int[]> fixups = new ArrayList<>();          // {position of uoffset, target position}
        byte[] buf = new byte[1 << 16];
        int pos = 8;

        void align(int n) { while (pos % n != 0) pos++; }
        void i32(int at, int v) { ByteBuffer.wrap(buf).order(ByteOrder.LITTLE_ENDIAN).putInt(at, v); }
        void i16(int at, int v) { ByteBuffer.wrap(buf).order(ByteOrder.LITTLE_ENDIAN).putShort(at, (short) v); }

        /** Vector of int32 (or of offsets when {@code offsets}); returns its position. */
        int vecInts(int[] v) { align(4); int at = pos; i32(at, v.length); for (int i = 0; i < v.length; i++) i32(at + 4 + 4 * i, v[i]); pos += 4 + 4 * v.length; return at; }
        int vecOffsets(int[] targets) {
            align(4); int at = pos; i32(at, targets.length);
            for (int i = 0; i < targets.length; i++) { int p = at + 4 + 4 * i; i32(p, targets[i] - p); }
            pos += 4 + 4 * targets.length; return at;
        }
        int vecFloats(float[] v) { align(4); int at = pos; i32(at, v.length); for (int i = 0; i < v.length; i++) ByteBuffer.wrap(buf).order(ByteOrder.LITTLE_ENDIAN).putFloat(at + 4 + 4 * i, v[i]); pos += 4 + 4 * v.length; return at; }
        int vecLongs(long[] v) { align(8); pos += 4; align(8); int at = pos - 4; i32(at, v.length); for (int i = 0; i < v.length; i++) ByteBuffer.wrap(buf).order(ByteOrder.LITTLE_ENDIAN).putLong(at + 4 + 8 * i, v[i]); pos = at + 4 + 8 * v.length; return at; }
        int vecBytes(byte[] v) { align(4); int at = pos; i32(at, v.length); System.arraycopy(v, 0, buf, at + 4, v.length); pos += 4 + v.length; return at; }
        int string(String s) { byte[] b = s.getBytes(StandardCharsets.UTF_8); int at = vecBytes(b); buf[pos++] = 0; return at; }

        /**
         * Table with fields given as {kind, value}: kind 0 = int32 scalar, 1 = byte scalar, 2 = uoffset to position value.
         * Field order = field id; null = absent.
         */
        int table(int[][] fields) {
            align(4);
            int n = fields.length;
            int vt = pos;
            int vtSize = 4 + 2 * n;
            pos += vtSize;
            align(4);
            int t = pos;
            i32(t, t - vt);                                        // soffset to vtable (table − vtable)
            int off = 4;
            int[] fieldOff = new int[n];
            for (int i = 0; i < n; i++) {
                if (fields[i] == null) continue;
                fieldOff[i] = off;
                if (fields[i][0] == 1) { buf[t + off] = (byte) fields[i][1]; off += 4; }
                else if (fields[i][0] == 0) { i32(t + off, fields[i][1]); off += 4; }
                else { i32(t + off, fields[i][1] - (t + off)); off += 4; }
            }
            i16(vt, vtSize);
            i16(vt + 2, off);
            for (int i = 0; i < n; i++) i16(vt + 4 + 2 * i, fieldOff[i]);
            pos = t + off;
            return t;
        }

        byte[] finish(int root) {
            i32(0, root);
            buf[4] = 'T'; buf[5] = 'F'; buf[6] = 'L'; buf[7] = '3';
            byte[] r = new byte[pos];
            System.arraycopy(buf, 0, r, 0, pos);
            return r;
        }
    }

    /** input int8[1,2] → FULLY_CONNECTED(w int8[8,2], b int32[8]) → int8[1,8] → SOFTMAX → int8[1,8] */
    static byte[] tinyModel() {
        Fb f = new Fb();
        int bufEmpty = f.table(new int[][]{null});
        int wData = f.vecBytes(new byte[16]);
        int bufW = f.table(new int[][]{{2, wData}});
        int bData = f.vecBytes(new byte[32]);
        int bufB = f.table(new int[][]{{2, bData}});
        int buffers = f.vecOffsets(new int[]{bufEmpty, bufW, bufB});
        int qScale = f.vecFloats(new float[]{0.0078431f});
        int qZp = f.vecLongs(new long[]{-1});
        int quant = f.table(new int[][]{null, null, {2, qScale}, {2, qZp}});
        int[] tensors = new int[5];
        String[] names = {"serving_default_input:0", "sequential/dense/MatMul", "sequential/dense/BiasAdd", "dense_out", "Identity"};
        int[][] shapes = {{1, 2}, {8, 2}, {8}, {1, 8}, {1, 8}};
        int[] types = {9, 9, 2, 9, 9};
        int[] bufIdx = {0, 1, 2, 0, 0};
        for (int i = 0; i < 5; i++) {
            int shape = f.vecInts(shapes[i]);
            int name = f.string(names[i]);
            tensors[i] = f.table(new int[][]{{2, shape}, {1, types[i]}, {0, bufIdx[i]}, {2, name}, i == 0 ? new int[]{2, quant} : null});
        }
        int tv = f.vecOffsets(tensors);
        int op1 = f.table(new int[][]{{0, 0}, {2, f.vecInts(new int[]{0, 1, 2})}, {2, f.vecInts(new int[]{3})}});
        int op2 = f.table(new int[][]{{0, 1}, {2, f.vecInts(new int[]{3})}, {2, f.vecInts(new int[]{4})}});
        int ops = f.vecOffsets(new int[]{op1, op2});
        int sgName = f.string("main");
        int sg = f.table(new int[][]{{2, tv}, {2, f.vecInts(new int[]{0})}, {2, f.vecInts(new int[]{4})}, {2, ops}, {2, sgName}});
        int sgs = f.vecOffsets(new int[]{sg});
        int oc1 = f.table(new int[][]{{1, 9}, null, {0, 1}, {0, 9}});
        int oc2 = f.table(new int[][]{{1, 25}, null, {0, 1}, {0, 25}});
        int codes = f.vecOffsets(new int[]{oc1, oc2});
        int desc = f.string("MLIR Converted.");
        int model = f.table(new int[][]{{0, 3}, {2, codes}, {2, sgs}, {2, desc}, {2, buffers}});
        return f.finish(model);
    }

    @Test void readsTensorsQuantizationAndOps() {
        byte[] data = tinyModel();
        TfliteModel m = TfliteModel.read(data);
        assertEquals(3, m.version);
        assertEquals("MLIR Converted.", m.description);
        assertEquals(List.of("FULLY_CONNECTED", "SOFTMAX"), m.opNames);
        TfliteModel.SubGraph sg = m.subgraphs.get(0);
        assertEquals(5, sg.tensors().size());
        TfliteModel.Tensor in = sg.tensors().get(0);
        assertEquals("serving_default_input:0", in.name());
        assertEquals("[1, 2]", in.shapeText());
        assertEquals("INT8", in.typeName());
        assertEquals(0.0078431f, in.quant().scale()[0], 1e-9);
        assertEquals(-1, in.quant().zeroPoint()[0]);
        assertEquals(16, sg.tensors().get(1).dataBytes());
        assertEquals("INT32", sg.tensors().get(2).typeName());
        assertEquals(48, m.weightBytes());
        assertTrue(m.overheadBytes() > m.weightBytes(), "the FlatBuffer structure is bigger than the weights of such a tiny model");
        assertEquals(List.of("FULLY_CONNECTED", "SOFTMAX"), sg.operators().stream().map(TfliteModel.Operator::opName).toList());
        assertTrue(m.fullyInt8());
    }

    @Test void rejectsOtherFiles() {
        IllegalArgumentException e = assertThrows(IllegalArgumentException.class, () -> TfliteModel.read("PK\u0003\u0004 not a model at all".getBytes()));
        assertTrue(e.getMessage().contains("TFL3"));
        byte[] broken = tinyModel();
        ByteBuffer.wrap(broken).order(ByteOrder.LITTLE_ENDIAN).putInt(0, 9_999_999);
        assertThrows(IllegalArgumentException.class, () -> TfliteModel.read(broken));
    }

    @Test void modelDataHeaderIsXxdStyle() {
        byte[] d = {0x1c, 0x00, 0x00, 0x00, 'T', 'F', 'L', '3', (byte) 0xff};
        String h = ModelDataExport.header(d, "model_quant.tflite", "g_model");
        assertTrue(h.contains("alignas(16) const unsigned char g_model[] = {"), h);
        assertTrue(h.contains("0x1c, 0x00, 0x00, 0x00, 0x54, 0x46, 0x4c, 0x33, 0xff\n"), h);
        assertTrue(h.contains("const unsigned int g_model_len = 9;"));
        assertEquals("model_quant_tflite", ModelDataExport.identifier("model_quant.tflite"));
    }

    @Test void miniQuantizerTrainsQuantizesAndCountsBytes() {
        MiniQuantizer.Result r = new MiniQuantizer(42).run(15);
        assertEquals(15, r.lossPerEpoch().size());
        assertTrue(r.lossPerEpoch().get(14) < r.lossPerEpoch().get(0), "the loss goes down");
        assertEquals(32, r.weightBytes(), "16 + 16 int8 weights");
        assertEquals(40, r.biasBytes(), "8 + 2 int32 biases");
        assertEquals(72, r.rawBytes());
        assertTrue(r.agreement() >= 0.9, "int8 inference agrees with float: " + r.agreement());
        assertEquals(-128, r.output().zeroPoint());
        assertEquals(1.0 / 256, r.output().scale(), 1e-12);
        // calibrated on 50 samples that do not quite reach ±1: a little below the 1/127.5 the manual's sketch assumes
        assertTrue(r.input().scale() <= 2.0 / 255 + 1e-9 && r.input().scale() > 0.9 * 2.0 / 255, "input scale " + r.input().scale());
        assertTrue(Math.abs(r.input().zeroPoint()) <= 2);
        // with more training the classifier learns the circle
        assertTrue(new MiniQuantizer(42).run(300).floatAccuracy() > 0.85);
    }

    @Test void exp14InputQuantizer() {
        assertEquals(127, MiniQuantizer.quantizeInput(1.0, 0.007843, 0), "round(127.5…) = 128 → clamped to 127");
        assertEquals(-128, MiniQuantizer.quantizeInput(-1.0, 0.007843, 0));
        assertEquals(0, MiniQuantizer.quantizeInput(0.0, 0.007843, 0));
        assertEquals(64, MiniQuantizer.quantizeInput(0.5, 0.007843, 0));
    }
}
