package ch.so.agi.raster;

import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.util.Objects;

/** Streams a validated TIFF byte range without owning the file channel. */
final class TiffInput extends InputStream {
    private final FileChannel file;
    private long position;
    private long remaining;

    TiffInput(FileChannel file, long position, long length) {
        this.file = file;
        this.position = position;
        this.remaining = length;
    }

    long remaining() {
        return remaining;
    }

    @Override
    public int read() throws IOException {
        byte[] single = new byte[1];
        return read(single, 0, 1) < 0 ? -1 : Byte.toUnsignedInt(single[0]);
    }

    @Override
    public int read(byte[] target, int start, int length) throws IOException {
        Objects.checkFromIndexSize(start, length, target.length);
        if (length == 0) return 0;
        if (remaining == 0) return -1;
        int count = (int) Math.min(remaining, Math.min(length, 64 * 1024));
        TiffDirectory.readFully(file, position, ByteBuffer.wrap(target, start, count));
        position += count;
        remaining -= count;
        return count;
    }
}
