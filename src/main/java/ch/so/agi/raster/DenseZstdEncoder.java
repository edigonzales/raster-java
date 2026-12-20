package ch.so.agi.raster;

import static ch.so.agi.raster.FastZstdEncoder.log2;
import static ch.so.agi.raster.FastZstdEncoder.put16;
import static ch.so.agi.raster.FastZstdEncoder.put24;
import static ch.so.agi.raster.FastZstdEncoder.put32;

import java.lang.invoke.MethodHandles;
import java.lang.invoke.VarHandle;
import java.nio.ByteOrder;
import java.util.Arrays;

/** ZSTD level 3. One reusable workspace per active writer. */
final class DenseZstdEncoder {
    private static final VarHandle INT = MethodHandles.byteArrayViewVarHandle(int[].class, ByteOrder.LITTLE_ENDIAN);
    private static final VarHandle LONG = MethodHandles.byteArrayViewVarHandle(long[].class, ByteOrder.LITTLE_ENDIAN);
    private static final int BLOCK = 128 * 1024;
    private static final int WINDOW = 256 * 1024;
    private static final ZstdFse LL = new ZstdFse(FastZstdEncoder.LL);
    private static final ZstdFse ML = new ZstdFse(FastZstdEncoder.ML);
    private static final ZstdFse OF = new ZstdFse(FastZstdEncoder.OF);

    private final int[] heads;
    private final int shift;
    private final byte[] literals;
    private final int[] sequences;
    private final ZstdLiterals trees = new ZstdLiterals();
    private final Codes lengths = new Codes(LL);
    private final Codes matches = new Codes(ML);
    private final Codes offsets = new Codes(OF);
    private int recent, second, third;
    private int found;
    private final FastZstdEncoder.SequenceBits stream = new FastZstdEncoder.SequenceBits();

    DenseZstdEncoder(int tileBytes) {
        int size = Math.min(BLOCK, tileBytes);
        int hashBits = Math.min(15, log2(size));
        heads = new int[1 << hashBits];
        shift = 64 - hashBits;
        literals = new byte[size];
        sequences = new int[3 * (size / 4)];
    }

    static long maxLength(int bytes) {
        return 14L + bytes + 3L * Math.ceilDiv(bytes, BLOCK);
    }

    int compress(byte[] data, byte[] output) {
        Arrays.fill(heads, -1);
        recent = 1;
        second = 4;
        third = 8;
        lengths.previous = matches.previous = offsets.previous = null;
        trees.reset();
        put32(output, 0, 0xfd2fb528);
        output[4] = (byte) 0x84;
        output[5] = 8 << 3;
        put32(output, 6, data.length);
        int p = 10;
        for (int start = 0; start < data.length;) {
            int n = Math.min(BLOCK, data.length - start);
            int end = start + n;
            int last = end == data.length ? 1 : 0;
            if (Arrays.mismatch(data, start, end - 1, data, start + 1, end) < 0) {
                put24(output, p, (n << 3) | 2 | last);
                output[p + 3] = data[start];
                p += 4;
            } else {
                int length = n < 16 ? 0 : block(data, start, end, output, p + 3);
                if (length == 0) {
                    put24(output, p, (n << 3) | last);
                    System.arraycopy(data, start, output, p + 3, n);
                    p += 3 + n;
                } else {
                    put24(output, p, (length << 3) | 4 | last);
                    p += 3 + length;
                }
            }
            start = end;
        }
        put32(output, p, new ZstdChecksum().update(data, data.length, true));
        return p + 4;
    }

    private int hash(byte[] data, int pos) {
        // Six bytes distinguish longer matches, especially after predictor 3.
        long prefix = (long) LONG.get(data, pos) << 16;
        return (int) ((prefix * 0x9e3779b185ebca87L) >>> shift);
    }

    // Four-byte matches pay off at recent distances. A new distance
    // costs extra bits, so leave shorter matches to the literal coder.
    private int find(byte[] data, int pos, int end, int repeat, int other, int minimum) {
        int value = (int) INT.get(data, pos);
        int match = heads[hash(data, pos)];
        int best = minimum;
        int distance = 0;
        for (int i = 0; i < 3; i++) {
            int ref = i == 0 ? pos - repeat : i == 1 ? pos - other : match;
            if (ref < 0 || pos - ref > WINDOW || (int) INT.get(data, ref) != value) continue;
            int rest = Arrays.mismatch(data, pos + 4, end, data, ref + 4, ref + (end - pos));
            int length = rest < 0 ? end - pos : 4 + rest;
            if (length > best && (i < 2 || length >= 6)) {
                best = length;
                distance = pos - ref;
                if (best >= 32) break;
            }
        }
        found = best;
        return distance;
    }

    private void insert(byte[] data, int p) {
        heads[hash(data, p)] = p;
    }

    private int block(byte[] data, int start, int end, byte[] output, int out) {
        int first = recent, next = second, last = third;
        int anchor = start, p = start, used = 0, count = 0;
        Arrays.fill(lengths.histogram, 0);
        Arrays.fill(matches.histogram, 0);
        Arrays.fill(offsets.histogram, 0);
        while (p <= end - 8) {
            int distance = find(data, p, end, first, next, 3);
            int length = found;
            insert(data, p);
            if (distance == 0) {
                p += 1 + ((p - anchor) >>> 7);
                continue;
            }
            if (length < 16 && p <= end - 9 && find(data, p + 1, end, first, next, length + 1) != 0) {
                p++;
                continue;
            }
            int stop = p + length;
            while (p > anchor && p > distance && data[p - 1] == data[p - distance - 1]) p--;
            int lit = p - anchor;
            System.arraycopy(data, anchor, literals, used, lit);
            used += lit;
            int offset;
            if (distance == first && lit > 0) {
                offset = 1;
            } else if (distance == next) {
                offset = lit == 0 ? 1 : 2;
                next = first;
                first = distance;
            } else {
                offset = distance == last ? (lit == 0 ? 2 : 3) : distance + 3;
                last = next;
                next = first;
                first = distance;
            }
            int match = stop - p - 3;
            int l = lit < 256 ? FastZstdEncoder.LL_CODE[lit] : log2(lit) + 19;
            int m = match < 256 ? FastZstdEncoder.ML_CODE[match] : log2(match) + 36;
            int o = log2(offset);
            lengths.histogram[l]++;
            matches.histogram[m]++;
            offsets.histogram[o]++;
            sequences[count++] = (l << 24) | lit;
            sequences[count++] = (m << 24) | match;
            sequences[count++] = (o << 24) | offset;
            // Also index the beginning of a match for shifted runs on later rows.
            if (p <= end - 10) insert(data, p + 2);
            if (stop <= end - 7) insert(data, stop - 1);
            anchor = p = stop;
        }
        System.arraycopy(data, anchor, literals, used, end - anchor);
        used += end - anchor;
        int limit = out + (end - start);
        stream.cursor = trees.write(literals, used, output, out, limit);
        if (stream.cursor == 0 || stream.cursor >= limit) return 0;
        if (count == 0) {
            output[stream.cursor++] = 0;
        } else {
            if (!writeSequences(output, limit, count)) return 0;
            recent = first;
            second = next;
            third = last;
            lengths.commit();
            matches.commit();
            offsets.commit();
        }
        trees.commit();
        return stream.cursor - out;
    }

    private boolean writeSequences(byte[] output, int limit, int count) {
        if (limit - stream.cursor < 4) return false;
        int n = count / 3;
        if (n >= 0x7f00) {
            output[stream.cursor++] = (byte) 255;
            put16(output, stream.cursor, n - 0x7f00);
            stream.cursor += 2;
        } else {
            if (n >= 128) output[stream.cursor++] = (byte) (128 + (n >>> 8));
            output[stream.cursor++] = (byte) n;
        }
        int mode = stream.cursor++;
        int a = lengths.select(n), b = offsets.select(n), c = matches.select(n);
        output[mode] = (byte) ((a << 6) | (b << 4) | (c << 2));
        if (a == 1 || a == 2) stream.cursor = lengths.selected.write(output, stream.cursor, limit);
        if (b == 1 || b == 2) stream.cursor = offsets.selected.write(output, stream.cursor, limit);
        if (c == 1 || c == 2) stream.cursor = matches.selected.write(output, stream.cursor, limit);
        stream.reset();
        int ll = 0, ml = 0, of = 0;
        for (int i = count - 3; i >= 0; i -= 3) {
            if (limit - stream.cursor < 11) return false;
            int literal = sequences[i], match = sequences[i + 1], offset = sequences[i + 2];
            int l = literal >>> 24, m = match >>> 24, o = offset >>> 24;
            int lt = lengths.selected.transitions[l][ll];
            int mt = matches.selected.transitions[m][ml];
            int ot = offsets.selected.transitions[o][of];
            if (i != count - 3) stream.put(output, of, ot >>> 6, ml, mt >>> 6, ll, lt >>> 6);
            ll = lt & 63;
            ml = mt & 63;
            of = ot & 63;
            stream.put(output, literal, ZstdTables.LL_BITS[l], match, ZstdTables.ML_BITS[m], offset, o);
        }
        if (limit - stream.cursor < 8) return false;
        stream.put(output, ml, matches.selected.log, of, offsets.selected.log, ll, lengths.selected.log);
        output[stream.cursor++] = stream.lastByte();
        return true;
    }

    private static final class Codes {
        final ZstdFse standard;
        final int[] histogram;
        ZstdFse previous, selected, candidate, spare;

        Codes(ZstdFse standard) {
            this.standard = standard;
            histogram = new int[standard.transitions.length];
            candidate = new ZstdFse(histogram.length);
            spare = new ZstdFse(histogram.length);
        }

        int select(int count) {
            int best = standard.cost(histogram);
            selected = standard;
            int mode = 0;
            if (previous != null && previous.cost(histogram) < best) {
                best = previous.cost(histogram);
                selected = previous;
                mode = 3;
            }
            if (count >= 4 && candidate.build(histogram, count, 6) < best) {
                selected = candidate;
                mode = selected.log == 0 ? 1 : 2;
            }
            return mode;
        }

        void commit() {
            previous = selected;
            if (selected == candidate) {
                candidate = spare;
                spare = selected;
            }
        }
    }
}
