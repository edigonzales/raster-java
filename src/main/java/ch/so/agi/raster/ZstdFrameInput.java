package ch.so.agi.raster;

import java.io.EOFException;
import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.Objects;

/** Validates the single Zstandard frame in a TIFF strip or tile as Aircompressor reads it. */
final class ZstdFrameInput extends FilterInputStream {
    private static final int FRAME_PREFIX = 5;
    private static final int BLOCK_HEADER = 3;
    static final int MAX_WINDOW = 8 * 1024 * 1024;
    private static final int MAX_BLOCK = 128 * 1024;

    private final byte[] header = new byte[FRAME_PREFIX + 1 + Long.BYTES];
    final int maxBlock;
    final boolean checksum;
    // The array decoder can look back to the start of its output. Only the
    // streaming decoder retires earlier blocks as a smaller window moves.
    final boolean windowCoversOutput;
    final int prefixLength;
    private int headerPosition;
    private int headerLength;
    private int payloadLeft;
    private boolean last;

    ZstdFrameInput(InputStream input, long expected) throws IOException {
        super(input);
        readHeader(0, FRAME_PREFIX);
        if (ByteBuffer.wrap(header).order(ByteOrder.LITTLE_ENDIAN).getInt() != 0xfd2f_b528) {
            throw new IOException("Invalid ZSTD frame magic");
        }
        int descriptor = Byte.toUnsignedInt(header[4]);
        if ((descriptor & 8) != 0) {
            throw new IOException("Reserved ZSTD frame bit is set");
        }
        if ((descriptor & 3) != 0) {
            throw new IOException("ZSTD dictionary identifiers are unsupported");
        }

        boolean singleSegment = (descriptor & 32) != 0;
        int windowBytes = singleSegment ? 0 : 1;
        int sizeFlag = descriptor >>> 6;
        int sizeBytes = sizeFlag == 0 ? (singleSegment ? 1 : 0) : 1 << sizeFlag;
        readHeader(FRAME_PREFIX, windowBytes + sizeBytes);
        if (sizeBytes != 0) {
            long size = 0;
            for (int i = headerLength - 1; i >= FRAME_PREFIX + windowBytes; i--) {
                size = (size << Byte.SIZE) | Byte.toUnsignedInt(header[i]);
            }
            if (sizeBytes == 2) size += 256;
            if (size != expected) {
                throw new IOException("ZSTD frame content size differs from the TIFF block size");
            }
        }
        long window = expected;
        if (!singleSegment) {
            int windowDescriptor = Byte.toUnsignedInt(header[FRAME_PREFIX]);
            long base = 1L << (10 + (windowDescriptor >>> 3));
            window = base + (base / 8) * (windowDescriptor & 7);
        }
        if (window > MAX_WINDOW) {
            throw new IOException("ZSTD frame window exceeds the supported 8 MiB");
        }
        prefixLength = headerLength;
        windowCoversOutput = window >= expected;
        maxBlock = (int) Math.min(MAX_BLOCK, window);
        checksum = (descriptor & 4) != 0;
    }

    @Override
    public int read(byte[] output, int offset, int length) throws IOException {
        Objects.checkFromIndexSize(offset, length, output.length);
        if (length == 0) return 0;
        if (headerPosition == headerLength && payloadLeft == 0) {
            if (last) {
                // Aircompressor's stream accepts a partial start of another frame at EOF.
                if (in.read() != -1) throw new IOException("Trailing bytes after ZSTD frame");
                return -1;
            }
            readHeader(0, BLOCK_HEADER);
            int block = Byte.toUnsignedInt(header[0]) | (Byte.toUnsignedInt(header[1]) << 8)
                    | (Byte.toUnsignedInt(header[2]) << 16);
            int type = (block >>> 1) & 3;
            int size = block >>> 3;
            if (type == 3 || size > maxBlock) {
                throw new IOException("Invalid ZSTD block header");
            }
            last = (block & 1) != 0;
            payloadLeft = (type == 1 ? 1 : size) + (last && checksum ? Integer.BYTES : 0);
        }
        if (headerPosition < headerLength) {
            int count = Math.min(length, headerLength - headerPosition);
            System.arraycopy(header, headerPosition, output, offset, count);
            headerPosition += count;
            return count;
        }
        int count = in.read(output, offset, Math.min(length, payloadLeft));
        if (count <= 0) throw new EOFException("Truncated ZSTD frame payload");
        payloadLeft -= count;
        return count;
    }

    @Override
    public int read() throws IOException {
        byte[] value = new byte[1];
        return read(value, 0, 1) < 0 ? -1 : Byte.toUnsignedInt(value[0]);
    }

    private void readHeader(int offset, int length) throws IOException {
        if (in.readNBytes(header, offset, length) != length) {
            throw new EOFException("Truncated ZSTD header");
        }
        headerPosition = 0;
        headerLength = offset + length;
    }
}
