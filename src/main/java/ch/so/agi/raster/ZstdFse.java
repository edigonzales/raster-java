package ch.so.agi.raster;

import java.util.Arrays;

/** Reusable inverse FSE table with a compact normalized count header (RFC 8878 section 4.1). */
final class ZstdFse {
    private static final int[] COST = new int[65];
    static {
        for (int n = 1; n <= 64; n++) COST[n] = (int) Math.round(256 * Math.log(64.0 / n) / Math.log(2));
    }

    final int[][] transitions;
    private final int[] costs;
    private final int[] counts = new int[64];
    private final int[] decode = new int[64];
    private final byte[] header = new byte[64];
    private int headerBits;
    int log;

    ZstdFse(int symbols) {
        transitions = new int[symbols][64];
        costs = new int[symbols];
    }

    ZstdFse(int[][] defaults) {
        transitions = defaults;
        log = Integer.numberOfTrailingZeros(defaults[0].length);
        costs = new int[defaults.length];
        for (int i = 0; i < defaults.length; i++) {
            int bits = 0;
            for (int entry : defaults[i]) bits += entry >>> 6;
            costs[i] = (bits << 8) >> log;
        }
    }

    // Order-zero cost in 1/256 bits, ignoring final state rounding.
    int cost(int[] histogram) {
        int cost = log << 8;
        for (int i = 0; i < histogram.length; i++) {
            if (histogram[i] == 0) continue;
            if (costs[i] == 0) return Integer.MAX_VALUE;
            cost += histogram[i] * costs[i];
        }
        return cost;
    }

    int build(int[] histogram, int total, int accuracy) {
        log = accuracy;
        int size = 1 << log;
        int used = 0, largest = 0, last = 0;
        Arrays.fill(counts, 0);
        for (int i = 0; i < histogram.length; i++) {
            if (histogram[i] == 0) continue;
            last = i;
            if (histogram[i] > histogram[largest]) largest = i;
            counts[i] = Math.max(1, (histogram[i] * size + total / 2) / total);
            used += counts[i];
        }
        if (counts[largest] == used) {
            log = 0;
            header[0] = (byte) largest;
            headerBits = 8;
            transitions[largest][0] = 0;
            Arrays.fill(costs, 0);
            costs[largest] = 1; // zero denotes an absent symbol
            return 8 << 8;
        }
        while (used > size) {
            int best = 0;
            for (int i = 1; i <= last; i++) if (counts[i] > counts[best]) best = i;
            counts[best]--;
            used--;
        }
        counts[largest] += size - used;
        Arrays.fill(header, (byte) 0);
        headerBits = 0;
        emit(log - 5, 4);
        int remaining = size;
        for (int i = 0; i <= last; i++) {
            int value = counts[i] + 1;
            int width = FastZstdEncoder.log2(remaining + 1);
            int cutoff = (2 << width) - (remaining + 2);
            if (value >= (1 << width)) value += cutoff;
            emit(value, value < cutoff ? width : width + 1);
            remaining -= counts[i];
            if (counts[i] == 0) {
                int extra = 0;
                while (counts[i + 1] == 0) {
                    extra++;
                    i++;
                }
                for (; extra >= 3; extra -= 3) emit(3, 2);
                emit(extra, 2);
            }
        }
        for (int i = 0; i < histogram.length; i++) costs[i] = COST[counts[i] << (6 - log)];
        ZstdTables.build(decode, log, counts, last + 1);
        for (int state = 0; state < size; state++) {
            int entry = decode[state];
            int base = entry >>> 16;
            int width = (entry >>> 8) & 255;
            Arrays.fill(transitions[entry & 255], base, base + (1 << width), (width << 6) | state);
        }
        return cost(histogram) + ((headerBits + 7) / 8 << 11);
    }

    private void emit(int value, int n) {
        int i = headerBits >>> 3;
        int bits = value << (headerBits & 7);
        header[i] |= (byte) bits;
        header[i + 1] = (byte) (bits >>> 8);
        headerBits += n;
    }

    int write(byte[] output, int p, int limit) {
        int size = (headerBits + 7) / 8;
        if (limit - p < size) return limit;
        System.arraycopy(header, 0, output, p, size);
        return p + size;
    }
}
