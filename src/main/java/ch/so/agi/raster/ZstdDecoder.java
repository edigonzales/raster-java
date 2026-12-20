package ch.so.agi.raster;

import java.io.IOException;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.VarHandle;
import java.nio.ByteOrder;
import java.util.Arrays;

/** One exclusive workspace for RFC 8878 compressed blocks, including their entropy tables. */
final class ZstdDecoder {
    private static final VarHandle LONG = MethodHandles.byteArrayViewVarHandle(long[].class, ByteOrder.LITTLE_ENDIAN);
    private static final int[] LITERAL_BASE = bases(0, ZstdTables.LL_BITS);
    private static final int[] MATCH_BASE = bases(3, ZstdTables.ML_BITS);
    private final int[] frequencies = new int[53];
    private final int[] weights = new int[256];
    private final int[] weightStates = new int[64];
    private final int[] huffman = new int[2048];
    private final Alphabet lengths = new Alphabet(ZstdTables.LL, 36, 9);
    private final Alphabet offsets = new Alphabet(ZstdTables.OF, 32, 8);
    private final Alphabet matches = new Alphabet(ZstdTables.ML, 53, 9);
    private final Bits bits = new Bits();
    private byte[] literals;
    private int huffmanLog;
    private int recent, second, third;
    private int position;

    private static int[] bases(int base, int[] widths) {
        int[] values = new int[widths.length];
        for (int i = 0; i < values.length; i++) {
            values[i] = base;
            base += 1 << widths[i];
        }
        return values;
    }

    void decode(ZstdFrameInput frame, byte[] input, int size, byte[] out, int expected) throws IOException {
        lengths.states = offsets.states = matches.states = null;
        huffmanLog = 0;
        recent = 1;
        second = 4;
        third = 8;
        int p = frame.prefixLength;
        int dst = 0;
        // FrameInput has already checked block headers, payload lengths and the exact end.
        while (p < size - (frame.checksum ? 4 : 0)) {
            int header = little(input, p, 3);
            p += 3;
            int type = (header >>> 1) & 3;
            int length = header >>> 3;
            if (type == 2) {
                dst = compressed(input, p, p + length, out, dst, Math.min(expected, dst + frame.maxBlock), expected);
            } else {
                require(length <= expected - dst);
                if (type == 0) System.arraycopy(input, p, out, dst, length);
                else Arrays.fill(out, dst, dst + length, input[p]);
                dst += length;
            }
            p += type == 1 ? 1 : length;
        }
        require(dst == expected);
        if (frame.checksum && ZstdChecksum.hash(out, dst) != little(input, p, 4)) {
            throw new IOException("ZSTD checksum mismatch");
        }
    }

    private int compressed(byte[] input, int start, int end, byte[] out, int dst, int limit, int window)
            throws IOException {
        require(start < end);
        int first = input[start] & 255;
        int kind = first & 3;
        int format = (first >>> 2) & 3;
        int literalCount;
        int literalStart = 0;
        byte[] source = literals;
        if (kind < 2) {
            int bytes = (format & 1) == 0 ? 1 : (format == 1 ? 2 : 3);
            position = start + bytes;
            require(position < end);
            literalCount = little(input, start, bytes) >>> (bytes == 1 ? 3 : 4);
            require(literalCount <= limit - dst);
            if (kind == 0) {
                source = input;
                literalStart = position;
                position += literalCount;
            } else {
                ensureLiterals(literalCount);
                source = literals;
                Arrays.fill(source, 0, literalCount, input[position++]);
            }
        } else {
            int width = format < 2 ? 10 : format == 2 ? 14 : 18;
            int bytes = (4 + width * 2) / 8;
            position = start + bytes;
            require(position < end);
            int mask = (1 << width) - 1;
            literalCount = (little(input, start, 3) >>> 4) & mask;
            int stored = little(input, position - 3, 3) >>> (24 - width);
            int stop = position + stored;
            require(literalCount <= limit - dst && stop < end);
            if (kind == 2) tree(input, stop);
            require(huffmanLog != 0);
            ensureLiterals(literalCount);
            source = literals;
            if (format == 0) {
                symbols(input, position, stop, 0, literalCount);
            } else {
                require(position + 6 <= stop && literalCount >= 6);
                int chunk = (literalCount + 3) / 4;
                int p = position + 6;
                for (int i = 0; i < 3; i++) {
                    int next = p + little(input, position + 2 * i, 2);
                    require(next <= stop);
                    symbols(input, p, next, i * chunk, (i + 1) * chunk);
                    p = next;
                }
                symbols(input, p, stop, 3 * chunk, literalCount);
            }
            position = stop;
        }
        require(position < end);
        int count = input[position++] & 255;
        if (count == 255) {
            require(position + 2 <= end);
            count = 0x7f00 + little(input, position, 2);
            position += 2;
        } else if (count >= 128) {
            require(position < end);
            count = ((count - 128) << 8) + (input[position++] & 255);
        }
        int literalEnd = literalStart + literalCount;
        if (count == 0) {
            require(position == end);
        } else {
            require(position < end && count <= (limit - dst - literalCount) / 3);
            int mode = input[position++] & 255;
            require((mode & 3) == 0);
            lengths.read(input, end, mode >>> 6);
            offsets.read(input, end, (mode >>> 4) & 3);
            matches.read(input, end, (mode >>> 2) & 3);
            bits.start(input, position, end);
            int ll = bits.read(lengths.log);
            int of = bits.read(offsets.log);
            int ml = bits.read(matches.log);
            while (count-- > 0) {
                int l = lengths.states[ll], o = offsets.states[of], m = matches.states[ml];
                int lc = l & 255, oc = o & 255, mc = m & 255;
                require(oc <= 23);
                int code = (1 << oc) + bits.read(oc);
                int match = MATCH_BASE[mc] + bits.read(ZstdTables.ML_BITS[mc]);
                int length = LITERAL_BASE[lc] + bits.read(ZstdTables.LL_BITS[lc]);
                int distance = distance(code, length);
                require(length <= literalEnd - literalStart && length + match <= limit - dst);
                System.arraycopy(source, literalStart, out, dst, length);
                literalStart += length;
                dst += length;
                require(distance > 0 && distance <= dst && distance <= window);
                // Grow the available match exponentially for overlapping copies.
                for (int step = distance; match > 0; step *= 2) {
                    int n = Math.min(step, match);
                    System.arraycopy(out, dst - step, out, dst, n);
                    dst += n;
                    match -= n;
                }
                if (count != 0) {
                    ll = bits.next(l);
                    ml = bits.next(m);
                    of = bits.next(o);
                }
            }
            require(bits.remaining == 0);
        }
        int left = literalEnd - literalStart;
        require(left <= limit - dst);
        System.arraycopy(source, literalStart, out, dst, left);
        return dst + left;
    }

    private int distance(int code, int length) {
        if (code > 3) {
            third = second;
            second = recent;
            recent = code - 3;
        } else {
            if (length == 0) code++;
            if (code != 1) {
                int value = code == 2 ? second : code == 3 ? third : recent - 1;
                if (code != 2) third = second;
                second = recent;
                recent = value;
            }
        }
        return recent;
    }

    private void ensureLiterals(int n) {
        if (literals == null || literals.length < n) literals = new byte[n];
    }

    private void symbols(byte[] input, int start, int end, int dst, int stop) throws IOException {
        bits.start(input, start, end);
        while (dst < stop) {
            int entry = huffman[bits.peek(huffmanLog)];
            literals[dst++] = (byte) entry;
            bits.remaining -= entry >>> 8;
        }
        require(bits.remaining == 0);
    }

    private void tree(byte[] input, int end) throws IOException {
        require(position < end);
        int header = input[position++] & 255;
        int count;
        if (header >= 128) {
            count = header - 127;
            require(position + (count + 1) / 2 <= end);
            for (int i = 0; i < count; i++) {
                weights[i] = (input[position + i / 2] >>> ((i & 1) == 0 ? 4 : 0)) & 15;
            }
            position += (count + 1) / 2;
        } else {
            int stop = position + header;
            require(stop <= end);
            int log = distribution(input, stop, weightStates, 12, 6);
            bits.start(input, position, stop);
            int a = bits.read(log), b = bits.read(log);
            count = 0;
            while (true) {
                require(count < 255);
                int entry = weightStates[a];
                weights[count++] = entry & 255;
                if (width(entry) > bits.remaining) {
                    require(count < 255);
                    weights[count++] = weightStates[b] & 255;
                    break;
                }
                a = b;
                b = bits.next(entry);
            }
            position = stop;
        }
        Arrays.fill(frequencies, 0, 12, 0);
        int total = 0;
        for (int i = 0; i < count; i++) {
            int w = weights[i];
            require(w <= 11);
            frequencies[w]++;
            if (w > 0) total += 1 << (w - 1);
        }
        require(total > 0 && total < huffman.length);
        huffmanLog = 32 - Integer.numberOfLeadingZeros(total);
        int last = (1 << huffmanLog) - total;
        require(Integer.bitCount(last) == 1);
        weights[count] = 32 - Integer.numberOfLeadingZeros(last);
        frequencies[weights[count]]++;
        require(frequencies[1] >= 2 && (frequencies[1] & 1) == 0);
        int next = 0;
        for (int w = 1; w <= huffmanLog; w++) {
            int n = frequencies[w];
            frequencies[w] = next;
            next += n << (w - 1);
        }
        for (int i = 0; i <= count; i++) {
            int w = weights[i];
            if (w == 0) continue;
            int at = frequencies[w];
            frequencies[w] += 1 << (w - 1);
            Arrays.fill(huffman, at, frequencies[w], ((huffmanLog + 1 - w) << 8) | i);
        }
    }

    private final class Alphabet {
        final int[] defaults, custom;
        final int symbols, maxLog;
        int[] states;
        int log;

        Alphabet(int[] defaults, int symbols, int maxLog) {
            this.defaults = defaults;
            this.symbols = symbols;
            this.maxLog = maxLog;
            custom = new int[1 << maxLog];
        }

        void read(byte[] input, int end, int mode) throws IOException {
            switch (mode) {
                case 0 -> {
                    states = defaults;
                    log = Integer.numberOfTrailingZeros(defaults.length);
                }
                case 1 -> {
                    require(position < end && (input[position] & 255) < symbols);
                    states = custom;
                    custom[0] = input[position++] & 255;
                    log = 0;
                }
                case 2 -> {
                    states = custom;
                    log = distribution(input, end, custom, symbols, maxLog);
                }
                case 3 -> require(states != null);
            }
        }
    }

    // Forward, truncated binary coding. Remaining mass shrinks after each nonzero weight.
    private int distribution(byte[] input, int end, int[] states, int symbols, int maxLog) throws IOException {
        require(position < end);
        int log = 5 + (input[position] & 15);
        require(log <= maxLog);
        int remaining = 1 << log, count = 0, bit = position * 8 + 4;
        while (remaining > 0) {
            require(count < symbols);
            int width = 31 - Integer.numberOfLeadingZeros(remaining + 1);
            int extra = (2 << width) - (remaining + 2);
            int value = forward(input, bit, end, width);
            bit += width;
            if (value >= extra) {
                if (forward(input, bit++, end, 1) != 0) value += (1 << width) - extra;
            }
            frequencies[count++] = --value;
            remaining -= Math.abs(value);
            if (value == 0) {
                int run;
                do {
                    run = forward(input, bit, end, 2);
                    bit += 2;
                    require(count + run <= symbols);
                    Arrays.fill(frequencies, count, count + run, 0);
                    count += run;
                } while (run == 3);
            }
        }
        position = (bit + 7) / 8;
        ZstdTables.build(states, log, frequencies, count);
        return log;
    }

    private static int forward(byte[] data, int bit, int end, int width) throws IOException {
        require(bit + width <= end * 8);
        int p = bit >>> 3;
        int word = little(data, p, Math.min(2, end - p));
        return (word >>> (bit & 7)) & ((1 << width) - 1);
    }

    private static int little(byte[] data, int p, int bytes) {
        int word = 0;
        for (int i = 0; i < bytes; i++) word |= (data[p + i] & 255) << (8 * i);
        return word;
    }

    private static int width(int entry) {
        return (entry >>> 8) & 255;
    }

    private static void require(boolean valid) throws IOException {
        if (!valid) throw new IOException("Invalid ZSTD block");
    }

    // ZSTD entropy streams run backwards from their highest set bit.
    private static final class Bits {
        byte[] data;
        int first, remaining;

        void start(byte[] data, int first, int end) throws IOException {
            require(first < end && data[end - 1] != 0);
            this.data = data;
            this.first = first;
            remaining = (end - first - 1) * 8 + 31 - Integer.numberOfLeadingZeros(data[end - 1] & 255);
        }

        int next(int entry) throws IOException {
            return (entry >>> 16) + read(width(entry));
        }

        int read(int n) throws IOException {
            if (n == 0) return 0;
            require(remaining >= n);
            int value = peek(n);
            remaining -= n;
            return value;
        }

        int peek(int n) throws IOException {
            require(remaining > 0);
            int bytes = (remaining + 7) >>> 3;
            if (bytes >= 8) {
                long v = (long) LONG.get(data, first + bytes - 8);
                return (int) ((v << (-remaining & 7)) >>> (64 - n));
            }
            long v = 0;
            for (int i = 0; i < bytes; i++) v |= (data[first + i] & 255L) << (i * 8);
            return (int) ((v << (64 - remaining)) >>> (64 - n));
        }
    }
}
