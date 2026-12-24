package com.embedlab.core.tinyml;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/**
 * "Mini quantizer" — a TEACHING TOOL, NOT TensorFlow. It trains the network of Exp 14 (Dense 2→8 ReLU → Dense 8→2
 * softmax) on the same synthetic dataset (200 points in [−1, 1]², class 1 when x₀² + x₁² > 0.5) with the Keras defaults
 * (Glorot-uniform weights, zero biases, Adam lr 0.001, batch 32, 15 epochs), then applies affine int8 post-training
 * quantization the way the TFLite converter does with TFLITE_BUILTINS_INT8 (per-tensor symmetric int8 weights, int32
 * biases, asymmetric int8 activations calibrated on 50 representative samples, softmax output scale 1/256) and checks
 * the integer-only inference against the float model. It reports the raw weight bytes; a real .tflite file is larger
 * because the FlatBuffer also stores tensor names, shapes, quantization parameters and operator descriptions.
 */
public final class MiniQuantizer {

    /** Affine quantization parameters: real = scale × (q − zeroPoint). */
    public record QParams(double scale, int zeroPoint) {
        public int quantize(double v) { return (int) Math.max(-128, Math.min(127, Math.round(v / scale) + zeroPoint)); }
        public double dequantize(int q) { return scale * (q - zeroPoint); }
    }

    /** Everything the tool shows. */
    public record Result(int epochs, double finalLoss, double floatAccuracy, double int8Accuracy, double agreement,
                         QParams input, QParams hidden, QParams logits, QParams output,
                         double w1Scale, double w2Scale, byte[] w1, byte[] w2, int[] b1, int[] b2,
                         int weightBytes, int biasBytes, List<Double> lossPerEpoch) {
        public int rawBytes() { return weightBytes + biasBytes; }
    }

    private final Random rnd;
    final double[][] x;
    final int[] y;
    // float model: W1[2][8], b1[8], W2[8][2], b2[2]
    final double[][] w1 = new double[2][8], w2 = new double[8][2];
    final double[] b1 = new double[8], b2 = new double[2];

    public MiniQuantizer(long seed) {
        rnd = new Random(seed);
        x = new double[200][2];
        y = new int[200];
        for (int i = 0; i < 200; i++) {
            x[i][0] = rnd.nextDouble() * 2 - 1;
            x[i][1] = rnd.nextDouble() * 2 - 1;
            y[i] = x[i][0] * x[i][0] + x[i][1] * x[i][1] > 0.5 ? 1 : 0;
        }
        glorot(w1, 2, 8);
        glorot(w2, 8, 2);
    }

    private void glorot(double[][] w, int in, int out) {
        double lim = Math.sqrt(6.0 / (in + out));
        for (double[] row : w) for (int j = 0; j < row.length; j++) row[j] = (rnd.nextDouble() * 2 - 1) * lim;
    }

    // ------------------------------------------------------------------ float model

    private double[] hidden(double[] in) {
        double[] h = new double[8];
        for (int j = 0; j < 8; j++) h[j] = Math.max(0, in[0] * w1[0][j] + in[1] * w1[1][j] + b1[j]);
        return h;
    }

    private double[] logits(double[] h) {
        double[] z = new double[2];
        for (int k = 0; k < 2; k++) { z[k] = b2[k]; for (int j = 0; j < 8; j++) z[k] += h[j] * w2[j][k]; }
        return z;
    }

    static double[] softmax(double[] z) {
        double m = Math.max(z[0], z[1]);
        double e0 = Math.exp(z[0] - m), e1 = Math.exp(z[1] - m), s = e0 + e1;
        return new double[]{e0 / s, e1 / s};
    }

    public int predictFloat(double[] in) {
        double[] p = softmax(logits(hidden(in)));
        return p[1] > p[0] ? 1 : 0;
    }

    /** Adam on sparse categorical cross-entropy; returns the mean loss of each epoch. */
    public List<Double> train(int epochs) {
        double lr = 0.001, beta1 = 0.9, beta2 = 0.999, eps = 1e-7;
        double[][] mW1 = new double[2][8], vW1 = new double[2][8], mW2 = new double[8][2], vW2 = new double[8][2];
        double[] mb1 = new double[8], vb1 = new double[8], mb2 = new double[2], vb2 = new double[2];
        int t = 0;
        List<Double> losses = new ArrayList<>();
        int[] order = new int[x.length];
        for (int i = 0; i < order.length; i++) order[i] = i;
        for (int ep = 0; ep < epochs; ep++) {
            for (int i = order.length - 1; i > 0; i--) { int j = rnd.nextInt(i + 1); int tmp = order[i]; order[i] = order[j]; order[j] = tmp; }
            double epochLoss = 0;
            for (int start = 0; start < order.length; start += 32) {
                int end = Math.min(order.length, start + 32), n = end - start;
                double[][] gW1 = new double[2][8], gW2 = new double[8][2];
                double[] gb1 = new double[8], gb2 = new double[2];
                for (int s = start; s < end; s++) {
                    double[] in = x[order[s]];
                    double[] h = hidden(in);
                    double[] p = softmax(logits(h));
                    int lab = y[order[s]];
                    epochLoss += -Math.log(Math.max(p[lab], 1e-12));
                    double[] dz = {p[0] - (lab == 0 ? 1 : 0), p[1] - (lab == 1 ? 1 : 0)};
                    for (int k = 0; k < 2; k++) { gb2[k] += dz[k] / n; for (int j = 0; j < 8; j++) gW2[j][k] += h[j] * dz[k] / n; }
                    for (int j = 0; j < 8; j++) {
                        if (h[j] <= 0) continue;
                        double dh = dz[0] * w2[j][0] + dz[1] * w2[j][1];
                        gb1[j] += dh / n;
                        gW1[0][j] += in[0] * dh / n;
                        gW1[1][j] += in[1] * dh / n;
                    }
                }
                t++;
                double c1 = 1 - Math.pow(beta1, t), c2 = 1 - Math.pow(beta2, t);
                for (int a = 0; a < 2; a++) for (int j = 0; j < 8; j++) w1[a][j] -= adam(gW1[a][j], mW1[a], vW1[a], j, beta1, beta2, lr, eps, c1, c2);
                for (int j = 0; j < 8; j++) for (int k = 0; k < 2; k++) w2[j][k] -= adam(gW2[j][k], mW2[j], vW2[j], k, beta1, beta2, lr, eps, c1, c2);
                for (int j = 0; j < 8; j++) b1[j] -= adam(gb1[j], mb1, vb1, j, beta1, beta2, lr, eps, c1, c2);
                for (int k = 0; k < 2; k++) b2[k] -= adam(gb2[k], mb2, vb2, k, beta1, beta2, lr, eps, c1, c2);
            }
            losses.add(epochLoss / order.length);
        }
        return losses;
    }

    private static double adam(double g, double[] m, double[] v, int i, double b1, double b2, double lr, double eps, double c1, double c2) {
        m[i] = b1 * m[i] + (1 - b1) * g;
        v[i] = b2 * v[i] + (1 - b2) * g * g;
        return lr * (m[i] / c1) / (Math.sqrt(v[i] / c2) + eps);
    }

    // ------------------------------------------------------------------ quantization

    /** Asymmetric int8 parameters for a calibrated range (always containing 0, as TFLite requires). */
    static QParams asymmetric(double min, double max) {
        min = Math.min(min, 0);
        max = Math.max(max, 0);
        double scale = (max - min) / 255.0;
        if (scale == 0) scale = 1e-8;
        int zp = (int) Math.round(-128 - min / scale);
        return new QParams(scale, Math.max(-128, Math.min(127, zp)));
    }

    private static double maxAbs(double[][] w) {
        double m = 0;
        for (double[] r : w) for (double v : r) m = Math.max(m, Math.abs(v));
        return m == 0 ? 1e-8 : m;
    }

    /** Train, quantize and evaluate. */
    public Result run(int epochs) {
        List<Double> losses = train(epochs);
        // calibration on the first 50 samples (the manual's rep_dataset)
        double inMin = 0, inMax = 0, hMax = 0, zMin = 0, zMax = 0;
        for (int i = 0; i < 50; i++) {
            inMin = Math.min(inMin, Math.min(x[i][0], x[i][1]));
            inMax = Math.max(inMax, Math.max(x[i][0], x[i][1]));
            double[] h = hidden(x[i]);
            for (double v : h) hMax = Math.max(hMax, v);
            double[] z = logits(h);
            zMin = Math.min(zMin, Math.min(z[0], z[1]));
            zMax = Math.max(zMax, Math.max(z[0], z[1]));
        }
        QParams qin = asymmetric(inMin, inMax), qh = asymmetric(0, hMax), qz = asymmetric(zMin, zMax), qout = new QParams(1.0 / 256, -128);
        double sw1 = maxAbs(w1) / 127, sw2 = maxAbs(w2) / 127;
        byte[] qw1 = new byte[16], qw2 = new byte[16];
        for (int a = 0; a < 2; a++) for (int j = 0; j < 8; j++) qw1[a * 8 + j] = (byte) Math.max(-127, Math.min(127, Math.round(w1[a][j] / sw1)));
        for (int j = 0; j < 8; j++) for (int k = 0; k < 2; k++) qw2[j * 2 + k] = (byte) Math.max(-127, Math.min(127, Math.round(w2[j][k] / sw2)));
        int[] qb1 = new int[8], qb2 = new int[2];
        for (int j = 0; j < 8; j++) qb1[j] = (int) Math.round(b1[j] / (qin.scale() * sw1));
        for (int k = 0; k < 2; k++) qb2[k] = (int) Math.round(b2[k] / (qh.scale() * sw2));
        int floatOk = 0, intOk = 0, agree = 0;
        for (int i = 0; i < x.length; i++) {
            int pf = predictFloat(x[i]);
            int pq = predictInt8(x[i], qin, qh, qz, qout, sw1, sw2, qw1, qw2, qb1, qb2);
            if (pf == y[i]) floatOk++;
            if (pq == y[i]) intOk++;
            if (pf == pq) agree++;
        }
        return new Result(epochs, losses.get(losses.size() - 1), floatOk / 200.0, intOk / 200.0, agree / 200.0, qin, qh, qz, qout, sw1, sw2,
                qw1, qw2, qb1, qb2, qw1.length + qw2.length, 4 * (qb1.length + qb2.length), losses);
    }

    /** Integer-only inference as TFLite Micro runs it: int32 accumulators, requantization, fused ReLU, int8 softmax. */
    static int predictInt8(double[] in, QParams qin, QParams qh, QParams qz, QParams qout, double sw1, double sw2,
                           byte[] qw1, byte[] qw2, int[] qb1, int[] qb2) {
        int[] xi = {qin.quantize(in[0]), qin.quantize(in[1])};
        int[] h = new int[8];
        double m1 = qin.scale() * sw1 / qh.scale();
        for (int j = 0; j < 8; j++) {
            long acc = qb1[j];
            for (int a = 0; a < 2; a++) acc += (long) (xi[a] - qin.zeroPoint()) * qw1[a * 8 + j];
            int q = (int) Math.round(acc * m1) + qh.zeroPoint();
            h[j] = Math.max(qh.zeroPoint(), Math.min(127, q));                    // ReLU fused: clamp at real 0
        }
        double m2 = qh.scale() * sw2 / qz.scale();
        double[] z = new double[2];
        for (int k = 0; k < 2; k++) {
            long acc = qb2[k];
            for (int j = 0; j < 8; j++) acc += (long) (h[j] - qh.zeroPoint()) * qw2[j * 2 + k];
            int q = Math.max(-128, Math.min(127, (int) Math.round(acc * m2) + qz.zeroPoint()));
            z[k] = qz.dequantize(q);
        }
        double[] p = softmax(z);
        int p0 = qout.quantize(p[0]), p1 = qout.quantize(p[1]);
        return p1 > p0 ? 1 : 0;
    }

    /** The manual's on-device input quantizer (Exp 14 dynamic): round half away from zero, then clamp to int8. */
    public static int quantizeInput(double v, double scale, int zeroPoint) {
        double r = v / scale;
        long q = (long) (r >= 0 ? Math.floor(r + 0.5) : Math.ceil(r - 0.5)) + zeroPoint;
        return (int) Math.max(-128, Math.min(127, q));
    }
}
