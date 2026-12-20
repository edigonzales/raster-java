package ch.so.agi.raster;

import java.io.BufferedInputStream;
import java.io.DataInputStream;
import java.io.EOFException;
import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.util.Arrays;

/** TIFF Technical Note 2. One interleaved, sequential 8-bit Huffman scan per strip or tile. */
final class JpegDecoder {
    record Settings(boolean ycbcr, int h, int v, Tables shared) {}

    static final class Tables {
        private final int[][] quant;
        private final Jpeg.Huffman[] codes;

        Tables() {
            quant = new int[4][];
            codes = new Jpeg.Huffman[4];
        }

        private Tables(Tables shared) {
            quant = shared.quant.clone();
            codes = shared.codes.clone();
        }

        private void read(DataInputStream in, int marker, int size) throws IOException {
            require(size > 0, "Empty JPEG table");
            while (size > 0) {
                int id = in.readUnsignedByte();
                if (marker == 0xdb) {
                    require(id < 4 && quant[id] == null && size >= 65, "Invalid JPEG quantization table");
                    quant[id] = new int[64];
                    for (int k : Jpeg.ZIGZAG) {
                        quant[id][k] = in.readUnsignedByte();
                        require(quant[id][k] != 0, "Zero JPEG quantizer");
                    }
                    size -= 65;
                } else {
                    int index = tableIndex(id);
                    require(size >= 17 && codes[index] == null, "Invalid JPEG Huffman table");
                    byte[] counts = new byte[16];
                    in.readFully(counts);
                    int count = 0;
                    for (byte n : counts) count += n & 255;
                    require(count > 0 && count <= 256 && size >= count + 17, "Invalid JPEG symbol count");
                    byte[] symbols = new byte[count];
                    in.readFully(symbols);
                    for (byte symbol : symbols) {
                        int s = symbol & 255;
                        require(index < 2 ? s <= 11 : s == 0 || s == 240 || (s % 16 >= 1 && s % 16 <= 10),
                                "Invalid baseline JPEG symbol");
                    }
                    codes[index] = new Jpeg.Huffman(counts, symbols);
                    size -= count + 17;
                }
            }
        }
    }

    private static int tableIndex(int id) throws IOException {
        require((id & ~0x11) == 0, "Unsupported JPEG Huffman table number");
        return (id >> 4) * 2 + (id & 1);
    }

    static Tables tables(InputStream input) throws IOException {
        var tables = new Tables();
        try {
            header(new DataInputStream(new BufferedInputStream(input)), tables, null);
        } catch (EOFException e) {
            throw new IOException("Truncated JPEGTables", e);
        }
        return tables;
    }

    private static void require(boolean ok, String message) throws IOException {
        if (!ok) throw new IOException(message);
    }

    private static int marker(DataInputStream in) throws IOException {
        require(in.readUnsignedByte() == 255, "Missing JPEG marker");
        int value;
        do value = in.readUnsignedByte(); while (value == 255);
        return value;
    }

    private static void header(DataInputStream in, Tables tables, JpegDecoder scan) throws IOException {
        require(marker(in) == 0xd8, "Missing JPEG SOI");
        boolean frame = false;
        while (true) {
            int tag = marker(in);
            if (tag == 0xd9) {
                require(scan == null && in.read() < 0, "Invalid JPEGTables or missing scan");
                return;
            }
            int length = in.readUnsignedShort() - 2;
            require(length >= 0, "Invalid JPEG segment length");
            if (tag == 0xdb || tag == 0xc4) {
                tables.read(in, tag, length);
            } else if (tag == 0xfe || tag >= 0xe0 && tag <= 0xef) {
                in.skipNBytes(length);
            } else if (tag == 0xdd && length == 2) {
                int interval = in.readUnsignedShort();
                if (scan != null) scan.restart = interval;
            } else if (tag == 0xc0 && !frame && scan != null && length == 15) {
                scan.frame();
                frame = true;
            } else if (tag == 0xda && frame && length == 10) {
                scan.start(tables);
                return;
            } else {
                throw new IOException("Unsupported JPEG marker or segment: " + Integer.toHexString(tag));
            }
        }
    }

    private final Settings settings;
    private final DataInputStream in;
    private final int width, height;
    private final int[] ids = new int[3], q = new int[3], previous = new int[3];
    private final Jpeg.Huffman[] dc = new Jpeg.Huffman[3], ac = new Jpeg.Huffman[3];
    private final double[] block = new double[64], scratch = new double[64];
    private int restart, bits, remaining;

    JpegDecoder(Settings settings, TiffInput input, int width, int height) {
        this.settings = settings;
        in = new DataInputStream(new BufferedInputStream(input));
        this.width = width;
        this.height = height;
    }

    private void frame() throws IOException {
        require(in.readUnsignedByte() == 8 && in.readUnsignedShort() == height && in.readUnsignedShort() == width
                && in.readUnsignedByte() == 3, "JPEG frame disagrees with TIFF block");
        for (int c = 0; c < 3; c++) {
            ids[c] = in.readUnsignedByte();
            for (int i = 0; i < c; i++) require(ids[i] != ids[c], "Duplicate JPEG component");
            int sampling = c == 0 ? settings.h * 16 + settings.v : 0x11;
            require(in.readUnsignedByte() == sampling, "JPEG sampling disagrees with TIFF");
            q[c] = in.readUnsignedByte();
        }
    }

    private void start(Tables tables) throws IOException {
        require(in.readUnsignedByte() == 3, "Expected interleaved JPEG scan");
        for (int c = 0; c < 3; c++) {
            require(in.readUnsignedByte() == ids[c], "Invalid JPEG scan component");
            int selectors = in.readUnsignedByte();
            tableIndex(selectors);
            dc[c] = tables.codes[selectors >> 4];
            ac[c] = tables.codes[2 + (selectors & 1)];
            require(q[c] < 4 && tables.quant[q[c]] != null && dc[c] != null && ac[c] != null,
                    "Missing JPEG table");
        }
        require(in.readUnsignedByte() == 0 && in.readUnsignedByte() == 63 && in.readUnsignedByte() == 0,
                "Expected baseline JPEG scan");
    }

    interface Rows {
        void copy(ByteBuffer rgb, long first, int count);
    }

    void decode(Rows target) throws IOException {
        var tables = new Tables(settings.shared);
        header(in, tables, this);
        int h = settings.h, v = settings.v;
        int across = (width + 8 * h - 1) / (8 * h);
        int stride = across * 8;
        // Two MCU rows retain the neighbouring chroma samples for centred interpolation.
        byte[][] planes = {new byte[stride * h * 16 * v], new byte[stride * 16], new byte[stride * 16]};
        var rgb = ByteBuffer.allocate(3 * width);
        int nextRow = 0, mcu = 0;
        for (int top = 0; top < height; top += v * 8) {
            for (int x = 0; x < across; x++, mcu++) {
                if (restart > 0 && mcu > 0 && mcu % restart == 0) {
                    endBits();
                    require(marker(in) == 0xd0 + ((mcu / restart - 1) & 7), "Invalid JPEG restart marker");
                    Arrays.fill(previous, 0);
                }
                for (int c = 0; c < 3; c++) {
                    int sx = c == 0 ? h : 1, sy = c == 0 ? v : 1;
                    for (int y = 0; y < sy; y++) {
                        int row = (top / (8 * v) % 2 * sy + y) * 8;
                        for (int i = 0; i < sx; i++) {
                            decodeBlock(c, tables.quant[q[c]], planes[c], stride * sx,
                                    row * stride * sx + (x * sx + i) * 8);
                        }
                    }
                }
            }
            int bottom = top + 8 * v;
            int ready = bottom >= height ? height : bottom - (v - 1);
            while (nextRow < ready) {
                rgb.clear();
                for (int x = 0; x < width; x++) {
                    int a = planes[0][nextRow % (16 * v) * stride * h + x] & 255;
                    int b = sample(planes[1], stride, x, nextRow);
                    int c = sample(planes[2], stride, x, nextRow);
                    if (settings.ycbcr) {
                        b -= 128;
                        c -= 128;
                        rgb.put(clamp(a + 1.402 * c)).put(clamp(a - 0.344136 * b - 0.714136 * c))
                                .put(clamp(a + 1.772 * b));
                    } else {
                        rgb.put((byte) a).put((byte) b).put((byte) c);
                    }
                }
                target.copy(rgb.flip(), (long) nextRow++ * width * 3, width * 3);
            }
        }
        endBits();
        require(marker(in) == 0xd9 && in.read() < 0, "Missing JPEG EOI or trailing data");
    }

    private int sample(byte[] plane, int stride, int x, int y) {
        int a = x / settings.h, b = y / settings.v;
        int row = (b % 16) * stride;
        int p = plane[row + a] & 255;
        // Like GDAL/libjpeg, replicate samples when there are fewer than three chroma columns.
        if (settings.h == 1 || width <= 4) return p;
        int other = Math.clamp(a + (x % 2 == 0 ? -1 : 1), 0, (width - 1) / 2);
        int sum = 3 * p + (plane[row + other] & 255);
        if (settings.v == 1) return (sum + 1 + x % 2) / 4;
        row = Math.clamp(b + (y % 2 == 0 ? -1 : 1), 0, (height - 1) / 2) % 16 * stride;
        return (3 * sum + 3 * (plane[row + a] & 255) + (plane[row + other] & 255) + 8 - x % 2) / 16;
    }

    private static byte clamp(double value) {
        return (byte) Math.clamp(Math.round(value), 0, 255);
    }

    private void decodeBlock(int c, int[] quant, byte[] plane, int stride, int offset) throws IOException {
        Arrays.fill(block, 0);
        previous[c] += amplitude(symbol(dc[c]));
        require(previous[c] >= -1024 && previous[c] <= 1024, "Invalid JPEG DC coefficient");
        block[0] = previous[c] * quant[0];
        int k = 1;
        while (k < 64) {
            int code = symbol(ac[c]);
            if (code == 0) break;
            k += code >> 4;
            require(k < 64, "JPEG run exceeds block");
            int index = Jpeg.ZIGZAG[k++];
            if (code != 240) block[index] = amplitude(code & 15) * quant[index];
        }
        Jpeg.transform(block, scratch, true);
        for (int i = 0; i < 64; i++) plane[offset + i / 8 * stride + i % 8] = clamp(128 + block[i]);
    }

    private int symbol(Jpeg.Huffman table) throws IOException {
        int code = 0;
        for (int size = 1; size <= 16; size++) {
            code = code * 2 + bit();
            if (code < table.end[size]) return table.symbols[table.offset[size] + code] & 255;
        }
        throw new IOException("Invalid JPEG Huffman code");
    }

    private int amplitude(int n) throws IOException {
        if (n == 0) return 0;
        int value = 0;
        for (int i = 0; i < n; i++) value = value * 2 + bit();
        return value < (1 << (n - 1)) ? value + 1 - (1 << n) : value;
    }

    private int bit() throws IOException {
        if (remaining == 0) {
            bits = in.readUnsignedByte();
            if (bits == 255) require(in.readUnsignedByte() == 0, "Unexpected marker in JPEG scan");
            remaining = 8;
        }
        return bits >> --remaining & 1;
    }

    private void endBits() throws IOException {
        int mask = (1 << remaining) - 1;
        require((bits & mask) == mask, "Invalid JPEG padding");
        remaining = 0;
    }
}
