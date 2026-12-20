package ch.so.agi.raster;

import java.io.IOException;

/** Shared baseline DCT and canonical Huffman coding, ITU-T T.81 (1992), annexes A, C and F. */
final class Jpeg {
    private Jpeg() {}

    static final int[] ZIGZAG = {
        0, 1, 8, 16, 9, 2, 3, 10, 17, 24, 32, 25, 18, 11, 4, 5,
        12, 19, 26, 33, 40, 48, 41, 34, 27, 20, 13, 6, 7, 14, 21, 28,
        35, 42, 49, 56, 57, 50, 43, 36, 29, 22, 15, 23, 30, 37, 44, 51,
        58, 59, 52, 45, 38, 31, 39, 46, 53, 60, 61, 54, 47, 55, 62, 63
    };

    private static final double[] FORWARD = new double[64];
    private static final double[] INVERSE = new double[64];

    static {
        for (int u = 0; u < 8; u++) {
            for (int x = 0; x < 8; x++) {
                double scale = u == 0 ? Math.sqrt(0.125) : 0.5;
                FORWARD[u * 8 + x] = INVERSE[x * 8 + u] = scale * Math.cos((2 * x + 1) * u * Math.PI / 16);
            }
        }
    }

    static void transform(double[] block, double[] scratch, boolean inverse) {
        double[] matrix = inverse ? INVERSE : FORWARD;
        pass(matrix, block, scratch);
        pass(matrix, scratch, block);
    }

    // Transform each row and transpose, so the second pass covers the other axis.
    private static void pass(double[] m, double[] in, double[] out) {
        for (int row = 0; row < 64; row += 8) {
            for (int i = 0; i < 64; i += 8) {
                double sum = 0;
                for (int j = 0; j < 8; j++) sum += m[i + j] * in[row + j];
                out[i + row / 8] = sum;
            }
        }
    }

    static final class Huffman {
        final int[] end = new int[17];
        final int[] offset = new int[17];
        final byte[] symbols;
        final int[] code = new int[256];
        final int[] length = new int[256];

        Huffman(byte[] counts, byte[] symbols) throws IOException {
            this.symbols = symbols;
            int at = 0;
            for (int size = 1; size <= 16; size++) {
                int first = end[size - 1] * 2;
                end[size] = first + Byte.toUnsignedInt(counts[size - 1]);
                if (end[size] >= (1 << size)) throw new IOException("Oversubscribed JPEG Huffman table");
                offset[size] = at - first;
                for (int c = first; c < end[size]; c++) {
                    int symbol = Byte.toUnsignedInt(symbols[at++]);
                    if (length[symbol] != 0) throw new IOException("Duplicate JPEG Huffman symbol");
                    length[symbol] = size;
                    code[symbol] = c;
                }
            }
        }
    }
}
