package ch.so.agi.raster;

import static ch.so.agi.raster.TiffLzwInputStream.CLEAR;
import static ch.so.agi.raster.TiffLzwInputStream.EOI;
import static ch.so.agi.raster.TiffLzwInputStream.FIRST;
import static ch.so.agi.raster.TiffLzwInputStream.TABLE_SIZE;

import io.airlift.compress.zstd.ZstdCompressor;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.Arrays;
import java.util.zip.Deflater;

/** Encodes one padded, pixel-interleaved tile in the writer's little-endian order. */
final class TiffBlockEncoder implements AutoCloseable {
    private final TiffCompression compression;
    private final int predictor;
    private final int sampleBytes;
    private final int bands;
    private final int rowBytes;
    private final ByteBuffer scratch;
    private final byte[] shuffled;
    private final Deflater deflater;
    private final ZstdCompressor zstd;
    private final FastZstdEncoder fastZstd;
    private final Lzw lzw;
    private final JpegEncoder jpeg;

    TiffBlockEncoder(RasterMetadata metadata, RasterWriter.Options options, int tileBytes) {
        compression = options.compression();
        predictor = options.predictor();
        sampleBytes = metadata.sampleType().bytes();
        bands = metadata.bandCount();
        rowBytes = options.tileWidth() * bands * sampleBytes;
        jpeg = compression == TiffCompression.JPEG ? new JpegEncoder(options) : null;
        scratch = jpeg == null && compression != TiffCompression.NONE
                ? ByteBuffer.allocate(tileBytes).order(ByteOrder.LITTLE_ENDIAN) : null;
        shuffled = predictor == 3 ? new byte[rowBytes] : null;
        deflater = compression == TiffCompression.DEFLATE ? new Deflater() : null;
        zstd = options.zstdLevel() == 3 ? new ZstdCompressor() : null;
        fastZstd = compression == TiffCompression.ZSTD && zstd == null
                ? new FastZstdEncoder(tileBytes, options.zstdLevel(), rowBytes) : null;
        lzw = compression == TiffCompression.LZW ? new Lzw() : null;
    }

    static long maxLength(RasterWriter.Options options, int bytes) {
        return switch (options.compression()) {
            case NONE -> bytes;
            // 6 blocks per 768 RGB bytes, <= 27 bits per coefficient, at most one stuffing byte per byte.
            case JPEG -> 4L * bytes + 64;
            // zlib's bound for deflateInit with default window and memory parameters.
            case DEFLATE -> (long) bytes + (bytes >>> 12) + (bytes >>> 14) + (bytes >>> 25) + 13;
            // Up to 12 bits per input byte plus clear codes and end-of-information.
            case LZW -> (3L * bytes + 1) / 2 + (bytes / (TABLE_SIZE - FIRST - 1) + 2L) * 2;
            // Aircompressor returns an int even when its bound is slightly above Integer.MAX_VALUE.
            case ZSTD -> options.zstdLevel() == 3
                    ? Integer.toUnsignedLong(new ZstdCompressor().maxCompressedLength(bytes))
                    : FastZstdEncoder.maxLength(bytes);
        };
    }

    ByteBuffer encode(RasterSamples samples, int width, int height, ByteBuffer output) throws IOException {
        if (jpeg != null) return jpeg.encode(samples.bytes(), width, height, output);
        ByteBuffer raw = scratch == null ? output.order(ByteOrder.LITTLE_ENDIAN) : scratch;
        byte[] bytes = raw.array();
        int rowSamples = width * bands;
        int lineBytes = rowSamples * sampleBytes;
        if (predictor == 3 && bands == 1 && sampleBytes == Float.BYTES && lineBytes == rowBytes) {
            predictFloat32(samples.floats(), width, height, bytes);
        } else {
            raw.clear();
            for (int row = 0; row < height; row++) {
                int at = row * rowBytes;
                raw.position(at);
                samples.copyTo(raw, row * rowSamples, rowSamples);
                if (lineBytes != rowBytes) Arrays.fill(bytes, at + lineBytes, at + rowBytes, (byte) 0);
            }
            if (predictor != 1) predict(raw, height);
        }
        if (height != bytes.length / rowBytes) Arrays.fill(bytes, height * rowBytes, bytes.length, (byte) 0);
        byte[] compressed = output.array();
        int size = switch (compression) {
            case NONE -> bytes.length;
            case JPEG -> throw new AssertionError();
            case DEFLATE -> deflate(bytes, compressed);
            case LZW -> lzw.encode(bytes, compressed);
            case ZSTD -> fastZstd != null ? fastZstd.compress(raw, compressed)
                    : zstd.compress(bytes, 0, bytes.length, compressed, 0, compressed.length);
        };
        return output.clear().limit(size);
    }

    private void predictFloat32(float[] values, int width, int height, byte[] bytes) {
        for (int row = 0; row < height; row++) {
            int base = row * width;
            int at = row * rowBytes;
            // Differences continue across byte planes. Seed each plane with the
            // last byte of the preceding plane, and the most significant with zero.
            int previous = Float.floatToRawIntBits(values[base + width - 1]) >>> 8;
            for (int x = 0; x < width; x++) {
                int bits = Float.floatToRawIntBits(values[base + x]);
                bytes[at + x] = (byte) ((bits >>> 24) - (previous >>> 24));
                bytes[at + width + x] = (byte) ((bits >>> 16) - (previous >>> 16));
                bytes[at + 2 * width + x] = (byte) ((bits >>> 8) - (previous >>> 8));
                bytes[at + 3 * width + x] = (byte) (bits - previous);
                previous = bits;
            }
        }
    }

    private void predict(ByteBuffer raw, int height) {
        int stride = bands * sampleBytes;
        for (int at = 0; at < height * rowBytes; at += rowBytes) {
            if (predictor == 3) {
                byte[] bytes = raw.array();
                int to = 0;
                int previous = 0;
                for (int lane = sampleBytes - 1; lane >= 0; lane--) {
                    for (int from = at + lane; from < at + rowBytes; from += sampleBytes) {
                        int value = bytes[from];
                        shuffled[to++] = (byte) (value - previous);
                        if (bands == 1) previous = value;
                    }
                }
                if (bands > 1) {
                    for (int i = rowBytes - 1; i >= bands; i--) shuffled[i] -= shuffled[i - bands];
                }
                System.arraycopy(shuffled, 0, raw.array(), at, rowBytes);
            } else {
                for (int i = at + rowBytes - sampleBytes; i >= at + stride; i -= sampleBytes) {
                    switch (sampleBytes) {
                        case 1 -> raw.put(i, (byte) (raw.get(i) - raw.get(i - stride)));
                        case 2 -> raw.putShort(i, (short) (raw.getShort(i) - raw.getShort(i - stride)));
                        case 4 -> raw.putInt(i, raw.getInt(i) - raw.getInt(i - stride));
                        default -> throw new AssertionError(sampleBytes);
                    }
                }
            }
        }
    }

    private int deflate(byte[] data, byte[] compressed) throws IOException {
        deflater.reset();
        deflater.setInput(data);
        deflater.finish();
        int length = 0;
        while (!deflater.finished()) {
            int count = deflater.deflate(compressed, length, compressed.length - length);
            if (count == 0) throw new IOException("DEFLATE tile exceeded its compression bound");
            length += count;
        }
        return length;
    }

    @Override
    public void close() {
        if (deflater != null) deflater.end();
    }

    private static final class Lzw {
        private static final int HASH_SIZE = 8192;
        private final int[] keys = new int[HASH_SIZE];
        private final short[] codes = new short[HASH_SIZE];
        private int position;
        private int bits;
        private int count;

        int encode(byte[] input, byte[] output) {
            Arrays.fill(keys, 0);
            position = bits = count = 0;
            int width = 9;
            int next = FIRST;
            put(output, CLEAR, width);
            int prefix = Byte.toUnsignedInt(input[0]);
            for (int i = 1; i < input.length; i++) {
                int value = Byte.toUnsignedInt(input[i]);
                int key = (prefix << Byte.SIZE) + value + 1;
                int slot = (key * 0x9e3779b9) >>> 19;
                while (keys[slot] != 0 && keys[slot] != key) slot = (slot + 1) & (HASH_SIZE - 1);
                if (keys[slot] == key) {
                    prefix = codes[slot];
                    continue;
                }
                put(output, prefix, width);
                keys[slot] = key;
                codes[slot] = (short) next++;
                // The encoder adds each dictionary entry one code before its reader.
                if (next == TABLE_SIZE - 1) {
                    put(output, CLEAR, width);
                    Arrays.fill(keys, 0);
                    width = 9;
                    next = FIRST;
                } else if (next == (1 << width)) {
                    width++;
                }
                prefix = value;
            }
            put(output, prefix, width);
            if (width < 12 && next == (1 << width) - 1) width++;
            put(output, EOI, width);
            if (count != 0) output[position++] = (byte) (bits << (Byte.SIZE - count));
            return position;
        }

        private void put(byte[] output, int code, int width) {
            bits = (bits << width) | code;
            count += width;
            while (count >= Byte.SIZE) {
                count -= Byte.SIZE;
                output[position++] = (byte) (bits >>> count);
            }
        }
    }
}
