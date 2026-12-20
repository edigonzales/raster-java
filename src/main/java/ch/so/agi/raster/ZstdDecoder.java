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

    private byte[] input;
    private byte[] block;
    private byte[] history;
    private int head, available, pending, consumed;
    private long produced;
    private ZstdChecksum checksum;

    void reset(ZstdFrameInput frame, int capacity) {
        lengths.states = offsets.states = matches.states = null;
        huffmanLog = 0;
        recent = 1;
        second = 4;
        third = 8;
        head = available = pending = consumed = 0;
        produced = 0;
        checksum = frame.checksum ? new ZstdChecksum() : null;
        if (frame.expected > capacity) {
            int window = (int) Math.min(frame.expected, frame.window);
            if (history == null || history.length < window) history = new byte[window];
            if (block == null || block.length < frame.maxBlock) block = new byte[frame.maxBlock];
        }
    }

    // A borrowed reader retains only its bounded block scratch space.
    void release() {
        history = block = bits.data = null;
        checksum = null;
    }

    void read(ZstdFrameInput frame, byte[] out, int length, boolean last) throws IOException {
        if (frame.expected == length) {
            int dst = 0;
            while (!frame.last) dst = block(frame, out, dst);
            require(dst == length);
        } else {
            int dst = 0;
            while (dst < length) {
                if (pending == consumed) {
                    require(!frame.last);
                    pending = block(frame, block, 0);
                    consumed = 0;
                    remember(pending);
                    if (pending == 0) continue;
                }
                int n = Math.min(length - dst, pending - consumed);
                System.arraycopy(block, consumed, out, dst, n);
                dst += n;
                consumed += n;
            }
            // A valid frame may end with empty blocks.
            if (last) {
                while (!frame.last) require(block(frame, block, 0) == 0);
            }
        }
        int hash = checksum == null ? 0 : checksum.update(out, length, last);
        if (last) {
            require(produced == frame.expected && consumed == pending);
            frame.finish(hash);
        }
    }

    private int block(ZstdFrameInput frame, byte[] out, int dst) throws IOException {
        int header = frame.nextBlock();
        int type = (header >>> 1) & 3;
        int length = header >>> 3;
        int maximum = (int) Math.min(frame.maxBlock, frame.expected - produced);
        int start = dst;
        if (type == 2) {
            if (input == null || input.length < length) input = new byte[frame.maxBlock];
            frame.read(input, 0, length);
            dst = compressed(input, 0, length, out, dst, dst + maximum, frame.window);
        } else {
            require(length <= maximum);
            if (type == 0) {
                frame.read(out, dst, length);
            } else {
                if (input == null) input = new byte[1];
                frame.read(input, 0, 1);
                Arrays.fill(out, dst, dst + length, input[0]);
            }
            dst += length;
        }
        produced += dst - start;
        return dst;
    }

    private void remember(int length) {
        int first = Math.min(length, history.length - head);
        System.arraycopy(block, 0, history, head, first);
        System.arraycopy(block, first, history, 0, length - first);
        head = (head + length) % history.length;
        available = Math.min(history.length, available + length);
    }

    private int fromHistory(byte[] out, int dst, int distance, int match) throws IOException {
        int back = distance - dst;
        require(back <= available);
        int p = head - back;
        if (p < 0) p += history.length;
        int length = Math.min(back, match);
        int first = Math.min(history.length - p, length);
        System.arraycopy(history, p, out, dst, first);
        System.arraycopy(history, 0, out, dst + first, length - first);
        return length;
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
                finish(input, position, Bits.size(input, position, stop), 0, literalCount);
            } else {
                require(position + 6 <= stop && literalCount >= 6);
                int chunk = (literalCount + 3) / 4;
                fourStreams(input, position, stop, chunk, literalCount);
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
            int leftBits = bits.remaining;
            while (count-- > 0) {
                int l = lengths.states[ll], o = offsets.states[of], m = matches.states[ml];
                int lc = l & 255, oc = o & 255, mc = m & 255;
                require(oc <= 23);
                int mb = ZstdTables.ML_BITS[mc], lb = ZstdTables.LL_BITS[lc];
                int extraBits = oc + mb + lb;
                int ob = width(o), mbits = width(m);
                int stateBits = count == 0 ? 0 : width(l) + mbits + ob;
                int total = extraBits + stateBits;
                long extras;
                int states;
                // Decode both fields with one load for common short matches.
                if (leftBits >= 57 && total <= 57) {
                    long packed = word(input, position, leftBits);
                    leftBits -= total;
                    // The leading one supplies the offset base, including when oc is zero.
                    extras = (packed >>> 1 | Long.MIN_VALUE) >>> (63 - extraBits);
                    states = (int) (packed >>> (64 - total)) & ((1 << stateBits) - 1);
                } else {
                    bits.remaining = leftBits;
                    extras = bits.take(extraBits);
                    states = (int) bits.take(stateBits);
                    leftBits = bits.remaining;
                }
                int code = (1 << oc) | (int) (extras >>> (mb + lb));
                int match = MATCH_BASE[mc] + (((int) (extras >>> lb)) & ((1 << mb) - 1));
                int length = LITERAL_BASE[lc] + ((int) extras & ((1 << lb) - 1));
                int distance = distance(code, length);
                require(length <= literalEnd - literalStart && length + match <= limit - dst);
                // Two word copies may extend past the sequence but stay inside
                // the literal and output ranges. Later sequences overwrite the excess.
                if (length <= 16 && literalStart <= literalEnd - 16 && dst <= limit - 16) {
                    LONG.set(out, dst, (long) LONG.get(source, literalStart));
                    LONG.set(out, dst + 8, (long) LONG.get(source, literalStart + 8));
                } else {
                    System.arraycopy(source, literalStart, out, dst, length);
                }
                literalStart += length;
                dst += length;
                require(distance > 0 && distance <= window);
                if (distance > dst) {
                    int copied = fromHistory(out, dst, distance, match);
                    dst += copied;
                    match -= copied;
                }
                if (distance >= 8 && distance <= dst && match <= 16 && dst <= limit - 16) {
                    LONG.set(out, dst, (long) LONG.get(out, dst - distance));
                    LONG.set(out, dst + 8, (long) LONG.get(out, dst - distance + 8));
                    dst += match;
                } else {
                    // Grow the available match exponentially for overlapping copies.
                    for (int step = distance; match > 0; step *= 2) {
                        int n = Math.min(step, match);
                        System.arraycopy(out, dst - step, out, dst, n);
                        dst += n;
                        match -= n;
                    }
                }
                if (count != 0) {
                    ll = (l >>> 16) + (states >>> (mbits + ob));
                    ml = (m >>> 16) + ((states >>> ob) & ((1 << mbits) - 1));
                    of = (o >>> 16) + (states & ((1 << ob) - 1));
                }
            }
            require(leftBits == 0);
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

    // Five symbols consume at most 55 bits. Decode the four independent
    // streams together so lookup latency in one stream does not stall the others.
    private void fourStreams(byte[] data, int p, int end, int chunk, int count) throws IOException {
        int a = p + 6;
        int b = a + little(data, p, 2);
        int c = b + little(data, p + 2, 2);
        int d = c + little(data, p + 4, 2);
        require(a < b && b < c && c < d && d < end);
        int x = Bits.size(data, a, b);
        int y = Bits.size(data, b, c);
        int z = Bits.size(data, c, d);
        int w = Bits.size(data, d, end);
        int i = 0;
        int shift = 64 - huffmanLog;
        int[] table = huffman;
        byte[] dest = literals;
        int tail = count - 3 * chunk;
        while (i <= tail - 5 && Math.min(Math.min(x, y), Math.min(z, w)) >= 57) {
            x -= group(word(data, a, x), table, shift, dest, i);
            y -= group(word(data, b, y), table, shift, dest, i + chunk);
            z -= group(word(data, c, z), table, shift, dest, i + 2 * chunk);
            w -= group(word(data, d, w), table, shift, dest, i + 3 * chunk);
            i += 5;
        }
        finish(data, a, x, i, chunk);
        finish(data, b, y, i + chunk, 2 * chunk);
        finish(data, c, z, i + 2 * chunk, 3 * chunk);
        finish(data, d, w, i + 3 * chunk, count);
    }

    private static int group(long word, int[] table, int shift, byte[] dst, int at) {
        int a = table[(int) (word >>> shift)];
        int b = table[(int) ((word <<= a) >>> shift)];
        int c = table[(int) ((word <<= b) >>> shift)];
        int d = table[(int) ((word <<= c) >>> shift)];
        int e = table[(int) ((word << d) >>> shift)];
        dst[at] = (byte) (a >>> 8);
        dst[at + 1] = (byte) (b >>> 8);
        dst[at + 2] = (byte) (c >>> 8);
        dst[at + 3] = (byte) (d >>> 8);
        dst[at + 4] = (byte) (e >>> 8);
        return (a + b + c + d + e) & 255;
    }

    private static long word(byte[] data, int start, int remaining) {
        return (long) LONG.get(data, start + ((remaining + 7) >>> 3) - 8) << (-remaining & 7);
    }

    private void finish(byte[] input, int first, int remaining, int dst, int stop) throws IOException {
        bits.data = input;
        bits.first = first;
        bits.remaining = remaining;
        while (dst < stop) {
            int entry = huffman[bits.peek(huffmanLog)];
            literals[dst++] = (byte) (entry >>> 8);
            bits.remaining -= entry & 255;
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
            Arrays.fill(huffman, at, frequencies[w], (i << 8) | (huffmanLog + 1 - w));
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
            remaining = size(data, first, end);
            this.data = data;
            this.first = first;
        }

        static int size(byte[] data, int first, int end) throws IOException {
            require(first < end && data[end - 1] != 0);
            return (end - first - 1) * 8 + 31 - Integer.numberOfLeadingZeros(data[end - 1] & 255);
        }

        int next(int entry) throws IOException {
            return (entry >>> 16) + read(width(entry));
        }

        // All extra bits or all three state updates fit into one 57-bit lookahead.
        long take(int n) throws IOException {
            if (n == 0) return 0;
            int left = remaining;
            require(left >= n);
            remaining = left - n;
            if (left >= 57) return word(data, first, left) >>> (64 - n);
            long v = 0;
            for (int i = 0; i * 8 < left; i++) v |= (data[first + i] & 255L) << (i * 8);
            return (v << (64 - left)) >>> (64 - n);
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
                return (int) (word(data, first, remaining) >>> (64 - n));
            }
            long v = 0;
            for (int i = 0; i < bytes; i++) v |= (data[first + i] & 255L) << (i * 8);
            return (int) ((v << (64 - remaining)) >>> (64 - n));
        }
    }
}
