package ch.so.agi.raster;

import java.util.Arrays;

/** One immutable neighbourhood operation. Input values are finite or NaN. */
final class Focal {
    enum Kind { MIN, MAX, COUNT, SUM, MEAN, RANGE, MEDIAN, STDDEV, GAUSSIAN, CONVOLVE, FILL }

    final Kind kind;
    final int radius;
    private final double[][] kernel;
    private final double sigma;

    Focal(Kind kind, int radius, double sigma) {
        if (radius < 1 || radius > RasterOperations.READ_SIDE) throw new IllegalArgumentException("Invalid radius");
        if (kind == Kind.GAUSSIAN && (!Double.isFinite(sigma) || sigma <= 0)) {
            throw new IllegalArgumentException("Invalid Gaussian sigma");
        }
        this.kind = kind;
        this.radius = radius;
        this.sigma = sigma;
        kernel = null;
    }

    Focal(double[][] coefficients) {
        kind = Kind.CONVOLVE;
        sigma = 0;
        int rows = coefficients.length;
        int cols = rows == 0 || coefficients[0] == null ? 0 : coefficients[0].length;
        radius = Math.max(rows, cols) / 2;
        if (rows % 2 == 0 || cols % 2 == 0 || radius > RasterOperations.READ_SIDE) {
            throw new IllegalArgumentException("Expected odd kernel dimensions within the supported radius");
        }
        kernel = new double[rows][];
        for (int y = 0; y < rows; y++) {
            double[] row = coefficients[y];
            if (row == null || row.length != cols) throw new IllegalArgumentException("Ragged kernel");
            kernel[y] = row.clone();
            for (double v : kernel[y]) {
                if (!Double.isFinite(v)) throw new IllegalArgumentException("Non-finite kernel coefficient");
            }
        }
    }

    void apply(double[] input, double[] output, int width, int height, int left, int top, int right, int bottom) {
        int rx = kernel == null ? radius : kernel[0].length / 2;
        int ry = kernel == null ? radius : kernel.length / 2;
        int size = Math.min(width, 2 * rx + 1) * Math.min(height, 2 * ry + 1);
        double[] values = new double[size];
        boolean weighted = kind == Kind.GAUSSIAN || kind == Kind.FILL;
        double[] weights = weighted || kernel != null ? new double[size] : null;
        for (int y = top; y < bottom; y++) {
            for (int x = left; x < right; x++) {
                int p = y * width + x;
                boolean missing = Double.isNaN(input[p]);
                if (kind == Kind.FILL ? !missing : missing) {
                    output[p] = input[p];
                    continue;
                }
                int n = 0;
                for (int j = Math.max(-ry, -y); j <= Math.min(ry, height - 1 - y); j++) {
                    for (int i = Math.max(-rx, -x); i <= Math.min(rx, width - 1 - x); i++) {
                        double value = input[p + j * width + i];
                        if (Double.isNaN(value)) continue;
                        if (kind == Kind.FILL) {
                            int distance2 = i * i + j * j;
                            if (distance2 > radius * radius) continue;
                            weights[n] = 1.0 / distance2;
                        } else if (kind == Kind.GAUSSIAN) {
                            double weight = Math.exp(-0.5 * (i * i + j * j) / sigma / sigma);
                            if (weight == 0) continue;
                            weights[n] = weight;
                        } else if (kernel != null) {
                            weights[n] = kernel[ry - j][rx - i];
                        }
                        values[n++] = value;
                    }
                }
                double v = n == 0 ? Double.NaN : switch (kind) {
                    case MEAN, GAUSSIAN, FILL -> RasterMath.mean(values, weights, null, n);
                    case SUM, CONVOLVE -> RasterMath.sum(values, weights, n);
                    case COUNT -> n;
                    case MEDIAN -> median(values, n);
                    case STDDEV -> deviation(values, n);
                    case MIN, MAX, RANGE -> extremes(values, n);
                };
                output[p] = Double.isFinite(v) ? v : Double.NaN;
            }
        }
    }

    private double extremes(double[] a, int n) {
        double min = a[0], max = a[0];
        for (int i = 1; i < n; i++) {
            min = Math.min(min, a[i]);
            max = Math.max(max, a[i]);
        }
        return kind == Kind.MIN ? min : kind == Kind.MAX ? max : max - min;
    }

    private static double median(double[] a, int n) {
        Arrays.sort(a, 0, n);
        if (n % 2 != 0) return a[n / 2];
        a[0] = a[n / 2 - 1];
        a[1] = a[n / 2];
        return RasterMath.mean(a, 2);
    }

    private static double deviation(double[] a, int n) {
        // Centre before squaring. Scale by a power of two to keep even extreme differences finite.
        double scale = 0;
        for (int i = 0; i < n; i++) scale = Math.max(scale, Math.abs(a[i]));
        if (scale == 0) return 0;
        int exponent = Math.getExponent(scale);
        double origin = Math.scalb(a[0], -exponent);
        for (int i = 0; i < n; i++) a[i] = Math.scalb(a[i], -exponent) - origin;
        double mean = RasterMath.mean(a, n);
        double sum = 0;
        for (int i = 0; i < n; i++) sum = Math.fma(a[i] - mean, a[i] - mean, sum);
        return Math.min(scale, Math.scalb(Math.sqrt(sum / n), exponent));
    }
}
