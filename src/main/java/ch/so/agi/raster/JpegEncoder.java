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
         18,22,37,58,68,109,103,77, 24,35,55,64,81,104,113,92,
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

    static {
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
    private final double[] block = new double[64], scratch = new double[64];
    private final double[] cb = new double[64], cr = new double[64];
    private final int[] dc = new int[3];
    private final ByteBuffer output;
    private int bits, pending;

    JpegEncoder(RasterWriter.Options options, int bound) {
        width = options.tileWidth();
        height = options.tileHeight();
        q = quantizers(options.jpegQuality());
        output = ByteBuffer.allocate(bound);
    }

    private static final byte[] SCAN = hex("03 012200 021101 031101 ffda000c 03 0100 0211 0311 003f00");

    ByteBuffer encode(byte[] rgb, int columns, int rows) {
        bits = pending = 0;
        Arrays.fill(dc, 0);
        output.clear().putShort((short) 0xffd8).putShort((short) 0xffc0).putShort((short) 17)
                .put((byte) 8).putShort((short) height).putShort((short) width).put(SCAN);
        for (int top = 0; top < height; top += 16) {
            for (int left = 0; left < width; left += 16) {
                Arrays.fill(cb, 0);
                Arrays.fill(cr, 0);
                for (int part = 0; part < 4; part++) {
                    for (int i = 0; i < 64; i++) {
                        int x = (part % 2) * 8 + i % 8;
                        int y = (part / 2) * 8 + i / 8;
                        int at = 3 * (Math.min(rows - 1, top + y) * columns + Math.min(columns - 1, left + x));
                        int r = rgb[at] & 255, g = rgb[at + 1] & 255, b = rgb[at + 2] & 255;
                        double luma = 0.299 * r + 0.587 * g + 0.114 * b;
                        block[i] = luma - 128;
                        int chroma = y / 2 * 8 + x / 2;
                        cb[chroma] += (b - luma) / (4 * 1.772);
                        cr[chroma] += (r - luma) / (4 * 1.402);
                    }
                    encodeBlock(block, 0);
                }
                encodeBlock(cb, 1);
                encodeBlock(cr, 2);
            }
        }
        if (pending != 0) put(255, 8 - pending);
        return output.putShort((short) 0xffd9).flip();
    }

    private void encodeBlock(double[] values, int component) {
        Jpeg.transform(values, scratch, false);
        int table = component == 0 ? 0 : 1;
        int current = (int) Math.round(values[0] / q[table][0]);
        coefficient(CODES[table], 0, current - dc[component]);
        dc[component] = current;
        int zeros = 0;
        var ac = CODES[table + 2];
        for (int i = 1; i < 64; i++) {
            int index = Jpeg.ZIGZAG[i];
            int value = (int) Math.round(values[index] / q[table][index]);
            if (value == 0) {
                zeros++;
            } else {
                while (zeros >= 16) {
                    symbol(ac, 0xf0);
                    zeros -= 16;
                }
                coefficient(ac, zeros, value);
                zeros = 0;
            }
        }
        if (zeros > 0) symbol(ac, 0);
    }

    private void coefficient(Jpeg.Huffman table, int run, int value) {
        int size = Integer.SIZE - Integer.numberOfLeadingZeros(Math.abs(value));
        symbol(table, (run << 4) | size);
        put(value < 0 ? value - 1 : value, size);
    }

    private void symbol(Jpeg.Huffman table, int symbol) {
        put(table.code[symbol], table.length[symbol]);
    }

    private void put(int value, int size) {
        bits = (bits << size) | (value & ((1 << size) - 1));
        pending += size;
        while (pending >= 8) {
            pending -= 8;
            byte next = (byte) (bits >>> pending);
            output.put(next);
            if (next == -1) output.put((byte) 0);
        }
    }
}
