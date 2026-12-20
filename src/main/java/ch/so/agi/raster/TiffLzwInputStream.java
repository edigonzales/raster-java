package ch.so.agi.raster;

import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.util.Objects;

/** TIFF 6.0 LZW, with MSB-first codes and the TIFF early width change. */
final class TiffLzwInputStream extends InputStream {
    static final int CLEAR = 256;
    static final int EOI = 257;
    static final int FIRST = 258;
    static final int TABLE_SIZE = 4096;

    private TiffInput input;
    private final ByteBuffer compressed = ByteBuffer.allocate(8192 + 3);
    // Strings of one to three bytes fit in an int with the length in the high byte.
    // Longer strings have a zero length field, a prefix code and one final byte.
    private final int[] table = new int[TABLE_SIZE];
    private final byte[] stack = new byte[TABLE_SIZE];
    private int next;
    private int width;
    private int previous;
    private int first;
    private int pending;
    private int bitPosition;
    private int bitLimit;
    private boolean finished;

    TiffLzwInputStream() {
        for (int i = 0; i < CLEAR; i++) table[i] = (1 << 24) | i;
    }

    TiffLzwInputStream resetBlock(TiffInput input) throws IOException {
        this.input = input;
        bitPosition = bitLimit = pending = 0;
        finished = false;
        clearTable();
        if (readCode() != CLEAR) throw new IOException("LZW block must start with a clear code");
        return this;
    }

    @Override
    public void close() {
        input = null; // A writer worker can outlive this input file.
    }

    private void clearTable() {
        next = FIRST;
        width = 9;
        previous = -1;
    }

    private int extend(int value) {
        int head = table[previous];
        int length = head >>> 24;
        // Only lengths 1 and 2 have room to append another byte inline.
        // Select the prefix link without a data-dependent branch for lengths 0 and 3.
        int linkMask = ((length - 1) | (2 - length)) >> 31;
        int packed = (head + (1 << 24)) | (value << (length * 8));
        int link = (previous << 8) | value;
        return (packed & ~linkMask) | (link & linkMask);
    }

    @Override
    public int read() throws IOException {
        byte[] one = new byte[1];
        return read(one, 0, 1) < 0 ? -1 : Byte.toUnsignedInt(one[0]);
    }

    @Override
    public int read(byte[] output, int offset, int length) throws IOException {
        Objects.checkFromIndexSize(offset, length, output.length);
        if (length == 0) return 0;
        if (finished) return -1;
        int end = offset + length;
        int pos = offset;
        while (pending > 0 && pos < end) output[pos++] = stack[--pending];
        while (pos < end) {
            int code = readCode();
            if (code == CLEAR) {
                clearTable();
                continue;
            }
            if (code == EOI) {
                if (bitLimit - bitPosition >= 8 || input.remaining() != 0) {
                    throw new IOException("Trailing data after LZW end code");
                }
                finished = true;
                break;
            }
            if (code > next || (previous < 0 && code >= CLEAR)) {
                throw new IOException("Invalid LZW code " + code);
            }

            // The code being defined denotes the previous string plus its first byte.
            int entry = code == next ? extend(first) : table[code];
            int count = entry >>> 24;
            if (count > 0 && end - pos >= count) {
                // Write backwards within the word. For one or two bytes the
                // unused high bytes land on a slot overwritten by a lower byte.
                output[pos + count - 1] = (byte) (entry >>> 16);
                output[pos + (count >>> 1)] = (byte) (entry >>> 8);
                output[pos] = (byte) entry;
                pos += count;
                first = entry & 255;
            } else {
                while ((entry >>> 24) == 0) {
                    stack[pending++] = (byte) entry;
                    entry = table[entry >>> 8];
                }
                first = entry & 255;
                for (int i = (entry >>> 24) - 1; i >= 0; i--) stack[pending++] = (byte) (entry >>> (i * 8));
                while (pending > 0 && pos < end) output[pos++] = stack[--pending];
            }
            if (previous >= 0 && next < TABLE_SIZE) {
                table[next++] = extend(first);
                if (width < 12 && next == (1 << width) - 1) width++;
            }
            previous = code;
        }
        return pos == offset ? -1 : pos - offset;
    }

    private int readCode() throws IOException {
        while (bitPosition + width > bitLimit) {
            int start = bitPosition >>> 3;
            int keep = (bitLimit >>> 3) - start;
            byte[] data = compressed.array();
            System.arraycopy(data, start, data, 0, keep);
            int n = input.read(data, keep, data.length - 3 - keep);
            if (n < 0) throw new IOException("Missing LZW end code");
            bitPosition &= 7;
            bitLimit = (keep + n) << 3;
        }
        // Three padding bytes allow a big-endian word load at the last byte.
        // Only the checked bits of the next code are consumed.
        int word = compressed.getInt(bitPosition >>> 3);
        int code = (word << (bitPosition & 7)) >>> (32 - width);
        bitPosition += width;
        return code;
    }
}
