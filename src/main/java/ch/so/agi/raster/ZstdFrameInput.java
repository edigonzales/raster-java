package ch.so.agi.raster;

import java.io.EOFException;
import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;

/** Bounded TIFF input, one independent frame per tile or strip. */
final class ZstdFrameInput {
    static final int MAX_WINDOW = 8 * 1024 * 1024;
    static final int MAX_BLOCK = 128 * 1024;
    private static final int FRAME_PREFIX = 5;
    private final byte[] header = new byte[FRAME_PREFIX + 1 + Long.BYTES];
    private final InputStream in;
    final boolean checksum;
    final int window;
    final int maxBlock;
    final long expected;
    boolean last;

    ZstdFrameInput(InputStream input, long expected) throws IOException {
        this.in = input;
        this.expected = expected;
        read(header, 0, FRAME_PREFIX);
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
        read(header, FRAME_PREFIX, windowBytes + sizeBytes);
        if (sizeBytes != 0) {
            long size = 0;
            for (int i = FRAME_PREFIX + windowBytes + sizeBytes - 1; i >= FRAME_PREFIX + windowBytes; i--) {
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
        this.window = (int) window;
        maxBlock = (int) Math.min(MAX_BLOCK, window);
        checksum = (descriptor & 4) != 0;
    }

    int nextBlock() throws IOException {
        read(header, 0, 3);
        int block = (header[0] & 255) | ((header[1] & 255) << 8) | ((header[2] & 255) << 16);
        if ((block & 6) == 6 || (block >>> 3) > maxBlock) throw new IOException("Invalid ZSTD block header");
        last = (block & 1) != 0;
        return block;
    }

    void read(byte[] target, int offset, int count) throws IOException {
        if (in.readNBytes(target, offset, count) != count) throw new EOFException("Truncated ZSTD payload");
    }

    void finish(int hash) throws IOException {
        if (checksum) {
            read(header, 0, 4);
            if (ByteBuffer.wrap(header).order(ByteOrder.LITTLE_ENDIAN).getInt() != hash) {
                throw new IOException("ZSTD checksum mismatch");
            }
        }
        if (in.read() != -1) throw new IOException("Trailing bytes after ZSTD frame");
    }
}
