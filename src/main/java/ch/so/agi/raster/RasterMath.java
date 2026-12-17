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

    /** Mean of one to four finite values with two finite, positive weight factors per sample. */
    static double mean(double[] values, double[] horizontal, double[] vertical, int count) {
        if (count == 1) return values[0];
        boolean weighted = horizontal != null;
        double firstWeight = weighted ? horizontal[0] * vertical[0] : 1;
        double sum = values[0] * firstWeight;
        double weightCorrection = weighted ? Math.fma(horizontal[0], vertical[0], -firstWeight) : 0;
        double correction = weighted
                ? Math.fma(values[0], weightCorrection, Math.fma(values[0], firstWeight, -sum)) : 0;
        double totalWeight = firstWeight;
        double min = values[0], max = values[0];
        boolean underflow = weighted && (firstWeight < Double.MIN_NORMAL
                || (values[0] != 0 && Math.abs(sum) < Double.MIN_NORMAL));
        for (int i = 1; i < count; i++) {
            double value = values[i], weight = weighted ? horizontal[i] * vertical[i] : 1;
            double term = value * weight;
            underflow |= weighted && (weight < Double.MIN_NORMAL || (value != 0 && Math.abs(term) < Double.MIN_NORMAL));
            double next = sum + term;
            correction += Math.abs(sum) >= Math.abs(term) ? (sum - next) + term : (term - next) + sum;
            double nextWeight = totalWeight + weight;
            if (weighted) {
                double remainder = Math.fma(horizontal[i], vertical[i], -weight);
                correction += Math.fma(value, remainder, Math.fma(value, weight, -term));
                weightCorrection += (totalWeight >= weight ? (totalWeight - nextWeight) + weight
                        : (weight - nextWeight) + totalWeight) + remainder;
            }
            sum = next;
            totalWeight = nextWeight;
            min = Math.min(min, value);
            max = Math.max(max, value);
        }
        double normalization = totalWeight + weightCorrection;
        double mean = (sum + correction) / normalization;
        if (!Double.isFinite(mean) || !Double.isFinite(normalization) || underflow) {
            // Preserve the mean when an intermediate overflows or loses subnormal contributions.
            BigDecimal exact = BigDecimal.ZERO, weightSum = BigDecimal.ZERO;
            for (int i = 0; i < count; i++) {
                BigDecimal weight = weighted
                        ? new BigDecimal(horizontal[i]).multiply(new BigDecimal(vertical[i])) : BigDecimal.ONE;
                exact = exact.add(new BigDecimal(values[i]).multiply(weight));
                weightSum = weightSum.add(weight);
            }
            mean = exact.divide(weightSum, MathContext.DECIMAL128).doubleValue();
        }
        return Math.clamp(mean, min, max);
    }
}
