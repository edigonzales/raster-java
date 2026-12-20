package ch.so.agi.raster;

/** Sequence alphabets and FSE state transitions shared by the ZSTD codecs. */
final class ZstdTables {
    private ZstdTables() {}

    // RFC 8878 sections 3.1.1.3.2.1.1 and 3.1.1.3.2.2.
    static final int[] LL_BITS = {
            0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 1, 1, 1, 1, 2, 2, 3, 3, 4, 6, 7, 8, 9, 10, 11, 12, 13, 14, 15, 16};
    static final int[] ML_BITS = {
            0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0,
            1, 1, 1, 1, 2, 2, 3, 3, 4, 4, 5, 7, 8, 9, 10, 11, 12, 13, 14, 15, 16};
    static final int[] LL = defaults(6, 4, 3, 2, 2, 2, 2, 2, 2, 2, 2, 2, 2, 2, 1, 1, 1,
            2, 2, 2, 2, 2, 2, 2, 2, 2, 3, 2, 1, 1, 1, 1, 1, -1, -1, -1, -1);
    static final int[] ML = defaults(6, 1, 4, 3, 2, 2, 2, 2, 2, 2, 1, 1, 1, 1, 1, 1, 1,
            1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, -1, -1, -1, -1, -1, -1, -1);
    static final int[] OF = defaults(5, 1, 1, 1, 1, 1, 1, 2, 2, 2, 1, 1, 1, 1, 1, 1, 1,
            1, 1, 1, 1, 1, 1, 1, 1, -1, -1, -1, -1, -1);

    static int[] defaults(int log, int... frequencies) {
        int[] states = new int[1 << log];
        build(states, log, frequencies, frequencies.length);
        return states;
    }

    // Each entry encodes the symbol, bit count, and first successor state.
    // The caller verifies the total and supplies disposable frequency counts.
    static void build(int[] states, int log, int[] frequencies, int count) {
        int size = 1 << log;
        int high = size;
        for (int i = 0; i < count; i++) {
            if (frequencies[i] < 0) states[--high] = i;
        }
        int step = size / 2 + size / 8 + 3;
        int pos = 0;
        for (int i = 0; i < count; i++) {
            for (int j = 0; j < frequencies[i]; j++) {
                states[pos] = i;
                do {
                    pos = (pos + step) & (size - 1);
                } while (pos >= high);
            }
            frequencies[i] = Math.abs(frequencies[i]);
        }
        for (int state = 0; state < size; state++) {
            int symbol = states[state];
            int n = frequencies[symbol]++;
            int width = log - (31 - Integer.numberOfLeadingZeros(n));
            int base = (n << width) - size;
            states[state] = (base << 16) | (width << 8) | symbol;
        }
    }
}
