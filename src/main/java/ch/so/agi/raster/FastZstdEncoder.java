package ch.so.agi.raster;

import java.lang.invoke.MethodHandles;
import java.lang.invoke.VarHandle;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.Arrays;

/** Block-local Zstandard writer. Each encoder belongs to one tile slot (RFC 8878). */
final class FastZstdEncoder {
    private static final int BLOCK = 1 << 16;
    private static final int HEADER = 10;
    private static final int SEQUENCE = 6;
    private static final VarHandle LONG_LE =
            MethodHandles.byteArrayViewVarHandle(long[].class, ByteOrder.LITTLE_ENDIAN);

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

    private final char[] positions;
    private final int runStep;
    private final int rowBytes;
    private final int shift;
    private final int skipShift;
    private final byte[] scratch;
    private Huffman previous;
    private int bits, bitCount, cursor;

    FastZstdEncoder(int tileBytes, int level, int rowBytes) {
        this.rowBytes = rowBytes;
        int size = Math.min(BLOCK, tileBytes);
        // After a miss, level 1 skips ahead more aggressively than level 2.
        runStep = level == 1 ? 4 : 2;
        skipShift = level == 1 ? 3 : 6;
        int hashBits = Math.min(level == 1 ? 13 : 14, log2(size));
        positions = new char[1 << hashBits];
        shift = 32 - hashBits;
        // Literals grow from the front, six-byte sequences from the back.
        // Each sequence replaces at least four input bytes, so even the
        // densest block fits without a separate limit on the match count.
        scratch = new byte[size + size / 2];
    }

    static long maxLength(int bytes) {
        return HEADER + (long) bytes + 3L * Math.ceilDiv(bytes, BLOCK);
    }

    int compress(ByteBuffer raw, byte[] output) {
        byte[] input = raw.array();
        previous = null;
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

    // Long zero runs, small deltas and noisy low bytes are common after
    // floating-point prediction. Repeated words favour the general search.
    // -1 selects Huffman literals without a match search.
    // 0 selects hashing, 1 the zero-run path, larger distances a
    // candidate from an earlier row or another repeated byte sequence.
    private int searchDistance(ByteBuffer raw, int start, int end) {
        if (end - start < 4096) return 0;
        Arrays.fill(positions, (char) 0);
        int same = 0, left = 0, right = 0;
        int runs = 0, small = 0, large = 0, repeated = 0;
        int samples = (end - start) / 64;
        for (int i = 0; i < samples; i++) {
            // Move the sample by one word every eight spans to cover different
            // columns in repeated rows while still sampling words more than once.
            int p = start + i * 64 + (i & 56);
            long word = raw.getLong(p);
            // An odd stride avoids sampling just the first byte plane.
            if (word != 0 && p - start > rowBytes && i % 7 == 0) {
                int above = p - rowBytes;
                if (word == raw.getLong(above)) same++;
                if (word == raw.getLong(above - 1)) left++;
                if (word == raw.getLong(above + 1)) right++;
            }
            int value = (byte) word;
            if (word == 0) {
                runs++;
            } else if (value < -16 || value > 16) {
                large++;
                int hash = (int) ((word * 0x9e3779b185ebca87L) >>> (shift + 32));
                int match = start + positions[hash] - 1;
                if (match >= start && raw.getLong(match) == word) repeated++;
                positions[hash] = (char) (p - start + 1);
            } else if (value != 0) {
                small++;
            }
        }
        int best = Math.max(same, Math.max(left, right));
        if (best * 7 * 8 >= samples) return rowBytes + (best == same ? 0 : best == left ? 1 : -1);
        if (runs == 0 && large * 32 < samples && small * 4 > samples * 3) {
            return periodicDistance(raw, start, end);
        }
        return runs * 8 >= samples && small * 24 >= samples && large * 8 >= samples && repeated * 4 < large ? 1 : 0;
    }

    // Small differences often produce many unprofitable short matches.
    // The TIFF tile width is a multiple of 16 pixels. This stride probes the
    // same columns on every row, including repetitions many rows apart.
    private int periodicDistance(ByteBuffer raw, int start, int end) {
        Arrays.fill(positions, (char) 0);
        for (int p = start; p <= end - 8; p += 16) {
            long word = raw.getLong(p);
            int hash = (int) ((word * 0x9e3779b185ebca87L) >>> (shift + 32));
            int match = start + positions[hash] - 1;
            if (match >= start && raw.getLong(match) == word) return p - match;
            positions[hash] = (char) (p - start + 1);
        }
        return -1;
    }

    // The candidate must fit in the space for a raw block. Zero selects raw storage.
    private int block(ByteBuffer raw, int start, int end, byte[] output, int out) {
        byte[] input = raw.array();
        int hint = searchDistance(raw, start, end);
        boolean runs = hint == 1;
        // Discard all sample positions before looking for backwards matches.
        if (!runs && hint >= 0) Arrays.fill(positions, (char) 0);
        int distance = 0;
        int anchor = start, literals = 0, sequences = scratch.length;
        int pos = runs ? start + 1 : start;
        while (hint >= 0 && pos <= end - 4) {
            int word = raw.getInt(pos);
            int match;
            if (runs) {
                match = pos - 1;
                if (word != 0 || input[match] != 0) {
                    pos += runStep;
                    continue;
                }
            } else {
                int hash = (word * 0x9e3779b1) >>> shift;
                match = start + positions[hash] - 1;
                positions[hash] = (char) (pos - start + 1);
                if (hint != 0 && pos - start >= hint && raw.getInt(pos - hint) == word) {
                    match = pos - hint;
                } else if (distance != 0 && raw.getInt(pos - distance) == word) {
                    match = pos - distance;
                } else if (match < start || raw.getInt(match) != word) {
                    pos += 1 + ((pos - anchor) >>> skipShift);
                    continue;
                }
            }
            int extra = Arrays.mismatch(input, pos + 4, end, input, match + 4, match + (end - pos));
            int next = extra < 0 ? end : pos + 4 + extra;
            while (pos > anchor && match > start && input[pos - 1] == input[match - 1]) {
                pos--;
                match--;
            }
            int length = pos - anchor;
            System.arraycopy(input, anchor, scratch, literals, length);
            literals += length;
            // All three values fit in 16 bits since the block starts with a literal.
            distance = pos - match;
            sequences -= SEQUENCE;
            put16(scratch, sequences, length);
            put16(scratch, sequences + 2, next - pos - 3);
            put16(scratch, sequences + 4, distance);
            pos = anchor = next;
        }
        int count = (scratch.length - sequences) / SEQUENCE;
        System.arraycopy(input, anchor, scratch, literals, end - anchor);
        literals += end - anchor;

        int limit = out + (end - start);
        Huffman model = Huffman.choose(scratch, literals, previous);
        cursor = model == null ? 0 : model.write(scratch, literals, output, out, model == previous);
        if (count == 0) {
            if (cursor == 0 || cursor >= limit - 1) return 0;
            output[cursor++] = 0;
            previous = model;
            return cursor - out;
        }
        if (cursor == 0) {
            model = null;
            // The first match saves at least four bytes, covering the three-byte header.
            put24(output, out, (literals << 4) | 12);
            System.arraycopy(scratch, 0, output, out + 3, literals);
            cursor = out + 3 + literals;
        }
        if (limit - cursor < 4) return 0;
        if (count >= 128) output[cursor++] = (byte) (128 + (count >>> 8));
        output[cursor++] = (byte) count;
        // RLE offset code 2 with zero extra-bit value means explicit distance one.
        // A repeat code would depend on offsets in previous blocks of this frame.
        output[cursor++] = (byte) (runs ? 0x10 : 0);
        if (runs) output[cursor++] = 2;
        int length = writeSequences(output, out, limit, sequences, runs);
        // A raw fallback must not change the decoder's last committed table.
        if (model != null && length != 0) previous = model;
        return length;
    }

    private int writeSequences(byte[] output, int out, int limit, int sequences, boolean runs) {
        bits = bitCount = 0;
        int ll = 0, ml = 0, of = 0;
        // Sequences are already in reverse order. The last has no state update.
        for (int p = sequences; p < scratch.length; p += SEQUENCE) {
            // The 17 state bits advance at most three bytes before the second store.
            if (limit - cursor < 3 + Long.BYTES) return 0;
            int literal = get16(scratch, p);
            int match = get16(scratch, p + 2);
            int offset = get16(scratch, p + 4) + 3;
            // Above 255 the RFC tables double the length range with every code.
            int l = literal < 256 ? LL_CODE[literal] : log2(literal) + 19;
            int m = match < 256 ? ML_CODE[match] : log2(match) + 36;
            int o = log2(offset);
            int lt = LL[l][ll], mt = ML[m][ml], ot = runs ? 0 : OF[o][of];
            if (p != sequences) put(output, of, ot >>> 6, ml, mt >>> 6, ll, lt >>> 6);
            ll = lt & 63;
            ml = mt & 63;
            of = ot & 63;
            put(output, literal, LL_BITS[l], match, ML_BITS[m], offset, o);
        }
        if (limit - cursor < Long.BYTES) return 0;
        put(output, ml, 6, of, runs ? 0 : 5, ll, 6);
        output[cursor++] = (byte) (bits | (1 << bitCount));
        return cursor - out;
    }

    // At most 16 bits per field plus seven pending bits. Only whole bytes
    // advance the cursor, the next store overwrites the unused high bytes.
    private void put(byte[] output, int a, int na, int b, int nb, int c, int nc) {
        long packed = c & ((1 << nc) - 1);
        packed = (packed << nb) | (b & ((1 << nb) - 1));
        packed = (packed << na) | (a & ((1 << na) - 1));
        long value = bits | (packed << bitCount);
        bitCount += na + nb + nc;
        LONG_LE.set(output, cursor, value);
        cursor += bitCount >>> 3;
        bits = (int) (value >>> (bitCount & ~7));
        bitCount &= 7;
    }

    private static int get16(byte[] bytes, int pos) {
        return (bytes[pos] & 255) | ((bytes[pos + 1] & 255) << 8);
    }

    private static void put16(byte[] bytes, int pos, int value) {
        bytes[pos] = (byte) value;
        bytes[pos + 1] = (byte) (value >>> 8);
    }

    private static void put32(byte[] bytes, int pos, int value) {
        put24(bytes, pos, value);
        bytes[pos + 3] = (byte) (value >>> 24);
    }

    private static void put24(byte[] bytes, int pos, int value) {
        put16(bytes, pos, value);
        bytes[pos + 2] = (byte) (value >>> 16);
    }

    private static int log2(int value) {
        return 31 - Integer.numberOfLeadingZeros(value);
    }

    private static byte[] codes(int[] lengths) {
        byte[] result = new byte[256];
        for (int i = 0, pos = 0; pos < result.length; i++) {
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

    /** Fixed models for narrow, medium and wide distributions of byte differences. */
    private static final class Huffman {
        private static final int[][] WEIGHTS = transitions(5, 1, 24, 2, 1, 1, 1, 1, 1);
        private static final Huffman NARROW = new Huffman(3, 1, 2, 1, 1, 2, 3, 236, 3, 2, 2, 1, 2);
        private static final Huffman MEDIUM = new Huffman(4, 1, 4, 4, 5, 9, 210, 10, 5, 4, 4);
        private static final Huffman DELTA = new Huffman(4, 2, 3, 2, 2, 1, 236, 1, 2, 2, 3, 2);
        private static final Huffman WIDE = new Huffman(5, 2, 8, 9, 22, 174, 23, 9, 8, 1);

        private final int[] codes = new int[256];
        private final byte[] tree;

        // Counts in unsigned byte order. Lengths increase to nine bits around
        // the middle of the alphabet, then decrease towards negative deltas.
        private Huffman(int firstLength, int... counts) {
            int symbol = 0;
            for (int i = 0; i < counts.length; i++) {
                int length = 9 - Math.abs(9 - firstLength - i);
                Arrays.fill(codes, symbol, symbol + counts[i], length);
                symbol += counts[i];
            }
            tree = encodeWeights(codes);
            // Canonical codes in increasing weight order (RFC 8878 section 4.2.1.3).
            // Pack the code and its length into one lookup.
            int next = 0;
            for (int length = 9; length >= firstLength; length--) {
                for (int i = 0; i < codes.length; i++) {
                    if (codes[i] == length) codes[i] |= next++ << 4;
                }
                next >>>= 1;
            }
        }

        // RFC 8878 section 4.2.1.2. The last weight is implicit. Build the
        // header once from the same lengths as the codes, with two FSE states.
        private static byte[] encodeWeights(int[] lengths) {
            byte[] header = new byte[128];
            put32(header, 1, 0x1d24f220); // WEIGHTS distribution, accuracy log 5.
            int end = 5, pending = 0, n = 0;
            int[] states = new int[2];
            for (int i = 254; i >= 0; i--) {
                int state = states[i & 1];
                int t = WEIGHTS[10 - lengths[i]][state];
                states[i & 1] = t & 31;
                if (i < 253) {
                    int width = t >>> 6;
                    pending |= (state & ((1 << width) - 1)) << n;
                    n += width;
                    if (n >= 8) {
                        header[end++] = (byte) pending;
                        pending >>>= 8;
                        n -= 8;
                    }
                }
            }
            put24(header, end, pending | ((states[1] | (states[0] << 5) | 1024) << n));
            end += (n + 11 + 7) / 8;
            header[0] = (byte) (end - 1);
            return Arrays.copyOf(header, end);
        }

        static Huffman choose(byte[] input, int size, Huffman previous) {
            if (size < 512) return null;
            int delta = 0, narrow = 0, medium = 0, wide = 0, samples = 0;
            for (int i = 0; i < size; i += 113) {
                int symbol = input[i] & 255;
                narrow += NARROW.codes[symbol] & 15;
                medium += MEDIUM.codes[symbol] & 15;
                wide += WIDE.codes[symbol] & 15;
                delta += DELTA.codes[symbol] & 15;
                samples++;
            }
            narrow = NARROW.cost(narrow, samples, size, previous);
            medium = MEDIUM.cost(medium, samples, size, previous);
            wide = WIDE.cost(wide, samples, size, previous);
            delta = DELTA.cost(delta, samples, size, previous);
            int best = Math.min(delta, Math.min(wide, Math.min(narrow, medium)));
            if (best >= size) return null;
            if (best == delta) return DELTA;
            if (best == wide) return WIDE;
            return best == medium ? MEDIUM : NARROW;
        }

        private int cost(int bits, int samples, int size, Huffman previous) {
            // Five header bytes, six jump bytes and roughly two bytes of padding.
            return (int) ((long) bits * size / (8 * samples)) + 13 + (this == previous ? 0 : tree.length);
        }

        int write(byte[] input, int size, byte[] output, int out, boolean reuse) {
            int jump = out + 5;
            if (!reuse) {
                System.arraycopy(tree, 0, output, jump, tree.length);
                jump += tree.length;
            }
            int p = jump + 6;
            int chunk = (size + 3) / 4;
            for (int i = 0; i < 4; i++) {
                int start = p;
                p = stream(input, i * chunk, Math.min(size, (i + 1) * chunk), output, p, out + size);
                if (p == 0) return 0;
                if (i < 3) put16(output, jump + 2 * i, p - start);
            }
            long header = (reuse ? 15L : 14L) | ((long) size << 4) | ((long) (p - out - 5) << 22);
            put32(output, out, (int) header);
            output[out + 4] = (byte) (header >>> 32);
            return p;
        }

        private int stream(byte[] input, int from, int i, byte[] output, int p, int limit) {
            long bits = 0;
            int n = 0;
            // Three independent pairs, at most 6 * 9 + 7 bits per store.
            while (i - from >= 6) {
                if (limit - p < Long.BYTES) return 0;
                int a = codes[input[--i] & 255], b = codes[input[--i] & 255];
                int c = codes[input[--i] & 255], d = codes[input[--i] & 255];
                int e = codes[input[--i] & 255], f = codes[input[--i] & 255];
                int ab = pair(a, b), cd = pair(c, d), ef = pair(e, f);
                int nab = (a & 15) + (b & 15), ncd = (c & 15) + (d & 15);
                bits |= (((((long) ef << ncd) | cd) << nab) | ab) << n;
                n += nab + ncd + (e & 15) + (f & 15);
                LONG_LE.set(output, p, bits);
                p += n >>> 3;
                bits >>>= n & ~7;
                n &= 7;
            }
            while (i > from) {
                int code = codes[input[--i] & 255];
                bits |= (long) (code >>> 4) << n;
                n += code & 15;
            }
            if (limit - p < Long.BYTES) return 0;
            LONG_LE.set(output, p, bits | (1L << n));
            return p + (n >>> 3) + 1;
        }

        private static int pair(int a, int b) {
            return (a >>> 4) | ((b >>> 4) << (a & 15));
        }
    }
}
