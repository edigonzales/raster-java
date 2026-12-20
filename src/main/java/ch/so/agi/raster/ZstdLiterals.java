package ch.so.agi.raster;

import java.util.Arrays;
import ch.so.agi.raster.FastZstdEncoder.Huffman;

/** Canonical literal trees for level 3. A rejected block cannot change the previous tree. */
final class ZstdLiterals {
    private final int[] histogram = new int[256];
    private final int[] order = new int[256];
    private final int[] nodes = new int[512];
    private final int[] parent = new int[512];
    private final int[] weights = new int[256];
    private final int[] counts = new int[12];
    private final ZstdFse table = new ZstdFse(12);
    private Huffman active = new Huffman();
    private Huffman next = new Huffman();
    private boolean valid, change;

    void reset() {
        valid = false;
    }

    void commit() {
        if (change) {
            Huffman old = active;
            active = next;
            next = old;
            valid = true;
        }
    }

    int write(byte[] data, int size, byte[] output, int start, int limit) {
        change = false;
        if (size >= 32) {
            Arrays.fill(histogram, 0);
            for (int i = 0; i < size; i++) histogram[data[i] & 255]++;
            if (histogram[data[0] & 255] == size) {
                FastZstdEncoder.put24(output, start, (size << 4) | 13);
                output[start + 3] = data[0];
                return start + 4;
            }
            int old = valid ? cost(active) : Integer.MAX_VALUE;
            int fresh = build() ? cost(next) + next.treeSize * 8 : Integer.MAX_VALUE;
            if (Math.min(old, fresh) < size * 8 - 128) {
                Huffman choice = old <= fresh ? active : next;
                int end = choice.write(data, size, output, start, choice == active);
                if (end != 0) {
                    change = choice == next;
                    return end;
                }
            }
        }
        if (limit - start < 3 + size) return 0;
        FastZstdEncoder.put24(output, start, (size << 4) | 12);
        System.arraycopy(data, 0, output, start + 3, size);
        return start + 3 + size;
    }

    private int cost(Huffman h) {
        int bits = 0;
        for (int i = 0; i < 256; i++) {
            if (histogram[i] == 0) continue;
            int width = h.codes[i] & 15;
            if (width == 0) return Integer.MAX_VALUE;
            bits += width * histogram[i];
        }
        return bits;
    }

    private boolean build() {
        int n = 0, last = 0;
        for (int i = 0; i < 256; i++) {
            if (histogram[i] != 0) {
                order[n++] = (histogram[i] << 8) | i;
                last = i;
            }
        }
        Arrays.sort(order, 0, n);
        int longest;
        // Merge two ordered queues of leaves and internal nodes. Scale down
        // the counts if a rare symbol would exceed the eleven-bit limit.
        for (int scale = 0;; scale++) {
            for (int i = 0; i < n; i++) nodes[i] = 1 + (((order[i] >>> 8) - 1) >>> scale);
            int leaf = 0, branch = n, root = n * 2 - 2;
            for (int i = n; i <= root; i++) {
                nodes[i] = 0;
                for (int child = 0; child < 2; child++) {
                    int pick = leaf < n && (branch == i || nodes[leaf] <= nodes[branch]) ? leaf++ : branch++;
                    nodes[i] += nodes[pick];
                    parent[pick] = i;
                }
            }
            nodes[root] = 0;
            for (int i = root - 1; i >= 0; i--) nodes[i] = nodes[parent[i]] + 1;
            longest = nodes[0];
            if (longest <= 11) break;
        }
        Arrays.fill(next.codes, 0);
        for (int i = 0; i < n; i++) next.codes[order[i] & 255] = nodes[i];
        Arrays.fill(counts, 0);
        for (int i = 0; i < last; i++) {
            int length = next.codes[i];
            weights[i] = length == 0 ? 0 : longest + 1 - length;
            counts[weights[i]]++;
        }
        int size = encodeWeights(last);
        if (size == 0) return false;
        next.treeSize = size;
        next.canonical(longest);
        return true;
    }

    private int encodeWeights(int count) {
        byte[] header = next.tree;
        if (count <= 128) {
            header[0] = (byte) (127 + count);
            for (int i = 0; i < count; i += 2) {
                header[1 + i / 2] = (byte) ((weights[i] << 4) | (i + 1 < count ? weights[i + 1] : 0));
            }
            return 1 + (count + 1) / 2;
        }
        table.build(counts, count, 5);
        if (table.log == 0) return 0;
        int p = table.write(header, 1, header.length);
        int a = 0, b = 0, bits = 0, width = 0;
        for (int i = count - 1; i >= 0; i--) {
            int[] row = table.transitions[weights[i]];
            int t = row[b];
            if (i >= count - 2) {
                // Both final states must need bits to advance, signalling end of stream.
                for (int j = 1; (t >>> 6) == 0; j++) t = row[j];
            } else {
                int n = t >>> 6;
                bits |= (b & ((1 << n) - 1)) << width;
                width += n;
                if (width >= 8) {
                    if (p >= 125) return 0;
                    header[p++] = (byte) bits;
                    bits >>>= 8;
                    width -= 8;
                }
            }
            b = a;
            a = t & 63;
        }
        FastZstdEncoder.put24(header, p, bits | ((b | (a << 5) | 1024) << width));
        p += (width + 11 + 7) / 8;
        header[0] = (byte) (p - 1);
        return p;
    }
}
