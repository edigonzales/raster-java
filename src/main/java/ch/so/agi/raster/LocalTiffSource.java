package ch.so.agi.raster;

import java.io.EOFException;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.file.Path;

record LocalTiffSource(FileChannel channel, Identity identity) implements TiffSource {
    record Identity(Path path, Object fileKey) {}

    LocalTiffSource(FileChannel channel, Path path, Object fileKey) {
        this(channel, new Identity(path, fileKey));
    }

    @Override
    public long size() throws IOException {
        return channel.size();
    }

    @Override
    public void readFully(long offset, ByteBuffer target) throws IOException {
        while (target.hasRemaining()) {
            int read = channel.read(target, offset);
            if (read < 0) throw new EOFException("Truncated TIFF at file offset " + offset);
            if (read == 0) throw new IOException("TIFF read made no progress at file offset " + offset);
            offset += read;
        }
        target.flip();
    }

    @Override
    public void close() throws IOException {
        channel.close();
    }
}
