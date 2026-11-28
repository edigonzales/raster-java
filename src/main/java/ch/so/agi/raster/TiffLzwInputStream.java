package ch.so.agi.raster;

import java.io.IOException;
import java.io.InputStream;

/** TIFF 6.0 LZW, with MSB-first codes and the TIFF early width change. */
final class TiffLzwInputStream extends InputStream {
    private static final int CLEAR = 256;
    private static final int EOI = 257;
    private static final int FIRST = 258;
    private static final int TABLE_SIZE = 4096;

    private final InputStream input;
    private final byte[] compressed;
    private final short[] prefix = new short[TABLE_SIZE];
    private final byte[] suffix = new byte[TABLE_SIZE];
    private final byte[] stack = new byte[TABLE_SIZE];
    private int next = FIRST;
    private int width = 9;
    private int previous = -1;
    private int first;
    private int pending;
    private int bits;
    private int bitCount;
    private int inputPosition;
    private int inputLimit;
    private boolean initialized;
    private boolean finished;

    TiffLzwInputStream(InputStream input, byte[] compressed) {
        this.input = input;
        this.compressed = compressed;
    }

    @Override
    public int read() throws IOException {
        while (pending == 0) {
            if (finished) return -1;
            int code = readCode();
            if (!initialized && code != CLEAR) {
                throw new IOException("LZW block must start with a clear code");
            }
            if (code == CLEAR) {
                initialized = true;
                next = FIRST;
                width = 9;
                previous = -1;
                continue;
            }
            if (code == EOI) {
                if (readByte() != -1) {
                    throw new IOException("Trailing data after LZW end code");
                }
                finished = true;
                return -1;
            }
            if (code > next || (previous < 0 && code >= CLEAR)) {
                throw new IOException("Invalid LZW code " + code);
            }

            int entry = code;
            if (code == next) {
                // The next dictionary entry is the previous string plus its first byte.
                stack[pending++] = (byte) first;
                entry = previous;
            }
            while (entry >= FIRST) {
                stack[pending++] = suffix[entry];
                entry = prefix[entry];
            }
            first = entry;
            stack[pending++] = (byte) first;
            if (previous >= 0 && next < TABLE_SIZE) {
                prefix[next] = (short) previous;
                suffix[next++] = (byte) first;
                if (width < 12 && next == (1 << width) - 1) width++;
            }
            previous = code;
        }
        return Byte.toUnsignedInt(stack[--pending]);
    }

    @Override
    public int read(byte[] output, int offset, int length) throws IOException {
        int read = 0;
        while (read < length) {
            int value = read();
            if (value < 0) return read == 0 ? -1 : read;
            output[offset + read++] = (byte) value;
        }
        return read;
    }

    private int readCode() throws IOException {
        while (bitCount < width) {
            int nextByte = readByte();
            if (nextByte < 0) throw new IOException("Missing LZW end code");
            bits = (bits << Byte.SIZE) | nextByte;
            bitCount += Byte.SIZE;
        }
        bitCount -= width;
        return (bits >>> bitCount) & ((1 << width) - 1);
    }

    private int readByte() throws IOException {
        if (inputPosition == inputLimit) {
            int read = input.read(compressed, 0, compressed.length);
            if (read < 0) return -1;
            inputPosition = 0;
            inputLimit = read;
        }
        return Byte.toUnsignedInt(compressed[inputPosition++]);
    }
}
