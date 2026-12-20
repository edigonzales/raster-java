package ch.so.agi.raster;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.util.Arrays;
import java.util.HexFormat;

/** Three-channel 4:2:0 encoder. Example quantization and Huffman tables from ITU-T T.81, annex K. */
final class JpegEncoder {
    private static final int[][] BASE = {
        {16,11,10,16,24,40,51,61, 12,12,14,19,26,58,60,55,
         14,13,16,24,40,57,69,56, 14,17,22,29,51,87,80,62,
         18,22,37,56,68,109,103,77, 24,35,55,64,81,104,113,92,
         49,64,78,87,103,121,120,101, 72,92,95,98,112,100,103,99},
        {17,18,24,47,99,99,99,99, 18,21,26,66,99,99,99,99,
         24,26,56,99,99,99,99,99, 47,66,99,99,99,99,99,99,
         99,99,99,99,99,99,99,99, 99,99,99,99,99,99,99,99,
         99,99,99,99,99,99,99,99, 99,99,99,99,99,99,99,99}
    };

    // Table class/id, code counts for lengths 1..16, symbols in canonical order.
    private static final byte[][] DHT = {
        hex("00 00010501010101010100000000000000 000102030405060708090a0b"),
        hex("01 00030101010101010101010000000000 000102030405060708090a0b"),
        hex("10 0002010303020403050504040000017d "
                + "01020300041105122131410613516107227114328191a1082342b1c11552d1f02433627282"
                + "090a161718191a25262728292a3435363738393a434445464748494a535455565758595a"
                + "636465666768696a737475767778797a838485868788898a92939495969798999a"
                + "a2a3a4a5a6a7a8a9aab2b3b4b5b6b7b8b9bac2c3c4c5c6c7c8c9cad2d3d4d5d6d7d8d9da"
                + "e1e2e3e4e5e6e7e8e9eaf1f2f3f4f5f6f7f8f9fa"),
        hex("11 00020102040403040705040400010277 "
                + "000102031104052131061241510761711322328108144291a1b1c109233352f0156272d1"
                + "0a162434e125f11718191a262728292a35363738393a434445464748494a535455565758595a"
                + "636465666768696a737475767778797a82838485868788898a92939495969798999a"
                + "a2a3a4a5a6a7a8a9aab2b3b4b5b6b7b8b9bac2c3c4c5c6c7c8c9cad2d3d4d5d6d7d8d9da"
                + "e2e3e4e5e6e7e8e9eaf2f3f4f5f6f7f8f9fa")
    };
    private static final Jpeg.Huffman[] CODES = new Jpeg.Huffman[4];
    private static final long[] SCAN_BIT = new long[64];

    static {
        // DC is coded separately, leaving its mask entry zero.
        for (int i = 1; i < 64; i++) SCAN_BIT[Jpeg.ZIGZAG[i]] = 1L << i;
        try {
            for (int i = 0; i < DHT.length; i++) {
                byte[] table = DHT[i];
                CODES[i] = new Jpeg.Huffman(Arrays.copyOfRange(table, 1, 17),
                        Arrays.copyOfRange(table, 17, table.length));
            }
        } catch (IOException e) {
            throw new ExceptionInInitializerError(e);
        }
    }

    private static byte[] hex(String s) {
        return HexFormat.of().parseHex(s.replace(" ", ""));
    }

    private static int[][] quantizers(int quality) {
        int scale = quality < 50 ? 5000 / quality : 200 - 2 * quality;
        int[][] q = new int[2][64];
        for (int t = 0; t < 2; t++) {
            for (int i = 0; i < 64; i++) q[t][i] = Math.clamp((BASE[t][i] * scale + 50) / 100, 1, 255);
        }
        return q;
    }

    static ByteBuffer tables(int quality) {
        var data = ByteBuffer.allocate(1024);
        data.putShort((short) 0xffd8);
        var q = quantizers(quality);
        for (int t = 0; t < 2; t++) {
            data.putShort((short) 0xffdb).putShort((short) 67).put((byte) t);
            for (int index : Jpeg.ZIGZAG) data.put((byte) q[t][index]);
        }
        for (byte[] table : DHT) {
            data.putShort((short) 0xffc4).putShort((short) (table.length + 2)).put(table);
        }
        return data.putShort((short) 0xffd9).flip();
    }

    private final int width, height;
    private final int[][] q;
    private final int[] block = new int[64], scratch = new int[64];
    private final int[] cb = new int[64], cr = new int[64];
    private final int[] dc = new int[3];
    private final ByteBuffer output;
    private long bits;
    private int pending;

    JpegEncoder(RasterWriter.Options options, int bound) {
        width = options.tileWidth();
        height = options.tileHeight();
        q = quantizers(options.jpegQuality());
        output = ByteBuffer.allocate(bound);
    }

    private static final byte[] SCAN = hex("03 012200 021101 031101 ffda000c 03 0100 0211 0311 003f00");

    ByteBuffer encode(byte[] rgb, int columns, int rows) {
        bits = 0;
        pending = 0;
        Arrays.fill(dc, 0);
        output.clear().putShort((short) 0xffd8).putShort((short) 0xffc0).putShort((short) 17)
                .put((byte) 8).putShort((short) height).putShort((short) width).put(SCAN);
        for (int top = 0; top < height; top += 16) {
            for (int left = 0; left < width; left += 16) {
                Arrays.fill(cb, 0);
                Arrays.fill(cr, 0);
                for (int part = 0; part < 4; part++) {
                    int x = left + part % 2 * 8, y = top + part / 2 * 8;
                    int origin = part / 2 * 32 + part % 2 * 4;
                    for (int row = 0; row < 8; row++) {
                        int start = Math.min(rows - 1, y + row) * columns;
                        for (int col = 0; col < 8; col++) {
                            int at = 3 * (start + Math.min(columns - 1, x + col));
                            int g = rgb[at + 1] & 255;
                            int red = (rgb[at] & 255) - g, blue = (rgb[at + 2] & 255) - g;
                            // JPEG YCbCr in 16.16, centred on zero. Round extreme chroma inward.
                            block[8 * row + col] = g - 128 + ((19595 * red + 7471 * blue + 32768) >> 16);
                            int c = origin + row / 2 * 8 + col / 2;
                            cb[c] += ((blue << 15) - 11059 * red + 32767) >> 16;
                            cr[c] += ((red << 15) - 5329 * blue + 32767) >> 16;
                        }
                    }
                    encodeBlock(block, 0);
                }
                // Average each 2x2 chroma group, alternating the tie direction to avoid bias.
                for (int i = 0; i < 64; i++) {
                    int bias = 1 + (i & 1);
                    cb[i] = (cb[i] + bias) >> 2;
                    cr[i] = (cr[i] + bias) >> 2;
                }
                encodeBlock(cb, 1);
                encodeBlock(cr, 2);
            }
        }
        int padding = -pending & 7;
        put((1 << padding) - 1, padding);
        while (pending > 0) {
            pending -= 8;
            emit((int) (bits >>> pending));
        }
        return output.putShort((short) 0xffd9).flip();
    }

    // Pair mirror samples for the even and odd frequencies of the DCT-II.
    // Weights are round(2^13 * sqrt(2) * cos(k*pi/16)). Transpose on store.
    // Keep two fractional bits after the rows. The final scale of 8 is
    // absorbed by quantization. Even the second pass fits a signed int.
    private static void pass(int[] in, int[] out, int shift) {
        int bias = 1 << (shift - 1);
        for (int i = 0; i < 8; i++) {
            int p = i * 8;
            int a = in[p] + in[p + 7], b = in[p + 1] + in[p + 6];
            int c = in[p + 2] + in[p + 5], d = in[p + 3] + in[p + 4];
            out[i] = (((a + b + c + d) << 13) + bias) >> shift;
            out[32 + i] = (((a - b - c + d) << 13) + bias) >> shift;
            out[16 + i] = (10703 * (a - d) + 4433 * (b - c) + bias) >> shift;
            out[48 + i] = (4433 * (a - d) - 10703 * (b - c) + bias) >> shift;

            int w = in[p] - in[p + 7], x = in[p + 1] - in[p + 6];
            int y = in[p + 2] - in[p + 5], z = in[p + 3] - in[p + 4];
            out[8 + i] = (11363 * w + 9633 * x + 6436 * y + 2260 * z + bias) >> shift;
            out[24 + i] = (9633 * w - 2260 * x - 11363 * y - 6436 * z + bias) >> shift;
            out[40 + i] = (6436 * w - 11363 * x + 2260 * y + 9633 * z + bias) >> shift;
            out[56 + i] = (2260 * w - 6436 * x + 9633 * y - 11363 * z + bias) >> shift;
        }
    }

    private void encodeBlock(int[] values, int component) {
        pass(values, scratch, 11);
        pass(scratch, values, 15);
        int table = component == 0 ? 0 : 1;
        int[] quant = q[table];
        int current = quantize(values[0], quant[0]);
        coefficient(CODES[table], 0, current - dc[component]);
        dc[component] = current;

        // Magnitudes below half a step round to zero. Mark the rest in scan
        // order so sparse blocks skip both the divisions and runs of zeros.
        long mask = 0;
        for (int i = 0; i < 64; i++) {
            int present = (4 * quant[i] - 1 - Math.abs(values[i])) >> 31;
            mask |= SCAN_BIT[i] & present;
        }
        var ac = CODES[table + 2];
        int next = 1;
        while (mask != 0) {
            int i = Long.numberOfTrailingZeros(mask);
            int zeros = i - next;
            while (zeros >= 16) {
                symbol(ac, 0xf0);
                zeros -= 16;
            }
            int index = Jpeg.ZIGZAG[i];
            coefficient(ac, zeros, quantize(values[index], quant[index]));
            next = i + 1;
            mask &= mask - 1;
        }
        if (next < 64) symbol(ac, 0);
    }

    private static int quantize(int value, int step) {
        int magnitude = (Math.abs(value) + 4 * step) / (8 * step);
        return value < 0 ? -magnitude : magnitude;
    }

    private void coefficient(Jpeg.Huffman table, int run, int value) {
        int size = Integer.SIZE - Integer.numberOfLeadingZeros(Math.abs(value));
        int symbol = (run << 4) | size;
        int extra = (value + (value >> 31)) & ((1 << size) - 1);
        put((table.code[symbol] << size) | extra, table.length[symbol] + size);
    }

    private void symbol(Jpeg.Huffman table, int symbol) {
        put(table.code[symbol], table.length[symbol]);
    }

    // Each symbol with amplitude adds at most 27 bits to at most 31 pending bits.
    private void put(int value, int size) {
        bits = (bits << size) | value;
        pending += size;
        if (pending >= 32) {
            pending -= 32;
            int word = (int) (bits >>> pending);
            emit(word >>> 24);
            emit(word >>> 16);
            emit(word >>> 8);
            emit(word);
        }
    }

    private void emit(int value) {
        output.put((byte) value);
        if ((byte) value == -1) output.put((byte) 0);
    }
}
