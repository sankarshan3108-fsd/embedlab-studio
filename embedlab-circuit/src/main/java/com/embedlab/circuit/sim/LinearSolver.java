package com.embedlab.circuit.sim;

/** Dense Gaussian elimination with partial pivoting (circuits in EmbedLab have at most a few hundred unknowns). */
final class LinearSolver {
    private LinearSolver() {}

    /**
     * Solves A·x = b in place. Returns null if the matrix is singular (the engine then reports a
     * "circuit cannot be solved" problem, e.g. two ideal sources in parallel).
     */
    static double[] solve(double[][] a, double[] b) {
        int n = b.length;
        for (int col = 0; col < n; col++) {
            int piv = col;
            double max = Math.abs(a[col][col]);
            for (int r = col + 1; r < n; r++) {
                double v = Math.abs(a[r][col]);
                if (v > max) { max = v; piv = r; }
            }
            if (max < 1e-18) return null;
            if (piv != col) {
                double[] t = a[piv]; a[piv] = a[col]; a[col] = t;
                double tb = b[piv]; b[piv] = b[col]; b[col] = tb;
            }
            double d = a[col][col];
            for (int r = col + 1; r < n; r++) {
                double f = a[r][col] / d;
                if (f == 0) continue;
                double[] ar = a[r], ac = a[col];
                for (int c = col; c < n; c++) ar[c] -= f * ac[c];
                b[r] -= f * b[col];
            }
        }
        double[] x = new double[n];
        for (int r = n - 1; r >= 0; r--) {
            double s = b[r];
            for (int c = r + 1; c < n; c++) s -= a[r][c] * x[c];
            x[r] = s / a[r][r];
        }
        return x;
    }
}
