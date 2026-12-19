package ch.so.agi.raster;

import java.nio.ByteBuffer;
import java.util.Arrays;

/** Single-probe Zstandard writer. Each encoder belongs to one tile slot (RFC 8878). */
final class FastZstdEncoder {
    private static final int BLOCK = 1 << 16;
    private static final int HEADER = 10;

    // RFC 8878 sections 3.1.1.3.2.1.1 and 3.1.1.3.2.2.
    private static final int[] LL_BITS = {
            0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 1, 1, 1, 1, 2, 2, 3, 3, 4, 6, 7, 8, 9, 10, 11, 12, 13, 14, 15, 16};
    private static final int[] ML_BITS = {
            0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0,
            1, 1, 1, 1, 2, 2, 3, 3, 4, 4, 5, 7, 8, 9, 10, 11, 12, 13, 14, 15, 16};
    private static final byte[] LL_CODE = codes(LL_BITS);
    private static final byte[] ML_CODE = codes(ML_BITS);
    private static final int[][] LL = transitions(6, 4, 3, 2, 2, 2, 2, 2, 2, 2, 2, 2, 2, 2, 1, 1, 1,
            2, 2, 2, 2, 2, 2, 2, 2, 2, 3, 2, 1, 1, 1, 1, 1, -1, -1, -1, -1);
    private static final int[][] ML = transitions(6, 1, 4, 3, 2, 2, 2, 2, 2, 2, 1, 1, 1, 1, 1, 1, 1,
            1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, -1, -1, -1, -1, -1, -1, -1);
    private static final int[][] OF = transitions(5, 1, 1, 1, 1, 1, 1, 2, 2, 2, 1, 1, 1, 1, 1, 1, 1,
            1, 1, 1, 1, 1, 1, 1, 1, -1, -1, -1, -1, -1);

    private final int[] positions;
    private final int shift;
    private final int skipShift;
    private final char[] literalLengths, matchLengths, distances;
    private int bits, bitCount, cursor;

    FastZstdEncoder(int tileBytes, int level) {
        int size = Math.min(BLOCK, tileBytes);
        // After a miss, level 1 skips ahead more aggressively than level 2.
        skipShift = level == 1 ? 3 : 6;
        int hashBits = Math.min(level == 1 ? 13 : 14, log2(size));
        positions = new int[1 << hashBits];
        shift = 32 - hashBits;
        // A match consumes at least four bytes. Positions are block-local
        // and each block starts with a literal, so 16 bits suffice.
        literalLengths = new char[size / 4];
        matchLengths = new char[size / 4];
        distances = new char[size / 4];
    }

    static long maxLength(int bytes) {
        return HEADER + (long) bytes + 3L * Math.ceilDiv(bytes, BLOCK);
    }

    int compress(ByteBuffer raw, byte[] output) {
        byte[] input = raw.array();
        put32(output, 0, 0xfd2fb528);
        output[4] = (byte) 0x80; // Four-byte content size, no checksum or dictionary.
        output[5] = 6 << 3; // 64 KiB window.
        put32(output, 6, input.length);
        int out = HEADER;
        for (int start = 0; start < input.length;) {
            int size = Math.min(input.length - start, BLOCK);
            int end = start + size;
            int last = end == input.length ? 1 : 0;
            int payload = out + 3;
            if (Arrays.mismatch(input, start, end - 1, input, start + 1, end) < 0) {
                put24(output, out, (size << 3) | 2 | last);
                output[payload] = input[start];
                out = payload + 1;
            } else {
                int length = block(raw, start, end, output, payload);
                if (length == 0) {
                    put24(output, out, (size << 3) | last);
                    System.arraycopy(input, start, output, payload, size);
                    out = payload + size;
                } else {
                    put24(output, out, (length << 3) | 4 | last);
                    out = payload + length;
                }
            }
            start = end;
        }
        return out;
    }

    // The candidate must fit in the space for a raw block. Zero selects raw storage.
    private int block(ByteBuffer raw, int start, int end, byte[] output, int out) {
        byte[] input = raw.array();
        Arrays.fill(positions, -1);
        int count = 0, anchor = start, literals = 0;
        for (int pos = start; pos <= end - 4;) {
            int word = raw.getInt(pos);
            int hash = (word * 0x9e3779b1) >>> shift;
            int match = positions[hash];
            positions[hash] = pos;
            if (match < 0 || raw.getInt(match) != word) {
                pos += 1 + ((pos - anchor) >>> skipShift);
                continue;
            }
            int extra = Arrays.mismatch(input, pos + 4, end, input, match + 4, match + (end - pos));
            int next = extra < 0 ? end : pos + 4 + extra;
            while (pos > anchor && match > start && input[pos - 1] == input[match - 1]) {
                pos--;
                match--;
            }
            int length = pos - anchor;
            // Each match saves at least four bytes, covering the three-byte literals header.
            System.arraycopy(input, anchor, output, out + 3 + literals, length);
            literals += length;
            literalLengths[count] = (char) length;
            matchLengths[count] = (char) (next - pos - 3);
            distances[count] = (char) (pos - match);
            count++;
            pos = anchor = next;
        }
        if (count == 0) return 0;
        System.arraycopy(input, anchor, output, out + 3 + literals, end - anchor);
        literals += end - anchor;
        put24(output, out, (literals << 4) | 12);
        cursor = out + 3 + literals;
        int limit = out + (end - start);
        if (limit - cursor < 3) return 0;
        if (count >= 128) output[cursor++] = (byte) (128 + (count >>> 8));
        output[cursor++] = (byte) count;
        output[cursor++] = 0; // Predefined FSE tables.
        return writeSequences(output, out, limit, count);
    }

    private int writeSequences(byte[] output, int out, int limit, int count) {
        bits = bitCount = 0;
        int ll = 0, ml = 0, of = 0;
        // Zstd decodes backwards. The last sequence has no state update.
        for (int i = count - 1; i >= 0; i--) {
            // At most 17 state bits and 15 + 15 + 16 extra bits per sequence.
            if (limit - cursor < 8) return 0;
            int literal = literalLengths[i];
            int match = matchLengths[i];
            int offset = distances[i] + 3; // Explicit distance, no repeat codes.
            int l = LL_CODE[literal], m = ML_CODE[match], o = log2(offset);
            int lt = LL[l][ll], mt = ML[m][ml], ot = OF[o][of];
            if (i < count - 1) {
                put(output, of, ot >>> 6);
                put(output, ml, mt >>> 6);
                put(output, ll, lt >>> 6);
            }
            ll = lt & 63;
            ml = mt & 63;
            of = ot & 63;
            put(output, literal, LL_BITS[l]);
            put(output, match, ML_BITS[m]);
            put(output, offset, o);
        }
        if (limit - cursor < 4) return 0; // Final states, stop bit and padding.
        put(output, ml, 6);
        put(output, of, 5);
        put(output, ll, 6);
        output[cursor++] = (byte) (bits | (1 << bitCount));
        return cursor - out;
    }

    private void put(byte[] output, int value, int length) {
        bits |= (value & ((1 << length) - 1)) << bitCount;
        bitCount += length;
        while (bitCount >= 8) {
            output[cursor++] = (byte) bits;
            bits >>>= 8;
            bitCount -= 8;
        }
    }

    private static void put32(byte[] bytes, int pos, int value) {
        put24(bytes, pos, value);
        bytes[pos + 3] = (byte) (value >>> 24);
    }

    private static void put24(byte[] bytes, int pos, int value) {
        bytes[pos] = (byte) value;
        bytes[pos + 1] = (byte) (value >>> 8);
        bytes[pos + 2] = (byte) (value >>> 16);
    }

    private static int log2(int value) {
        return 31 - Integer.numberOfLeadingZeros(value);
    }

    private static byte[] codes(int[] lengths) {
        byte[] result = new byte[BLOCK];
        for (int i = 0, pos = 0; pos < BLOCK; i++) {
            int end = pos + (1 << lengths[i]);
            Arrays.fill(result, pos, end, (byte) i);
            pos = end;
        }
        return result;
    }

    // Invert the FSE decoding table (RFC 8878 section 4.1.1). Each entry
    // stores the number of low state bits to emit and the preceding state.
    private static int[][] transitions(int log, int... frequencies) {
        int size = 1 << log;
        int[] symbols = new int[size];
        int high = size;
        for (int i = 0; i < frequencies.length; i++) {
            if (frequencies[i] < 0) symbols[--high] = i;
        }
        int step = size / 2 + size / 8 + 3;
        int pos = 0;
        for (int i = 0; i < frequencies.length; i++) {
            for (int j = 0; j < frequencies[i]; j++) {
                symbols[pos] = i;
                do {
                    pos = (pos + step) & (size - 1);
                } while (pos >= high);
            }
            frequencies[i] = Math.abs(frequencies[i]);
        }
        int[][] table = new int[frequencies.length][size];
        for (int state = 0; state < size; state++) {
            int symbol = symbols[state];
            int n = frequencies[symbol]++;
            int width = log - log2(n);
            int base = (n << width) - size;
            Arrays.fill(table[symbol], base, base + (1 << width), (width << 6) | state);
        }
        return table;
    }
}
