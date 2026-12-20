package ch.so.agi.raster;

import java.math.BigDecimal;
import java.math.MathContext;

final class RasterMath {
    private RasterMath() {}

    static boolean near(double first, double second) {
        return Double.isFinite(first) && Double.isFinite(second)
                && Math.abs(first - second) <= 4 * Math.max(Math.ulp(first), Math.ulp(second));
    }

    static boolean sameEdge(double end, double calculated, double step, int size) {
        // An overview preserves the original extent but rounds the step ratio and product.
        // Their absolute error remains significant when the end coordinate is close to zero.
        double error = Math.abs(calculated - end);
        return error == 0 || (error < Math.abs(step) / 2
                && (near(end, calculated) || error <= 2.0 * size * Math.ulp(step)));
    }

    static double mean(double[] values, int count) {
        return mean(values, null, null, count);
    }

    /** Finite inputs with optional positive weights, separable for bilinear interpolation. */
    static double mean(double[] values, double[] horizontal, double[] vertical, int count) {
        if (count == 1) return values[0];
        return accumulate(values, horizontal, vertical, count, true);
    }

    /** Unnormalised sum, also for signed convolution kernels. */
    static double sum(double[] values, double[] weights, int count) {
        return accumulate(values, weights, null, count, false);
    }

    private static double accumulate(double[] values, double[] horizontal, double[] vertical, int count,
            boolean normalize) {
        double sum = 0, correction = 0, residuals = 0;
        double totalWeight = 0, weightCorrection = 0;
        double min = values[0], max = values[0];
        boolean underflow = false;
        for (int i = 0; i < count; i++) {
            double value = values[i];
            double x = horizontal == null ? 1 : horizontal[i];
            double y = vertical == null ? 1 : vertical[i];
            double weight = x * y;
            double term = value * weight;
            double next = sum + term;
            double residual = Math.abs(sum) >= Math.abs(term) ? (sum - next) + term : (term - next) + sum;
            correction += residual;
            residuals += Math.abs(residual);
            if (horizontal != null) {
                underflow |= x != 0 && y != 0 && (Math.abs(weight) < Double.MIN_NORMAL
                        || (value != 0 && Math.abs(term) < Double.MIN_NORMAL));
                double remainder = Math.fma(x, y, -weight);
                double productError = Math.fma(value, remainder, Math.fma(value, weight, -term));
                correction += productError;
                residuals += Math.abs(productError);
                if (normalize) {
                    double nextWeight = totalWeight + weight;
                    weightCorrection += (totalWeight >= weight ? (totalWeight - nextWeight) + weight
                            : (weight - nextWeight) + totalWeight) + remainder;
                    totalWeight = nextWeight;
                }
            }
            sum = next;
            min = Math.min(min, value);
            max = Math.max(max, value);
        }
        double divisor = horizontal == null ? count : totalWeight + weightCorrection;
        double result = normalize ? (sum + correction) / divisor : sum + correction;
        // Severe cancellation can expose rounding even in the compensation term.
        boolean cancelled = residuals != 0 && Math.abs(sum + correction) <= residuals * count;
        if (!Double.isFinite(result) || !Double.isFinite(divisor) || underflow || cancelled) {
            BigDecimal exact = BigDecimal.ZERO, weightSum = BigDecimal.ZERO;
            for (int i = 0; i < count; i++) {
                BigDecimal weight = horizontal == null ? BigDecimal.ONE : new BigDecimal(horizontal[i]);
                if (vertical != null) weight = weight.multiply(new BigDecimal(vertical[i]));
                exact = exact.add(new BigDecimal(values[i]).multiply(weight));
                if (normalize) weightSum = weightSum.add(weight);
            }
            result = normalize ? exact.divide(weightSum, MathContext.DECIMAL128).doubleValue() : exact.doubleValue();
        }
        return normalize ? Math.clamp(result, min, max) : result;
    }
}
